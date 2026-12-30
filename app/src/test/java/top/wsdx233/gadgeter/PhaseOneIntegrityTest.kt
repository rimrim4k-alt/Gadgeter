package top.wsdx233.gadgeter

import com.android.tools.smali.dexlib2.Opcode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import top.wsdx233.gadgeter.patcher.ApkIntegrityVerifier
import top.wsdx233.gadgeter.patcher.DexDirectInjector
import java.io.File
import java.io.FileOutputStream
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class PhaseOneIntegrityTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun dexMagic_validatesStandardVersions() {
        assertTrue(ApkIntegrityVerifier.hasValidDexMagic("dex\n035\u0000".toByteArray(Charsets.US_ASCII)))
        assertTrue(ApkIntegrityVerifier.hasValidDexMagic("dex\n039\u0000".toByteArray(Charsets.US_ASCII)))
        assertTrue(ApkIntegrityVerifier.hasValidDexMagic("dex\n040\u0000".toByteArray(Charsets.US_ASCII)))
        assertFalse(ApkIntegrityVerifier.hasValidDexMagic("bad\n035\u0000".toByteArray(Charsets.US_ASCII)))
        assertFalse(ApkIntegrityVerifier.hasValidDexMagic("dex\n".toByteArray(Charsets.US_ASCII)))
    }

    @Test
    fun dexDirectInjector_switchesToJumboNearLimit() {
        assertEquals(Opcode.CONST_STRING, DexDirectInjector.selectConstStringOpcode(12_000))
        assertEquals(Opcode.CONST_STRING, DexDirectInjector.selectConstStringOpcode(64_999))
        assertEquals(Opcode.CONST_STRING_JUMBO, DexDirectInjector.selectConstStringOpcode(65_000))
        assertEquals(Opcode.CONST_STRING_JUMBO, DexDirectInjector.selectConstStringOpcode(80_000))
    }

    @Test
    fun elfNeededCheck_allowsSystemAndBundledLibsAndFlagsMissing() {
        val missing = ApkIntegrityVerifier.findMissingNeededDependencies(
            neededLibraries = listOf("libc.so", "libdl.so", "liblog.so", "libunity.so", "libcustom_missing.so"),
            bundledAbiLibNames = listOf("lib/arm64-v8a/libunity.so", "libil2cpp.so")
        )
        assertEquals(listOf("libcustom_missing.so"), missing)
    }

    @Test
    fun verifyApk_passesValidStoredAlignedArchive() {
        val apk = tempFolder.newFile("valid.apk")
        val validDex = ByteArray(128).also {
            "dex\n035\u0000".toByteArray(Charsets.US_ASCII).copyInto(it, 0)
        }
        val manifest = ByteArray(64) { 0x03 }
        val arsc = ByteArray(32) { 0x02 }
        val soBytes = ByteArray(256) { 0x7F }

        writeZipWithStoredAlignment(
            apk,
            listOf(
                Triple("AndroidManifest.xml", manifest, false),
                Triple("classes.dex", validDex, false),
                Triple("resources.arsc", arsc, true),
                Triple("lib/arm64-v8a/libfrida-gadget.so", soBytes, true)
            )
        )

        val report = ApkIntegrityVerifier.verifyApk(apk, expectedLibFileName = "libfrida-gadget.so")
        assertTrue("Expected valid APK, errors=${report.errors}", report.isValid)
        assertEquals(1, report.dexCount)
        assertEquals(1, report.nativeLibCount)
        assertEquals(listOf("arm64-v8a"), report.abisFound)
        assertEquals(1, report.aligned16KbLibs)
    }

    @Test
    fun verifyApk_flagsCorruptDexMagicAndMissingManifest() {
        val apk = tempFolder.newFile("corrupt.apk")
        writeZipWithStoredAlignment(
            apk,
            listOf(
                Triple("classes.dex", ByteArray(128) { 0x11 }, false)
            )
        )

        val report = ApkIntegrityVerifier.verifyApk(apk)
        assertFalse(report.isValid)
        assertTrue(report.errors.any { it.contains("AndroidManifest.xml") })
        assertTrue(report.errors.any { it.contains("DEX header magic") })
    }

    private fun writeZipWithStoredAlignment(
        out: File,
        entries: List<Triple<String, ByteArray, Boolean>>
    ) {
        val fos = FileOutputStream(out)
        var written = 0L
        val counting = object : java.io.FilterOutputStream(fos) {
            override fun write(b: Int) {
                super.write(b)
                written++
            }
            override fun write(b: ByteArray, off: Int, len: Int) {
                out.let { this.out.write(b, off, len) }
                written += len
            }
        }
        ZipOutputStream(counting).use { zos ->
            for ((name, bytes, storeAligned) in entries) {
                val entry = ZipEntry(name)
                if (storeAligned) {
                    val crc = CRC32().apply { update(bytes) }.value
                    entry.method = ZipEntry.STORED
                    entry.size = bytes.size.toLong()
                    entry.compressedSize = bytes.size.toLong()
                    entry.crc = crc
                    zos.flush()
                    val align = if (name.endsWith(".so")) 16_384 else 4
                    val unaligned = written + 30L + name.toByteArray(Charsets.UTF_8).size
                    val rem = (unaligned % align).toInt()
                    if (rem != 0) {
                        var pad = align - rem
                        if (pad < 4) pad += align
                        val extra = ByteArray(pad)
                        extra[0] = 0x35.toByte()
                        extra[1] = 0xD9.toByte()
                        val payload = pad - 4
                        extra[2] = (payload and 0xFF).toByte()
                        extra[3] = ((payload ushr 8) and 0xFF).toByte()
                        entry.extra = extra
                    }
                }
                zos.putNextEntry(entry)
                zos.write(bytes)
                zos.closeEntry()
            }
        }
    }
}
