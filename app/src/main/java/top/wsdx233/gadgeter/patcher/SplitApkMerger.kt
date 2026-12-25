package top.wsdx233.gadgeter.patcher

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipFile

/**
 * Handles merging of Split APKs (installed splitSourceDirs or .apks/.xapk bundles)
 * into a single unified APK workspace before patching.
 */
object SplitApkMerger {

    private const val IO_BUFFER_SIZE = 128 * 1024

    data class MergeResult(
        val mergedSplitCount: Int,
        val mergedDexCount: Int,
        val mergedLibCount: Int,
        val baseApkFile: File,
        val detectedBundleType: String = "single",
        val splitNames: List<String> = emptyList(),
        val skippedConflicts: List<String> = emptyList()
    )

    private const val MAX_LOGGED_CONFLICTS = 50

    /**
     * If [sourceFile] belongs to an installed app that uses Split APKs, returns the list
     * of its split APK files (excluding the base APK itself).
     */
    fun findInstalledSplitFiles(context: Context, sourceFile: File): List<File> {
        return try {
            val pm = context.packageManager
            val basePath = sourceFile.canonicalPath
            val apps = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getInstalledApplications(
                    PackageManager.ApplicationInfoFlags.of(0L)
                )
            } else {
                @Suppress("DEPRECATION")
                pm.getInstalledApplications(0)
            }

            val matchedApp = apps.firstOrNull { app ->
                val src = app.sourceDir ?: return@firstOrNull false
                runCatching { File(src).canonicalPath == basePath }.getOrDefault(false)
            } ?: return emptyList()

            matchedApp.splitSourceDirs
                ?.map { File(it) }
                ?.filter { it.exists() && it.isFile }
                ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }
    }

    /**
     * Returns true if [file] looks like an APKS/XAPK/APKM/ZIP archive containing nested APK files.
     */
    fun isApkBundleArchive(file: File): Boolean {
        val ext = file.extension.lowercase()
        if (ext == "apks" || ext == "xapk" || ext == "apkm") return true
        return try {
            ZipFile(file).use { zip ->
                var hasNestedApk = false
                var hasManifest = false
                val entries = zip.entries()
                while (entries.hasMoreElements()) {
                    val name = entries.nextElement().name
                    if (name == "AndroidManifest.xml") hasManifest = true
                    if (name.endsWith(".apk", ignoreCase = true) && !name.contains("__MACOSX")) {
                        hasNestedApk = true
                    }
                    if (hasManifest) return false
                }
                hasNestedApk
            }
        } catch (_: Exception) {
            false
        }
    }

    fun detectBundleType(file: File): String {
        val ext = file.extension.lowercase()
        return when (ext) {
            "apks", "xapk", "apkm" -> ext
            else -> "zip-bundle"
        }
    }

    data class ExtractedBundle(
        val bundleType: String,
        val baseApkFile: File,
        val splitApks: List<File>
    )

    /**
     * Extracts only the nested `.apk` files from a bundle archive (.apks/.xapk/.apkm/.zip)
     * into [bundleDir], identifies the base APK (using XAPK manifest.json when present),
     * and returns the base + split APK file handles for zero-unpack streaming merges.
     */
    fun extractBundleApks(
        bundleFile: File,
        bundleDir: File,
        onLog: (String) -> Unit
    ): ExtractedBundle {
        bundleDir.mkdirs()
        val bundleType = detectBundleType(bundleFile)
        val extractedApks = mutableListOf<File>()
        val canonicalPrefix = bundleDir.canonicalPath + File.separator
        var xapkBaseHint: String? = null
        var xapkPackageHint: String? = null

        ZipFile(bundleFile).use { zip ->
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                if (entry.isDirectory) continue
                val entryName = entry.name.replace("\\", "/")
                if (entryName.equals("manifest.json", ignoreCase = true) && entry.size in 1..262_144) {
                    val jsonText = runCatching {
                        zip.getInputStream(entry).bufferedReader().use { it.readText() }
                    }.getOrNull()
                    if (!jsonText.isNullOrBlank()) {
                        xapkPackageHint = extractJsonField(jsonText, "package_name")
                        xapkBaseHint = extractXapkBaseFileName(jsonText)
                    }
                    continue
                }
                if (!entryName.endsWith(".apk", ignoreCase = true) || entryName.contains("__MACOSX")) continue
                val safeName = File(entryName).name
                val target = File(bundleDir, safeName)
                if (!target.canonicalPath.startsWith(canonicalPrefix)) continue
                zip.getInputStream(entry).use { input ->
                    FileOutputStream(target).use { output ->
                        input.copyTo(output, IO_BUFFER_SIZE)
                    }
                }
                extractedApks.add(target)
            }
        }

        if (extractedApks.isEmpty()) {
            throw IllegalStateException("Bundle archive contains no APK files.")
        }

        val validApks = extractedApks.filter { hasRootManifest(it) }.ifEmpty { extractedApks }

        // Smart base APK selection:
        // 1. Exact XAPK manifest.json base entry (id == "base")
        // 2. base.apk or <package_name>.apk
        // 3. Largest non-split APK containing classes.dex
        // 4. Largest APK overall
        val baseApk = xapkBaseHint?.let { hint ->
            validApks.firstOrNull { it.name.equals(hint, ignoreCase = true) }
        }
            ?: validApks.firstOrNull { it.name.equals("base.apk", ignoreCase = true) }
            ?: xapkPackageHint?.let { pkg ->
                validApks.firstOrNull { it.name.equals("$pkg.apk", ignoreCase = true) }
            }
            ?: validApks
                .filterNot { isLikelySplitName(it.name) }
                .maxByOrNull { scoreBaseCandidate(it) }
            ?: validApks.maxByOrNull { it.length() }
            ?: validApks.first()

        val splits = extractedApks.filter { it != baseApk }
        onLog("Bundle ($bundleType): base=${baseApk.name}, ${splits.size} split(s)")
        return ExtractedBundle(
            bundleType = bundleType,
            baseApkFile = baseApk,
            splitApks = splits
        )
    }

    /**
     * Extracts a bundle archive (.apks/.xapk/.apkm) into [bundleDir], identifies base + split APKs
     * (including reading XAPK manifest.json when present), and merges everything into [destDir].
     */
    fun extractAndMergeBundle(
        bundleFile: File,
        bundleDir: File,
        destDir: File,
        onLog: (String) -> Unit
    ): MergeResult {
        val extracted = extractBundleApks(bundleFile, bundleDir, onLog)
        return mergeBaseAndSplits(
            baseApk = extracted.baseApkFile,
            splitApks = extracted.splitApks,
            destDir = destDir,
            onLog = onLog,
            detectedBundleType = extracted.bundleType
        )
    }

    /**
     * Extracts [baseApk] into [destDir] and merges assets, native libs, resources, and extra DEX
     * files from [splitApks] cleanly while recording any skipped resource/file conflicts.
     */
    fun mergeBaseAndSplits(
        baseApk: File,
        splitApks: List<File>,
        destDir: File,
        onLog: (String) -> Unit,
        detectedBundleType: String = "installed"
    ): MergeResult {
        destDir.mkdirs()
        ApkUtils.unzip(baseApk, destDir, object : ApkUtils.ProgressListener {
            override fun onProgress(msg: String, fraction: Float) {
                if (fraction == 1.0f) onLog("Base APK unpacked.")
            }
        })

        var nextDexIndex = findHighestDexIndex(destDir) + 1
        var mergedDexCount = 0
        var mergedLibCount = 0
        val skippedConflicts = mutableListOf<String>()
        var extraConflictCount = 0
        val canonicalDestPrefix = destDir.canonicalPath + File.separator

        fun recordConflict(entry: String) {
            if (skippedConflicts.size < MAX_LOGGED_CONFLICTS) {
                skippedConflicts.add(entry)
            } else {
                extraConflictCount++
            }
        }

        for (split in splitApks) {
            onLog("Merging split: ${split.name}")
            ZipFile(split).use { zip ->
                val entries = zip.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    if (entry.isDirectory) continue
                    val name = entry.name.replace("\\", "/")

                    // Skip split metadata/manifest/signature entries that would break base APK
                    if (name == "AndroidManifest.xml" ||
                        name == "stamp-cert-sha256" ||
                        name.startsWith("META-INF/", ignoreCase = true) && !name.substringAfter("META-INF/").contains('/')
                    ) {
                        continue
                    }

                    // Re-index additional DEX files from feature splits to prevent collisions
                    val targetRelativePath = if (isRootDexFile(name)) {
                        val reindexed = "classes${nextDexIndex++}.dex"
                        mergedDexCount++
                        reindexed
                    } else {
                        name
                    }

                    // Don't overwrite base resources.arsc
                    if (targetRelativePath.equals("resources.arsc", ignoreCase = true) &&
                        File(destDir, targetRelativePath).exists()
                    ) {
                        recordConflict("${split.name}:resources.arsc (kept base)")
                        continue
                    }

                    val outFile = File(destDir, targetRelativePath)
                    if (!outFile.canonicalPath.startsWith(canonicalDestPrefix)) {
                        throw SecurityException("Blocked unsafe split entry path: $name")
                    }

                    // Preserve existing base files unless it's a native lib or re-indexed DEX
                    val isNativeLib = targetRelativePath.startsWith("lib/") && targetRelativePath.endsWith(".so")
                    if (outFile.exists() && !isNativeLib && !isRootDexFile(targetRelativePath)) {
                        recordConflict("${split.name}:$targetRelativePath (kept existing)")
                        continue
                    }

                    outFile.parentFile?.mkdirs()
                    zip.getInputStream(entry).use { input ->
                        FileOutputStream(outFile).use { output ->
                            input.copyTo(output, IO_BUFFER_SIZE)
                        }
                    }
                    if (isNativeLib) mergedLibCount++
                }
            }
        }

        if (extraConflictCount > 0) {
            skippedConflicts.add("...and $extraConflictCount more skipped duplicate entries")
        }
        if (skippedConflicts.isNotEmpty()) {
            onLog("Split conflicts resolved by keeping base (${skippedConflicts.size} recorded).")
        }

        return MergeResult(
            mergedSplitCount = splitApks.size,
            mergedDexCount = mergedDexCount,
            mergedLibCount = mergedLibCount,
            baseApkFile = baseApk,
            detectedBundleType = detectedBundleType,
            splitNames = splitApks.map { it.name },
            skippedConflicts = skippedConflicts
        )
    }

    private fun extractJsonField(json: String, field: String): String? {
        val regex = Regex("\"${Regex.escape(field)}\"\\s*:\\s*\"([^\"]+)\"")
        return regex.find(json)?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() }
    }

    private fun extractXapkBaseFileName(json: String): String? {
        // Matches {"id":"base","file":"com.example.apk"} in either key order
        val r1 = Regex("\\{[^{}]*\"id\"\\s*:\\s*\"base\"[^{}]*\"file\"\\s*:\\s*\"([^\"]+\\.apk)\"[^{}]*\\}", RegexOption.IGNORE_CASE)
        val r2 = Regex("\\{[^{}]*\"file\"\\s*:\\s*\"([^\"]+\\.apk)\"[^{}]*\"id\"\\s*:\\s*\"base\"[^{}]*\\}", RegexOption.IGNORE_CASE)
        val matched = r1.find(json)?.groupValues?.getOrNull(1)
            ?: r2.find(json)?.groupValues?.getOrNull(1)
        return matched?.let { File(it).name }
    }

    private fun hasRootManifest(apk: File): Boolean = runCatching {
        ZipFile(apk).use { it.getEntry("AndroidManifest.xml") != null }
    }.getOrDefault(false)

    private fun isLikelySplitName(fileName: String): Boolean {
        val lower = fileName.lowercase()
        return lower.startsWith("config.") ||
            lower.contains("split_config") ||
            lower.startsWith("split_")
    }

    private fun scoreBaseCandidate(apk: File): Long {
        val hasDex = runCatching {
            ZipFile(apk).use { it.getEntry("classes.dex") != null }
        }.getOrDefault(false)
        return (if (hasDex) 1_000_000_000L else 0L) + apk.length()
    }

    private fun isRootDexFile(entryName: String): Boolean {
        return !entryName.contains('/') &&
            entryName.startsWith("classes") &&
            entryName.endsWith(".dex")
    }

    private fun findHighestDexIndex(dir: File): Int {
        val dexFiles = dir.listFiles { _, name -> isRootDexFile(name) } ?: return 1
        var maxIdx = 1
        for (file in dexFiles) {
            val suffix = file.name.removePrefix("classes").removeSuffix(".dex")
            val idx = if (suffix.isEmpty()) 1 else suffix.toIntOrNull() ?: 1
            if (idx > maxIdx) maxIdx = idx
        }
        return maxIdx
    }
}
