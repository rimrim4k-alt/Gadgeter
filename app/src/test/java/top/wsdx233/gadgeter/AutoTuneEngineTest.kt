package top.wsdx233.gadgeter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import top.wsdx233.gadgeter.patcher.AutoTuneEngine
import top.wsdx233.gadgeter.util.CrashLogAnalyzer

class AutoTuneEngineTest {

    @Test
    fun autoTune_protectsHeavyGameAutomatically() {
        val decision = AutoTuneEngine.compute(
            AutoTuneEngine.AutoTuneInput(
                enabled = true,
                baseSafeLoadWrapper = false,
                baseHookMethod = "auto",
                baseForceExtractNativeLibs = false,
                baseArchMode = 0,
                baseNormalizedConfigJson = """{"interaction":{"type":"listen","on_load":"wait"}}""",
                detectedEngines = listOf("Unity IL2CPP"),
                hasMultiProcess = false,
                hasCompressedSo = true
            )
        )
        assertTrue(decision.modified)
        assertTrue(decision.safeLoadWrapper)
        assertEquals("attachBaseContext", decision.preferredHookMethod)
        assertTrue(decision.forceExtractNativeLibs)
        assertTrue(decision.normalizedConfigJson.contains("\"on_load\": \"resume\""))
    }

    @Test
    fun autoTune_recallsPriorCrashPresetAutomatically() {
        val decision = AutoTuneEngine.compute(
            AutoTuneEngine.AutoTuneInput(
                enabled = true,
                baseSafeLoadWrapper = false,
                baseHookMethod = "auto",
                baseForceExtractNativeLibs = true,
                baseArchMode = 1,
                baseNormalizedConfigJson = "",
                priorCrashCause = CrashLogAnalyzer.Cause.ABI_MISMATCH
            )
        )
        assertTrue(decision.safeLoadWrapper)
        assertEquals(0, decision.archMode)
        assertTrue(decision.appliedRules.any { it.contains("prior crash") })
    }

    @Test
    fun autoTune_respectsUserManualOverrideWhenDisabled() {
        val decision = AutoTuneEngine.compute(
            AutoTuneEngine.AutoTuneInput(
                enabled = false,
                baseSafeLoadWrapper = false,
                baseHookMethod = "clinit",
                baseForceExtractNativeLibs = false,
                baseArchMode = 1,
                baseNormalizedConfigJson = """{"interaction":{"type":"listen","on_load":"wait"}}""",
                detectedEngines = listOf("Unreal Engine 4"),
                hasMultiProcess = true
            )
        )
        assertFalse(decision.modified)
        assertFalse(decision.safeLoadWrapper)
        assertEquals("clinit", decision.preferredHookMethod)
        assertFalse(decision.forceExtractNativeLibs)
        assertEquals(1, decision.archMode)
    }

    @Test
    fun autoTune_preservesExplicitManualHookSelection() {
        val decision = AutoTuneEngine.compute(
            AutoTuneEngine.AutoTuneInput(
                enabled = true,
                baseSafeLoadWrapper = false,
                baseHookMethod = "onCreate",
                baseForceExtractNativeLibs = true,
                baseArchMode = 0,
                baseNormalizedConfigJson = "",
                detectedEngines = listOf("Unity")
            )
        )
        assertEquals("onCreate", decision.preferredHookMethod)
        assertTrue(decision.safeLoadWrapper)
    }
}
