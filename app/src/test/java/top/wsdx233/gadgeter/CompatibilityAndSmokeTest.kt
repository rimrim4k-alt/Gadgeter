package top.wsdx233.gadgeter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import top.wsdx233.gadgeter.patcher.PreBuildCompatibilityChecker
import top.wsdx233.gadgeter.util.CrashLogAnalyzer
import top.wsdx233.gadgeter.util.ShizukuBridge

class CompatibilityAndSmokeTest {

    @Test
    fun compatibility_cleanMatchingApkScoresHigh() {
        val report = PreBuildCompatibilityChecker.evaluate(
            PreBuildCompatibilityChecker.CompatibilityInput(
                isBundle = false,
                splitCount = 0,
                dexCount = 2,
                existingAbis = listOf("arm64-v8a", "armeabi-v7a"),
                deviceAbis = listOf("arm64-v8a"),
                applicationClass = "com.example.App",
                candidateCount = 3,
                axmlValid = true
            )
        )
        assertEquals(PreBuildCompatibilityChecker.Level.HIGH, report.level)
        assertTrue(report.score >= 85)
        assertTrue(report.findings.any { it.severity == PreBuildCompatibilityChecker.Severity.OK })
    }

    @Test
    fun compatibility_abiMismatchFlagsCriticalAndDropsScore() {
        val report = PreBuildCompatibilityChecker.evaluate(
            PreBuildCompatibilityChecker.CompatibilityInput(
                isBundle = false,
                splitCount = 0,
                dexCount = 1,
                existingAbis = listOf("x86"),
                deviceAbis = listOf("arm64-v8a"),
                applicationClass = "com.example.App",
                candidateCount = 1
            )
        )
        assertTrue(report.score <= 60)
        assertTrue(report.findings.any {
            it.severity == PreBuildCompatibilityChecker.Severity.CRITICAL && it.message.contains("ABI mismatch")
        })
    }

    @Test
    fun compatibility_detectsGameSplitCompressedAndPriorCrash() {
        val report = PreBuildCompatibilityChecker.evaluate(
            PreBuildCompatibilityChecker.CompatibilityInput(
                isBundle = false,
                splitCount = 0,
                dexCount = 4,
                existingAbis = listOf("arm64-v8a"),
                deviceAbis = listOf("arm64-v8a"),
                applicationClass = "com.game.MainApp",
                candidateCount = 2,
                frameworks = listOf("Unity IL2CPP"),
                hasCompressedSo = true,
                hasMultiProcess = true,
                requiresSplits = true,
                priorCrashCause = CrashLogAnalyzer.Cause.NATIVE_SIGNAL
            )
        )
        assertEquals(PreBuildCompatibilityChecker.Level.MODERATE, report.level)
        assertTrue(report.autoTuneNote.contains("safeWrapper"))
        assertTrue(report.autoTuneNote.contains("NATIVE_SIGNAL"))
        assertTrue(report.autoTuneNote.contains("extractNativeLibs"))
    }

    @Test
    fun smokeTest_hasValidPidParsesShellOutput() {
        assertTrue(ShizukuBridge.hasValidPid("12345\n"))
        assertTrue(ShizukuBridge.hasValidPid("1234 5678"))
        assertFalse(ShizukuBridge.hasValidPid(""))
        assertFalse(ShizukuBridge.hasValidPid("   \n"))
        assertFalse(ShizukuBridge.hasValidPid("0"))
        assertFalse(ShizukuBridge.hasValidPid("pidof: command not found"))
    }
}
