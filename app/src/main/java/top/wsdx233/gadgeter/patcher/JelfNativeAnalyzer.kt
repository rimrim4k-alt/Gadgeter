package top.wsdx233.gadgeter.patcher

import net.fornwall.jelf.ElfDynamicSection
import net.fornwall.jelf.ElfFile
import net.fornwall.jelf.ElfSegment
import net.fornwall.jelf.ElfSymbol
import java.io.File
import java.util.Locale
import java.util.zip.ZipFile

/**
 * Powered by JELF (pure-JVM ELF parser, zero NDK required).
 * Reads .so shared libraries directly from APK ZIP streams to inspect architecture,
 * 16KB page-alignment readiness (Android 15/16), PT_LOAD segments, DT_NEEDED links,
 * and exported dynamic symbols.
 */
object JelfNativeAnalyzer {

    const val PAGE_SIZE_16KB = 16_384L

    data class NativeLibEntry(
        val entryPath: String,
        val abi: String,
        val fileName: String,
        val compressedBytes: Long,
        val sizeBytes: Long
    )

    data class LoadSegmentInfo(
        val flags: String,
        val vAddrHex: String,
        val offsetHex: String,
        val memSizeBytes: Long,
        val alignBytes: Long,
        val is16KbAligned: Boolean
    )

    data class ExportedSymbolInfo(
        val name: String,
        val typeLabel: String,
        val bindingLabel: String,
        val addressHex: String,
        val sizeBytes: Long
    )

    data class NativeLibReport(
        val entryPath: String,
        val fileName: String,
        val abi: String,
        val sizeBytes: Long,
        val archLabel: String,
        val classLabel: String,
        val endianLabel: String,
        val typeLabel: String,
        val entryPointHex: String,
        val isPie: Boolean,
        val is16KbAligned: Boolean,
        val minLoadAlignBytes: Long,
        val runPath: String?,
        val neededLibraries: List<String>,
        val loadSegments: List<LoadSegmentInfo>,
        val totalSymbols: Int,
        val exportedSymbols: List<ExportedSymbolInfo>
    )

    private const val MAX_NATIVE_READ_BYTES = 32L * 1024L * 1024L
    private const val MAX_EXPORTED_SYMBOLS = 200

    fun listNativeLibs(apkFile: File): List<NativeLibEntry> {
        return runCatching {
            ZipFile(apkFile).use { zip ->
                val list = ArrayList<NativeLibEntry>()
                val en = zip.entries()
                while (en.hasMoreElements()) {
                    val entry = en.nextElement()
                    val name = entry.name
                    if (name.startsWith("lib/") && name.endsWith(".so", ignoreCase = true) && !entry.isDirectory) {
                        val parts = name.split('/')
                        val abi = parts.getOrNull(1).orEmpty()
                        val fileName = parts.lastOrNull() ?: name
                        list.add(
                            NativeLibEntry(
                                entryPath = name,
                                abi = abi,
                                fileName = fileName,
                                compressedBytes = entry.compressedSize.coerceAtLeast(0L),
                                sizeBytes = entry.size.coerceAtLeast(0L)
                            )
                        )
                    }
                }
                list.sortWith(
                    compareBy<NativeLibEntry> { abiPriority(it.abi) }
                        .thenByDescending { it.sizeBytes }
                        .thenBy { it.fileName }
                )
                list
            }
        }.getOrDefault(emptyList())
    }

    fun inspectNativeLib(apkFile: File, entryPath: String): NativeLibReport? {
        return runCatching {
            ZipFile(apkFile).use { zip ->
                val entry = zip.getEntry(entryPath) ?: return null
                if (entry.size > MAX_NATIVE_READ_BYTES) return null
                val bytes = zip.getInputStream(entry).use { it.readBytes() }
                parseElfBytes(bytes, entryPath)
            }
        }.getOrNull()
    }

