package top.wsdx233.gadgeter.patcher

import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.InflaterInputStream
import java.util.zip.Inflater

/**
 * Turbo Max raw-compressed ZIP passthrough writer.
 *
 * Copies untouched `DEFLATED` and `STORED` entries directly from source APK(s) as raw
 * bytes without decompressing or re-compressing them, while maintaining exact Central
 * Directory CRC-32 / sizes and 4B / 16KB `0xD935` alignment for `STORED` entries.
 *
 * Returns null cleanly if a source APK uses ZIP64 or non-standard structure so callers
 * can fall back to standard `ZipOutputStream`.
 */
internal object RawZipPassthrough {

    const val BUFFER_SIZE = 256 * 1024 // 256 KB raw transfer buffer
    private const val LFH_SIG = 0x04034B50
    private const val CDH_SIG = 0x02014B50
    private const val EOCD_SIG = 0x06054B50
    private const val LFH_SIZE = 30
    private const val CDH_SIZE = 46
    private const val EOCD_SIZE = 22
    private const val MAX_U32 = 0xFFFF_FFFFL
    private const val SAFE_U32_LIMIT = 0xF800_0000L // ~3.87 GB headroom before ZIP64
    private const val FLAG_DATA_DESCRIPTOR = 0x0008
    private const val FLAG_UTF8 = 0x0800
    private const val METHOD_STORED = 0
    private const val METHOD_DEFLATED = 8
    private const val MAX_IN_MEMORY_OVERLAY_BYTES = 8L * 1024L * 1024L
    private const val TRANSFER_TO_THRESHOLD = 256L * 1024L

    private class ZipLimitExceededException(message: String) : RuntimeException(message)

    data class CentralEntry(
        val name: String,
        val nameBytes: ByteArray,
        val versionNeeded: Int,
        val gpFlag: Int,
        val method: Int,
        val modTime: Int,
        val modDate: Int,
        val crc32: Long,
        val compressedSize: Long,
        val uncompressedSize: Long,
        val localHeaderOffset: Long
    )

    data class OutputRecord(
        val nameBytes: ByteArray,
        val versionNeeded: Int,
        val gpFlag: Int,
        val method: Int,
        val modTime: Int,
        val modDate: Int,
        val crc32: Long,
        val compressedSize: Long,
        val uncompressedSize: Long,
        val localHeaderOffset: Long
    )

    data class Result(
        val copiedFromSourceCount: Int,
        val rawPassthroughCount: Int,
        val rawBytesSavedFromRecompress: Long,
        val replacedOrAddedCount: Int,
        val deletedOrStrippedCount: Int,
        val totalBytesWritten: Long
    )

