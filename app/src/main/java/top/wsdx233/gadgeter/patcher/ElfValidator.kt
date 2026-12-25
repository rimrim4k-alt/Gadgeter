package top.wsdx233.gadgeter.patcher

import java.io.File
import java.io.RandomAccessFile

/**
 * Validates ELF shared libraries (.so) before injection to prevent corrupt binaries,
 * ABI mismatches, or Android 15/16 16KB page-size alignment incompatibilities.
 */
object ElfValidator {

    private const val EM_386 = 3        // x86
    private const val EM_ARM = 40       // armeabi-v7a
    private const val EM_X86_64 = 62    // x86_64
    private const val EM_AARCH64 = 183  // arm64-v8a
    private const val PT_LOAD = 1
    const val PAGE_SIZE_16KB = 16_384L

    data class ElfInfo(
        val isValidElf: Boolean,
        val is64Bit: Boolean = false,
        val isLittleEndian: Boolean = true,
        val machine: Int = -1,
        val detectedAbi: String? = null,
        val minLoadAlign: Long = 0L,
        val is16KbAligned: Boolean = false,
        val error: String? = null
    )

    fun inspect(file: File): ElfInfo {
        if (!file.exists() || !file.isFile) {
            return ElfInfo(isValidElf = false, error = "File does not exist: ${file.name}")
        }
        val fileLen = file.length()
        if (fileLen < 52L) {
            return ElfInfo(isValidElf = false, error = "File too small to be a valid ELF binary ($fileLen bytes)")
        }

        return try {
            RandomAccessFile(file, "r").use { raf ->
                val header = ByteArray(64.coerceAtMost(fileLen.toInt()))
                raf.readFully(header)

                // Check ELF magic: 0x7F 'E' 'L' 'F'
                if (header[0] != 0x7F.toByte() ||
                    header[1] != 'E'.code.toByte() ||
                    header[2] != 'L'.code.toByte() ||
                    header[3] != 'F'.code.toByte()
                ) {
                    return ElfInfo(isValidElf = false, error = "Invalid ELF magic header in ${file.name}")
                }

                val elfClass = header[4].toInt() and 0xFF
                val is64Bit = when (elfClass) {
                    1 -> false
                    2 -> true
                    else -> return ElfInfo(isValidElf = false, error = "Unsupported ELF class: $elfClass")
                }
                if (is64Bit && fileLen < 64L) {
                    return ElfInfo(isValidElf = false, error = "Truncated ELF64 header in ${file.name}")
                }

                val dataEncoding = header[5].toInt() and 0xFF
                val isLittleEndian = when (dataEncoding) {
                    1 -> true
                    2 -> false
                    else -> return ElfInfo(isValidElf = false, error = "Unsupported ELF byte order: $dataEncoding")
                }

                val machine = readU16(header, 18, isLittleEndian)
                val abi = when (machine) {
                    EM_AARCH64 -> if (is64Bit) "arm64-v8a" else null
                    EM_ARM -> if (!is64Bit) "armeabi-v7a" else null
                    EM_X86_64 -> if (is64Bit) "x86_64" else null
                    EM_386 -> if (!is64Bit) "x86" else null
                    else -> null
                }

                val minAlign = readMinPtLoadAlignment(raf, header, is64Bit, isLittleEndian, fileLen)
                val aligned16k = minAlign >= PAGE_SIZE_16KB && (minAlign and (minAlign - 1L)) == 0L

                ElfInfo(
                    isValidElf = true,
                    is64Bit = is64Bit,
                    isLittleEndian = isLittleEndian,
                    machine = machine,
                    detectedAbi = abi,
                    minLoadAlign = minAlign,
                    is16KbAligned = aligned16k
                )
            }
        } catch (e: Exception) {
            ElfInfo(isValidElf = false, error = "Failed to inspect ELF header: ${e.message}")
        }
    }

    private fun readMinPtLoadAlignment(
        raf: RandomAccessFile,
        header: ByteArray,
        is64Bit: Boolean,
        le: Boolean,
        fileLen: Long
    ): Long {
        val phOff = if (is64Bit) readU64(header, 32, le) else readU32(header, 28, le)
        val phEntSize = readU16(header, if (is64Bit) 54 else 42, le)
        val phNum = readU16(header, if (is64Bit) 56 else 44, le)
        if (phOff <= 0L || phEntSize <= 0 || phNum <= 0 || phNum > 512) return 0L
        val minEnt = if (is64Bit) 56 else 32
        if (phEntSize < minEnt) return 0L
        if (phOff + phEntSize.toLong() * phNum.toLong() > fileLen) return 0L

        val entryBuf = ByteArray(phEntSize)
        var minAlign = Long.MAX_VALUE
        var foundLoad = false

        for (i in 0 until phNum) {
            raf.seek(phOff + i.toLong() * phEntSize.toLong())
            raf.readFully(entryBuf)
            val pType = readU32(entryBuf, 0, le).toInt()
            if (pType == PT_LOAD) {
                foundLoad = true
                val pAlign = if (is64Bit) readU64(entryBuf, 48, le) else readU32(entryBuf, 28, le)
                if (pAlign > 0L && pAlign < minAlign) {
                    minAlign = pAlign
                }
            }
        }
        return if (foundLoad && minAlign != Long.MAX_VALUE) minAlign else 0L
    }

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

    /**
     * Checks that [file] is a valid ELF binary compatible with [targetAbi].
     * Returns null when valid, or a descriptive error/warning message otherwise.
     */
    fun validateForAbi(file: File, targetAbi: String): String? {
        val info = inspect(file)
        if (!info.isValidElf) return info.error ?: "Invalid ELF file"
        val detected = info.detectedAbi
            ?: return "Unsupported ELF machine (${info.machine}) for $targetAbi"
        if (detected != targetAbi) {
            return "ABI mismatch: ${file.name} is compiled for $detected, not $targetAbi"
        }
        return null
    }
}
