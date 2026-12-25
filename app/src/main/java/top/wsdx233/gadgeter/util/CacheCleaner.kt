package top.wsdx233.gadgeter.util

import android.content.Context
import android.util.Log
import java.io.File

/**
 * Cleans temporary patching workspace files without destroying durable user assets
 * stored in cache (Offline Gadget Vault, attached Frida JS scripts, or local .so picks).
 */
object CacheCleaner {

    private val PRESERVED_NAMES = setOf(
        "gadgets",
        "gadget_script.js",
        "custom_gadget.so"
    )

    fun clearTransientCache(context: Context): Int = clearTransientCacheDir(context.cacheDir)

    fun clearTransientCacheDir(cacheDir: File): Int {
        var removed = 0
        try {
            cacheDir.listFiles()?.forEach { file ->
                if (file.name !in PRESERVED_NAMES) {
                    if (deleteSafely(file)) removed++
                }
            }
        } catch (e: Exception) {
            Log.e("CacheCleaner", "Failed clearing transient cache", e)
        }
        return removed
    }

    private fun deleteSafely(file: File): Boolean {
        return try {
            file.deleteRecursively()
        } catch (_: Exception) {
            false
        }
    }
}
