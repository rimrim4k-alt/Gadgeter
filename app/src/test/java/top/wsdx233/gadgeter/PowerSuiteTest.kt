package top.wsdx233.gadgeter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import top.wsdx233.gadgeter.util.ScriptTemplates
import top.wsdx233.gadgeter.util.ShizukuBridge

class PowerSuiteTest {

    @Test
    fun shizuku_validatesPackageNames() {
        assertTrue(ShizukuBridge.isValidPackageName("com.example.app"))
        assertTrue(ShizukuBridge.isValidPackageName("top.wsdx233.gadgeter"))
        assertFalse(ShizukuBridge.isValidPackageName(""))
        assertFalse(ShizukuBridge.isValidPackageName("com.bad;rm -rf /"))
        assertFalse(ShizukuBridge.isValidPackageName("com.bad app"))
    }

    @Test
    fun shizuku_parsesInstallSessionId() {
        val output = "Success: created install session [18472910]"
        assertEquals("18472910", ShizukuBridge.parseSessionId(output))
        assertNull(ShizukuBridge.parseSessionId("Failure [INSTALL_FAILED_INTERNAL_ERROR]"))
    }

    @Test
    fun shizuku_parsesPmPaths() {
        val stdout = """
            package:/data/app/~~abc/com.example.app/base.apk
            package:/data/app/~~abc/com.example.app/split_config.arm64_v8a.apk
            package:/data/app/~~abc/com.example.app/split_config.en.apk
        """.trimIndent()
        val paths = ShizukuBridge.parsePmPaths(stdout)
        assertEquals(3, paths.size)
        assertTrue(paths[0].endsWith("base.apk"))
        assertTrue(paths[1].endsWith("split_config.arm64_v8a.apk"))
    }

    @Test
    fun shizuku_parsesRuntimePermissions() {
        val dumpsys = """
            Packages:
              Package [com.example.app]
                userId=10240
                runtime permissions:
                  android.permission.CAMERA: granted=true, flags=[ USER_SET ]
                  android.permission.POST_NOTIFICATIONS: granted=false
                overlay paths:
                  /product/overlay/test.apk
        """.trimIndent()
        val perms = ShizukuBridge.parseRuntimePermissions(dumpsys)
        assertEquals(2, perms.size)
        val cam = perms.first { it.name.endsWith("CAMERA") }
        val notif = perms.first { it.name.endsWith("POST_NOTIFICATIONS") }
        assertTrue(cam.granted)
        assertFalse(notif.granted)
    }

    @Test
    fun shizuku_explainsCommonInstallErrors() {
        assertTrue(
            ShizukuBridge.explainInstallError("Failure [INSTALL_FAILED_UPDATE_INCOMPATIBLE]")
                .contains("Signature", ignoreCase = true)
        )
        assertTrue(
            ShizukuBridge.explainInstallError("INSTALL_FAILED_VERSION_DOWNGRADE")
                .contains("Downgrade", ignoreCase = true)
        )
        assertTrue(
            ShizukuBridge.explainInstallError("INSTALL_FAILED_NO_MATCHING_ABIS")
                .contains("ABI", ignoreCase = true)
        )
    }

    @Test
    fun scriptTemplates_areUniqueAndValid() {
        val all = ScriptTemplates.all
        assertTrue(all.size >= 5)
        assertEquals(all.size, all.map { it.id }.toSet().size)
        all.forEach { tpl ->
            assertTrue(tpl.title.isNotBlank())
            assertTrue(tpl.tag.isNotBlank())
            assertTrue(tpl.code.contains("Java.perform"))
        }
        assertNotNull(ScriptTemplates.findById("startup_trace"))
        assertNull(ScriptTemplates.findById("nonexistent"))
    }

    @Test
    fun buildBundle_formatsAllSections() {
        val text = top.wsdx233.gadgeter.util.BuildBundleExporter.formatBundle(
            top.wsdx233.gadgeter.util.BuildBundleExporter.BundleInput(
                appVersion = "0.2.0",
                deviceModel = "Pixel Test",
                androidRelease = "15",
                sdkInt = 35,
                abis = "arm64-v8a",
                packageName = "com.example.demo",
                engineTag = "TURBO MAX",
                elapsedMs = 4250L,
                throughputMbPerSec = 148.5,
                peakMbPerSec = 210.0,
                heapUsedMb = 64,
                heapMaxMb = 512,
                shizukuStatus = "READY",
                errorMessage = "Sample error",
                logsTail = listOf("line1", "line2")
            )
        )
        assertTrue(text.contains("GADGETER BUILD DIAGNOSTIC BUNDLE"))
        assertTrue(text.contains("TURBO MAX"))
        assertTrue(text.contains("Sample error"))
        assertTrue(text.contains("line2"))
    }

    @Test
    fun perfBenchmark_parsesAmStartAndMeminfo() {
        val amOut = """
            Starting: Intent { cmp=com.example.app/.MainActivity }
            Status: ok
            LaunchState: COLD
            TotalTime: 642
            WaitTime: 655
            Complete
        """.trimIndent()
        assertEquals(642L, top.wsdx233.gadgeter.util.PerfBenchmarkStore.parseAmStartTimeMs(amOut))

        val memOut = """
            App Summary
                       Pss(KB)
            TOTAL PSS:    98304      TOTAL RSS:   142000
        """.trimIndent()
        assertEquals(96, top.wsdx233.gadgeter.util.PerfBenchmarkStore.parseDumpsysPssMb(memOut))
        assertEquals("+45 ms", top.wsdx233.gadgeter.util.PerfBenchmarkStore.formatSignedDelta(45L, "ms"))
        assertEquals("-12 MB", top.wsdx233.gadgeter.util.PerfBenchmarkStore.formatSignedDelta(-12L, "MB"))
    }

    @Test
    fun permissionChecker_countsGrantedCorrectly() {
        assertEquals(0, top.wsdx233.gadgeter.util.PermissionChecker.countGranted(false, false, false, false))
        assertEquals(2, top.wsdx233.gadgeter.util.PermissionChecker.countGranted(true, false, true, false))
        assertEquals(4, top.wsdx233.gadgeter.util.PermissionChecker.countGranted(true, true, true, true))
    }
}
