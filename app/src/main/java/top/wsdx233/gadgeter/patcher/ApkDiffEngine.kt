package top.wsdx233.gadgeter.patcher

import java.io.File
import java.util.zip.ZipFile
import kotlin.math.abs

/**
 * Pure-JVM APK Diff Time-Machine engine.
 *
 * Compares any two APK archives by ZIP Central Directory metadata (CRC-32, compressed &
 * uncompressed size), manifest metadata/permissions (`ManifestRadarParser`), and native ABIs
 * without extracting multi-gigabyte payloads.
 */
object ApkDiffEngine {

    enum class ChangeKind {
        ADDED,
        REMOVED,
        MODIFIED
    }

    data class EntryDiff(
        val path: String,
        val kind: ChangeKind,
        val oldCompressedSize: Long,
        val newCompressedSize: Long,
        val deltaBytes: Long
    )

    data class DiffReport(
        val baseName: String,
        val targetName: String,
        val baseFileSize: Long,
        val targetFileSize: Long,
        val sizeDeltaBytes: Long,
        val basePackage: String,
        val targetPackage: String,
        val baseVersion: String,
        val targetVersion: String,
        val baseMinSdk: String,
        val targetMinSdk: String,
        val baseTargetSdk: String,
        val targetTargetSdk: String,
        val addedCount: Int,
        val removedCount: Int,
        val modifiedCount: Int,
        val unchangedCount: Int,
        val permissionsAdded: List<String>,
        val permissionsRemoved: List<String>,
        val abisAdded: List<String>,
        val abisRemoved: List<String>,
        val changes: List<EntryDiff>,
        val error: String? = null
    )

    private data class ZipMeta(
        val crc: Long,
        val compSize: Long,
        val uncompSize: Long
    )

    fun compare(baseApk: File, targetApk: File, maxChangesKeep: Int = 300): DiffReport {
        if (!baseApk.exists() || !targetApk.exists()) {
            return emptyError(baseApk.name, targetApk.name, "One or both APK files do not exist")
        }

        return runCatching {
            val baseMap = readEntryMap(baseApk)
            val targetMap = readEntryMap(targetApk)
            val baseAbis = extractAbis(baseMap.keys)
            val targetAbis = extractAbis(targetMap.keys)

            val allKeys = LinkedHashSet<String>(baseMap.size + targetMap.size)
            allKeys.addAll(baseMap.keys)
            allKeys.addAll(targetMap.keys)

            var added = 0
            var removed = 0
            var modified = 0
            var unchanged = 0
            val changes = ArrayList<EntryDiff>()

            for (path in allKeys) {
                val b = baseMap[path]
                val t = targetMap[path]
                when {
                    b == null && t != null -> {
                        added++
                        changes.add(EntryDiff(path, ChangeKind.ADDED, 0L, t.compSize, t.compSize))
                    }
                    b != null && t == null -> {
                        removed++
                        changes.add(EntryDiff(path, ChangeKind.REMOVED, b.compSize, 0L, -b.compSize))
                    }
                    b != null && t != null -> {
                        if (b.crc != t.crc || b.uncompSize != t.uncompSize) {
                            modified++
                            changes.add(EntryDiff(path, ChangeKind.MODIFIED, b.compSize, t.compSize, t.compSize - b.compSize))
                        } else {
                            unchanged++
                        }
                    }
                }
            }

            val baseRadar = ManifestRadarParser.parseFromApk(baseApk)
            val targetRadar = ManifestRadarParser.parseFromApk(targetApk)
            val basePerms = baseRadar.permissions.map { it.name }.toSet()
            val targetPerms = targetRadar.permissions.map { it.name }.toSet()

            val sortedChanges = changes
                .sortedWith(compareByDescending<EntryDiff> { abs(it.deltaBytes) }.thenBy { it.path })
                .take(maxChangesKeep)

            DiffReport(
                baseName = baseApk.name,
                targetName = targetApk.name,
                baseFileSize = baseApk.length(),
                targetFileSize = targetApk.length(),
                sizeDeltaBytes = targetApk.length() - baseApk.length(),
                basePackage = baseRadar.packageName,
                targetPackage = targetRadar.packageName,
                baseVersion = baseRadar.versionName,
                targetVersion = targetRadar.versionName,
                baseMinSdk = baseRadar.minSdk,
                targetMinSdk = targetRadar.minSdk,
                baseTargetSdk = baseRadar.targetSdk,
                targetTargetSdk = targetRadar.targetSdk,
                addedCount = added,
                removedCount = removed,
                modifiedCount = modified,
                unchangedCount = unchanged,
                permissionsAdded = (targetPerms - basePerms).sorted(),
                permissionsRemoved = (basePerms - targetPerms).sorted(),
                abisAdded = (targetAbis - baseAbis).sorted(),
                abisRemoved = (baseAbis - targetAbis).sorted(),
                changes = sortedChanges
            )
        }.getOrElse { t ->
            emptyError(baseApk.name, targetApk.name, t.message ?: "Diff failed")
        }
    }

    private fun readEntryMap(apkFile: File): Map<String, ZipMeta> {
        val map = LinkedHashMap<String, ZipMeta>(1024)
        ZipFile(apkFile).use { zip ->
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val e = entries.nextElement()
                if (e.isDirectory) continue
                val key = e.name.replace('\\', '/')
                map[key] = ZipMeta(
                    crc = e.crc,
                    compSize = e.compressedSize.coerceAtLeast(0L),
                    uncompSize = e.size.coerceAtLeast(0L)
                )
            }
        }
        return map
    }

    private fun extractAbis(paths: Set<String>): Set<String> {
        val abis = LinkedHashSet<String>()
        for (p in paths) {
            if (p.startsWith("lib/") && p.endsWith(".so", ignoreCase = true)) {
                val parts = p.split('/')
                if (parts.size >= 3 && parts[1].isNotBlank()) {
                    abis.add(parts[1])
                }
            }
        }
        return abis
    }

    private fun emptyError(baseName: String, targetName: String, msg: String): DiffReport = DiffReport(
        baseName = baseName,
        targetName = targetName,
        baseFileSize = 0L,
        targetFileSize = 0L,
        sizeDeltaBytes = 0L,
        basePackage = "",
        targetPackage = "",
        baseVersion = "",
        targetVersion = "",
        baseMinSdk = "",
        targetMinSdk = "",
        baseTargetSdk = "",
        targetTargetSdk = "",
        addedCount = 0,
        removedCount = 0,
        modifiedCount = 0,
        unchangedCount = 0,
        permissionsAdded = emptyList(),
        permissionsRemoved = emptyList(),
        abisAdded = emptyList(),
        abisRemoved = emptyList(),
        changes = emptyList(),
        error = msg
    )
}
