package top.wsdx233.gadgeter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import top.wsdx233.gadgeter.patcher.ApkInspector
import top.wsdx233.gadgeter.patcher.ApkUniverseAnalyzer
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ApkUniverseAnalyzerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun shannonEntropy_distinguishesUniformAndDiverseBytes() {
        val zeros = ByteArray(1024) { 0 }
        assertEquals(0.0, ApkUniverseAnalyzer.shannonEntropy(zeros), 0.001)

        val fullRange = ByteArray(256) { it.toByte() }
        assertEquals(8.0, ApkUniverseAnalyzer.shannonEntropy(fullRange), 0.001)
    }

    @Test
    fun detectMagic_recognizesCommonAndroidHeaders() {
        assertEquals("ELF", ApkUniverseAnalyzer.detectMagic(byteArrayOf(0x7F, 0x45, 0x4C, 0x46), 4, "libfoo.so"))
        assertEquals("DEX", ApkUniverseAnalyzer.detectMagic(byteArrayOf(0x64, 0x65, 0x78, 0x0A), 4, "classes.dex"))
        assertEquals("AXML", ApkUniverseAnalyzer.detectMagic(byteArrayOf(0x03, 0x00, 0x08, 0x00), 4, "AndroidManifest.xml"))
        assertEquals("PNG", ApkUniverseAnalyzer.detectMagic(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47), 4, "icon.png"))
        assertEquals("JSON", ApkUniverseAnalyzer.detectMagic("{\"a\":1}".toByteArray(), 7, "cfg.json"))
    }

    @Test
    fun scanUniverseAndHexSlice_workZeroUnpackOnArchive() {
        val apk = tempFolder.newFile("sample.apk")
        val dexBytes = byteArrayOf(0x64, 0x65, 0x78, 0x0A, 0x30, 0x33, 0x35, 0x00) + ByteArray(200) { (it * 7).toByte() }
        ZipOutputStream(FileOutputStream(apk)).use { zos ->
            zos.putNextEntry(ZipEntry("AndroidManifest.xml"))
            zos.write(byteArrayOf(0x03, 0x00, 0x08, 0x00, 0x10, 0x00, 0x00, 0x00))
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("classes.dex"))
            zos.write(dexBytes)
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("assets/config.json"))
            zos.write("{\"mode\":\"demo\"}".toByteArray())
            zos.closeEntry()
        }

        val snapshot = ApkUniverseAnalyzer.scanUniverse(apk)
        assertEquals(3, snapshot.totalEntries)
        assertTrue(snapshot.dnaBands.isNotEmpty())
        assertTrue(snapshot.dnaBands.any { it.magicLabel == "DEX" })

        val slice = ApkUniverseAnalyzer.readHexSlice(apk, "classes.dex", offset = 0L, maxLength = 64)
        assertNotNull(slice)
        assertEquals("DEX", slice!!.magicLabel)
        assertEquals(4, slice.rows.size)
        assertTrue(slice.rows.first().hexBytes.startsWith("64 65 78 0A"))

        val midSlice = ApkUniverseAnalyzer.readHexSlice(apk, "classes.dex", offset = 32L, maxLength = 32)
        assertNotNull(midSlice)
        assertEquals("000020", midSlice!!.rows.first().offsetHex)
    }

    @Test
    fun buildConstellation_populatesRootComponentsAndDexNodes() {
        val apk = tempFolder.newFile("graph.apk")
        ZipOutputStream(FileOutputStream(apk)).use { zos ->
            zos.putNextEntry(ZipEntry("classes.dex"))
            zos.write(byteArrayOf(0x64, 0x65, 0x78, 0x0A, 0x30, 0x33, 0x35, 0x00))
            zos.closeEntry()
        }
        val report = ApkInspector.InspectionReport(
            file = apk,
            displayName = "TestApp",
            packageName = "com.example.test",
            versionName = "1.0",
            minSdkVersion = "24",
            targetSdkVersion = "36",
            fileSizeBytes = apk.length(),
            isBundleArchive = false,
            splitCount = 0,
            dexCount = 1,
            abis = emptyList(),
            signatureSchemes = emptyList(),
            isSignedValid = true,
            applicationClass = "com.example.test.App",
            launcherActivities = listOf("com.example.test.MainActivity"),
            candidateClasses = listOf("com.example.test.App"),
            detectedPackerHint = null
        )
        val scratch = tempFolder.newFolder("scratch")
        val graph = ApkUniverseAnalyzer.buildConstellation(apk, report, scratch)
        assertEquals(4, graph.nodes.size) // root + classes.dex + App + MainActivity
        assertEquals(3, graph.edges.size)
    }
}
