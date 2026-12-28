package top.wsdx233.gadgeter.patcher

import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.FilterOutputStream
import java.io.OutputStream
import java.util.Locale
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * Pure-JVM Zero-Unpack Turbo Streaming Engine.
 *
 * Eliminates full APK extraction and full re-compression for massive APKs/games:
 * 1. Selective extraction pulls only AndroidManifest.xml, classes*.dex, and entries
 *    actually touched by active features (NSC, Deep Clone icon/label, Payload Lab deletes).
 * 2. Streaming repack copies untouched entries straight from the source ZipFile with
 *    a 128 KB buffer, preserving STORED method/CRC32/size AND exact 4B / 16KB alignment
 *    without re-computing CRCs or re-compressing untouched gigabyte payloads.
 * 3. Pre-flight cache cleanup removes orphaned work_* folders automatically.
 */
object TurboStreamingEngine {

    const val STREAM_BUFFER_SIZE = 256 * 1024 // 256 KB Turbo Max buffer
    private const val LOCAL_HEADER_SIZE = 30
    private const val ALIGN_EXTRA_HEADER_ID = 0xD935
    private const val DEFAULT_STORED_ALIGN = 4
    private const val NATIVE_LIB_ALIGN = 16 * 1024

    private val STORED_EXTENSIONS = setOf(
        "so", "png", "jpg", "jpeg", "webp", "gif",
        "mp3", "mp4", "ogg", "wav", "m4a", "flac", "arsc"
    )

    data class SelectiveOptions(
        val extractResXml: Boolean = false,
        val extractIconCandidates: Boolean = false,
        val extractResourcesArsc: Boolean = false,
        val extraPrefixesToExtract: Set<String> = emptySet()
    )

    data class SelectiveWorkspace(
        val existingAbis: Set<String>,
        val extractedCount: Int,
        val extractedBytes: Long,
        val skippedCount: Int,
        val skippedBytes: Long,
        val totalSourceEntries: Int
    )

    data class SelectiveMultiWorkspace(
        val existingAbis: Set<String>,
        val mergedDexCount: Int,
        val mergedLibCount: Int,
        val skippedConflicts: List<String>,
        val extractedCount: Int,
        val extractedBytes: Long,
        val skippedCount: Int,
        val skippedBytes: Long,
        val totalSourceEntries: Int
    )

    data class RepackStats(
        val copiedFromSourceCount: Int,
        val replacedOrAddedCount: Int,
        val deletedOrStrippedCount: Int,
        val totalBytesWritten: Long,
        val rawPassthroughCount: Int = 0,
        val rawBytesSavedFromRecompress: Long = 0L,
        val elapsedMs: Long = 0L,
        val usedRawPassthrough: Boolean = false
    ) {
        val throughputMbPerSec: Double
            get() {
                if (elapsedMs <= 0L) return 0.0
                return (totalBytesWritten / (1024.0 * 1024.0)) / (elapsedMs / 1000.0)
            }
    }

    private class CountingOutputStream(out: OutputStream) : FilterOutputStream(out) {
        var bytesWritten: Long = 0L
            private set

        override fun write(b: Int) {
            out.write(b)
            bytesWritten++
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            out.write(b, off, len)
            bytesWritten += len
        }
    }

    /**
     * Deletes orphaned temporary `work_*` directories from previous interrupted runs.
     */
    fun cleanupStaleWorkDirs(cacheDir: File, activeWorkDirName: String? = null): Int {
        val dirs = cacheDir.listFiles { f ->
            f.isDirectory && f.name.startsWith("work_") && f.name != activeWorkDirName
        } ?: return 0
        var removed = 0
        for (dir in dirs) {
            if (runCatching { dir.deleteRecursively() }.getOrDefault(false)) {
                removed++
            }
        }
        return removed
    }

