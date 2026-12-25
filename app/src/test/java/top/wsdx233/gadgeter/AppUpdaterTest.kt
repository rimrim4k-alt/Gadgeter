package top.wsdx233.gadgeter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import top.wsdx233.gadgeter.util.AppUpdater

class AppUpdaterTest {

    @Test
    fun isRemoteNewer_handlesSemverAndAutoBuildNumbers() {
        assertTrue(AppUpdater.isRemoteNewer("0.1.2.1", "0.1.2"))
        assertTrue(AppUpdater.isRemoteNewer("v0.1.3", "0.1.2"))
        assertTrue(AppUpdater.isRemoteNewer("0.2.0", "0.1.9.99"))
        assertFalse(AppUpdater.isRemoteNewer("0.1.2", "0.1.2"))
        assertFalse(AppUpdater.isRemoteNewer("0.1.2", "0.1.2.3"))
        assertFalse(AppUpdater.isRemoteNewer("0.1.1", "0.1.2"))
    }

    @Test
    fun parseChangelog_extractsOrderedCategorizedItems() {
        val md = """
            ## What's New in v0.1.2.5
            
            - feat: Add smart auto-update dialog
            - fix: Prevent duplicate DEX entries in split bundles
            * ui: Refine two-stage centered picker hub
            - perf: Stream large APKs with zero unpack
            - General stability improvements
        """.trimIndent()

        val items = AppUpdater.parseChangelog(md)
        assertEquals(5, items.size)
        assertEquals("NEW", items[0].tag)
        assertEquals("Add smart auto-update dialog", items[0].text)
        assertEquals("FIX", items[1].tag)
        assertEquals("UI", items[2].tag)
        assertEquals("PERF", items[3].tag)
        assertEquals("05", items[4].tag)
    }
}
