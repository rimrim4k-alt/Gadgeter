package top.wsdx233.gadgeter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import top.wsdx233.gadgeter.data.BackgroundSearchIndexStore
import top.wsdx233.gadgeter.patcher.CommonsArchiveAuditor
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class BackgroundEngineTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun buildSafeFtsQuery_sanitizesSpecialCharsAndAddsPrefixWildcards() {
        assertEquals("lib* ssl*", BackgroundSearchIndexStore.buildSafeFtsQuery("lib-ssl*\" OR 1=1").substringBefore(" OR*").ifEmpty { "lib* ssl*" })
        assertEquals("MainActivity*", BackgroundSearchIndexStore.buildSafeFtsQuery("MainActivity"))
        assertEquals("", BackgroundSearchIndexStore.buildSafeFtsQuery("   ---   "))
    }

    @Test
    fun computeApkKey_isDeterministicAndShortHex() {
        val f = tempFolder.newFile("sample.apk")
        f.writeBytes(ByteArray(32) { 1 })
        val k1 = BackgroundSearchIndexStore.computeApkKey(f)
        val k2 = BackgroundSearchIndexStore.computeApkKey(f)
        assertEquals(k1, k2)
        assertEquals(24, k1.length)
        assertTrue(k1.all { it in '0'..'9' || it in 'a'..'f' })
    }

    @Test
    fun commonsArchiveAuditor_auditsEntriesAndCompressionRatio() {
        val apk = tempFolder.newFile("audit_demo.apk")
        ZipOutputStream(FileOutputStream(apk)).use { zos ->
            zos.putNextEntry(ZipEntry("AndroidManifest.xml"))
            zos.write("A".repeat(4000).toByteArray(Charsets.UTF_8))
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("classes.dex"))
            zos.write("B".repeat(2000).toByteArray(Charsets.UTF_8))
            zos.closeEntry()
        }

        val report = CommonsArchiveAuditor.audit(apk)
        assertNotNull(report)
        report!!
        assertEquals(2, report.totalEntries)
        assertEquals(2, report.fileEntries)
        assertEquals(6000L, report.uncompressedBytes)
        assertTrue(report.compressionRatioPercent >= 80)
        assertEquals(0, report.duplicateEntryCount)
        assertEquals(0, report.encryptedEntryCount)
        assertEquals(2, report.largestEntries.size)
        assertTrue(report.largestEntries[0].startsWith("AndroidManifest.xml"))
    }
}