    /**
     * Computes a rough upper-bound free-space requirement for Turbo streaming mode
     * (~1.25x APK size for output + signing copy + 64 MB workspace buffer).
     */
    fun estimateRequiredBytes(apkFile: File): Long {
        val size = apkFile.length().coerceAtLeast(0L)
        return (size * 5L / 4L) + (64L * 1024L * 1024L)
    }

    fun formatBytes(bytes: Long): String {
        return when {
            bytes >= 1024L * 1024L * 1024L -> String.format(Locale.US, "%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0))
            bytes >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
            bytes >= 1024L -> String.format(Locale.US, "%.0f KB", bytes / 1024.0)
            else -> "$bytes B"
        }
    }

    /**
     * Extracts ONLY editable files into [overlayDir], leaving massive untouched assets,
     * media, and native libs inside [sourceApk] for zero-unpack streaming copy later.
     */
    fun extractSelectiveWorkspace(
        sourceApk: File,
        overlayDir: File,
        options: SelectiveOptions = SelectiveOptions(),
        onProgress: ((String, Float) -> Unit)? = null
    ): SelectiveWorkspace {
        overlayDir.mkdirs()
        val canonicalPrefix = overlayDir.canonicalPath + File.separator
        val abis = LinkedHashSet<String>()
        val buffer = ByteArray(STREAM_BUFFER_SIZE)

        var extractedCount = 0
        var extractedBytes = 0L
        var skippedCount = 0
        var skippedBytes = 0L
        var total = 0

        ZipFile(sourceApk).use { zip ->
            total = zip.size().coerceAtLeast(1)
            val entries = zip.entries()
            var seen = 0
            var lastPct = -1

            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                seen++
                if (entry.isDirectory) continue

                val name = entry.name.replace('\\', '/')
                // Track existing native ABIs without extracting gigabytes of .so files
                if (name.startsWith("lib/") && name.endsWith(".so", ignoreCase = true)) {
                    val parts = name.split('/')
                    if (parts.size == 3 && parts[1].isNotBlank()) {
                        abis.add(parts[1])
                    }
                }

                val entrySize = entry.size.coerceAtLeast(0L)
                if (shouldExtractEntry(name, options)) {
                    val dest = File(overlayDir, name)
                    val canonical = dest.canonicalPath
                    if (!canonical.startsWith(canonicalPrefix)) {
                        throw SecurityException("Blocked unsafe ZIP entry path: $name")
                    }
                    dest.parentFile?.mkdirs()
                    zip.getInputStream(entry).use { input ->
                        FileOutputStream(dest).use { output ->
                            var read: Int
                            while (input.read(buffer).also { read = it } != -1) {
                                output.write(buffer, 0, read)
                            }
                        }
                    }
                    extractedCount++
                    extractedBytes += entrySize
                } else {
                    skippedCount++
                    skippedBytes += entrySize
                }

                val pct = (seen * 100) / total
                if (pct >= lastPct + 15 || seen == total) {
                    lastPct = pct
                    onProgress?.invoke("Scanning... $seen / $total", seen.toFloat() / total.toFloat())
                }
            }
        }

        return SelectiveWorkspace(
            existingAbis = abis,
            extractedCount = extractedCount,
            extractedBytes = extractedBytes,
            skippedCount = skippedCount,
            skippedBytes = skippedBytes,
            totalSourceEntries = total
        )
    }

