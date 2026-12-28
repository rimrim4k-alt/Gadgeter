package top.wsdx233.gadgeter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import top.wsdx233.gadgeter.patcher.ApkDiffEngine
import top.wsdx233.gadgeter.patcher.ApkXRayAnalyzer
import top.wsdx233.gadgeter.patcher.ManifestRadarParser
import top.wsdx233.gadgeter.util.BuildTelemetry
import top.wsdx233.gadgeter.util.QuickRecipesStore
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class SuperSuiteTest {

    @Test
    fun xrayAnalyzer_classifiesCategoriesAbisAndDeletableBloat() {
        val dir = Files.createTempDirectory("xray_test").toFile()
        try {
            val apk = File(dir, "game.apk")
            ZipOutputStream(FileOutputStream(apk)).use { zos ->
                zos.putNextEntry(ZipEntry("classes.dex"))
                zos.write(ByteArray(2048) { 1 })
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("lib/arm64-v8a/libunity.so"))
                zos.write(ByteArray(8192) { 2 })
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("assets/data.bin"))
                zos.write(ByteArray(4096) { 3 })
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("assets/banner.png"))
                zos.write(ByteArray(3072) { 4 })
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("res/raw/intro.mp4"))
                zos.write(ByteArray(1024) { 5 })
                zos.closeEntry()
            }

            val report = ApkXRayAnalyzer.analyze(apk)
            assertEquals(null, report.error)
            assertEquals(5, report.totalEntries)
            assertEquals(1, report.abiFootprints.size)
            assertEquals("arm64-v8a", report.abiFootprints[0].abi)
            assertTrue(report.categories.any { it.category == ApkXRayAnalyzer.Category.NATIVE_LIBS })
            assertTrue(report.categories.any { it.category == ApkXRayAnalyzer.Category.ASSETS })
            assertTrue(report.categories.any { it.category == ApkXRayAnalyzer.Category.MEDIA })
            assertTrue(report.allEntries.first { it.path == "assets/data.bin" }.isDeletable)
            assertFalse(report.allEntries.first { it.path == "classes.dex" }.isDeletable)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun apkDiffEngine_detectsAddedRemovedModifiedAndAbiDelta() {
        val dir = Files.createTempDirectory("diff_test").toFile()
        try {
            val baseApk = File(dir, "v1.apk")
            val targetApk = File(dir, "v2.apk")

            ZipOutputStream(FileOutputStream(baseApk)).use { zos ->
                zos.putNextEntry(ZipEntry("assets/same.txt")); zos.write("same".toByteArray()); zos.closeEntry()
                zos.putNextEntry(ZipEntry("assets/old.txt")); zos.write("old".toByteArray()); zos.closeEntry()
                zos.putNextEntry(ZipEntry("assets/mod.txt")); zos.write("v1".toByteArray()); zos.closeEntry()
                zos.putNextEntry(ZipEntry("lib/armeabi-v7a/liba.so")); zos.write(ByteArray(100)); zos.closeEntry()
            }
            ZipOutputStream(FileOutputStream(targetApk)).use { zos ->
                zos.putNextEntry(ZipEntry("assets/same.txt")); zos.write("same".toByteArray()); zos.closeEntry()
                zos.putNextEntry(ZipEntry("assets/new.txt")); zos.write("new-content".toByteArray()); zos.closeEntry()
                zos.putNextEntry(ZipEntry("assets/mod.txt")); zos.write("v2-longer-content".toByteArray()); zos.closeEntry()
                zos.putNextEntry(ZipEntry("lib/arm64-v8a/liba.so")); zos.write(ByteArray(200)); zos.closeEntry()
            }

            val diff = ApkDiffEngine.compare(baseApk, targetApk)
            assertEquals(null, diff.error)
            assertEquals(1, diff.unchangedCount)
            assertEquals(2, diff.addedCount) // new.txt, arm64 liba.so
            assertEquals(2, diff.removedCount) // old.txt, armeabi liba.so
            assertEquals(1, diff.modifiedCount) // mod.txt
            assertEquals(listOf("arm64-v8a"), diff.abisAdded)
            assertEquals(listOf("armeabi-v7a"), diff.abisRemoved)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun manifestRadar_parsesPermissionsExportedLauncherAndDeepLinks() {
        val axml = buildSyntheticRadarAxml()
        val report = ManifestRadarParser.parseBytes(axml)
        assertEquals(null, report.error)
        assertEquals("com.demo.radar", report.packageName)
        assertEquals("2.1.0", report.versionName)
        assertEquals(1, report.dangerousPermissionCount)
        assertTrue(report.permissions.any { it.name == "android.permission.CAMERA" && it.level == ManifestRadarParser.PermissionLevel.DANGEROUS })
        val launcher = report.components.firstOrNull { it.isLauncher }
        assertNotNull("Should detect launcher activity", launcher)
        assertTrue(launcher!!.exported)
        assertEquals(listOf("demo://open"), report.deepLinks)
    }

    @Test
    fun quickRecipesStore_jsonRoundTripWorks() {
        val original = QuickRecipesStore.QuickRecipe(
            name = "Turbo Debug",
            soName = "libcustom.so",
            fridaVersion = "17.8.0",
            archMode = 1,
            selectedArchs = listOf("arm64-v8a"),
            enableDebuggable = true,
            trustUserCerts = true,
            cloneEnabled = true,
            cloneSuffix = ".dev"
        )
        val json = QuickRecipesStore.exportRecipeJson(original)
        val parsed = QuickRecipesStore.importRecipeJson(json)
        assertNotNull(parsed)
        assertEquals("Turbo Debug", parsed!!.name)
        assertEquals("libcustom.so", parsed.soName)
        assertEquals(listOf("arm64-v8a"), parsed.selectedArchs)
        assertTrue(parsed.enableDebuggable)
        assertTrue(parsed.trustUserCerts)
        assertTrue(parsed.cloneEnabled)
        assertEquals(".dev", parsed.cloneSuffix)
    }

    @Test
    fun buildTelemetry_tracksSpeedPeakEtaAndHeap() {
        BuildTelemetry.beginSession("TURBO MAX")
        assertTrue(BuildTelemetry.state.value.active)
        BuildTelemetry.update(engineTag = "RAW-MAX", progress = 0.5f, throughputMbPerSec = 142.5, entriesProcessed = 50, entriesTotal = 100)
        val mid = BuildTelemetry.state.value
        assertEquals("RAW-MAX", mid.engineTag)
        assertEquals(142.5, mid.peakMbPerSec, 0.01)
        assertTrue(mid.heapMaxMb >= mid.heapUsedMb)
        BuildTelemetry.finish("DONE")
        assertFalse(BuildTelemetry.state.value.active)
        assertEquals("DONE", BuildTelemetry.state.value.engineTag)
    }

    private fun buildSyntheticRadarAxml(): ByteArray {
        val strings = listOf(
            "http://schemas.android.com/apk/res/android",
            "manifest", "package", "com.demo.radar",
            "versionName", "2.1.0",
            "uses-permission", "name", "android.permission.CAMERA",
            "application",
            "activity", ".MainActivity", "exported",
            "intent-filter",
            "action", "android.intent.action.MAIN",
            "category", "android.intent.category.LAUNCHER",
            "data", "scheme", "demo", "host", "open"
        )
        fun idx(s: String) = strings.indexOf(s)

        val strPool = buildUtf16StringPool(strings)
        val body = ByteArrayOutputStream()

        fun writeStart(name: String, attrs: List<Triple<Int, String, String>>) {
            val size = 36 + attrs.size * 20
            val b = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)
            b.putShort(0x0102); b.putShort(16); b.putInt(size)
            b.putInt(1); b.putInt(-1); b.putInt(-1); b.putInt(idx(name))
            b.putShort(20); b.putShort(20); b.putShort(attrs.size.toShort())
            b.putShort(0); b.putShort(0); b.putShort(0)
            attrs.forEachIndexed { i, (ns, aName, valStr) ->
                val off = 36 + i * 20
                b.putInt(ns); b.putInt(idx(aName)); b.putInt(idx(valStr))
                b.putShort(8); b.put(0); b.put(0x03) // TYPE_STRING
                b.putInt(idx(valStr))
            }
            body.write(b.array())
        }

        fun writeStartBool(name: String, strAttrs: List<Triple<Int, String, String>>, boolAttr: Triple<Int, String, Boolean>) {
            val totalAttrs = strAttrs.size + 1
            val size = 36 + totalAttrs * 20
            val b = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)
            b.putShort(0x0102); b.putShort(16); b.putInt(size)
            b.putInt(1); b.putInt(-1); b.putInt(-1); b.putInt(idx(name))
            b.putShort(20); b.putShort(20); b.putShort(totalAttrs.toShort())
            b.putShort(0); b.putShort(0); b.putShort(0)
            strAttrs.forEachIndexed { i, (ns, aName, valStr) ->
                val off = 36 + i * 20
                b.putInt(ns); b.putInt(idx(aName)); b.putInt(idx(valStr))
                b.putShort(8); b.put(0); b.put(0x03)
                b.putInt(idx(valStr))
            }
            val off = 36 + strAttrs.size * 20
            b.putInt(boolAttr.first); b.putInt(idx(boolAttr.second)); b.putInt(-1)
            b.putShort(8); b.put(0); b.put(0x12) // TYPE_INT_BOOLEAN
            b.putInt(if (boolAttr.third) -1 else 0)
            body.write(b.array())
        }

        fun writeEnd(name: String) {
            val b = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN)
            b.putShort(0x0103); b.putShort(16); b.putInt(24)
            b.putInt(1); b.putInt(-1); b.putInt(-1); b.putInt(idx(name))
            body.write(b.array())
        }

        val ns = 0
        writeStart("manifest", listOf(Triple(-1, "package", "com.demo.radar"), Triple(ns, "versionName", "2.1.0")))
        writeStart("uses-permission", listOf(Triple(ns, "name", "android.permission.CAMERA")))
        writeEnd("uses-permission")
        writeStart("application", emptyList())
        writeStartBool("activity", listOf(Triple(ns, "name", ".MainActivity")), Triple(ns, "exported", true))
        writeStart("intent-filter", emptyList())
        writeStart("action", listOf(Triple(ns, "name", "android.intent.action.MAIN")))
        writeEnd("action")
        writeStart("category", listOf(Triple(ns, "name", "android.intent.category.LAUNCHER")))
        writeEnd("category")
        writeStart("data", listOf(Triple(ns, "scheme", "demo"), Triple(ns, "host", "open")))
        writeEnd("data")
        writeEnd("intent-filter")
        writeEnd("activity")
        writeEnd("application")
        writeEnd("manifest")

        val bodyBytes = body.toByteArray()
        val totalSize = 8 + strPool.size + bodyBytes.size
        val out = ByteBuffer.allocate(totalSize).order(ByteOrder.LITTLE_ENDIAN)
        out.putShort(0x0003); out.putShort(8); out.putInt(totalSize)
        out.put(strPool)
        out.put(bodyBytes)
        return out.array()
    }

    private fun buildUtf16StringPool(strings: List<String>): ByteArray {
        val offsets = IntArray(strings.size)
        val data = ByteArrayOutputStream()
        strings.forEachIndexed { i, s ->
            offsets[i] = data.size()
            val lenBuf = ByteBuffer.allocate(2).order(ByteOrder.LITTLE_ENDIAN).putShort(s.length.toShort())
            data.write(lenBuf.array())
            data.write(s.toByteArray(Charsets.UTF_16LE))
            data.write(byteArrayOf(0, 0))
        }
        while (data.size() % 4 != 0) data.write(0)
        val dataBytes = data.toByteArray()
        val stringsStart = 28 + strings.size * 4
        val total = stringsStart + dataBytes.size
        val buf = ByteBuffer.allocate(total).order(ByteOrder.LITTLE_ENDIAN)
        buf.putShort(0x0001); buf.putShort(28); buf.putInt(total)
        buf.putInt(strings.size); buf.putInt(0); buf.putInt(0)
        buf.putInt(stringsStart); buf.putInt(0)
        offsets.forEach { buf.putInt(it) }
        buf.put(dataBytes)
        return buf.array()
    }
}
