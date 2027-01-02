package top.wsdx233.gadgeter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import top.wsdx233.gadgeter.patcher.ArscResourceStudioEngine
import com.reandroid.arsc.chunk.TableBlock
import com.reandroid.arsc.chunk.xml.ResXmlDocument
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ArscStudioTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun formatTypeBadgeLabel_formatsCorrectly() {
        assertEquals("string (42)", ArscResourceStudioEngine.formatTypeBadgeLabel("string", 42))
    }

    @Test
    fun arscEngine_decodesGeneratedBinaryManifestAndTableBlock() {
        val doc = ResXmlDocument()
        val root = doc.getOrCreateElement("manifest")
        root.getOrCreateAttribute("package", 0).setValueAsString("com.example.studio")
        root.newElement("application")
        doc.refresh()

        val table = TableBlock()
        val pkg = table.newPackage(0x7f, "com.example.studio")
        val strEntry = pkg.getOrCreate("", "string", "app_name")
        strEntry.setValueAsString("StudioDemo")
        val colorEntry = pkg.getOrCreate("", "color", "accent")
        colorEntry.setValueAsRaw(com.reandroid.arsc.value.ValueType.COLOR_ARGB8, 0xFF10B981.toInt())
        table.refresh()

        val apk = tempFolder.newFile("arsc_demo.apk")
        ZipOutputStream(FileOutputStream(apk)).use { zos ->
            zos.putNextEntry(ZipEntry("AndroidManifest.xml"))
            zos.write(doc.bytes)
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("resources.arsc"))
            zos.write(table.bytes)
            zos.closeEntry()
        }

        val snap = ArscResourceStudioEngine.scanResources(apk)
        assertNotNull(snap)
        assertEquals("com.example.studio", snap!!.packageName)
        assertTrue(snap.totalEntries >= 2)
        assertTrue(snap.items.any { it.name == "app_name" && it.valuePreview == "StudioDemo" })
        assertTrue(snap.items.any { it.name == "accent" && it.colorArgb == 0xFF10B981.toInt() })

        val xml = ArscResourceStudioEngine.decodeBinaryXml(apk, "AndroidManifest.xml")
        assertNotNull(xml)
        assertTrue(xml!!.contains("com.example.studio"))
        assertTrue(xml.contains("<application"))
    }
}