    fun parseElfBytes(bytes: ByteArray, entryPath: String): NativeLibReport? {
        return runCatching {
            val elf = ElfFile.from(bytes)
            val parts = entryPath.split('/')
            val abi = if (parts.size >= 3 && parts[0] == "lib") parts[1] else machineToAbiHint(elf.e_machine.toInt())
            val fileName = parts.lastOrNull() ?: entryPath

            val loadSegs = elf.segmentsOfType(ElfSegment.PT_LOAD).orEmpty().map { seg ->
                val flags = buildString {
                    append(if (seg.isReadable) 'R' else '-')
                    append(if (seg.isWriteable) 'W' else '-')
                    append(if (seg.isExecutable) 'X' else '-')
                }
                LoadSegmentInfo(
                    flags = flags,
                    vAddrHex = String.format(Locale.US, "0x%x", seg.p_vaddr),
                    offsetHex = String.format(Locale.US, "0x%x", seg.p_offset),
                    memSizeBytes = seg.p_memsz,
                    alignBytes = seg.p_align,
                    is16KbAligned = isAlignment16KbReady(seg.p_align)
                )
            }

            val minAlign = loadSegs.minOfOrNull { it.alignBytes } ?: 0L
            val all16Kb = loadSegs.isNotEmpty() && loadSegs.all { it.is16KbAligned }

            val dyn = runCatching { elf.dynamicSection }.getOrNull()
            val needed = runCatching { dyn?.neededLibraries.orEmpty() }.getOrDefault(emptyList())
            val runPath = runCatching { dyn?.runPath }.getOrNull()?.takeIf { it.isNotBlank() }
            val isPie = runCatching {
                val f1 = dyn?.flags1 ?: 0L
                (f1 and ElfDynamicSection.DF_1_PIE.toLong()) != 0L || elf.e_type.toInt() == ElfFile.ET_DYN
            }.getOrDefault(false)

            val dynSymTable = runCatching { elf.dynamicSymbolTableSection }.getOrNull()
            val rawSymbols = dynSymTable?.symbols.orEmpty()
            val exported = ArrayList<ExportedSymbolInfo>(MAX_EXPORTED_SYMBOLS)
            var totalExported = 0

            for (sym in rawSymbols) {
                val binding = sym.binding
                val isGlobalOrWeak = binding == ElfSymbol.BINDING_GLOBAL || binding == ElfSymbol.BINDING_WEAK
                if (!isGlobalOrWeak || sym.st_shndx.toInt() == 0) continue
                val name = runCatching { sym.name }.getOrNull().orEmpty()
                if (name.isBlank()) continue
                totalExported++
                if (exported.size < MAX_EXPORTED_SYMBOLS) {
                    val typeLabel = when (sym.type) {
                        ElfSymbol.STT_FUNC.toInt() -> "FUNC"
                        ElfSymbol.STT_OBJECT.toInt() -> "OBJ"
                        ElfSymbol.STT_TLS.toInt() -> "TLS"
                        ElfSymbol.STT_COMMON.toInt() -> "CMN"
                        else -> "SYM"
                    }
                    val bindLabel = if (binding == ElfSymbol.BINDING_WEAK) "WEAK" else "GLOBAL"
                    exported.add(
                        ExportedSymbolInfo(
                            name = name,
                            typeLabel = typeLabel,
                            bindingLabel = bindLabel,
                            addressHex = String.format(Locale.US, "0x%x", sym.st_value),
                            sizeBytes = sym.st_size
                        )
                    )
                }
            }

            exported.sortWith(
                compareBy<ExportedSymbolInfo> { if (it.typeLabel == "FUNC") 0 else 1 }
                    .thenBy { it.name }
            )

            NativeLibReport(
                entryPath = entryPath,
                fileName = fileName,
                abi = abi,
                sizeBytes = bytes.size.toLong(),
                archLabel = machineToLabel(elf.e_machine.toInt()),
                classLabel = if (elf.ei_class == ElfFile.CLASS_64) "64-bit" else "32-bit",
                endianLabel = if (elf.ei_data == ElfFile.DATA_LSB) "LE" else "BE",
                typeLabel = elfTypeToLabel(elf.e_type.toInt()),
                entryPointHex = String.format(Locale.US, "0x%x", elf.e_entry),
                isPie = isPie,
                is16KbAligned = all16Kb,
                minLoadAlignBytes = minAlign,
                runPath = runPath,
                neededLibraries = needed,
                loadSegments = loadSegs,
                totalSymbols = totalExported,
                exportedSymbols = exported
            )
        }.getOrNull()
    }

    fun isAlignment16KbReady(alignBytes: Long): Boolean {
        return alignBytes >= PAGE_SIZE_16KB && (alignBytes % PAGE_SIZE_16KB) == 0L
    }

    fun formatAlignLabel(alignBytes: Long): String = when {
        alignBytes <= 0L -> "0 B"
        alignBytes % 1024L == 0L -> "${alignBytes / 1024L} KB"
        else -> "$alignBytes B"
    }

    private fun abiPriority(abi: String): Int = when (abi) {
        "arm64-v8a" -> 0
        "x86_64" -> 1
        "armeabi-v7a" -> 2
        "x86" -> 3
        else -> 4
    }

    private fun machineToLabel(machine: Int): String = when (machine) {
        183 -> "AArch64"
        40 -> "ARM"
        62 -> "x86-64"
        3 -> "x86"
        243 -> "RISC-V"
        8 -> "MIPS"
        else -> "EM_$machine"
    }

    private fun machineToAbiHint(machine: Int): String = when (machine) {
        183 -> "arm64-v8a"
        40 -> "armeabi-v7a"
        62 -> "x86_64"
        3 -> "x86"
        243 -> "riscv64"
        else -> "unknown"
    }

    private fun elfTypeToLabel(type: Int): String = when (type) {
        ElfFile.ET_DYN -> "ET_DYN (.so)"
        ElfFile.ET_EXEC -> "ET_EXEC"
        ElfFile.ET_REL -> "ET_REL"
        ElfFile.ET_CORE -> "ET_CORE"
        else -> "ET_$type"
    }
}
