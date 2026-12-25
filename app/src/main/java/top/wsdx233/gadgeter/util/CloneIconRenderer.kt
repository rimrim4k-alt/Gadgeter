package top.wsdx233.gadgeter.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.max
import kotlin.math.min

/**
 * Renders a crisp 512x512 launcher icon PNG from a Photo Picker image URI,
 * applying optional tint overlay and corner/bottom badge ribbon for cloned APKs.
 */
object CloneIconRenderer {

    private const val ICON_SIZE_PX = 512
    private const val CLONE_DIR = "clone"
    const val SOURCE_ICON_FILE = "source_icon.png"
    const val RENDERED_ICON_FILE = "custom_icon.png"

    fun getSourceIconFile(context: Context): File =
        File(File(context.filesDir, CLONE_DIR).apply { mkdirs() }, SOURCE_ICON_FILE)

    fun getRenderedIconFile(context: Context): File =
        File(File(context.filesDir, CLONE_DIR).apply { mkdirs() }, RENDERED_ICON_FILE)

    fun importSourceImage(context: Context, uri: Uri): Result<Bitmap> {
        return try {
            val rawBytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: return Result.failure(IllegalArgumentException("Unable to read selected image."))
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                return Result.failure(IllegalArgumentException("Selected file is not a valid image."))
            }

            // Downsample safely to avoid OOM on large photos
            var sampleSize = 1
            while (max(bounds.outWidth, bounds.outHeight) / sampleSize > 1024) {
                sampleSize *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val decoded = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, decodeOpts)
                ?: return Result.failure(IllegalArgumentException("Failed to decode image."))

            val cropped = centerCropSquare(decoded, ICON_SIZE_PX)
            if (cropped !== decoded) decoded.recycle()

            val srcFile = getSourceIconFile(context)
            ByteArrayOutputStream().use { out ->
                cropped.compress(Bitmap.CompressFormat.PNG, 100, out)
                srcFile.writeBytes(out.toByteArray())
            }
            Result.success(cropped)
        } catch (e: Exception) {
            Result.failure(IllegalArgumentException(e.message ?: "Failed to import icon image."))
        }
    }

    fun loadSourceBitmap(context: Context): Bitmap? {
        val file = getSourceIconFile(context)
        if (!file.exists() || file.length() == 0L) return null
        return runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()
    }

    fun renderIcon(
        source: Bitmap,
        tintColorArgb: Int? = null,
        badgeText: String? = null,
        roundedMask: Boolean = true
    ): Bitmap {
        val out = Bitmap.createBitmap(ICON_SIZE_PX, ICON_SIZE_PX, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)

        if (roundedMask) {
            val clipPath = Path().apply {
                addRoundRect(
                    RectF(0f, 0f, ICON_SIZE_PX.toFloat(), ICON_SIZE_PX.toFloat()),
                    ICON_SIZE_PX * 0.22f,
                    ICON_SIZE_PX * 0.22f,
                    Path.Direction.CW
                )
            }
            canvas.save()
            canvas.clipPath(clipPath)
        }

        val src = if (source.width == ICON_SIZE_PX && source.height == ICON_SIZE_PX) {
            source
        } else {
            centerCropSquare(source, ICON_SIZE_PX)
        }

        val drawPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(src, 0f, 0f, drawPaint)

        // Optional translucent tint overlay preserving icon details
        if (tintColorArgb != null) {
            val alpha = 0x5A
            val tinted = Color.argb(
                alpha,
                Color.red(tintColorArgb),
                Color.green(tintColorArgb),
                Color.blue(tintColorArgb)
            )
            val tintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                colorFilter = PorterDuffColorFilter(tinted, PorterDuff.Mode.SRC_ATOP)
            }
            canvas.drawBitmap(src, 0f, 0f, tintPaint)
        }

        // Optional bottom badge ribbon for quick visual distinction
        val cleanBadge = badgeText?.trim()?.uppercase()?.take(8).orEmpty()
        if (cleanBadge.isNotEmpty()) {
            val ribbonHeight = ICON_SIZE_PX * 0.26f
            val top = ICON_SIZE_PX - ribbonHeight
            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = tintColorArgb?.let {
                    Color.argb(235, Color.red(it), Color.green(it), Color.blue(it))
                } ?: Color.argb(230, 17, 19, 23)
            }
            canvas.drawRect(0f, top, ICON_SIZE_PX.toFloat(), ICON_SIZE_PX.toFloat(), bgPaint)

            val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
                textSize = when {
                    cleanBadge.length <= 2 -> ICON_SIZE_PX * 0.16f
                    cleanBadge.length <= 5 -> ICON_SIZE_PX * 0.125f
                    else -> ICON_SIZE_PX * 0.10f
                }
            }
            val fm = textPaint.fontMetrics
            val baseline = top + ribbonHeight / 2f - (fm.ascent + fm.descent) / 2f
            canvas.drawText(cleanBadge, ICON_SIZE_PX / 2f, baseline, textPaint)
        }

        if (roundedMask) {
            canvas.restore()
        }
        if (src !== source) src.recycle()
        return out
    }

    fun saveRenderedIcon(
        context: Context,
        source: Bitmap,
        tintColorArgb: Int?,
        badgeText: String?
    ): File {
        val rendered = renderIcon(source, tintColorArgb, badgeText, roundedMask = true)
        val outFile = getRenderedIconFile(context)
        ByteArrayOutputStream().use { bos ->
            rendered.compress(Bitmap.CompressFormat.PNG, 100, bos)
            outFile.writeBytes(bos.toByteArray())
        }
        rendered.recycle()
        return outFile
    }

    fun clearCustomIcon(context: Context) {
        getSourceIconFile(context).delete()
        getRenderedIconFile(context).delete()
    }

    private fun centerCropSquare(src: Bitmap, targetSize: Int): Bitmap {
        val side = min(src.width, src.height)
        val x = (src.width - side) / 2
        val y = (src.height - side) / 2
        val square = Bitmap.createBitmap(src, x, y, side, side)
        val scaled = Bitmap.createScaledBitmap(square, targetSize, targetSize, true)
        if (square !== src && square !== scaled) square.recycle()
        return scaled
    }
}
