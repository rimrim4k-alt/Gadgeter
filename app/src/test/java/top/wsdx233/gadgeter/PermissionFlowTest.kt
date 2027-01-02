package top.wsdx233.gadgeter

import org.junit.Assert.assertEquals
import org.junit.Test
import top.wsdx233.gadgeter.util.PermissionChecker
import top.wsdx233.gadgeter.util.ShizukuBridge

class PermissionFlowTest {

    @Test
    fun nextMissingStep_followsSmartSequentialOrder() {
        assertEquals(
            PermissionChecker.NextStep.INSTALL_APPS,
            PermissionChecker.nextMissingStep(false, false, false, ShizukuBridge.Status.PERMISSION_REQUIRED)
        )
        assertEquals(
            PermissionChecker.NextStep.NOTIFICATIONS,
            PermissionChecker.nextMissingStep(true, false, false, ShizukuBridge.Status.PERMISSION_REQUIRED)
        )
        assertEquals(
            PermissionChecker.NextStep.FILES_SAF,
            PermissionChecker.nextMissingStep(true, true, false, ShizukuBridge.Status.PERMISSION_REQUIRED)
        )
        assertEquals(
            PermissionChecker.NextStep.SHIZUKU_AUTH,
            PermissionChecker.nextMissingStep(true, true, true, ShizukuBridge.Status.PERMISSION_REQUIRED)
        )
        assertEquals(
            PermissionChecker.NextStep.SHIZUKU_START,
            PermissionChecker.nextMissingStep(true, true, true, ShizukuBridge.Status.NOT_RUNNING)
        )
        assertEquals(
            PermissionChecker.NextStep.ALL_DONE,
            PermissionChecker.nextMissingStep(true, true, true, ShizukuBridge.Status.READY)
        )
        // Missing Shizuku installation never blocks completion
        assertEquals(
            PermissionChecker.NextStep.ALL_DONE,
            PermissionChecker.nextMissingStep(true, true, true, ShizukuBridge.Status.NOT_INSTALLED)
        )
    }
}
