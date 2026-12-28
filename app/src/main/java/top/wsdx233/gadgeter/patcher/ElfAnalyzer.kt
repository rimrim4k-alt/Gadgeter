package top.wsdx233.gadgeter.patcher

import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.util.Locale
import java.util.zip.ZipFile

/**
 * Strictly read-only diagnostic analyzer for ELF32 / ELF64 native shared libraries (.so).
 *
 * Parses ELF headers, `PT_LOAD` 16KB page-size alignment, section headers,
 * `.dynamic` metadata (`DT_SONAME`, `DT_NEEDED`, `DT_RUNPATH`/`DT_RPATH`), and
 * exported dynamic symbols (`.dynsym`/`.dynstr`) without modifying or decrypting binaries.
 */
object ElfAnalyzer {

    private const val EM_386 = 3
    private const val EM_ARM = 40
    private const val EM_X86_64 = 62
    private const val EM_AARCH64 = 183
    private const val EM_RISCV = 243

    private const val ET_REL = 1
    private const val ET_EXEC = 2
    private const val ET_DYN = 3

    private const val PT_LOAD = 1
    private const val PT_DYNAMIC = 2

    private const val SHT_SYMTAB = 2
    private const val SHT_STRTAB = 3
    private const val SHT_DYNAMIC = 6
    private const val SHT_DYNSYM = 11

    private const val DT_NULL = 0L
    private const val DT_NEEDED = 1L
    private const val DT_STRTAB = 5L
    private const val DT_STRSZ = 10L
    private const val DT_SONAME = 14L
    private const val DT_RPATH = 15L
    private const val DT_RUNPATH = 29L

    private const val STB_GLOBAL = 1
    private const val STB_WEAK = 2

    private const val STT_OBJECT = 1
    private const val STT_FUNC = 2
    private const val STT_TLS = 6

    private const val MAX_STRTAB_BYTES = 4 * 1024 * 1024 // 4 MB safety cap
    private const val MAX_EXPORTED_SYMBOLS = 250
    private const val MAX_PH_NUM = 512
    private const val MAX_SH_NUM = 4096
    private const val MAX_EXTRACT_BYTES = 256L * 1024L * 1024L

    data class LoadSegment(
        val index: Int,
        val flagsLabel: String,
        val offsetHex: String,
        val vaddrHex: String,
        val fileSizeBytes: Long,
        val memSizeBytes: Long,
        val alignment: Long,
        val is16KbAligned: Boolean
    )

    data class SectionInfo(
        val name: String,
        val typeName: String,
        val sizeBytes: Long,
        val offsetHex: String
    )

    data class ExportedSymbol(
        val name: String,
        val binding: String,
        val type: String,
        val sizeBytes: Long,
        val addressHex: String
    )

    data class ElfReport(
        val fileName: String,
        val entryPath: String = "",
        val isValidElf: Boolean,
        val fileSizeBytes: Long = 0L,
        val is64Bit: Boolean = false,
        val isLittleEndian: Boolean = true,
        val machineName: String = "",
        val detectedAbi: String = "",
        val elfType: String = "",
        val entryPointHex: String = "0x0",
        val minLoadAlign: Long = 0L,
        val is16KbAligned: Boolean = false,
        val loadSegments: List<LoadSegment> = emptyList(),
        val soname: String? = null,
        val neededLibraries: List<String> = emptyList(),
        val runpath: String? = null,
        val sections: List<SectionInfo> = emptyList(),
        val exportedSymbols: List<ExportedSymbol> = emptyList(),
        val totalExportedSymbols: Int = 0,
        val error: String? = null
    )

    data class ApkLibEntry(
        val path: String,
        val abi: String,
        val fileName: String,
        val compressedSize: Long,
        val uncompressedSize: Long
    )

    private data class RawSectionHeader(
        val nameIdx: Int,
        val type: Int,
        val addr: Long,
        val offset: Long,
        val size: Long,
        val link: Int,
        val entSize: Long
    )