    /**
     * Extracts ONLY editable files from [baseApk] and [splitApks] into [overlayDir],
     * re-indexing split `classes*.dex` files so multi-DEX scanning and Smali patching
     * see every split DEX while leaving gigabytes of untouched `.so`/assets/media inside
     * the source APKs for zero-unpack streaming copy later.
     */
    fun extractSelectiveMultiWorkspace(
        baseApk: File,
        splitApks: List<File>,
        overlayDir: File,
        options: SelectiveOptions = SelectiveOptions(),
        onProgress: ((String, Float) -> Unit)? = null
    ): SelectiveMultiWorkspace {
        overlayDir.mkdirs()
        val canonicalPrefix = overlayDir.canonicalPath + File.separator
        val abis = LinkedHashSet<String>()
        val buffer = ByteArray(STREAM_BUFFER_SIZE)
        val seenNonLibEntries = HashSet<String>(1024)
        val skippedConflicts = mutableListOf<String>()
        var extraConflictCount = 0
        val maxLoggedConflicts = 50

        fun recordConflict(entry: String) {
            if (skippedConflicts.size < maxLoggedConflicts) {
                skippedConflicts.add(entry)
            } else {
                extraConflictCount++
            }
        }

        var extractedCount = 0
        var extractedBytes = 0L
        var skippedCount = 0
        var skippedBytes = 0L
        var totalEntries = 0
        var maxDexIndex = 1
        var mergedDexCount = 0
        var mergedLibCount = 0

        val allSources = buildList {
            add(baseApk)
            addAll(splitApks)
        }

        for ((sourceIdx, apk) in allSources.withIndex()) {
            val isBase = sourceIdx == 0
            ZipFile(apk).use { zip ->
                val count = zip.size().coerceAtLeast(1)
                totalEntries += count
                val entries = zip.entries()
                var seen = 0
                var lastPct = -1

                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    seen++
                    if (entry.isDirectory) continue

                    val name = entry.name.replace('\\', '/')
                    if (!isBase && isSplitMetadataOrSig(name)) {
                        continue
                    }

                    // Track existing native ABIs without extracting gigabytes of .so files
                    val isNativeLib = isNativeLibPath(name)
                    if (isNativeLib) {
                        val parts = name.split('/')
                        if (parts.size == 3 && parts[1].isNotBlank()) {
                            abis.add(parts[1])
                        }
                        if (!isBase) mergedLibCount++
                    }

                    val targetName: String
                    val forceExtract: Boolean
                    if (isRootDexFile(name)) {
                        if (isBase) {
                            val idx = parseDexIndex(name)
                            if (idx > maxDexIndex) maxDexIndex = idx
                            targetName = name
                            forceExtract = true
                        } else {
                            maxDexIndex++
                            targetName = "classes${maxDexIndex}.dex"
                            mergedDexCount++
                            forceExtract = true
                        }
                    } else {
                        targetName = name
                        forceExtract = false
                    }

                    if (!isBase && !isNativeLib && !forceExtract) {
                        if (targetName.equals("resources.arsc", ignoreCase = true) && targetName in seenNonLibEntries) {
                            recordConflict("${apk.name}:resources.arsc (kept base)")
                            continue
                        }
                        if (targetName in seenNonLibEntries) {
                            recordConflict("${apk.name}:$targetName (kept existing)")
                            continue
                        }
                    }
                    if (!isNativeLib && !forceExtract) {
                        seenNonLibEntries.add(targetName)
                    }

                    val entrySize = entry.size.coerceAtLeast(0L)
                    if (forceExtract || shouldExtractEntry(targetName, options)) {
                        val dest = File(overlayDir, targetName)
                        val canonical = dest.canonicalPath
                        if (!canonical.startsWith(canonicalPrefix)) {
                            throw SecurityException("Blocked unsafe ZIP entry path: $targetName")
                        }
                        dest.parentFile?.mkdirs()
                        zip.getInputStream(entry).use { input ->
                            FileOutputStream(dest).use { output ->
                                var read: Int
                                while (input.read(buffer).also { read = it } != -1) {
                                    output.write(buffer, 0, read)
                                }
                            }
                        }
                        extractedCount++
                        extractedBytes += entrySize
                    } else {
                        skippedCount++
                        skippedBytes += entrySize
                    }

                    val overallFrac = (sourceIdx + (seen.toFloat() / count.toFloat())) / allSources.size.toFloat()
                    val pct = (overallFrac * 100f).toInt()
                    if (pct >= lastPct + 15 || (sourceIdx == allSources.lastIndex && seen == count)) {
                        lastPct = pct
                        val label = if (isBase) "Scanning... $seen / $count" else "Scanning ${apk.name}... $seen / $count"
                        onProgress?.invoke(label, overallFrac.coerceIn(0f, 1f))
                    }
                }
            }
        }