    /**
     * Parses a source APK's Central Directory without inflating any entry.
     * Returns null if the archive uses ZIP64, multi-disk headers, or unexpected layout.
     */
    fun readCentralDirectory(apkFile: File): List<CentralEntry>? {
        val fileLen = apkFile.length()
        if (fileLen < EOCD_SIZE || fileLen > SAFE_U32_LIMIT) return null

        return try {
            RandomAccessFile(apkFile, "r").use { raf ->
                val searchLen = minOf(fileLen, 65_557L).toInt()
                val tailOffset = fileLen - searchLen
                val tail = ByteArray(searchLen)
                raf.seek(tailOffset)
                raf.readFully(tail)

                var eocdRel = -1
                for (i in searchLen - EOCD_SIZE downTo 0) {
                    if (readI32LE(tail, i) == EOCD_SIG) {
                        val commentLen = readU16LE(tail, i + 20)
                        if (i + EOCD_SIZE + commentLen == searchLen) {
                            eocdRel = i
                            break
                        }
                    }
                }
                if (eocdRel < 0) return null

                val diskNo = readU16LE(tail, eocdRel + 4)
                val cdDiskNo = readU16LE(tail, eocdRel + 6)
                val entriesOnDisk = readU16LE(tail, eocdRel + 8)
                val totalEntries = readU16LE(tail, eocdRel + 10)
                val cdSize = readU32LE(tail, eocdRel + 12)
                val cdOffset = readU32LE(tail, eocdRel + 16)

                if (diskNo != 0 || cdDiskNo != 0) return null
                if (entriesOnDisk == 0xFFFF || totalEntries == 0xFFFF || entriesOnDisk != totalEntries) return null
                if (cdSize == MAX_U32 || cdOffset == MAX_U32) return null
                if (cdOffset + cdSize > fileLen) return null

                val cdBytes = ByteArray(cdSize.toInt())
                raf.seek(cdOffset)
                raf.readFully(cdBytes)

                val entries = ArrayList<CentralEntry>(totalEntries)
                var pos = 0
                for (idx in 0 until totalEntries) {
                    if (pos + CDH_SIZE > cdBytes.size) return null
                    if (readI32LE(cdBytes, pos) != CDH_SIG) return null

                    val versionNeeded = readU16LE(cdBytes, pos + 6)
                    val gpFlag = readU16LE(cdBytes, pos + 8)
                    val method = readU16LE(cdBytes, pos + 10)
                    val modTime = readU16LE(cdBytes, pos + 12)
                    val modDate = readU16LE(cdBytes, pos + 14)
                    val crc = readU32LE(cdBytes, pos + 16)
                    val compSize = readU32LE(cdBytes, pos + 20)
                    val uncompSize = readU32LE(cdBytes, pos + 24)
                    val nameLen = readU16LE(cdBytes, pos + 28)
                    val extraLen = readU16LE(cdBytes, pos + 30)
                    val commentLen = readU16LE(cdBytes, pos + 32)
                    val lfhOffset = readU32LE(cdBytes, pos + 42)

                    if (compSize == MAX_U32 || uncompSize == MAX_U32 || lfhOffset == MAX_U32) return null
                    val nextPos = pos + CDH_SIZE + nameLen + extraLen + commentLen
                    if (nextPos > cdBytes.size) return null

                    val nameBytes = cdBytes.copyOfRange(pos + CDH_SIZE, pos + CDH_SIZE + nameLen)
                    val name = String(nameBytes, Charsets.UTF_8).replace('\\', '/')
                    pos = nextPos

                    if (name.endsWith('/')) continue
                    if (method != METHOD_STORED && method != METHOD_DEFLATED) return null
                    // Skip entries with encrypted flag (cannot safely copy without validation)
                    if ((gpFlag and 0x0001) != 0) return null

                    entries.add(
                        CentralEntry(
                            name = name,
                            nameBytes = nameBytes,
                            versionNeeded = versionNeeded,
                            gpFlag = gpFlag,
                            method = method,
                            modTime = modTime,
                            modDate = modDate,
                            crc32 = crc,
                            compressedSize = compSize,
                            uncompressedSize = uncompSize,
                            localHeaderOffset = lfhOffset
                        )
                    )
                }
                entries
            }
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Streams winning untouched entries straight as raw compressed/stored bytes and overlays
     * modified/new files from [overlayFiles]. Returns null if ZIP64 or an anomaly requires fallback.
     */
    fun writeRepackedApk(
        allSources: List<File>,
        sourceDirs: List<List<CentralEntry>>,
        namesBySource: Array<HashSet<String>>,
        overlayFiles: Map<String, File>,
        deletedNorm: Set<String>,
        strippedCountInitial: Int,
        outputApk: File,
        shouldStoreUncompressed: (String) -> Boolean,
        buildAlignmentExtra: (Long, Int) -> ByteArray?,
        nativeLibAlign: Int,
        defaultStoredAlign: Int,
        onProgress: ((String, Float) -> Unit)? = null
    ): Result? {
        val totalWork = (namesBySource.sumOf { it.size } + overlayFiles.size).coerceAtLeast(1)
        if (totalWork > 65_500) return null

        val tempDeflateFile = File(outputApk.parentFile, ".raw_deflate_${System.nanoTime()}.tmp")
        val buffer = ByteArray(BUFFER_SIZE)
        val lfhScratch = ByteArray(LFH_SIZE)
        val records = ArrayList<OutputRecord>(totalWork + 16)
        val writtenNames = HashSet<String>(totalWork + 64)

        var outPos = 0L
        var processed = 0
        var lastPct = -1
        var copiedCount = 0
        var rawPassthroughCount = 0
        var rawBytesSaved = 0L
        var replacedCount = 0
        var strippedCount = strippedCountInitial

        return try {
            FileOutputStream(outputApk).use { fos ->
                val outChannel = fos.channel
                val bos = BufferedOutputStream(fos, BUFFER_SIZE)

                fun ensureSpace(additional: Long) {
                    if (outPos + additional > SAFE_U32_LIMIT) {
                        throw ZipLimitExceededException("Output APK exceeds 32-bit ZIP offset limit")
                    }
                }

                fun writeHeader(
                    nameBytes: ByteArray,
                    extra: ByteArray?,
                    versionNeeded: Int,
                    gpFlag: Int,
                    method: Int,
                    modTime: Int,
                    modDate: Int,
                    crc32: Long,
                    compSize: Long,
                    uncompSize: Long
                ): Long {
                    val headerOffset = outPos
                    val extraLen = extra?.size ?: 0
                    putI32LE(lfhScratch, 0, LFH_SIG)
                    putU16LE(lfhScratch, 4, versionNeeded)
                    putU16LE(lfhScratch, 6, gpFlag)
                    putU16LE(lfhScratch, 8, method)
                    putU16LE(lfhScratch, 10, modTime)
                    putU16LE(lfhScratch, 12, modDate)
                    putU32LE(lfhScratch, 14, crc32)
                    putU32LE(lfhScratch, 18, compSize)
                    putU32LE(lfhScratch, 22, uncompSize)
                    putU16LE(lfhScratch, 26, nameBytes.size)
                    putU16LE(lfhScratch, 28, extraLen)

                    bos.write(lfhScratch, 0, LFH_SIZE)
                    bos.write(nameBytes)
                    if (extra != null && extraLen > 0) bos.write(extra)
                    outPos += LFH_SIZE + nameBytes.size + extraLen
                    return headerOffset
                }

                fun copyRawBytes(srcChannel: FileChannel, srcOffset: Long, byteCount: Long) {
                    if (byteCount <= 0L) return
                    ensureSpace(byteCount)
                    if (byteCount >= TRANSFER_TO_THRESHOLD) {
                        bos.flush()
                        var transferred = 0L
                        while (transferred < byteCount) {
                            val chunk = srcChannel.transferTo(
                                srcOffset + transferred,
                                byteCount - transferred,
                                outChannel
                            )
                            if (chunk <= 0L) {
                                // Fallback to buffered read/write if transferTo returns 0
                                val remaining = byteCount - transferred
                                val toRead = minOf(remaining, buffer.size.toLong()).toInt()
                                val bb = ByteBuffer.wrap(buffer, 0, toRead)
                                val read = srcChannel.read(bb, srcOffset + transferred)
                                if (read <= 0) throw IllegalStateException("Unexpected EOF during raw ZIP transfer")
                                bos.write(buffer, 0, read)
                                bos.flush()
                                transferred += read
                            } else {
                                transferred += chunk
                            }
                        }
                    } else {
                        var remaining = byteCount
                        var cursor = srcOffset
                        while (remaining > 0L) {
                            val toRead = minOf(remaining, buffer.size.toLong()).toInt()
                            val bb = ByteBuffer.wrap(buffer, 0, toRead)
                            val read = srcChannel.read(bb, cursor)
                            if (read <= 0) throw IllegalStateException("Unexpected EOF during raw ZIP copy")
                            bos.write(buffer, 0, read)
                            cursor += read
                            remaining -= read
                        }
                    }
                    outPos += byteCount
                }

                // 1. Copy untouched entries directly from each source APK (1 FD open at a time)
                for ((sourceIdx, apk) in allSources.withIndex()) {
                    val selected = namesBySource[sourceIdx]
                    if (selected.isEmpty()) continue
                    val entries = sourceDirs[sourceIdx]
                    val srcLen = apk.length()

                    FileInputStream(apk).use { fis ->
                        val srcChannel = fis.channel
                        val localHdr = ByteArray(LFH_SIZE)

                        for (srcEntry in entries) {
                            val name = srcEntry.name
                            if (name !in selected || !writtenNames.add(name)) continue

                            // Read actual local file header to find exact compressed payload offset
                            val lfhBuf = ByteBuffer.wrap(localHdr)
                            val lfhRead = srcChannel.read(lfhBuf, srcEntry.localHeaderOffset)
                            if (lfhRead != LFH_SIZE || readI32LE(localHdr, 0) != LFH_SIG) {
                                throw IllegalStateException("Invalid local header for $name")
                            }
                            val localNameLen = readU16LE(localHdr, 26)
                            val localExtraLen = readU16LE(localHdr, 28)
                            val rawDataOffset = srcEntry.localHeaderOffset + LFH_SIZE + localNameLen + localExtraLen
                            if (rawDataOffset + srcEntry.compressedSize > srcLen) {
                                throw IllegalStateException("Corrupt payload bounds for $name")
                            }

                            val nameBytes = name.toByteArray(Charsets.UTF_8)
                            val forceStore = shouldStoreUncompressed(name)
                            val outFlag = (srcEntry.gpFlag and FLAG_DATA_DESCRIPTOR.inv()) or
                                (if (hasNonAscii(nameBytes)) FLAG_UTF8 else 0)

                            if (srcEntry.method == METHOD_DEFLATED && !forceStore) {
                                // Zero-decompression, zero-recompression raw passthrough!
                                ensureSpace(LFH_SIZE + nameBytes.size + srcEntry.compressedSize)
                                val outOffset = writeHeader(
                                    nameBytes = nameBytes,
                                    extra = null,
                                    versionNeeded = maxOf(srcEntry.versionNeeded, 20),
                                    gpFlag = outFlag,
                                    method = METHOD_DEFLATED,
                                    modTime = srcEntry.modTime,
                                    modDate = srcEntry.modDate,
                                    crc32 = srcEntry.crc32,
                                    compSize = srcEntry.compressedSize,
                                    uncompSize = srcEntry.uncompressedSize
                                )
                                copyRawBytes(srcChannel, rawDataOffset, srcEntry.compressedSize)
                                records.add(
                                    OutputRecord(
                                        nameBytes = nameBytes,
                                        versionNeeded = maxOf(srcEntry.versionNeeded, 20),
                                        gpFlag = outFlag,
                                        method = METHOD_DEFLATED,
                                        modTime = srcEntry.modTime,
                                        modDate = srcEntry.modDate,
                                        crc32 = srcEntry.crc32,
                                        compressedSize = srcEntry.compressedSize,
                                        uncompressedSize = srcEntry.uncompressedSize,
                                        localHeaderOffset = outOffset
                                    )
                                )
                                rawPassthroughCount++
                                rawBytesSaved += srcEntry.uncompressedSize
                            } else if (srcEntry.method == METHOD_STORED && srcEntry.compressedSize == srcEntry.uncompressedSize) {
                                // Raw STORED copy with exact 4B / 16KB alignment
                                val align = if (name.endsWith(".so", ignoreCase = true)) nativeLibAlign else defaultStoredAlign
                                val extra = buildAlignmentExtra(outPos + LFH_SIZE + nameBytes.size, align)
                                ensureSpace(LFH_SIZE + nameBytes.size + (extra?.size ?: 0) + srcEntry.uncompressedSize)
                                val outOffset = writeHeader(
                                    nameBytes = nameBytes,
                                    extra = extra,
                                    versionNeeded = 10,
                                    gpFlag = outFlag and FLAG_UTF8,
                                    method = METHOD_STORED,
                                    modTime = srcEntry.modTime,
                                    modDate = srcEntry.modDate,
                                    crc32 = srcEntry.crc32,
                                    compSize = srcEntry.uncompressedSize,
                                    uncompSize = srcEntry.uncompressedSize
                                )
                                copyRawBytes(srcChannel, rawDataOffset, srcEntry.uncompressedSize)
                                records.add(
                                    OutputRecord(
                                        nameBytes = nameBytes,
                                        versionNeeded = 10,
                                        gpFlag = outFlag and FLAG_UTF8,
                                        method = METHOD_STORED,
                                        modTime = srcEntry.modTime,
                                        modDate = srcEntry.modDate,
                                        crc32 = srcEntry.crc32,
                                        compressedSize = srcEntry.uncompressedSize,
                                        uncompressedSize = srcEntry.uncompressedSize,
                                        localHeaderOffset = outOffset
                                    )
                                )
                                rawPassthroughCount++
                                rawBytesSaved += srcEntry.uncompressedSize
                            } else if (srcEntry.method == METHOD_STORED) {
                                throw IllegalStateException("Mismatched STORED entry sizes for $name")
                            } else {
                                // Rare case: source entry was DEFLATED but policy requires STORED (e.g. .so / resources.arsc)
                                val rawStream = BoundedChannelInputStream(srcChannel, rawDataOffset, srcEntry.compressedSize)
                                val crc = CRC32()
                                var uncompLen = 0L
                                val inflater = Inflater(true)
                                val outUncomp = if (srcEntry.uncompressedSize in 0L..MAX_IN_MEMORY_OVERLAY_BYTES) {
                                    null
                                } else {
                                    tempDeflateFile
                                }
                                try {
                                    if (outUncomp == null) {
                                        val baos = ByteArrayOutputStream(srcEntry.uncompressedSize.toInt().coerceAtLeast(1024))
                                        InflaterInputStream(rawStream, inflater, BUFFER_SIZE).use { iis ->
                                            var read: Int
                                            while (iis.read(buffer).also { read = it } != -1) {
                                                crc.update(buffer, 0, read)
                                                baos.write(buffer, 0, read)
                                                uncompLen += read
                                            }
                                        }
                                        val data = baos.toByteArray()
                                        val align = if (name.endsWith(".so", ignoreCase = true)) nativeLibAlign else defaultStoredAlign
                                        val extra = buildAlignmentExtra(outPos + LFH_SIZE + nameBytes.size, align)
                                        ensureSpace(LFH_SIZE + nameBytes.size + (extra?.size ?: 0) + uncompLen)
                                        val outOffset = writeHeader(
                                            nameBytes, extra, 10, outFlag and FLAG_UTF8, METHOD_STORED,
                                            srcEntry.modTime, srcEntry.modDate, crc.value, uncompLen, uncompLen
                                        )
                                        bos.write(data)
                                        outPos += data.size
                                        records.add(
                                            OutputRecord(
                                                nameBytes, 10, outFlag and FLAG_UTF8, METHOD_STORED,
                                                srcEntry.modTime, srcEntry.modDate, crc.value, uncompLen, uncompLen, outOffset
                                            )
                                        )
                                    } else {
                                        FileOutputStream(outUncomp).use { tmpOut ->
                                            InflaterInputStream(rawStream, inflater, BUFFER_SIZE).use { iis ->
                                                var read: Int
                                                while (iis.read(buffer).also { read = it } != -1) {
                                                    crc.update(buffer, 0, read)
                                                    tmpOut.write(buffer, 0, read)
                                                    uncompLen += read
                                                }
                                            }
                                        }
                                        val align = if (name.endsWith(".so", ignoreCase = true)) nativeLibAlign else defaultStoredAlign
                                        val extra = buildAlignmentExtra(outPos + LFH_SIZE + nameBytes.size, align)
                                        ensureSpace(LFH_SIZE + nameBytes.size + (extra?.size ?: 0) + uncompLen)
                                        val outOffset = writeHeader(
                                            nameBytes, extra, 10, outFlag and FLAG_UTF8, METHOD_STORED,
                                            srcEntry.modTime, srcEntry.modDate, crc.value, uncompLen, uncompLen
                                        )
                                        FileInputStream(outUncomp).use { tmpIn ->
                                            var read: Int
                                            while (tmpIn.read(buffer).also { read = it } != -1) {
                                                bos.write(buffer, 0, read)
                                            }
                                        }
                                        outPos += uncompLen
                                        records.add(
                                            OutputRecord(
                                                nameBytes, 10, outFlag and FLAG_UTF8, METHOD_STORED,
                                                srcEntry.modTime, srcEntry.modDate, crc.value, uncompLen, uncompLen, outOffset
                                            )
                                        )
                                    }
                                } finally {
                                    inflater.end()
                                    if (tempDeflateFile.exists()) tempDeflateFile.delete()
                                }
                            }

                            copiedCount++
                            processed++
                            val pct = (processed * 100) / totalWork
                            if (pct >= lastPct + 10) {
                                lastPct = pct
                                onProgress?.invoke("Turbo Max raw copy... $pct%", processed.toFloat() / totalWork.toFloat())
                            }
                        }
                    }
                }

                // 2. Write modified and newly added files from overlay workspace
                val deflater = Deflater(Deflater.BEST_SPEED, true)
                val compBuf = ByteArray(64 * 1024)
                try {
                    val sortedOverlay = overlayFiles.entries.sortedBy { it.key }
                    for ((name, file) in sortedOverlay) {
                        processed++
                        if (name in deletedNorm) {
                            strippedCount++
                            continue
                        }
                        if (!writtenNames.add(name)) continue

                        val nameBytes = name.toByteArray(Charsets.UTF_8)
                        val outFlag = if (hasNonAscii(nameBytes)) FLAG_UTF8 else 0
                        val fileLen = file.length()

                        if (shouldStoreUncompressed(name)) {
                            val crc = CRC32()
                            FileInputStream(file).use { input ->
                                var read: Int
                                while (input.read(buffer).also { read = it } != -1) {
                                    crc.update(buffer, 0, read)
                                }
                            }
                            val align = if (name.endsWith(".so", ignoreCase = true)) nativeLibAlign else defaultStoredAlign
                            val extra = buildAlignmentExtra(outPos + LFH_SIZE + nameBytes.size, align)
                            ensureSpace(LFH_SIZE + nameBytes.size + (extra?.size ?: 0) + fileLen)
                            val outOffset = writeHeader(
                                nameBytes, extra, 10, outFlag, METHOD_STORED,
                                0, 0x5421, crc.value, fileLen, fileLen
                            )
                            FileInputStream(file).use { input ->
                                var read: Int
                                while (input.read(buffer).also { read = it } != -1) {
                                    bos.write(buffer, 0, read)
                                }
                            }
                            outPos += fileLen
                            records.add(
                                OutputRecord(
                                    nameBytes, 10, outFlag, METHOD_STORED,
                                    0, 0x5421, crc.value, fileLen, fileLen, outOffset
                                )
                            )
                        } else {
                            deflater.reset()
                            val crc = CRC32()
                            val useMemory = fileLen <= MAX_IN_MEMORY_OVERLAY_BYTES
                            if (useMemory) {
                                val baos = ByteArrayOutputStream((fileLen / 2L).toInt().coerceAtLeast(1024))
                                FileInputStream(file).use { input ->
                                    var read: Int
                                    while (input.read(buffer).also { read = it } != -1) {
                                        crc.update(buffer, 0, read)
                                        deflater.setInput(buffer, 0, read)
                                        while (!deflater.needsInput()) {
                                            val c = deflater.deflate(compBuf)
                                            if (c > 0) baos.write(compBuf, 0, c)
                                        }
                                    }
                                }
                                deflater.finish()
                                while (!deflater.finished()) {
                                    val c = deflater.deflate(compBuf)
                                    if (c > 0) baos.write(compBuf, 0, c)
                                }
                                val compressed = baos.toByteArray()
                                ensureSpace(LFH_SIZE.toLong() + nameBytes.size + compressed.size)
                                val outOffset = writeHeader(
                                    nameBytes, null, 20, outFlag, METHOD_DEFLATED,
                                    0, 0x5421, crc.value, compressed.size.toLong(), fileLen
                                )
                                bos.write(compressed)
                                outPos += compressed.size
                                records.add(
                                    OutputRecord(
                                        nameBytes, 20, outFlag, METHOD_DEFLATED,
                                        0, 0x5421, crc.value, compressed.size.toLong(), fileLen, outOffset
                                    )
                                )
                            } else {
                                var compLen = 0L
                                FileOutputStream(tempDeflateFile).use { tmpOut ->
                                    FileInputStream(file).use { input ->
                                        var read: Int
                                        while (input.read(buffer).also { read = it } != -1) {
                                            crc.update(buffer, 0, read)
                                            deflater.setInput(buffer, 0, read)
                                            while (!deflater.needsInput()) {
                                                val c = deflater.deflate(compBuf)
                                                if (c > 0) {
                                                    tmpOut.write(compBuf, 0, c)
                                                    compLen += c
                                                }
                                            }
                                        }
                                    }
                                    deflater.finish()
                                    while (!deflater.finished()) {
                                        val c = deflater.deflate(compBuf)
                                        if (c > 0) {
                                            tmpOut.write(compBuf, 0, c)
                                            compLen += c
                                        }
                                    }
                                }
                                ensureSpace(LFH_SIZE + nameBytes.size + compLen)
                                val outOffset = writeHeader(
                                    nameBytes, null, 20, outFlag, METHOD_DEFLATED,
                                    0, 0x5421, crc.value, compLen, fileLen
                                )
                                FileInputStream(tempDeflateFile).use { tmpIn ->
                                    var read: Int
                                    while (tmpIn.read(buffer).also { read = it } != -1) {
                                        bos.write(buffer, 0, read)
                                    }
                                }
                                tempDeflateFile.delete()
                                outPos += compLen
                                records.add(
                                    OutputRecord(
                                        nameBytes, 20, outFlag, METHOD_DEFLATED,
                                        0, 0x5421, crc.value, compLen, fileLen, outOffset
                                    )
                                )
                            }
                        }

                        replacedCount++
                        val pct = (processed * 100) / totalWork
                        if (pct >= lastPct + 10 || processed >= totalWork) {
                            lastPct = pct
                            onProgress?.invoke("Writing patches... $pct%", (processed.toFloat() / totalWork.toFloat()).coerceAtMost(1f))
                        }
                    }
                } finally {
                    deflater.end()
                }

                // 3. Write Central Directory + End of Central Directory
                val cdStart = outPos
                val cdhScratch = ByteArray(CDH_SIZE)
                for (rec in records) {
                    putI32LE(cdhScratch, 0, CDH_SIG)
                    putU16LE(cdhScratch, 4, 20)
                    putU16LE(cdhScratch, 6, rec.versionNeeded)
                    putU16LE(cdhScratch, 8, rec.gpFlag)
                    putU16LE(cdhScratch, 10, rec.method)
                    putU16LE(cdhScratch, 12, rec.modTime)
                    putU16LE(cdhScratch, 14, rec.modDate)
                    putU32LE(cdhScratch, 16, rec.crc32)
                    putU32LE(cdhScratch, 20, rec.compressedSize)
                    putU32LE(cdhScratch, 24, rec.uncompressedSize)
                    putU16LE(cdhScratch, 28, rec.nameBytes.size)
                    putU16LE(cdhScratch, 30, 0)
                    putU16LE(cdhScratch, 32, 0)
                    putU16LE(cdhScratch, 34, 0)
                    putU16LE(cdhScratch, 36, 0)
                    putI32LE(cdhScratch, 38, 0)
                    putU32LE(cdhScratch, 42, rec.localHeaderOffset)

                    bos.write(cdhScratch, 0, CDH_SIZE)
                    bos.write(rec.nameBytes)
                    outPos += CDH_SIZE + rec.nameBytes.size
                }
                val cdSize = outPos - cdStart
                ensureSpace(EOCD_SIZE.toLong())

                val eocd = ByteArray(EOCD_SIZE)
                putI32LE(eocd, 0, EOCD_SIG)
                putU16LE(eocd, 4, 0)
                putU16LE(eocd, 6, 0)
                putU16LE(eocd, 8, records.size)
                putU16LE(eocd, 10, records.size)
                putU32LE(eocd, 12, cdSize)
                putU32LE(eocd, 16, cdStart)
                putU16LE(eocd, 20, 0)
                bos.write(eocd, 0, EOCD_SIZE)
                outPos += EOCD_SIZE
                bos.flush()
            }

            onProgress?.invoke("Turbo Max repack complete", 1f)
            Result(
                copiedFromSourceCount = copiedCount,
                rawPassthroughCount = rawPassthroughCount,
                rawBytesSavedFromRecompress = rawBytesSaved,
                replacedOrAddedCount = replacedCount,
                deletedOrStrippedCount = strippedCount,
                totalBytesWritten = outPos
            )
        } catch (_: ZipLimitExceededException) {
            runCatching { outputApk.delete() }
            null
        } catch (_: Throwable) {
            runCatching { outputApk.delete() }
            null
        } finally {
            if (tempDeflateFile.exists()) runCatching { tempDeflateFile.delete() }
        }
    }

    private class BoundedChannelInputStream(
        private val channel: FileChannel,
        startOffset: Long,
        private var remaining: Long
    ) : java.io.InputStream() {
        private var pos = startOffset
        private val single = ByteArray(1)

        override fun read(): Int {
            val n = read(single, 0, 1)
            return if (n <= 0) -1 else single[0].toInt() and 0xFF
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (remaining <= 0L) return -1
            val want = minOf(len.toLong(), remaining).toInt()
            val bb = ByteBuffer.wrap(b, off, want)
            val n = channel.read(bb, pos)
            if (n <= 0) return -1
            pos += n
            remaining -= n
            return n
        }
    }

    private fun hasNonAscii(bytes: ByteArray): Boolean {
        for (b in bytes) {
            if (b.toInt() < 0) return true
        }
        return false
    }

    private fun readU16LE(b: ByteArray, off: Int): Int {
        return (b[off].toInt() and 0xFF) or ((b[off + 1].toInt() and 0xFF) shl 8)
    }

    private fun readI32LE(b: ByteArray, off: Int): Int {
        return (b[off].toInt() and 0xFF) or
            ((b[off + 1].toInt() and 0xFF) shl 8) or
            ((b[off + 2].toInt() and 0xFF) shl 16) or
            ((b[off + 3].toInt() and 0xFF) shl 24)
    }

    private fun readU32LE(b: ByteArray, off: Int): Long = readI32LE(b, off).toLong() and 0xFFFF_FFFFL

    private fun putU16LE(b: ByteArray, off: Int, v: Int) {
        b[off] = (v and 0xFF).toByte()
        b[off + 1] = ((v ushr 8) and 0xFF).toByte()
    }

    private fun putI32LE(b: ByteArray, off: Int, v: Int) {
        b[off] = (v and 0xFF).toByte()
        b[off + 1] = ((v ushr 8) and 0xFF).toByte()
        b[off + 2] = ((v ushr 16) and 0xFF).toByte()
        b[off + 3] = ((v ushr 24) and 0xFF).toByte()
    }

    private fun putU32LE(b: ByteArray, off: Int, v: Long) = putI32LE(b, off, v.toInt())
}
