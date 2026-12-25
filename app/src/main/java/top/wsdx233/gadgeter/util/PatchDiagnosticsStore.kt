package top.wsdx233.gadgeter.util

import android.content.Context
import top.wsdx233.gadgeter.patcher.ManifestDiffBuilder
import java.io.File

/**
 * Stores the latest patching diagnostic report & binary Manifest diff in app filesDir
 * so users can inspect or export them from ProcessingScreen and ResultScreen without
 * being wiped by transient cache cleanup.
 */
object PatchDiagnosticsStore {

    private const val DIR_NAME = "diagnostics"
    private const val REPORT_TXT = "latest_report.txt"
    private const val REPORT_JSON = "latest_report.json"
    private const val DIFF_TXT = "latest_manifest_diff.txt"

    @Volatile
    private var latestPayload: ManifestDiffBuilder.DiagnosticPayload? = null

    fun save(context: Context, payload: ManifestDiffBuilder.DiagnosticPayload) {
        latestPayload = payload
        try {
            val dir = File(context.filesDir, DIR_NAME).apply { mkdirs() }
            File(dir, REPORT_TXT).writeText(ManifestDiffBuilder.formatDiagnosticText(payload))
            File(dir, REPORT_JSON).writeText(ManifestDiffBuilder.formatDiagnosticJson(payload))
            payload.diff?.let { diff ->
                File(dir, DIFF_TXT).writeText(ManifestDiffBuilder.formatDiffAsText(diff, changesOnly = true))
            }
        } catch (_: Exception) {
            // Keep in-memory copy even if disk write fails
        }
    }

    fun getLatest(): ManifestDiffBuilder.DiagnosticPayload? = latestPayload

    fun getSavedTextReport(context: Context): String? {
        latestPayload?.let { return ManifestDiffBuilder.formatDiagnosticText(it) }
        val file = File(File(context.filesDir, DIR_NAME), REPORT_TXT)
        return file.takeIf { it.exists() }?.readText()
    }

    fun getSavedJsonReport(context: Context): String? {
        latestPayload?.let { return ManifestDiffBuilder.formatDiagnosticJson(it) }
        val file = File(File(context.filesDir, DIR_NAME), REPORT_JSON)
        return file.takeIf { it.exists() }?.readText()
    }
}