    fun listApkNativeLibs(apkFile: File): List<ApkLibEntry> {
        if (!apkFile.exists() || !apkFile.isFile) return emptyList()
        val result = ArrayList<ApkLibEntry>()
        return runCatching {
            ZipFile(apkFile).use { zip ->
                val entries = zip.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    if (entry.isDirectory) continue
                    val name = entry.name.replace('\\', '/')
                    if (name.startsWith("lib/") && name.endsWith(".so", ignoreCase = true)) {
                        val parts = name.split('/')
                        if (parts.size >= 3 && parts[1].isNotBlank()) {
                            result.add(
                                ApkLibEntry(
                                    path = name,
                                    abi = parts[1],
                                    fileName = parts.last(),
                                    compressedSize = entry.compressedSize.coerceAtLeast(0L),
                                    uncompressedSize = entry.size.coerceAtLeast(0L)
                                )
                            )
                        }
                    }
                }
            }
            result.sortedWith(compareBy({ it.abi }, { it.fileName.lowercase(Locale.US) }))
        }.getOrDefault(emptyList())
    }

    /**
     * Streams a single native library out of [apkFile] into a temporary file, runs read-only
     * ELF analysis, and deletes the scratch file immediately afterwards.
     */
    fun analyzeApkNativeLib(apkFile: File, entryPath: String, scratchDir: File): ElfReport {
        val fileName = entryPath.substringAfterLast('/')
        scratchDir.mkdirs()
        val tempFile = File(scratchDir, "inspect_${System.nanoTime()}.so")
        return try {
            ZipFile(apkFile).use { zip ->
                val entry = zip.getEntry(entryPath)
                    ?: return ElfReport(
                        fileName = fileName,
                        entryPath = entryPath,
                        isValidElf = false,
                        error = "Entry not found in archive: $entryPath"
                    )
                if (entry.size > MAX_EXTRACT_BYTES) {
                    return ElfReport(
                        fileName = fileName,
                        entryPath = entryPath,
                        isValidElf = false,
                        fileSizeBytes = entry.size,
                        error = "Library exceeds diagnostic size limit"
                    )
                }
                val buffer = ByteArray(128 * 1024)
                zip.getInputStream(entry).use { input ->
                    FileOutputStream(tempFile).use { output ->
                        var total = 0L
                        var read: Int
                        while (input.read(buffer).also { read = it } != -1) {
                            total += read
                            if (total > MAX_EXTRACT_BYTES) {
                                return ElfReport(
                                    fileName = fileName,
                                    entryPath = entryPath,
                                    isValidElf = false,
                                    error = "Library exceeds diagnostic size limit"
                                )
                            }
                            output.write(buffer, 0, read)
                        }
                    }
                }
            }
            analyze(tempFile, displayName = fileName, entryPath = entryPath)
        } catch (t: Throwable) {
            ElfReport(
                fileName = fileName,
                entryPath = entryPath,
                isValidElf = false,
                error = t.message ?: "Failed to read library"
            )
        } finally {
            if (tempFile.exists()) runCatching { tempFile.delete() }
        }
    }

    fun analyze(
        file: File,
        displayName: String = file.name,
        entryPath: String = "",
        symbolLimit: Int = MAX_EXPORTED_SYMBOLS
    ): ElfReport {
        if (!file.exists() || !file.isFile) {
            return ElfReport(fileName = displayName, entryPath = entryPath, isValidElf = false, error = "File missing")
        }
        val fileLen = file.length()
        if (fileLen < 52L) {
            return ElfReport(
                fileName = displayName,
                entryPath = entryPath,
                isValidElf = false,
                fileSizeBytes = fileLen,
                error = "File too small for ELF header ($fileLen bytes)"
            )
        }

        return try {
            RandomAccessFile(file, "r").use { raf ->
                val header = ByteArray(64.coerceAtMost(fileLen.toInt()))
                raf.readFully(header)

                if (header[0] != 0x7F.toByte() ||
                    header[1] != 'E'.code.toByte() ||
                    header[2] != 'L'.code.toByte() ||
                    header[3] != 'F'.code.toByte()
                ) {
                    return ElfReport(
                        fileName = displayName,
                        entryPath = entryPath,
                        isValidElf = false,
                        fileSizeBytes = fileLen,
                        error = "Invalid ELF magic header"
                    )
                }

                val elfClass = header[4].toInt() and 0xFF
                val is64 = when (elfClass) {
                    1 -> false
                    2 -> true
                    else -> return ElfReport(
                        fileName = displayName,
                        entryPath = entryPath,
                        isValidElf = false,
                        fileSizeBytes = fileLen,
                        error = "Unsupported ELF class: $elfClass"
                    )
                }
                if (is64 && fileLen < 64L) {
                    return ElfReport(
                        fileName = displayName,
                        entryPath = entryPath,
                        isValidElf = false,
                        fileSizeBytes = fileLen,
                        error = "Truncated ELF64 header"
                    )
                }

                val le = when (val enc = header[5].toInt() and 0xFF) {
                    1 -> true
                    2 -> false
                    else -> return ElfReport(
                        fileName = displayName,
                        entryPath = entryPath,
                        isValidElf = false,
                        fileSizeBytes = fileLen,
                        error = "Unsupported endianness: $enc"
                    )
                }

                val typeVal = readU16(header, 16, le)
                val elfType = when (typeVal) {
                    ET_REL -> "REL"
                    ET_EXEC -> "EXEC"
                    ET_DYN -> "DYN (Shared)"
                    else -> "TYPE_$typeVal"
                }

                val machine = readU16(header, 18, le)
                val (machineName, abi) = when (machine) {
                    EM_AARCH64 -> "AArch64" to if (is64) "arm64-v8a" else "unknown"
                    EM_ARM -> "ARM32" to if (!is64) "armeabi-v7a" else "unknown"
                    EM_X86_64 -> "x86-64" to if (is64) "x86_64" else "unknown"
                    EM_386 -> "x86" to if (!is64) "x86" else "unknown"
                    EM_RISCV -> "RISC-V" to if (is64) "riscv64" else "riscv32"
                    else -> "Machine($machine)" to "unknown"
                }

                val entryPoint = if (is64) readU64(header, 24, le) else readU32(header, 24, le)
                val phOff = if (is64) readU64(header, 32, le) else readU32(header, 28, le)
                val shOff = if (is64) readU64(header, 40, le) else readU32(header, 32, le)
                val phEntSize = readU16(header, if (is64) 54 else 42, le)
                val phNum = readU16(header, if (is64) 56 else 44, le)
                val shEntSize = readU16(header, if (is64) 58 else 46, le)
                val shNum = readU16(header, if (is64) 60 else 48, le)
                val shStrNdx = readU16(header, if (is64) 62 else 50, le)

                // 1. Parse PT_LOAD & PT_DYNAMIC program headers
                val loadSegments = ArrayList<LoadSegment>()
                var ptDynOffset = -1L
                var ptDynSize = 0L
                val minPhEnt = if (is64) 56 else 32
                if (phOff > 0L && phEntSize >= minPhEnt && phNum in 1..MAX_PH_NUM &&
                    phOff + phEntSize.toLong() * phNum.toLong() <= fileLen
                ) {
                    val buf = ByteArray(phEntSize)
                    var loadIdx = 0
                    for (i in 0 until phNum) {
                        raf.seek(phOff + i.toLong() * phEntSize.toLong())
                        raf.readFully(buf)
                        val pType = readU32(buf, 0, le).toInt()
                        val pFlags = if (is64) readU32(buf, 4, le).toInt() else readU32(buf, 24, le).toInt()
                        val pOffset = if (is64) readU64(buf, 8, le) else readU32(buf, 4, le)
                        val pVaddr = if (is64) readU64(buf, 16, le) else readU32(buf, 8, le)
                        val pFilesz = if (is64) readU64(buf, 32, le) else readU32(buf, 16, le)
                        val pMemsz = if (is64) readU64(buf, 40, le) else readU32(buf, 20, le)
                        val pAlign = if (is64) readU64(buf, 48, le) else readU32(buf, 28, le)

                        if (pType == PT_LOAD) {
                            val flagsStr = buildString {
                                append(if ((pFlags and 0x4) != 0) 'R' else '-')
                                append(if ((pFlags and 0x2) != 0) 'W' else '-')
                                append(if ((pFlags and 0x1) != 0) 'X' else '-')
                            }
                            val aligned16 = pAlign >= ElfValidator.PAGE_SIZE_16KB && (pAlign and (pAlign - 1L)) == 0L
                            loadSegments.add(
                                LoadSegment(
                                    index = loadIdx++,
                                    flagsLabel = flagsStr,
                                    offsetHex = toHex(pOffset),
                                    vaddrHex = toHex(pVaddr),
                                    fileSizeBytes = pFilesz.coerceAtLeast(0L),
                                    memSizeBytes = pMemsz.coerceAtLeast(0L),
                                    alignment = pAlign,
                                    is16KbAligned = aligned16
                                )
                            )
                        } else if (pType == PT_DYNAMIC && ptDynOffset < 0L) {
                            ptDynOffset = pOffset
                            ptDynSize = pFilesz
                        }
                    }
                }

                val minAlign = loadSegments
                    .map { it.alignment }
                    .filter { it > 0L }
                    .minOrNull() ?: 0L
                val is16KbAligned = minAlign >= ElfValidator.PAGE_SIZE_16KB &&
                    (minAlign and (minAlign - 1L)) == 0L

                // 2. Parse Section Headers
                val rawSections = ArrayList<RawSectionHeader>()
                val minShEnt = if (is64) 64 else 40
                if (shOff > 0L && shEntSize >= minShEnt && shNum in 1..MAX_SH_NUM &&
                    shOff + shEntSize.toLong() * shNum.toLong() <= fileLen
                ) {
                    val buf = ByteArray(shEntSize)
                    for (i in 0 until shNum) {
                        raf.seek(shOff + i.toLong() * shEntSize.toLong())
                        raf.readFully(buf)
                        val nameIdx = readU32(buf, 0, le).toInt()
                        val shType = readU32(buf, 4, le).toInt()
                        val shAddr = if (is64) readU64(buf, 16, le) else readU32(buf, 12, le)
                        val shOffset = if (is64) readU64(buf, 24, le) else readU32(buf, 16, le)
                        val shSize = if (is64) readU64(buf, 32, le) else readU32(buf, 20, le)
                        val shLink = readU32(buf, if (is64) 40 else 24, le).toInt()
                        val shEntSz = if (is64) readU64(buf, 56, le) else readU32(buf, 36, le)
                        rawSections.add(RawSectionHeader(nameIdx, shType, shAddr, shOffset, shSize, shLink, shEntSz))
                    }
                }

                val shStrTab = if (shStrNdx in rawSections.indices) {
                    readBytesBounded(raf, rawSections[shStrNdx].offset, rawSections[shStrNdx].size, fileLen)
                } else null

                val sections = rawSections.mapNotNull { sh ->
                    val name = readCString(shStrTab, sh.nameIdx)
                    if (name.isEmpty() && sh.size == 0L) null
                    else SectionInfo(
                        name = name.ifEmpty { "<sec>" },
                        typeName = sectionTypeName(sh.type),
                        sizeBytes = sh.size.coerceAtLeast(0L),
                        offsetHex = toHex(sh.offset)
                    )
                }.take(64)

                // 3. Parse .dynamic (SONAME, DT_NEEDED, RUNPATH/RPATH)
                var soname: String? = null
                var runpath: String? = null
                val needed = ArrayList<String>()

                val dynSection = rawSections.firstOrNull { it.type == SHT_DYNAMIC }
                val dynOff = dynSection?.offset ?: ptDynOffset
                val dynSize = dynSection?.size ?: ptDynSize
                val dynStrTab: ByteArray? = when {
                    dynSection != null && dynSection.link in rawSections.indices -> {
                        val strSec = rawSections[dynSection.link]
                        readBytesBounded(raf, strSec.offset, strSec.size, fileLen)
                    }
                    else -> {
                        val byName = rawSections.firstOrNull {
                            readCString(shStrTab, it.nameIdx) == ".dynstr"
                        }
                        byName?.let { readBytesBounded(raf, it.offset, it.size, fileLen) }
                    }
                }

                if (dynOff > 0L && dynSize > 0L && dynOff + dynSize <= fileLen) {
                    val dynEntSize = if (is64) 16 else 8
                    val entryCount = (dynSize / dynEntSize).toInt().coerceAtMost(4096)
                    val buf = ByteArray(dynEntSize)
                    var fallbackStrTabVaddr = -1L
                    var fallbackStrSz = 0L
                    val rawTags = ArrayList<Pair<Long, Long>>()

                    for (i in 0 until entryCount) {
                        raf.seek(dynOff + i.toLong() * dynEntSize.toLong())
                        raf.readFully(buf)
                        val tag = if (is64) readU64(buf, 0, le) else readU32(buf, 0, le)
                        val value = if (is64) readU64(buf, 8, le) else readU32(buf, 4, le)
                        if (tag == DT_NULL) break
                        rawTags.add(tag to value)
                        if (tag == DT_STRTAB) fallbackStrTabVaddr = value
                        if (tag == DT_STRSZ) fallbackStrSz = value
                    }

                    val effectiveDynStr = dynStrTab ?: if (fallbackStrTabVaddr >= 0L && fallbackStrSz > 0L) {
                        val mappedOffset = vaddrToFileOffset(loadSegments, fallbackStrTabVaddr)
                        if (mappedOffset != null) readBytesBounded(raf, mappedOffset, fallbackStrSz, fileLen) else null
                    } else null

                    for ((tag, value) in rawTags) {
                        when (tag) {
                            DT_SONAME -> {
                                val s = readCString(effectiveDynStr, value.toInt())
                                if (s.isNotBlank()) soname = s
                            }
                            DT_NEEDED -> {
                                val s = readCString(effectiveDynStr, value.toInt())
                                if (s.isNotBlank() && s !in needed) needed.add(s)
                            }
                            DT_RUNPATH, DT_RPATH -> {
                                val s = readCString(effectiveDynStr, value.toInt())
                                if (s.isNotBlank() && runpath == null) runpath = s
                            }
                        }
                    }
                }

                // 4. Parse Exported Dynamic Symbols (.dynsym)
                val exported = ArrayList<ExportedSymbol>()
                var totalExported = 0
                val dynSymSec = rawSections.firstOrNull { it.type == SHT_DYNSYM }
                if (dynSymSec != null && dynSymSec.link in rawSections.indices && dynSymSec.offset > 0L) {
                    val strSec = rawSections[dynSymSec.link]
                    val symStrTab = readBytesBounded(raf, strSec.offset, strSec.size, fileLen)
                    val symEntSize = if (dynSymSec.entSize > 0L) dynSymSec.entSize.toInt() else if (is64) 24 else 16
                    val minSymEnt = if (is64) 24 else 16
                    if (symStrTab != null && symEntSize >= minSymEnt && dynSymSec.offset + dynSymSec.size <= fileLen) {
                        val count = (dynSymSec.size / symEntSize).toInt().coerceAtMost(20_000)
                        val buf = ByteArray(symEntSize)
                        for (i in 0 until count) {
                            raf.seek(dynSymSec.offset + i.toLong() * symEntSize.toLong())
                            raf.readFully(buf)
                            val stName = readU32(buf, 0, le).toInt()
                            val stInfo: Int
                            val stShndx: Int
                            val stValue: Long
                            val stSize: Long
                            if (is64) {
                                stInfo = buf[4].toInt() and 0xFF
                                stShndx = readU16(buf, 6, le)
                                stValue = readU64(buf, 8, le)
                                stSize = readU64(buf, 16, le)
                            } else {
                                stValue = readU32(buf, 4, le)
                                stSize = readU32(buf, 8, le)
                                stInfo = buf[12].toInt() and 0xFF
                                stShndx = readU16(buf, 14, le)
                            }
                            val bind = stInfo ushr 4
                            val symType = stInfo and 0x0F
                            // Exported = defined (shndx != SHN_UNDEF) and GLOBAL or WEAK
                            if (stShndx == 0 || (bind != STB_GLOBAL && bind != STB_WEAK)) continue
                            val name = readCString(symStrTab, stName)
                            if (name.isEmpty()) continue
                            totalExported++
                            if (exported.size < symbolLimit) {
                                exported.add(
                                    ExportedSymbol(
                                        name = name,
                                        binding = if (bind == STB_GLOBAL) "GLOBAL" else "WEAK",
                                        type = when (symType) {
                                            STT_FUNC -> "FUNC"
                                            STT_OBJECT -> "OBJ"
                                            STT_TLS -> "TLS"
                                            else -> "SYM"
                                        },
                                        sizeBytes = stSize.coerceAtLeast(0L),
                                        addressHex = toHex(stValue)
                                    )
                                )
                            }
                        }
                    }
                }

                ElfReport(
                    fileName = displayName,
                    entryPath = entryPath,
                    isValidElf = true,
                    fileSizeBytes = fileLen,
                    is64Bit = is64,
                    isLittleEndian = le,
                    machineName = machineName,
                    detectedAbi = abi,
                    elfType = elfType,
                    entryPointHex = toHex(entryPoint),
                    minLoadAlign = minAlign,
                    is16KbAligned = is16KbAligned,
                    loadSegments = loadSegments,
                    soname = soname,
                    neededLibraries = needed,
                    runpath = runpath,
                    sections = sections,
                    exportedSymbols = exported.sortedBy { it.name.lowercase(Locale.US) },
                    totalExportedSymbols = totalExported
                )
            }
        } catch (t: Throwable) {
            ElfReport(
                fileName = displayName,
                entryPath = entryPath,
                isValidElf = false,
                fileSizeBytes = fileLen,
                error = "Failed to parse ELF: ${t.message}"
            )
        }
    }

    private fun vaddrToFileOffset(segments: List<LoadSegment>, vaddr: Long): Long? {
        for (seg in segments) {
            val start = seg.vaddrHex.removePrefix("0x").toLongOrNull(16) ?: continue
            val off = seg.offsetHex.removePrefix("0x").toLongOrNull(16) ?: continue
            if (vaddr >= start && vaddr < start + seg.fileSizeBytes) {
                return off + (vaddr - start)
            }
        }
        return null
    }

    private fun readBytesBounded(raf: RandomAccessFile, offset: Long, size: Long, fileLen: Long): ByteArray? {
        if (offset < 0L || size <= 0L || size > MAX_STRTAB_BYTES || offset + size > fileLen) return null
        val bytes = ByteArray(size.toInt())
        raf.seek(offset)
        raf.readFully(bytes)
        return bytes
    }

    private fun readCString(table: ByteArray?, offset: Int): String {
        if (table == null || offset < 0 || offset >= table.size) return ""
        var end = offset
        while (end < table.size && table[end] != 0.toByte() && end - offset < 512) {
            end++
        }
        return String(table, offset, end - offset, Charsets.UTF_8)
    }

    private fun sectionTypeName(type: Int): String = when (type) {
        0 -> "NULL"
        1 -> "PROGBITS"
        SHT_SYMTAB -> "SYMTAB"
        SHT_STRTAB -> "STRTAB"
        4 -> "RELA"
        5 -> "HASH"
        SHT_DYNAMIC -> "DYNAMIC"
        7 -> "NOTE"
        8 -> "NOBITS"
        9 -> "REL"
        SHT_DYNSYM -> "DYNSYM"
        14 -> "INIT_ARRAY"
        15 -> "FINI_ARRAY"
        else -> "0x${type.toString(16)}"
    }

    private fun toHex(value: Long): String = "0x${java.lang.Long.toHexString(value)}"

    private fun readU16(buf: ByteArray, off: Int, le: Boolean): Int {
        val b0 = buf[off].toInt() and 0xFF
        val b1 = buf[off + 1].toInt() and 0xFF
        return if (le) (b1 shl 8) or b0 else (b0 shl 8) or b1
    }

    private fun readU32(buf: ByteArray, off: Int, le: Boolean): Long {
        val b0 = buf[off].toLong() and 0xFFL
        val b1 = buf[off + 1].toLong() and 0xFFL
        val b2 = buf[off + 2].toLong() and 0xFFL
        val b3 = buf[off + 3].toLong() and 0xFFL
        return if (le) b0 or (b1 shl 8) or (b2 shl 16) or (b3 shl 24)
        else (b0 shl 24) or (b1 shl 16) or (b2 shl 8) or b3
    }

    private fun readU64(buf: ByteArray, off: Int, le: Boolean): Long {
        val lo = readU32(buf, if (le) off else off + 4, le)
        val hi = readU32(buf, if (le) off + 4 else off, le)
        return (hi shl 32) or lo
    }
}
