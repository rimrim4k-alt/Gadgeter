package top.wsdx233.gadgeter.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.io.File
import java.security.MessageDigest

/**
 * High-speed local SQLite FTS4 full-text search index for background-scanned APK metadata.
 * Stores derived, non-sensitive lookup tokens (RES, ELF, DEX, ARCHIVE) so users can search
 * across thousands of indexed symbols/resources/entries in milliseconds.
 */
class BackgroundSearchIndexStore(context: Context) :
    SQLiteOpenHelper(context.applicationContext, DB_NAME, null, DB_VERSION) {

    data class IndexedToken(
        val category: String, // RES | ELF | DEX | ARCHIVE
        val title: String,
        val detail: String
    )

    data class IndexSummary(
        val apkKey: String,
        val totalTokens: Int,
        val totalEntries: Int,
        val duplicateEntries: Int,
        val encryptedEntries: Int,
        val symlinkEntries: Int,
        val compressionRatioPercent: Int,
        val indexedAtMs: Long,
        val elapsedMs: Long
    )

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS index_meta (
                apk_key TEXT PRIMARY KEY,
                total_tokens INTEGER NOT NULL,
                total_entries INTEGER NOT NULL,
                duplicate_entries INTEGER NOT NULL,
                encrypted_entries INTEGER NOT NULL,
                symlink_entries INTEGER NOT NULL,
                ratio_percent INTEGER NOT NULL,
                indexed_at_ms INTEGER NOT NULL,
                elapsed_ms INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE VIRTUAL TABLE IF NOT EXISTS apk_fts USING fts4(
                apk_key,
                category,
                title,
                detail
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        db.execSQL("DROP TABLE IF EXISTS apk_fts")
        db.execSQL("DROP TABLE IF EXISTS index_meta")
        onCreate(db)
    }

    fun replaceIndex(
        apkKey: String,
        tokens: List<IndexedToken>,
        totalEntries: Int,
        duplicateEntries: Int,
        encryptedEntries: Int,
        symlinkEntries: Int,
        compressionRatioPercent: Int,
        elapsedMs: Long
    ) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("apk_fts", "apk_key = ?", arrayOf(apkKey))
            val stmt = db.compileStatement(
                "INSERT INTO apk_fts (apk_key, category, title, detail) VALUES (?, ?, ?, ?)"
            )
            try {
                for (tok in tokens) {
                    stmt.clearBindings()
                    stmt.bindString(1, apkKey)
                    stmt.bindString(2, tok.category)
                    stmt.bindString(3, tok.title)
                    stmt.bindString(4, tok.detail)
                    stmt.executeInsert()
                }
            } finally {
                stmt.close()
            }

            val cv = ContentValues().apply {
                put("apk_key", apkKey)
                put("total_tokens", tokens.size)
                put("total_entries", totalEntries)
                put("duplicate_entries", duplicateEntries)
                put("encrypted_entries", encryptedEntries)
                put("symlink_entries", symlinkEntries)
                put("ratio_percent", compressionRatioPercent)
                put("indexed_at_ms", System.currentTimeMillis())
                put("elapsed_ms", elapsedMs)
            }
            db.insertWithOnConflict("index_meta", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun getSummary(apkKey: String): IndexSummary? {
        val db = readableDatabase
        return db.rawQuery(
            """
            SELECT total_tokens, total_entries, duplicate_entries, encrypted_entries,
                   symlink_entries, ratio_percent, indexed_at_ms, elapsed_ms
            FROM index_meta WHERE apk_key = ?
            """.trimIndent(),
            arrayOf(apkKey)
        ).use { cursor ->
            if (!cursor.moveToFirst()) null
            else IndexSummary(
                apkKey = apkKey,
                totalTokens = cursor.getInt(0),
                totalEntries = cursor.getInt(1),
                duplicateEntries = cursor.getInt(2),
                encryptedEntries = cursor.getInt(3),
                symlinkEntries = cursor.getInt(4),
                compressionRatioPercent = cursor.getInt(5),
                indexedAtMs = cursor.getLong(6),
                elapsedMs = cursor.getLong(7)
            )
        }
    }

    fun search(
        apkKey: String,
        query: String,
        categoryFilter: String = "",
        limit: Int = 100
    ): List<IndexedToken> {
        val db = readableDatabase
        val safeLimit = limit.coerceIn(1, 250)
        val sanitizedFts = buildSafeFtsQuery(query)
        val hasCategory = categoryFilter.isNotBlank() && categoryFilter != "ALL"

        val results = ArrayList<IndexedToken>()
        if (sanitizedFts.isEmpty()) {
            val sql = if (hasCategory) {
                "SELECT category, title, detail FROM apk_fts WHERE apk_key = ? AND category = ? LIMIT $safeLimit"
            } else {
                "SELECT category, title, detail FROM apk_fts WHERE apk_key = ? LIMIT $safeLimit"
            }
            val args = if (hasCategory) arrayOf(apkKey, categoryFilter) else arrayOf(apkKey)
            db.rawQuery(sql, args).use { c ->
                while (c.moveToNext()) {
                    results.add(IndexedToken(c.getString(0), c.getString(1), c.getString(2)))
                }
            }
        } else {
            val sql = if (hasCategory) {
                "SELECT category, title, detail FROM apk_fts WHERE apk_fts MATCH ? AND apk_key = ? AND category = ? LIMIT $safeLimit"
            } else {
                "SELECT category, title, detail FROM apk_fts WHERE apk_fts MATCH ? AND apk_key = ? LIMIT $safeLimit"
            }
            val args = if (hasCategory) arrayOf(sanitizedFts, apkKey, categoryFilter) else arrayOf(sanitizedFts, apkKey)
            runCatching {
                db.rawQuery(sql, args).use { c ->
                    while (c.moveToNext()) {
                        results.add(IndexedToken(c.getString(0), c.getString(1), c.getString(2)))
                    }
                }
            }
        }
        return results
    }

    companion object {
        private const val DB_NAME = "gadgeter_bg_index.db"
        private const val DB_VERSION = 1

        fun computeApkKey(file: File): String {
            val raw = "${file.absolutePath}|${file.length()}|${file.lastModified()}"
            val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
            return digest.take(12).joinToString("") { "%02x".format(it) }
        }

        fun buildSafeFtsQuery(raw: String): String {
            val parts = raw.trim()
                .split(Regex("[^A-Za-z0-9_]+"))
                .filter { it.isNotBlank() }
                .take(5)
            return parts.joinToString(" ") { "$it*" }
        }
    }
}
