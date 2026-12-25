package top.wsdx233.gadgeter.util

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

/**
 * Lightweight in-memory holder for the currently selected target app's real icon,
 * optional custom Deep Clone replacement icon, metadata, and active workshop tags.
 * Allows seamless real-icon continuity across App Picker -> Prepare Overlay -> Processing -> Result.
 */
object ActiveTargetIconStore {

    data class TargetSnapshot(
        val originalIcon: Bitmap? = null,
        val customIcon: Bitmap? = null,
        val appLabel: String = "",
        val packageName: String = "",
        val activeTags: List<String> = emptyList()
    )

    private val _snapshot = MutableStateFlow(TargetSnapshot())
    val snapshot: StateFlow<TargetSnapshot> = _snapshot.asStateFlow()

    fun update(
        originalIcon: Bitmap? = null,
        customIcon: Bitmap? = null,
        appLabel: String = "",
        packageName: String = "",
        activeTags: List<String> = emptyList()
    ) {
        _snapshot.value = TargetSnapshot(
            originalIcon = originalIcon,
            customIcon = customIcon,
            appLabel = appLabel,
            packageName = packageName,
            activeTags = activeTags
        )
    }

    fun clear() {
        _snapshot.value = TargetSnapshot()
    }

    fun drawableToBitmap(drawable: Drawable, maxPx: Int = 192): Bitmap? {
        return runCatching {
            if (drawable is BitmapDrawable && drawable.bitmap != null && !drawable.bitmap.isRecycled) {
                val src = drawable.bitmap
                if (src.width <= maxPx && src.height <= maxPx) {
                    return@runCatching src
                }
                return@runCatching Bitmap.createScaledBitmap(src, maxPx, maxPx, true)
            }
            val w = drawable.intrinsicWidth.takeIf { it > 0 }?.coerceAtMost(maxPx) ?: maxPx
            val h = drawable.intrinsicHeight.takeIf { it > 0 }?.coerceAtMost(maxPx) ?: maxPx
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            drawable.setBounds(0, 0, canvas.width, canvas.height)
            drawable.draw(canvas)
            bmp
        }.getOrNull()
    }

    /**
     * Safely reads the real launcher icon and app label from a standalone local APK file.
     * Returns `(iconBitmap, appLabel)` on success or `(null, null)` for bundles/corrupt files.
     */
    fun extractFromApkFile(context: Context, apkPath: String): Pair<Bitmap?, String?> {
        return runCatching {
            val file = File(apkPath)
            if (!file.exists() || !file.isFile) return@runCatching null to null
            val pm = context.packageManager
            val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageArchiveInfo(apkPath, PackageManager.PackageInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageArchiveInfo(apkPath, 0)
            } ?: return@runCatching null to null

            val appInfo = pkgInfo.applicationInfo ?: return@runCatching null to null
            appInfo.sourceDir = apkPath
            appInfo.publicSourceDir = apkPath
            val label = runCatching { pm.getApplicationLabel(appInfo)?.toString() }.getOrNull()
            val icon = runCatching { pm.getApplicationIcon(appInfo) }.getOrNull()
                ?.let { drawableToBitmap(it, 192) }
            icon to label
        }.getOrDefault(null to null)
    }

    /**
     * Safely loads the optional custom Deep Clone replacement icon if enabled and present.
     */
    fun loadCustomCloneIcon(context: Context, cloneEnabled: Boolean): Bitmap? {
        if (!cloneEnabled) return null
        val file = File(context.filesDir, "clone/custom_icon.png")
        if (!file.exists() || !file.isFile || file.length() <= 0L) return null
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            var sample = 1
            while (bounds.outWidth / sample > 256 || bounds.outHeight / sample > 256) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            BitmapFactory.decodeFile(file.absolutePath, opts)
        }.getOrNull()
    }
}
