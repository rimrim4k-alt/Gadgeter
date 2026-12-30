package top.wsdx233.gadgeter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import top.wsdx233.gadgeter.patcher.PatchSafetyGuard
import top.wsdx233.gadgeter.util.CrashLogAnalyzer

class CrashDiagnosticsTest {

    @Test
    fun abiGuard_blocksCompleteMismatchOnArm64Game() {
        val result = PatchSafetyGuard.evaluateAbiCompatibility(
            existingAbis = listOf("arm64-v8a"),
            targetAbis = listOf("armeabi-v7a")
        )
        assertFalse(result.isSafe)
        assertNotNull(result.blockingError)
        assertTrue(result.blockingError!!.contains("arm64-v8a"))
    }

    @Test
    fun abiGuard_allowsOverlapWithWarning() {
        val result = PatchSafetyGuard.evaluateAbiCompatibility(
            existingAbis = listOf("arm64-v8a", "armeabi-v7a"),
            targetAbis = listOf("arm64-v8a")
        )
        assertTrue(result.isSafe)
        assertNull(result.blockingError)
        assertNotNull(result.warning)
        assertTrue(result.warning!!.contains("armeabi-v7a"))
    }

    @Test
    fun partialAbiCheck_warnsWhenArm64Skipped() {
        val result = PatchSafetyGuard.checkPartialAbiCoverage(
            existingAbis = listOf("arm64-v8a", "armeabi-v7a"),
            injectedAbis = listOf("armeabi-v7a"),
            safeLoadWrapper = false
        )
        assertTrue(result.isSafe)
        assertNotNull(result.warning)
        assertTrue(result.warning!!.contains("arm64-v8a"))
        assertTrue(result.warning!!.contains("UnsatisfiedLinkError"))
    }

    @Test
    fun engineDetector_identifiesUnityAndUnreal() {
        val detected = PatchSafetyGuard.detectEngines(
            listOf("lib/arm64-v8a/libunity.so", "lib/arm64-v8a/libil2cpp.so", "lib/arm64-v8a/libUE4.so")
        )
        assertTrue("Unity" in detected)
        assertTrue("Unity IL2CPP" in detected)
        assertTrue("Unreal Engine 4" in detected)
    }

    @Test
    fun configRisk_flagsOnLoadWaitAndMissingInternet() {
        val json = """{"interaction":{"type":"listen","on_load":"wait","port":27042}}"""
        val risks = PatchSafetyGuard.analyzeConfigRisks(json, hasInternetPermission = false)
        assertEquals(2, risks.size)
        assertTrue(risks.any { it.code == "ON_LOAD_WAIT" })
        assertTrue(risks.any { it.code == "MISSING_INTERNET" })
    }

    @Test
    fun manifestScan_findsInternetInUtf8AndUtf16() {
        val utf8Bytes = "foo\u0000android.permission.INTERNET\u0000bar".toByteArray(Charsets.UTF_8)
        val utf16Bytes = "android.permission.INTERNET".toByteArray(Charsets.UTF_16LE)
        val cleanBytes = "android.permission.VIBRATE".toByteArray(Charsets.UTF_8)
        assertTrue(PatchSafetyGuard.manifestContainsInternetPermission(utf8Bytes))
        assertTrue(PatchSafetyGuard.manifestContainsInternetPermission(utf16Bytes))
        assertFalse(PatchSafetyGuard.manifestContainsInternetPermission(cleanBytes))
    }

    @Test
    fun crashAnalyzer_detectsAbiMismatch() {
        val log = """
            FATAL EXCEPTION: main
            Process: com.demo.game, PID: 1234
            java.lang.UnsatisfiedLinkError: dlopen failed: "/data/app/lib/arm/libgame.so" is 32-bit instead of 64-bit
        """.trimIndent()
        val report = CrashLogAnalyzer.analyze(log, "com.demo.game")
        assertEquals(CrashLogAnalyzer.Cause.ABI_MISMATCH, report.cause)
        assertTrue(report.matchedPackage)
    }

    @Test
    fun crashAnalyzer_detectsMissingNativeLib() {
        val log = """
            FATAL EXCEPTION: main
            Process: com.demo.app, PID: 4221
            java.lang.UnsatisfiedLinkError: couldn't find "libfrida-gadget.so"
        """.trimIndent()
        val report = CrashLogAnalyzer.analyze(log, "com.demo.app")
        assertEquals(CrashLogAnalyzer.Cause.MISSING_NATIVE_LIB, report.cause)
    }

    @Test
    fun crashAnalyzer_detectsMissingResourceAndNativeSignal() {
        val resLog = """
            FATAL EXCEPTION: main
            Process: com.demo.split, PID: 99
            android.content.res.Resources${'$'}NotFoundException: Resource ID #0x7f080012
        """.trimIndent()
        assertEquals(
            CrashLogAnalyzer.Cause.MISSING_RESOURCE,
            CrashLogAnalyzer.analyze(resLog, "com.demo.split").cause
        )

        val sigLog = """
            Fatal signal 11 (SIGSEGV), code 1 (SEGV_MAPERR), fault addr 0x0 in tid 555 (com.demo.ue)
        """.trimIndent()
        assertEquals(
            CrashLogAnalyzer.Cause.NATIVE_SIGNAL,
            CrashLogAnalyzer.analyze(sigLog, "com.demo.ue").cause
        )
    }

    @Test
    fun crashAnalyzer_returnsNoneFoundWhenClean() {
        val report = CrashLogAnalyzer.analyze("I/ActivityManager: Displayed com.demo.app/.MainActivity +210ms", "com.demo.app")
        assertEquals(CrashLogAnalyzer.Cause.NONE_FOUND, report.cause)
    }
}
