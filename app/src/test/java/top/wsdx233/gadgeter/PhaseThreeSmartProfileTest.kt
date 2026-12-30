package top.wsdx233.gadgeter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import top.wsdx233.gadgeter.util.CrashLogAnalyzer
import top.wsdx233.gadgeter.util.SmartBuildProfileStore
import java.io.File

class PhaseThreeSmartProfileTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun suggestFix_mapsKeyCrashCausesToSafePresets() {
        val dexFix = SmartBuildProfileStore.suggestFix(CrashLogAnalyzer.Cause.CLASS_OR_DEX_ERROR)
        assertNotNull(dexFix)
        assertEquals("attachBaseContext", dexFix!!.setHookMethod)
        assertEquals(true, dexFix.setSafeLoadWrapper)

        val abiFix = SmartBuildProfileStore.suggestFix(CrashLogAnalyzer.Cause.ABI_MISMATCH)
        assertNotNull(abiFix)
        assertTrue(abiFix!!.setArchModeAuto)
        assertEquals(true, abiFix.setForceExtractNativeLibs)

        val cfgFix = SmartBuildProfileStore.suggestFix(CrashLogAnalyzer.Cause.CONFIG_OR_SOCKET)
        assertNotNull(cfgFix)
        assertTrue(cfgFix!!.switchOnLoadToResume)

        assertNull(SmartBuildProfileStore.suggestFix(CrashLogAnalyzer.Cause.NONE_FOUND))
    }

    @Test
    fun applyFixToCache_writesFlagsAndRewritesOnLoadWait() {
        val cache = tempFolder.newFolder("cache")
        File(cache, "gadget_config.json").writeText("""{"interaction":{"type":"listen","on_load":"wait"}}""")

        val preset = SmartBuildProfileStore.FixPreset(
            cause = CrashLogAnalyzer.Cause.NATIVE_SIGNAL,
            summary = "Safe retry",
            setHookMethod = "attachBaseContext",
            setSafeLoadWrapper = true,
            setForceExtractNativeLibs = true,
            setArchModeAuto = true,
            switchOnLoadToResume = true
        )
        val applied = SmartBuildProfileStore.applyFixToCache(cache, preset)
        assertEquals(5, applied.size)
        assertEquals("attachBaseContext", File(cache, "gadget_preferred_hook.txt").readText())
        assertEquals("true", File(cache, "gadget_safe_wrapper.txt").readText())
        assertEquals("true", File(cache, "gadget_force_extract_libs.txt").readText())
        assertEquals("0", File(cache, "gadget_arch_mode.txt").readText())
        assertTrue(File(cache, "gadget_config.json").readText().contains("\"on_load\": \"resume\""))
    }

    @Test
    fun profileStore_roundTripsAndRecordsCrash() {
        val dir = tempFolder.newFolder("store")
        SmartBuildProfileStore.recordProfile(
            dir,
            SmartBuildProfileStore.BuildProfile(
                packageName = "com.example.game",
                preferredHookMethod = "attachBaseContext",
                safeLoadWrapper = true,
                forceExtractNativeLibs = true,
                archMode = 0,
                lastStatus = "VERIFIED_OK"
            )
        )
        SmartBuildProfileStore.recordCrash(dir, "com.example.game", CrashLogAnalyzer.Cause.MISSING_NATIVE_LIB)

        val loaded = SmartBuildProfileStore.getProfile(dir, "com.example.game")
        assertNotNull(loaded)
        assertEquals("attachBaseContext", loaded!!.preferredHookMethod)
        assertTrue(loaded.safeLoadWrapper)
        assertEquals("CRASHED", loaded.lastStatus)
        assertEquals("MISSING_NATIVE_LIB", loaded.lastCrashCause)
    }
}
