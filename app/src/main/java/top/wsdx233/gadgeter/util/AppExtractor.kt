package top.wsdx233.gadgeter.util

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class AppInfo(
    val name: String,
    val packageName: String,
    val icon: Drawable,
    val sourceDir: String,
    val versionName: String = "",
    val isSplitApk: Boolean = false,
    val splitCount: Int = 0
)

object AppExtractor {
    suspend fun getInstalledApps(context: Context): List<AppInfo> = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val apps = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getInstalledApplications(
                PackageManager.ApplicationInfoFlags.of(PackageManager.GET_META_DATA.toLong())
            )
        } else {
            @Suppress("DEPRECATION")
            pm.getInstalledApplications(PackageManager.GET_META_DATA)
        }

        apps.asSequence()
            .filter { (it.flags and ApplicationInfo.FLAG_SYSTEM) == 0 }
            .mapNotNull { app ->
                val sourceDir = app.sourceDir?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val label = runCatching { pm.getApplicationLabel(app).toString() }
                    .getOrNull()
                    ?.takeIf { it.isNotBlank() }
                    ?: app.packageName
                val icon = runCatching { pm.getApplicationIcon(app) }
                    .getOrNull()
                    ?: return@mapNotNull null
                val splits = app.splitSourceDirs
                val isSplit = !splits.isNullOrEmpty()
                AppInfo(
                    name = label,
                    packageName = app.packageName,
                    icon = icon,
                    sourceDir = sourceDir,
                    versionName = getVersionName(pm, app.packageName),
                    isSplitApk = isSplit,
                    splitCount = splits?.size ?: 0
                )
            }
            .sortedBy { it.name.lowercase() }
            .toList()
    }

    private fun getVersionName(pm: PackageManager, packageName: String): String {
        return try {
            val packageInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(packageName, 0)
            }
            packageInfo.versionName.orEmpty()
        } catch (_: Exception) {
            ""
        }
    }
}