        if (extraConflictCount > 0) {
            skippedConflicts.add("...and $extraConflictCount more skipped duplicate entries")
        }

        return SelectiveMultiWorkspace(
            existingAbis = abis,
            mergedDexCount = mergedDexCount,
            mergedLibCount = mergedLibCount,
            skippedConflicts = skippedConflicts,
            extractedCount = extractedCount,
            extractedBytes = extractedBytes,
            skippedCount = skippedCount,
            skippedBytes = skippedBytes,
            totalSourceEntries = totalEntries.coerceAtLeast(1)
        )
    }

    /**
     * Streams untouched entries directly from [sourceApk] and overlays any modified or new
     * files from [overlayDir] into [outputApk] using 128 KB buffers and exact 4B / 16KB
     * `STORED` alignment without per-entry flush overhead.
     */
    fun repackStreaming(
        sourceApk: File,
        overlayDir: File,
        outputApk: File,
        keepAbis: Set<String>? = null,
        deletedEntryPaths: Set<String> = emptySet(),
        onProgress: ((String, Float) -> Unit)? = null
    ): RepackStats = repackMultiStreaming(
        baseApk = sourceApk,
        splitApks = emptyList(),
        overlayDir = overlayDir,
        outputApk = outputApk,
        keepAbis = keepAbis,
        deletedEntryPaths = deletedEntryPaths,
        onProgress = onProgress
    )

    /**
     * Multi-source streaming repack for single APKs AND Split APK / XAPK / APKS / APKM bundles.
     * Pre-computes a winner map so duplicate entry names can never occur, keeps only 1 source
     * `ZipFile` open at a time, and streams untouched entries directly with 128 KB buffers
     * and exact 4B / 16KB `STORED` alignment.
     */
    fun repackMultiStreaming(
        baseApk: File,
        splitApks: List<File>,
        overlayDir: File,
        outputApk: File,
        keepAbis: Set<String>? = null,
        deletedEntryPaths: Set<String> = emptySet(),
        onProgress: ((String, Float) -> Unit)? = null
    ): RepackStats {
        val startNs = System.nanoTime()
        outputApk.parentFile?.mkdirs()
        val overlayFiles = LinkedHashMap<String, File>()
        if (overlayDir.exists()) {
            overlayDir.walkTopDown()
                .filter { it.isFile }
                .forEach { file ->
                    val rel = file.toRelativeString(overlayDir).replace('\\', '/')
                    if (!isOldSignatureFile(rel)) {
                        overlayFiles[rel] = file
                    }
                }
        }

        val deletedNorm = deletedEntryPaths
            .map { it.replace('\\', '/').trimStart('/') }
            .filter { it.isNotEmpty() }
            .toSet()

        val allSources = buildList {
            add(baseApk)
            addAll(splitApks)
        }

        // Map each untouched entry name to its single winning source APK index
        // Rules match SplitApkMerger: base wins for non-libs; later split overrides matching .so libs;
        // split root DEX files are skipped here because they were re-indexed into overlayDir.
        val winnerSourceByName = LinkedHashMap<String, Int>(2048)
        var strippedCount = 0

        for ((sourceIdx, apk) in allSources.withIndex()) {
            val isBase = sourceIdx == 0
            ZipFile(apk).use { zip ->
                val entries = zip.entries()
                while (entries.hasMoreElements()) {
                    val srcEntry = entries.nextElement()
                    if (srcEntry.isDirectory) continue
                    val name = srcEntry.name.replace('\\', '/')

                    if (isOldSignatureFile(name) || (!isBase && isSplitMetadataOrSig(name))) {
                        strippedCount++
                        continue
                    }
                    if (!isBase && isRootDexFile(name)) {
                        // Already extracted & re-indexed into overlayDir
                        continue
                    }
                    if (name in deletedNorm) {
                        strippedCount++
                        continue
                    }
                    if (keepAbis != null && name.startsWith("lib/")) {
                        val abi = name.removePrefix("lib/").substringBefore('/')
                        if (abi.isNotBlank() && abi !in keepAbis && name !in overlayFiles) {
                            strippedCount++
                            continue
                        }
                    }
                    if (name in overlayFiles) {
                        continue
                    }

                    val existingWinner = winnerSourceByName[name]
                    if (existingWinner == null || (!isBase && isNativeLibPath(name))) {
                        winnerSourceByName[name] = sourceIdx
                    }
                }
            }
        }

        val namesBySource = Array(allSources.size) { HashSet<String>() }
        for ((name, sourceIdx) in winnerSourceByName) {
            namesBySource[sourceIdx].add(name)
        }

        // Turbo Max fast path: true raw-compressed byte passthrough without inflating/re-deflating
        val parsedSourceDirs = allSources.map { RawZipPassthrough.readCentralDirectory(it) }
        if (parsedSourceDirs.all { it != null }) {
            val rawResult = RawZipPassthrough.writeRepackedApk(
                allSources = allSources,
                sourceDirs = parsedSourceDirs.filterNotNull(),
                namesBySource = namesBySource,
                overlayFiles = overlayFiles,
                deletedNorm = deletedNorm,
                strippedCountInitial = strippedCount,
                outputApk = outputApk,
                shouldStoreUncompressed = ::shouldStoreUncompressed,
                buildAlignmentExtra = ::buildAlignmentExtra,
                nativeLibAlign = NATIVE_LIB_ALIGN,
                defaultStoredAlign = DEFAULT_STORED_ALIGN,
                onProgress = onProgress
            )
            if (rawResult != null) {
                val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                return RepackStats(
                    copiedFromSourceCount = rawResult.copiedFromSourceCount,
                    replacedOrAddedCount = rawResult.replacedOrAddedCount,
                    deletedOrStrippedCount = rawResult.deletedOrStrippedCount,
                    totalBytesWritten = rawResult.totalBytesWritten,
                    rawPassthroughCount = rawResult.rawPassthroughCount,
                    rawBytesSavedFromRecompress = rawResult.rawBytesSavedFromRecompress,
                    elapsedMs = elapsedMs,
                    usedRawPassthrough = true
                )
            }
        }

        val buffer = ByteArray(STREAM_BUFFER_SIZE)
        val writtenNames = HashSet<String>(winnerSourceByName.size + overlayFiles.size + 64)
        val totalWork = (winnerSourceByName.size + overlayFiles.size).coerceAtLeast(1)
        var processed = 0
        var lastPct = -1
        var copiedCount = 0
        var replacedCount = 0

        val countingOut = CountingOutputStream(BufferedOutputStream(FileOutputStream(outputApk), STREAM_BUFFER_SIZE))
        ZipOutputStream(countingOut).use { zipOut ->
            zipOut.setLevel(Deflater.BEST_SPEED)

            // 1. Stream winning untouched entries sequentially (only 1 ZipFile FD open at a time)
            for ((sourceIdx, apk) in allSources.withIndex()) {
                val selectedNames = namesBySource[sourceIdx]
                if (selectedNames.isEmpty()) continue

                ZipFile(apk).use { sourceZip ->
                    val entries = sourceZip.entries()
                    while (entries.hasMoreElements()) {
                        val srcEntry = entries.nextElement()
                        if (srcEntry.isDirectory) continue
                        val name = srcEntry.name.replace('\\', '/')
                        if (name !in selectedNames || !writtenNames.add(name)) continue

                        val outEntry = ZipEntry(name)
                        if (srcEntry.method == ZipEntry.STORED || shouldStoreUncompressed(name)) {
                            val useOriginalStoredMeta = srcEntry.method == ZipEntry.STORED &&
                                srcEntry.size >= 0L && srcEntry.crc >= 0L
                            val fileSize: Long
                            val crc: Long
                            if (useOriginalStoredMeta) {
                                fileSize = srcEntry.size
                                crc = srcEntry.crc
                            } else {
                                val (sz, computedCrc) = computeStreamSizeAndCrc(sourceZip, srcEntry, buffer)
                                fileSize = sz
                                crc = computedCrc
                            }
                            outEntry.method = ZipEntry.STORED
                            outEntry.size = fileSize
                            outEntry.compressedSize = fileSize
                            outEntry.crc = crc
                            // Flush ONLY before STORED entries so offset math is exact to the byte
                            zipOut.flush()
                            val nameLen = name.toByteArray(Charsets.UTF_8).size
                            val align = if (name.endsWith(".so", ignoreCase = true)) NATIVE_LIB_ALIGN else DEFAULT_STORED_ALIGN
                            val extra = buildAlignmentExtra(countingOut.bytesWritten + LOCAL_HEADER_SIZE + nameLen, align)
                            if (extra != null) outEntry.extra = extra
                        }

                        zipOut.putNextEntry(outEntry)
                        sourceZip.getInputStream(srcEntry).use { input ->
                            var read: Int
                            while (input.read(buffer).also { read = it } != -1) {
                                zipOut.write(buffer, 0, read)
                            }
                        }
                        zipOut.closeEntry()
                        copiedCount++
                        processed++

                        val pct = (processed * 100) / totalWork
                        if (pct >= lastPct + 10) {
                            lastPct = pct
                            onProgress?.invoke("Streaming... $pct%", processed.toFloat() / totalWork.toFloat())
                        }
                    }
                }
            }

            // 2. Write modified and newly added files from overlay workspace
            val sortedOverlay = overlayFiles.entries.sortedBy { it.key }
            for ((name, file) in sortedOverlay) {
                processed++
                if (name in deletedNorm) {
                    strippedCount++
                    continue
                }
                if (!writtenNames.add(name)) continue

                val outEntry = ZipEntry(name)
                if (shouldStoreUncompressed(name)) {
                    val fileSize = file.length()
                    val crc = computeFileCrc32(file, buffer)
                    outEntry.method = ZipEntry.STORED
                    outEntry.size = fileSize
                    outEntry.compressedSize = fileSize
                    outEntry.crc = crc
                    zipOut.flush()
                    val nameLen = name.toByteArray(Charsets.UTF_8).size
                    val align = if (name.endsWith(".so", ignoreCase = true)) NATIVE_LIB_ALIGN else DEFAULT_STORED_ALIGN
                    val extra = buildAlignmentExtra(countingOut.bytesWritten + LOCAL_HEADER_SIZE + nameLen, align)
                    if (extra != null) outEntry.extra = extra
                }

                zipOut.putNextEntry(outEntry)
                file.inputStream().use { input ->
                    var read: Int
                    while (input.read(buffer).also { read = it } != -1) {
                        zipOut.write(buffer, 0, read)
                    }
                }
                zipOut.closeEntry()
                replacedCount++

                val pct = (processed * 100) / totalWork
                if (pct >= lastPct + 10 || processed >= totalWork) {
                    lastPct = pct
                    onProgress?.invoke("Writing patches... $pct%", (processed.toFloat() / totalWork.toFloat()).coerceAtMost(1f))
                }
            }

            onProgress?.invoke("Streaming repack complete", 1f)
        }

        val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
        return RepackStats(
            copiedFromSourceCount = copiedCount,
            replacedOrAddedCount = replacedCount,
            deletedOrStrippedCount = strippedCount,
            totalBytesWritten = countingOut.bytesWritten,
            elapsedMs = elapsedMs,
            usedRawPassthrough = false
        )
    }

    private fun shouldExtractEntry(name: String, options: SelectiveOptions): Boolean {
        if (name == "AndroidManifest.xml") return true
        if (!name.contains('/') && name.startsWith("classes") && name.endsWith(".dex")) return true
        if (options.extractResourcesArsc && name == "resources.arsc") return true
        if (options.extractResXml && name.startsWith("res/xml/")) return true
        if (options.extractIconCandidates && (name.startsWith("res/mipmap") || name.startsWith("res/drawable"))) {
            val lower = name.lowercase(Locale.US)
            if (lower.contains("launcher") || lower.contains("icon") || lower.endsWith(".xml")) {
                return true
            }
        }
        if (options.extraPrefixesToExtract.any { prefix ->
                val clean = prefix.replace('\\', '/').trimStart('/')
                clean.isNotEmpty() && name.startsWith(clean)
            }
        ) {
            return true
        }
        return false
    }

    private fun isSplitMetadataOrSig(name: String): Boolean {
        return name == "AndroidManifest.xml" ||
            name == "stamp-cert-sha256" ||
            (name.startsWith("META-INF/", ignoreCase = true) && !name.substringAfter("META-INF/").contains('/'))
    }

    private fun isNativeLibPath(name: String): Boolean {
        return name.startsWith("lib/") && name.endsWith(".so", ignoreCase = true)
    }

    private fun isRootDexFile(entryName: String): Boolean {
        return !entryName.contains('/') &&
            entryName.startsWith("classes") &&
            entryName.endsWith(".dex")
    }

    private fun parseDexIndex(name: String): Int {
        val suffix = name.removePrefix("classes").removeSuffix(".dex")
        return if (suffix.isEmpty()) 1 else suffix.toIntOrNull() ?: 1
    }

    private fun isOldSignatureFile(relativePath: String): Boolean {
        val upper = relativePath.uppercase(Locale.US)
        if (!upper.startsWith("META-INF/")) return false
        val fileName = upper.substringAfter("META-INF/")
        if (fileName.contains('/')) return false
        return fileName == "MANIFEST.MF" ||
            fileName.endsWith(".SF") ||
            fileName.endsWith(".RSA") ||
            fileName.endsWith(".DSA") ||
            fileName.endsWith(".EC")
    }

    private fun shouldStoreUncompressed(name: String): Boolean {
        if (name.equals("resources.arsc", ignoreCase = true)) return true
        val ext = name.substringAfterLast('.', "").lowercase(Locale.US)
        return ext in STORED_EXTENSIONS
    }

    private fun computeFileCrc32(file: File, buffer: ByteArray): Long {
        val crc = CRC32()
        file.inputStream().use { input ->
            var read: Int
            while (input.read(buffer).also { read = it } != -1) {
                crc.update(buffer, 0, read)
            }
        }
        return crc.value
    }

    private fun computeStreamSizeAndCrc(zip: ZipFile, entry: ZipEntry, buffer: ByteArray): Pair<Long, Long> {
        val crc = CRC32()
        var total = 0L
        zip.getInputStream(entry).use { input ->
            var read: Int
            while (input.read(buffer).also { read = it } != -1) {
                crc.update(buffer, 0, read)
                total += read
            }
        }
        return total to crc.value
    }

    private fun buildAlignmentExtra(unalignedDataOffset: Long, alignment: Int): ByteArray? {
        val rem = (unalignedDataOffset % alignment).toInt()
        if (rem == 0) return null
        var pad = alignment - rem
        if (pad < 4) pad += alignment
        val payloadLen = pad - 4
        val extra = ByteArray(pad)
        extra[0] = (ALIGN_EXTRA_HEADER_ID and 0xFF).toByte()
        extra[1] = ((ALIGN_EXTRA_HEADER_ID ushr 8) and 0xFF).toByte()
        extra[2] = (payloadLen and 0xFF).toByte()
        extra[3] = ((payloadLen ushr 8) and 0xFF).toByte()
        return extra
    }
}
