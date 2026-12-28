package top.wsdx233.gadgeter

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import top.wsdx233.gadgeter.patcher.DexPatcher
import top.wsdx233.gadgeter.patcher.ElfAnalyzer
import top.wsdx233.gadgeter.patcher.RawZipPassthrough
import top.wsdx233.gadgeter.patcher.TurboStreamingEngine
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

class TurboMaxAndElfTest {

    @Test
    fun rawPassthrough_preservesDeflatedBytesAndAlignsStoredAndOverlays() {
        val dir = Files.createTempDirectory("turbomax_test").toFile()
        try {
            val baseApk = File(dir, "base.apk")
            val overlayDir = File(dir, "overlay").apply { mkdirs() }
            val outApk = File(dir, "out.apk")

            val xmlPayload = ("<manifest>" + "A".repeat(4096) + "</manifest>").toByteArray(Charsets.UTF_8)
            val soPayload = ByteArray(1024) { (it * 31).toByte() }
            val strippedArm32So = ByteArray(512) { 0x5A }
            val newManifestPayload = "<manifest patched='true'/>".toByteArray(Charsets.UTF_8)

            // Create source APK with DEFLATED, STORED, old META-INF sig, and stripped ABI
            ZipOutputStream(FileOutputStream(baseApk)).use { zos ->
                zos.putNextEntry(ZipEntry("AndroidManifest.xml"))
                zos.write("<manifest old='true'/>".toByteArray())
                zos.closeEntry()

                zos.putNextEntry(ZipEntry("assets/big.xml"))
                zos.write(xmlPayload)
                zos.closeEntry()

                val crcSo = CRC32().apply { update(soPayload) }.value
                zos.putNextEntry(ZipEntry("lib/arm64-v8a/libgame.so").apply {
                    method = ZipEntry.STORED
                    size = soPayload.size.toLong()
                    compressedSize = soPayload.size.toLong()
                    crc = crcSo
                })
                zos.write(soPayload)
                zos.closeEntry()

                val crcArm = CRC32().apply { update(strippedArm32So) }.value
                zos.putNextEntry(ZipEntry("lib/armeabi-v7a/libold.so").apply {
                    method = ZipEntry.STORED
                    size = strippedArm32So.size.toLong()
                    compressedSize = strippedArm32So.size.toLong()
                    crc = crcArm
                })
                zos.write(strippedArm32So)
                zos.closeEntry()

                zos.putNextEntry(ZipEntry("META-INF/CERT.RSA"))
                zos.write(byteArrayOf(1, 2, 3, 4))
                zos.closeEntry()

                zos.putNextEntry(ZipEntry("assets/remove_me.bin"))
                zos.write(byteArrayOf(9, 8, 7))
                zos.closeEntry()
            }

            // Capture exact raw compressed bytes of assets/big.xml in source APK
            val srcCd = RawZipPassthrough.readCentralDirectory(baseApk)
            assertNotNull("Source CD should parse cleanly", srcCd)
            val srcBigXml = srcCd!!.first { it.name == "assets/big.xml" }
            val srcRawBytes = extractRawCompressedBytes(baseApk, srcBigXml)

            // Prepare overlay replacement
            File(overlayDir, "AndroidManifest.xml").writeBytes(newManifestPayload)
            File(overlayDir, "assets/injected.txt").apply { parentFile?.mkdirs() }.writeText("turbo-max")

            val stats = TurboStreamingEngine.repackStreaming(
                sourceApk = baseApk,
                overlayDir = overlayDir,
                outputApk = outApk,
                keepAbis = setOf("arm64-v8a"),
                deletedEntryPaths = setOf("assets/remove_me.bin")
            )

            assertTrue("Should use Turbo Max raw passthrough", stats.usedRawPassthrough)
            assertTrue("Raw passthrough count > 0", stats.rawPassthroughCount >= 2)
            assertTrue("Bytes saved from recompress > 0", stats.rawBytesSavedFromRecompress > 0L)
            assertEquals(2, stats.replacedOrAddedCount)
            assertTrue(stats.deletedOrStrippedCount >= 3) // CERT.RSA, libold.so, remove_me.bin

            // Verify output ZIP integrity, contents, and exact raw compressed bytes
            val outCd = RawZipPassthrough.readCentralDirectory(outApk)
            assertNotNull("Output CD should parse cleanly", outCd)
            val outBigXml = outCd!!.first { it.name == "assets/big.xml" }
            val outRawBytes = extractRawCompressedBytes(outApk, outBigXml)
            assertArrayEquals("Untouched DEFLATED bytes must be copied verbatim", srcRawBytes, outRawBytes)

            ZipFile(outApk).use { zf ->
                assertArrayEquals(xmlPayload, zf.getInputStream(zf.getEntry("assets/big.xml")).readBytes())
                assertArrayEquals(soPayload, zf.getInputStream(zf.getEntry("lib/arm64-v8a/libgame.so")).readBytes())
                assertArrayEquals(newManifestPayload, zf.getInputStream(zf.getEntry("AndroidManifest.xml")).readBytes())
                assertEquals("turbo-max", zf.getInputStream(zf.getEntry("assets/injected.txt")).bufferedReader().readText())
                assertEquals(null, zf.getEntry("META-INF/CERT.RSA"))
                assertEquals(null, zf.getEntry("lib/armeabi-v7a/libold.so"))
                assertEquals(null, zf.getEntry("assets/remove_me.bin"))
            }

            // Verify 16KB alignment of libgame.so data offset
            val outSo = outCd.first { it.name == "lib/arm64-v8a/libgame.so" }
            val soDataOffset = computeDataOffset(outApk, outSo)
            assertEquals("libgame.so must be 16KB aligned", 0L, soDataOffset % 16_384L)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun elfAnalyzer_parsesHeaderAlignmentDynamicDepsAndExportedSymbols() {
        val dir = Files.createTempDirectory("elf_analyzer_test").toFile()
        try {
            val soFile = File(dir, "libsample.so")
            soFile.writeBytes(
                buildRichSyntheticElf64(
                    soname = "libsample.so",
                    needed = listOf("libc.so", "liblog.so"),
                    exportedFuncs = listOf("JNI_OnLoad", "Java_com_demo_init"),
                    ptLoadAlign = 16_384L
                )
            )

            val report = ElfAnalyzer.analyze(soFile)
            assertTrue("Should be valid ELF: ${report.error}", report.isValidElf)
            assertTrue(report.is64Bit)
            assertTrue(report.isLittleEndian)
            assertEquals("arm64-v8a", report.detectedAbi)
            assertEquals("AArch64", report.machineName)
            assertTrue("Must detect 16KB alignment", report.is16KbAligned)
            assertEquals(16_384L, report.minLoadAlign)
            assertEquals("libsample.so", report.soname)
            assertEquals(listOf("libc.so", "liblog.so"), report.neededLibraries)
            assertEquals(2, report.totalExportedSymbols)
            assertTrue(report.exportedSymbols.any { it.name == "JNI_OnLoad" && it.type == "FUNC" && it.binding == "GLOBAL" })
            assertTrue(report.exportedSymbols.any { it.name == "Java_com_demo_init" })

            // Also verify APK wrapper listApkNativeLibs + analyzeApkNativeLib
            val apk = File(dir, "sample.apk")
            ZipOutputStream(FileOutputStream(apk)).use { zos ->
                zos.putNextEntry(ZipEntry("lib/arm64-v8a/libsample.so"))
                zos.write(soFile.readBytes())
                zos.closeEntry()
            }
            val libs = ElfAnalyzer.listApkNativeLibs(apk)
            assertEquals(1, libs.size)
            assertEquals("arm64-v8a", libs[0].abi)
            val fromApk = ElfAnalyzer.analyzeApkNativeLib(apk, libs[0].path, File(dir, "scratch"))
            assertTrue(fromApk.isValidElf)
            assertEquals("libsample.so", fromApk.soname)
            assertFalse(fromApk.sections.isEmpty())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun dexPatcher_indexCandidatesParallelMatchesEmptyGracefully() = runBlocking {
        val dir = Files.createTempDirectory("dex_parallel_empty").toFile()
        try {
            val res = DexPatcher.indexCandidatesParallel(dir, listOf("com.example.App"))
            assertTrue(res.orderedDexFiles.isEmpty())
            assertTrue(res.matchedCandidates.isEmpty())
            assertTrue(res.elapsedMs >= 1L)
        } finally {
            dir.deleteRecursively()
        }
    }

    private fun computeDataOffset(apk: File, entry: RawZipPassthrough.CentralEntry): Long {
        RandomAccessFile(apk, "r").use { raf ->
            val hdr = ByteArray(30)
            raf.seek(entry.localHeaderOffset)
            raf.readFully(hdr)
            val nameLen = (hdr[26].toInt() and 0xFF) or ((hdr[27].toInt() and 0xFF) shl 8)
            val extraLen = (hdr[28].toInt() and 0xFF) or ((hdr[29].toInt() and 0xFF) shl 8)
            return entry.localHeaderOffset + 30L + nameLen + extraLen
        }
    }

    private fun extractRawCompressedBytes(apk: File, entry: RawZipPassthrough.CentralEntry): ByteArray {
        val off = computeDataOffset(apk, entry)
        RandomAccessFile(apk, "r").use { raf ->
            val bytes = ByteArray(entry.compressedSize.toInt())
            raf.seek(off)
            raf.readFully(bytes)
            return bytes
        }
    }

    private fun buildRichSyntheticElf64(
        soname: String,
        needed: List<String>,
        exportedFuncs: List<String>,
        ptLoadAlign: Long
    ): ByteArray {
        val shStrBaos = ByteArrayOutputStream()
        fun addShStr(s: String): Int {
            val off = shStrBaos.size()
            shStrBaos.write(s.toByteArray(Charsets.UTF_8))
            shStrBaos.write(0)
            return off
        }
        val shNullName = addShStr("")
        val shDynStrName = addShStr(".dynstr")
        val shDynSymName = addShStr(".dynsym")
        val shDynamicName = addShStr(".dynamic")
        val shShStrTabName = addShStr(".shstrtab")
        val shStrTab = shStrBaos.toByteArray()

        val dynStrBaos = ByteArrayOutputStream()
        fun addDynStr(s: String): Int {
            val off = dynStrBaos.size()
            dynStrBaos.write(s.toByteArray(Charsets.UTF_8))
            dynStrBaos.write(0)
            return off
        }
        addDynStr("")
        val sonameOff = addDynStr(soname)
        val neededOffs = needed.map { addDynStr(it) }
        val symNameOffs = exportedFuncs.map { addDynStr(it) }
        val dynStrTab = dynStrBaos.toByteArray()

        // .dynsym: null symbol + exported global FUNC symbols (24 bytes each)
        val symCount = 1 + symNameOffs.size
        val dynSym = ByteBuffer.allocate(symCount * 24).order(ByteOrder.LITTLE_ENDIAN)
        // idx 0 is null
        for ((i, nameOff) in symNameOffs.withIndex()) {
            val base = (i + 1) * 24
            dynSym.putInt(base + 0, nameOff)
            dynSym.put(base + 4, ((1 shl 4) or 2).toByte()) // STB_GLOBAL | STT_FUNC
            dynSym.put(base + 5, 0)
            dynSym.putShort(base + 6, 1) // defined in non-zero section
            dynSym.putLong(base + 8, 0x1000L + i * 0x100L)
            dynSym.putLong(base + 16, 64L)
        }
        val dynSymBytes = dynSym.array()

        // .dynamic: DT_NEEDED entries, DT_SONAME, DT_NULL (16 bytes each)
        val dynCount = neededOffs.size + 2
        val dynamicBuf = ByteBuffer.allocate(dynCount * 16).order(ByteOrder.LITTLE_ENDIAN)
        var dIdx = 0
        for (nOff in neededOffs) {
            dynamicBuf.putLong(dIdx * 16, 1L) // DT_NEEDED
            dynamicBuf.putLong(dIdx * 16 + 8, nOff.toLong())
            dIdx++
        }
        dynamicBuf.putLong(dIdx * 16, 14L) // DT_SONAME
        dynamicBuf.putLong(dIdx * 16 + 8, sonameOff.toLong())
        dIdx++
        dynamicBuf.putLong(dIdx * 16, 0L) // DT_NULL
        dynamicBuf.putLong(dIdx * 16 + 8, 0L)
        val dynamicBytes = dynamicBuf.array()

        val ehSize = 64
        val phEntSize = 56
        val phCount = 1
        val shEntSize = 64
        val shCount = 5

        val phOff = ehSize
        val dynStrOff = phOff + phEntSize * phCount
        val dynSymOff = dynStrOff + dynStrTab.size
        val dynamicOff = dynSymOff + dynSymBytes.size
        val shStrOff = dynamicOff + dynamicBytes.size
        val shOff = shStrOff + shStrTab.size
        val totalSize = shOff + shEntSize * shCount

        val out = ByteBuffer.allocate(totalSize).order(ByteOrder.LITTLE_ENDIAN)
        // ELF header
        out.put(0, 0x7F); out.put(1, 'E'.code.toByte()); out.put(2, 'L'.code.toByte()); out.put(3, 'F'.code.toByte())
        out.put(4, 2) // ELF64
        out.put(5, 1) // Little endian
        out.put(6, 1) // EV_CURRENT
        out.putShort(16, 3) // ET_DYN
        out.putShort(18, 183) // EM_AARCH64
        out.putInt(20, 1) // EV_CURRENT
        out.putLong(24, 0x400L) // e_entry
        out.putLong(32, phOff.toLong())
        out.putLong(40, shOff.toLong())
        out.putShort(52, ehSize.toShort())
        out.putShort(54, phEntSize.toShort())
        out.putShort(56, phCount.toShort())
        out.putShort(58, shEntSize.toShort())
        out.putShort(60, shCount.toShort())
        out.putShort(62, 4) // .shstrtab index

        // Program header: PT_LOAD
        out.putInt(phOff + 0, 1) // PT_LOAD
        out.putInt(phOff + 4, 5) // PF_R | PF_X
        out.putLong(phOff + 8, 0L)
        out.putLong(phOff + 16, 0L)
        out.putLong(phOff + 24, 0L)
        out.putLong(phOff + 32, totalSize.toLong())
        out.putLong(phOff + 40, totalSize.toLong())
        out.putLong(phOff + 48, ptLoadAlign)

        // Section contents
        System.arraycopy(dynStrTab, 0, out.array(), dynStrOff, dynStrTab.size)
        System.arraycopy(dynSymBytes, 0, out.array(), dynSymOff, dynSymBytes.size)
        System.arraycopy(dynamicBytes, 0, out.array(), dynamicOff, dynamicBytes.size)
        System.arraycopy(shStrTab, 0, out.array(), shStrOff, shStrTab.size)

        fun writeSh(index: Int, name: Int, type: Int, off: Int, size: Int, link: Int, entSize: Int) {
            val base = shOff + index * shEntSize
            out.putInt(base + 0, name)
            out.putInt(base + 4, type)
            out.putLong(base + 24, off.toLong())
            out.putLong(base + 32, size.toLong())
            out.putInt(base + 40, link)
            out.putLong(base + 56, entSize.toLong())
        }
        writeSh(0, shNullName, 0, 0, 0, 0, 0)
        writeSh(1, shDynStrName, 3, dynStrOff, dynStrTab.size, 0, 0) // SHT_STRTAB
        writeSh(2, shDynSymName, 11, dynSymOff, dynSymBytes.size, 1, 24) // SHT_DYNSYM -> .dynstr
        writeSh(3, shDynamicName, 6, dynamicOff, dynamicBytes.size, 1, 16) // SHT_DYNAMIC -> .dynstr
        writeSh(4, shShStrTabName, 3, shStrOff, shStrTab.size, 0, 0) // SHT_STRTAB

        return out.array()
    }
}
