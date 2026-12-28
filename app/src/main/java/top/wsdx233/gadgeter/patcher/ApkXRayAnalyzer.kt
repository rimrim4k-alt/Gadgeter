package top.wsdx233.gadgeter.patcher

import java.io.File
import java.util.Locale
import java.util.zip.ZipFile

/**
 * Pure-JVM X-Ray Space & Bloat Visualizer analyzer.
 *
 * Scans APK ZIP entries without extracting payloads, classifies every byte into
 * high-level categories, computes ABI footprints, and surfaces deletable `assets/`
 * and `res/raw/` bloat candidates compatible with `PayloadLabEngine.OverlayAction.DELETE`.
 */
object ApkXRayAnalyzer {

    enum class Category(val key: String) {
        DEX("DEX"),
        NATIVE_LIBS("NATIVE"),
        ASSETS("ASSETS"),
        RESOURCES("RES"),
        MEDIA("MEDIA"),
        OTHER("OTHER")
    }

    data class EntryItem(
        val path: String,
        val fileName: String,
        val category: Category,
        val compressedSize: Long,
        val uncompressedSize: Long,
        val isCompressed: Boolean,
        val isDeletable: Boolean
    )

    data class CategorySlice(
        val category: Category,
        val fileCount: Int,
        val compressedBytes: Long,
        val uncompressedBytes: Long,
        val sharePercent: Float
    )

    data class AbiFootprint(
        val abi: String,
        val libCount: Int,
        val compressedBytes: Long,
        val uncompressedBytes: Long
    )

    data class XRayReport(
        val fileName: String,
        val totalEntries: Int,
        val totalCompressedBytes: Long,
        val totalUncompressedBytes: Long,
        val archiveFileBytes: Long,
        val categories: List<CategorySlice>,
        val abiFootprints: List<AbiFootprint>,
        val topEntries: List<EntryItem>,
        val allEntries: List<EntryItem>,
        val deletableBloatBytes: Long,
        val error: String? = null
    )

    private val MEDIA_EXTENSIONS = setOf(
        "png", "jpg", "jpeg", "webp", "gif", "bmp", "svg",
        "mp4", "mkv", "webm", "mov", "3gp",
        "mp3", "ogg", "wav", "m4a", "flac", "aac", "opus"
    )

    fun analyze(apkFile: File, maxEntriesKeep: Int = 400): XRayReport {
        if (!apkFile.exists() || !apkFile.isFile) {
            return XRayReport(
                fileName = apkFile.name,
                totalEntries = 0,
                totalCompressedBytes = 0L,
                totalUncompressedBytes = 0L,
                archiveFileBytes = 0L,
                categories = emptyList(),
                abiFootprints = emptyList(),
                topEntries = emptyList(),
                allEntries = emptyList(),
                deletableBloatBytes = 0L,
                error = "APK file not found"
            )
        }

        val catCounts = HashMap<Category, Int>()
        val catComp = HashMap<Category, Long>()
        val catUncomp = HashMap<Category, Long>()

        val abiCounts = HashMap<String, Int>()
        val abiComp = HashMap<String, Long>()
        val abiUncomp = HashMap<String, Long>()

        val items = ArrayList<EntryItem>(1024)
        var totalComp = 0L
        var totalUncomp = 0L
        var deletableBytes = 0L

        return runCatching {
            ZipFile(apkFile).use { zip ->
                val entries = zip.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    if (entry.isDirectory) continue
                    val path = entry.name.replace('\\', '/')
                    val comp = entry.compressedSize.coerceAtLeast(0L)
                    val uncomp = entry.size.coerceAtLeast(0L)
                    val cat = classify(path)
                    val deletable = PayloadLabEngine.normalizeOverlayPath(path) != null

                    totalComp += comp
                    totalUncomp += uncomp
                    if (deletable) deletableBytes += comp

                    catCounts[cat] = (catCounts[cat] ?: 0) + 1
                    catComp[cat] = (catComp[cat] ?: 0L) + comp
                    catUncomp[cat] = (catUncomp[cat] ?: 0L) + uncomp

                    if (path.startsWith("lib/") && path.endsWith(".so", ignoreCase = true)) {
                        val parts = path.split('/')
                        if (parts.size >= 3 && parts[1].isNotBlank()) {
                            val abi = parts[1]
                            abiCounts[abi] = (abiCounts[abi] ?: 0) + 1
                            abiComp[abi] = (abiComp[abi] ?: 0L) + comp
                            abiUncomp[abi] = (abiUncomp[abi] ?: 0L) + uncomp
                        }
                    }

                    items.add(
                        EntryItem(
                            path = path,
                            fileName = path.substringAfterLast('/'),
                            category = cat,
                            compressedSize = comp,
                            uncompressedSize = uncomp,
                            isCompressed = entry.method != java.util.zip.ZipEntry.STORED,
                            isDeletable = deletable
                        )
                    )
                }
            }

            val denom = totalComp.coerceAtLeast(1L).toFloat()
            val slices = Category.values().mapNotNull { cat ->
                val count = catCounts[cat] ?: 0
                if (count == 0) return@mapNotNull null
                val c = catComp[cat] ?: 0L
                val u = catUncomp[cat] ?: 0L
                CategorySlice(
                    category = cat,
                    fileCount = count,
                    compressedBytes = c,
                    uncompressedBytes = u,
                    sharePercent = (c.toFloat() / denom) * 100f
                )
            }.sortedByDescending { it.compressedBytes }

            val abis = abiCounts.keys.map { abi ->
                AbiFootprint(
                    abi = abi,
                    libCount = abiCounts[abi] ?: 0,
                    compressedBytes = abiComp[abi] ?: 0L,
                    uncompressedBytes = abiUncomp[abi] ?: 0L
                )
            }.sortedByDescending { it.compressedBytes }

            val sortedItems = items.sortedByDescending { it.compressedSize }
            val trimmed = sortedItems.take(maxEntriesKeep)

            XRayReport(
                fileName = apkFile.name,
                totalEntries = items.size,
                totalCompressedBytes = totalComp,
                totalUncompressedBytes = totalUncomp,
                archiveFileBytes = apkFile.length(),
                categories = slices,
                abiFootprints = abis,
                topEntries = sortedItems.take(25),
                allEntries = trimmed,
                deletableBloatBytes = deletableBytes
            )
        }.getOrElse { t ->
            XRayReport(
                fileName = apkFile.name,
                totalEntries = 0,
                totalCompressedBytes = 0L,
                totalUncompressedBytes = 0L,
                archiveFileBytes = apkFile.length(),
                categories = emptyList(),
                abiFootprints = emptyList(),
                topEntries = emptyList(),
                allEntries = emptyList(),
                deletableBloatBytes = 0L,
                error = t.message ?: "Failed to analyze APK space"
            )
        }
    }

    fun classify(path: String): Category {
        val lower = path.lowercase(Locale.US)
        val ext = lower.substringAfterLast('.', "")
        return when {
            !lower.contains('/') && lower.startsWith("classes") && lower.endsWith(".dex") -> Category.DEX
            lower.endsWith(".dex") -> Category.DEX
            lower.startsWith("lib/") && lower.endsWith(".so") -> Category.NATIVE_LIBS
            ext in MEDIA_EXTENSIONS && (lower.startsWith("assets/") || lower.startsWith("res/")) -> Category.MEDIA
            lower.startsWith("assets/") -> Category.ASSETS
            lower.startsWith("res/") || lower == "resources.arsc" || lower == "androidmanifest.xml" -> Category.RESOURCES
            ext in MEDIA_EXTENSIONS -> Category.MEDIA
            else -> Category.OTHER
        }
    }
}
