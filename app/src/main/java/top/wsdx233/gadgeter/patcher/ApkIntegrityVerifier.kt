package top.wsdx233.gadgeter.patcher

import java.io.File
import java.io.RandomAccessFile
import java.util.Locale
import java.util.zip.ZipFile

/**
 * Pure-Kotlin Post-Build APK Integrity Verifier (Phase 1).
 *
 * Audits a repacked APK's Central Directory and Local File Headers (without inflating
 * huge payloads) before signing and installation:
 * - Zero duplicate entry names
 * - Valid AndroidManifest.xml and classes*.dex magic headers
 * - resources.arsc stored uncompressed & 4-byte aligned
 * - Every lib/<abi>/<name>.so stored uncompressed & 4B / 16KB aligned
 * - Every ABI folder contains the injected native library
 * - DT_NEEDED dependency check helper for read-only ELF diagnostics
 */
object ApkIntegrityVerifier {

    private const val LFH_SIG = 0x04034B50
    private const val LFH_SIZE = 30
    private const val METHOD_STORED = 0
    private const val ALIGN_4B = 4L
    private const val ALIGN_16KB = 16_384L

    val ANDROID_SYSTEM_LIBS: Set<String> = setOf(
        "libc.so",
        "libm.so",
        "libdl.so",
        "liblog.so",
        "libz.so",
        "libandroid.so",
        "libEGL.so",
        "libGLESv1_CM.so",
        "libGLESv2.so",
        "libGLESv3.so",
        "libjnigraphics.so",
        "libOpenSLES.so",
        "libOpenMAXAL.so",
        "libmediandk.so",
        "libcamera2ndk.so",
        "libnativewindow.so",
        "libvulkan.so",
        "libaaudio.so",
        "libneuralnetworks.so",
        "libbinder_ndk.so",
        "libstdc++.so",
        "libicuuc.so",
        "libicui18n.so",
        "libart.so",
        "libnativehelper.so",
        "libsync.so"
    )

    data class IntegrityReport(
        val isValid: Boolean,
        val totalEntries: Int,
        val dexCount: Int,
        val nativeLibCount: Int,
        val abisFound: List<String>,
        val aligned16KbLibs: Int,
        val unaligned16KbLibs: Int,
        val errors: List<String>,
        val warnings: List<String>
    ) {
        val summaryLine: String
            get() = buildString {
                append(if (isValid) "Integrity OK" else "Integrity FAILED")
                append(": $totalEntries entries, $dexCount DEX, $nativeLibCount .so")
                if (abisFound.isNotEmpty()) append(" [${abisFound.joinToString(",")}]")
                if (nativeLibCount > 0) append(" (16KB-aligned=$aligned16KbLibs/$nativeLibCount)")
                if (warnings.isNotEmpty()) append(", ${warnings.size} warning(s)")
                if (errors.isNotEmpty()) append(", ${errors.size} error(s)")
            }
    }

    /**
     * Checks an ELF library's `DT_NEEDED` entries against standard Android NDK system libraries
     * and the `.so` filenames bundled in the APK for the same ABI.
     */
    fun findMissingNeededDependencies(
        neededLibraries: Collection<String>,
        bundledAbiLibNames: Collection<String>
    ): List<String> {
        if (neededLibraries.isEmpty()) return emptyList()
        val systemLower = ANDROID_SYSTEM_LIBS.map { it.lowercase(Locale.US) }.toSet()
        val bundledLower = bundledAbiLibNames
            .map { it.substringAfterLast('/').lowercase(Locale.US) }
            .toSet()
        return neededLibraries
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .filter { dep ->
                val lower = dep.lowercase(Locale.US)
                lower !in systemLower && lower !in bundledLower
            }
    }

