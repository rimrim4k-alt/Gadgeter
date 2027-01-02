package top.wsdx233.gadgeter.util

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat

/**
 * Policy-compliant system permission inspector covering Gadgeter's real runtime,
 * special-access, SAF folder, and optional Shizuku capabilities.
 */
object PermissionChecker {

    enum class NextStep {
        INSTALL_APPS,
        NOTIFICATIONS,
        FILES_SAF,
        SHIZUKU_AUTH,
        SHIZUKU_START,
        ALL_DONE
    }

    data class Snapshot(
        val canInstallPackages: Boolean,
        val notificationsGranted: Boolean,
        val hasWorkspaceFolder: Boolean,
        val shizukuStatus: ShizukuBridge.Status,
        val workspaceFolderLabel: String = ""
    ) {
        val grantedCount: Int
            get() = countGranted(
                canInstallPackages = canInstallPackages,
                notificationsGranted = notificationsGranted,
                hasWorkspaceFolder = hasWorkspaceFolder,
                shizukuReady = shizukuStatus == ShizukuBridge.Status.READY
            )
        val totalCount: Int = 4
        val progressFraction: Float get() = grantedCount.toFloat() / totalCount.toFloat()
        val allRecommendedGranted: Boolean
            get() = canInstallPackages && notificationsGranted
        val nextStep: NextStep
            get() = nextMissingStep(
                canInstallPackages = canInstallPackages,
                notificationsGranted = notificationsGranted,
                hasWorkspaceFolder = hasWorkspaceFolder,
                shizukuStatus = shizukuStatus
            )
    }

    fun inspect(context: Context): Snapshot {
        val installOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching { context.packageManager.canRequestPackageInstalls() }.getOrDefault(false)
        } else {
            true
        }
        val notifOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        val savedUri = AppPreferences.workspaceTreeUri.value
        val hasValidTree = if (!savedUri.isNullOrBlank()) {
            runCatching {
                val parsed = Uri.parse(savedUri)
                context.contentResolver.persistedUriPermissions.any {
                    it.uri == parsed && it.isReadPermission
                }
            }.getOrDefault(false)
        } else {
            false
        }
        val folderLabel = if (hasValidTree && !savedUri.isNullOrBlank()) {
            runCatching {
                val decoded = Uri.decode(savedUri)
                decoded.substringAfterLast(':').substringAfterLast('/').ifBlank { "SAF" }
            }.getOrDefault("SAF")
        } else {
            ""
        }
        val shizuku = ShizukuBridge.detectStatus(context)
        return Snapshot(
            canInstallPackages = installOk,
            notificationsGranted = notifOk,
            hasWorkspaceFolder = hasValidTree,
            shizukuStatus = shizuku,
            workspaceFolderLabel = folderLabel
        )
    }

    fun createInstallSourcesIntent(context: Context): Intent =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
            data = Uri.parse("package:${context.packageName}")
        }

    fun createNotificationSettingsIntent(context: Context): Intent =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            }
        } else {
            createAppDetailsIntent(context)
        }

    fun createAppDetailsIntent(context: Context): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.parse("package:${context.packageName}")
        }

    fun openShizukuApp(context: Context): Boolean = runCatching {
        val intent = context.packageManager.getLaunchIntentForPackage(ShizukuBridge.SHIZUKU_PACKAGE)
            ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        true
    }.getOrDefault(false)

    // --- Pure testable helpers ---

    fun countGranted(
        canInstallPackages: Boolean,
        notificationsGranted: Boolean,
        hasWorkspaceFolder: Boolean,
        shizukuReady: Boolean
    ): Int {
        var count = 0
        if (canInstallPackages) count++
        if (notificationsGranted) count++
        if (hasWorkspaceFolder) count++
        if (shizukuReady) count++
        return count
    }

    fun nextMissingStep(
        canInstallPackages: Boolean,
        notificationsGranted: Boolean,
        hasWorkspaceFolder: Boolean,
        shizukuStatus: ShizukuBridge.Status
    ): NextStep = when {
        !canInstallPackages -> NextStep.INSTALL_APPS
        !notificationsGranted -> NextStep.NOTIFICATIONS
        !hasWorkspaceFolder -> NextStep.FILES_SAF
        shizukuStatus == ShizukuBridge.Status.PERMISSION_REQUIRED -> NextStep.SHIZUKU_AUTH
        shizukuStatus == ShizukuBridge.Status.NOT_RUNNING -> NextStep.SHIZUKU_START
        else -> NextStep.ALL_DONE
    }
}
