package top.wsdx233.gadgeter.patcher

import org.apache.commons.compress.archivers.zip.ZipArchiveEntry
import org.apache.commons.compress.archivers.zip.ZipFile
import java.io.File
import java.util.Locale

/**
 * Powered by Apache Commons Compress 1.28.0.
 * Performs deep streaming ZIP/ZIP64 structural auditing inside background workers
 * to surface duplicate entries, encrypted flags, symlinks, and compression ratios.
 */
object CommonsArchiveAuditor {

    data class ArchiveAuditReport(
        val totalEntries: Int,
        val fileEntries: Int,
        val uncompressedBytes: Long,
        val compressedBytes: Long,
        val compressionRatioPercent: Int,
        val duplicateEntryCount: Int,
        val duplicateSamples: List<String>,
        val encryptedEntryCount: Int,
        val symlinkEntryCount: Int,
        val largestEntries: List<String>
    )

    fun audit(file: File, maxLargest: Int = 20): ArchiveAuditReport? {
        return runCatching {
            ZipFile.builder().setFile(file).get().use { zip ->
                val seen = HashSet<String>(512)
                val duplicates = ArrayList<String>()
                var totalEntries = 0
                var fileEntries = 0
                var uncompressed = 0L
                var compressed = 0L
                var encryptedCount = 0
                var symlinkCount = 0
                val sizedEntries = ArrayList<Pair<String, Long>>(256)

                val en = zip.entries
                while (en.hasMoreElements()) {
                    val entry: ZipArchiveEntry = en.nextElement()
                    totalEntries++
                    val name = entry.name.orEmpty()
                    if (!seen.add(name) && duplicates.size < 25) {
                        duplicates.add(name)
                    }
                    if (!entry.isDirectory) {
                        fileEntries++
                        val uSize = entry.size.coerceAtLeast(0L)
                        val cSize = entry.compressedSize.coerceAtLeast(0L)
                        uncompressed += uSize
                        compressed += cSize
                        if (sizedEntries.size < 2500) {
                            sizedEntries.add(name to uSize)
                        }
                    }
                    if (entry.generalPurposeBit?.usesEncryption() == true) {
                        encryptedCount++
                    }
                    if (entry.isUnixSymlink) {
                        symlinkCount++
                    }
                }

                val ratio = if (uncompressed > 0L) {
                    ((1.0 - (compressed.toDouble() / uncompressed.toDouble())) * 100.0)
                        .toInt()
                        .coerceIn(0, 100)
                } else {
                    0
                }

                val largest = sizedEntries
                    .sortedByDescending { it.second }
                    .take(maxLargest)
                    .map { (name, bytes) -> "$name (${formatSize(bytes)})" }

                ArchiveAuditReport(
                    totalEntries = totalEntries,
                    fileEntries = fileEntries,
                    uncompressedBytes = uncompressed,
                    compressedBytes = compressed,
                    compressionRatioPercent = ratio,
                    duplicateEntryCount = duplicates.size,
                    duplicateSamples = duplicates,
                    encryptedEntryCount = encryptedCount,
                    symlinkEntryCount = symlinkCount,
                    largestEntries = largest
                )
            }
        }.getOrNull()
    }

    fun formatSize(bytes: Long): String = when {
        bytes >= 1024L * 1024L -> String.format(Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0))
        bytes >= 1024L -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
        else -> "$bytes B"
    }
}