    /**
     * Performs zero-inflate structural & alignment verification of [apkFile].
     */
    fun verifyApk(
        apkFile: File,
        expectedLibFileName: String? = null,
        check16KbAlignment: Boolean = true
    ): IntegrityReport {
        if (!apkFile.exists() || !apkFile.isFile || apkFile.length() == 0L) {
            return IntegrityReport(
                isValid = false,
                totalEntries = 0,
                dexCount = 0,
                nativeLibCount = 0,
                abisFound = emptyList(),
                aligned16KbLibs = 0,
                unaligned16KbLibs = 0,
                errors = listOf("Output APK does not exist or is empty."),
                warnings = emptyList()
            )
        }

        val errors = mutableListOf<String>()
        val warnings = mutableListOf<String>()
        val seenNames = HashSet<String>(1024)
        val duplicates = LinkedHashSet<String>()
        val abis = LinkedHashSet<String>()
        val abiLibs = LinkedHashMap<String, MutableSet<String>>()
        val dexEntries = mutableListOf<String>()
        var hasManifest = false
        var manifestEmpty = false
        var nativeLibCount = 0
        var aligned16KbLibs = 0
        var unaligned16KbLibs = 0

        val cdEntries = RawZipPassthrough.readCentralDirectory(apkFile)
        if (cdEntries != null) {
            RandomAccessFile(apkFile, "r").use { raf ->
                val lfh = ByteArray(LFH_SIZE)
                val fileLen = apkFile.length()

                for (entry in cdEntries) {
                    val name = entry.name
                    if (!seenNames.add(name)) {
                        duplicates.add(name)
                    }
                    if (name == "AndroidManifest.xml") {
                        hasManifest = true
                        manifestEmpty = entry.uncompressedSize <= 0L
                    }
                    if (!name.contains('/') && name.startsWith("classes") && name.endsWith(".dex")) {
                        dexEntries.add(name)
                        if (entry.uncompressedSize < 112L) {
                            errors.add("DEX entry $name is truncated (${entry.uncompressedSize} bytes).")
                        }
                    }

                    val isSo = name.startsWith("lib/") && name.endsWith(".so", ignoreCase = true)
                    val isArsc = name.equals("resources.arsc", ignoreCase = true)
                    if (isSo) {
                        nativeLibCount++
                        val parts = name.split('/')
                        if (parts.size == 3 && parts[1].isNotBlank()) {
                            abis.add(parts[1])
                            abiLibs.getOrPut(parts[1]) { HashSet() }.add(parts[2])
                        }
                    }

                    if (isSo || isArsc) {
                        if (entry.method != METHOD_STORED) {
                            if (isArsc) {
                                errors.add("resources.arsc is compressed (must be STORED for Android R+).")
                            } else {
                                warnings.add("$name is compressed (expected STORED for direct mapping).")
                            }
                        } else if (entry.localHeaderOffset + LFH_SIZE <= fileLen) {
                            raf.seek(entry.localHeaderOffset)
                            raf.readFully(lfh)
                            if (readI32LE(lfh, 0) != LFH_SIG) {
                                errors.add("Invalid local header signature for $name.")
                            } else {
                                val nameLen = readU16LE(lfh, 26)
                                val extraLen = readU16LE(lfh, 28)
                                val dataOffset = entry.localHeaderOffset + LFH_SIZE + nameLen + extraLen
                                if (isArsc && (dataOffset % ALIGN_4B) != 0L) {
                                    errors.add("resources.arsc data offset ($dataOffset) is not 4-byte aligned.")
                                }
                                if (isSo) {
                                    if ((dataOffset % ALIGN_4B) != 0L) {
                                        errors.add("$name data offset ($dataOffset) is not 4-byte aligned.")
                                    }
                                    if (check16KbAlignment) {
                                        if ((dataOffset % ALIGN_16KB) == 0L) {
                                            aligned16KbLibs++
                                        } else {
                                            unaligned16KbLibs++
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } else {
            // Fallback for ZIP64 / non-standard archives via ZipFile
            runCatching {
                ZipFile(apkFile).use { zip ->
                    val en = zip.entries()
                    while (en.hasMoreElements()) {
                        val entry = en.nextElement()
                        if (entry.isDirectory) continue
                        val name = entry.name.replace('\\', '/')
                        if (!seenNames.add(name)) duplicates.add(name)
                        if (name == "AndroidManifest.xml") {
                            hasManifest = true
                            manifestEmpty = entry.size == 0L
                        }
                        if (!name.contains('/') && name.startsWith("classes") && name.endsWith(".dex")) {
                            dexEntries.add(name)
                        }
                        if (name.startsWith("lib/") && name.endsWith(".so", ignoreCase = true)) {
                            nativeLibCount++
                            val parts = name.split('/')
                            if (parts.size == 3 && parts[1].isNotBlank()) {
                                abis.add(parts[1])
                                abiLibs.getOrPut(parts[1]) { HashSet() }.add(parts[2])
                            }
                        }
                    }
                }
                warnings.add("Archive skipped raw offset audit (ZIP64 or non-standard header).")
            }.onFailure { t ->
                errors.add("Failed to read output APK archive: ${t.message}")
            }
        }

        if (duplicates.isNotEmpty()) {
            val sample = duplicates.take(5).joinToString(", ")
            errors.add("Duplicate ZIP entries detected (${duplicates.size}): $sample")
        }
        if (!hasManifest) {
            errors.add("AndroidManifest.xml is missing from output APK.")
        } else if (manifestEmpty) {
            errors.add("AndroidManifest.xml is empty (0 bytes).")
        }
        if (dexEntries.isEmpty()) {
            errors.add("No classes*.dex files found in output APK.")
        } else {
            // Verify DEX magic on classes.dex via tiny 8-byte header read
            runCatching {
                ZipFile(apkFile).use { zip ->
                    for (dexName in dexEntries.take(8)) {
                        val entry = zip.getEntry(dexName) ?: continue
                        val header = ByteArray(8)
                        val read = zip.getInputStream(entry).use { it.read(header) }
                        if (read < 8 || !hasValidDexMagic(header)) {
                            errors.add("$dexName has an invalid DEX header magic.")
                        }
                    }
                }
            }.onFailure { t ->
                warnings.add("Could not inspect DEX magic headers: ${t.message}")
            }
        }

        if (!expectedLibFileName.isNullOrBlank() && abis.isNotEmpty()) {
            val missingInAbis = abis.filter { abi ->
                val files = abiLibs[abi].orEmpty()
                files.none { it.equals(expectedLibFileName, ignoreCase = true) }
            }
            if (missingInAbis.isNotEmpty()) {
                warnings.add(
                    "$expectedLibFileName is missing in ABI folder(s): [${missingInAbis.joinToString(", ")}]."
                )
            }
        }

        if (check16KbAlignment && unaligned16KbLibs > 0) {
            warnings.add("$unaligned16KbLibs native lib(s) are not 16 KB ZIP-aligned (may warn on Android 15/16 16KB devices).")
        }

        return IntegrityReport(
            isValid = errors.isEmpty(),
            totalEntries = seenNames.size,
            dexCount = dexEntries.size,
            nativeLibCount = nativeLibCount,
            abisFound = abis.sorted(),
            aligned16KbLibs = aligned16KbLibs,
            unaligned16KbLibs = unaligned16KbLibs,
            errors = errors,
            warnings = warnings
        )
    }

    /**
     * Checks the standard Android DEX file magic (`dex\n03X\0`).
     */
    fun hasValidDexMagic(header: ByteArray): Boolean {
        if (header.size < 8) return false
        return header[0] == 'd'.code.toByte() &&
            header[1] == 'e'.code.toByte() &&
            header[2] == 'x'.code.toByte() &&
            header[3] == '\n'.code.toByte() &&
            header[4] == '0'.code.toByte() &&
            header[5] in '3'.code.toByte()..'4'.code.toByte() &&
            header[6] in '0'.code.toByte()..'9'.code.toByte() &&
            header[7] == 0.toByte()
    }

    private fun readU16LE(b: ByteArray, off: Int): Int =
        (b[off].toInt() and 0xFF) or ((b[off + 1].toInt() and 0xFF) shl 8)

    private fun readI32LE(b: ByteArray, off: Int): Int =
        (b[off].toInt() and 0xFF) or
            ((b[off + 1].toInt() and 0xFF) shl 8) or
            ((b[off + 2].toInt() and 0xFF) shl 16) or
            ((b[off + 3].toInt() and 0xFF) shl 24)
}
