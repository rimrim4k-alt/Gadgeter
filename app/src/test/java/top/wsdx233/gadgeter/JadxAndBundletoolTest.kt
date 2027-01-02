package top.wsdx233.gadgeter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import top.wsdx233.gadgeter.patcher.BundletoolInspectorEngine
import top.wsdx233.gadgeter.patcher.BundletoolInspectorEngine.PackageFormat
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class JadxAndBundletoolTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun detectFormat_identifiesApkAabAndSplitArchive() {
        assertEquals(
            PackageFormat.AAB,
            BundletoolInspectorEngine.detectFormatByEntries(listOf("BundleConfig.pb", "base/manifest/AndroidManifest.xml"), "app.aab")
        )
        assertEquals(
            PackageFormat.SPLIT_ARCHIVE,
            BundletoolInspectorEngine.detectFormatByEntries(listOf("base.apk", "split_config.arm64_v8a.apk"), "bundle.apks")
        )
        assertEquals(
            PackageFormat.APK,
            BundletoolInspectorEngine.detectFormatByEntries(listOf("AndroidManifest.xml", "classes.dex"), "app.apk")
        )
    }

    @Test
    fun abiCompatibility_matchesOrAllowsUniversal() {
        assertTrue(BundletoolInspectorEngine.isAbiSetCompatible(emptyList(), listOf("arm64-v8a")))
        assertTrue(BundletoolInspectorEngine.isAbiSetCompatible(listOf("arm64-v8a", "armeabi-v7a"), listOf("arm64-v8a")))
        assertFalse(BundletoolInspectorEngine.isAbiSetCompatible(listOf("x86_64"), listOf("arm64-v8a")))
    }

    @Test
    fun inspect_reportsAbiCompatibilityFromApkEntries() {
        val apk = tempFolder.newFile("abi_test.apk")
        ZipOutputStream(FileOutputStream(apk)).use { zos ->
            zos.putNextEntry(ZipEntry("AndroidManifest.xml"))
            zos.write(ByteArray(8))
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("lib/arm64-v8a/libdemo.so"))
            zos.write(ByteArray(8))
            zos.closeEntry()
        }

        val okSummary = BundletoolInspectorEngine.inspect(apk, fallbackPackageName = "com.demo", deviceAbis = listOf("arm64-v8a"))
        assertEquals(PackageFormat.APK, okSummary.format)
        assertEquals("APK", okSummary.formatLabel)
        assertTrue(okSummary.deviceAbiCompatible)

        val mismatchSummary = BundletoolInspectorEngine.inspect(apk, fallbackPackageName = "com.demo", deviceAbis = listOf("x86"))
        assertFalse(mismatchSummary.deviceAbiCompatible)
    }
}
