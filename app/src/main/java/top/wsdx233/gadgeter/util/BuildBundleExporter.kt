package top.wsdx233.gadgeter.util

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.content.FileProvider
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Generates a structured, shareable diagnostic Build Bundle containing device metadata,
 * engine telemetry, manifest diagnostics, optional failure details, and recent logs.
 */
object BuildBundleExporter {

    data class BundleInput(
        val appVersion: String,
        val deviceModel: String,
        val androidRelease: String,
        val sdkInt: Int,
        val abis: String,
        val packageName: String,
        val engineTag: String,
        val elapsedMs: Long,
        val throughputMbPerSec: Double,
        val peakMbPerSec: Double,
        val heapUsedMb: Int,
        val heapMaxMb: Int,
        val shizukuStatus: String,
        val errorMessage: String? = null,
        val diagnosticReport: String? = null,
        val logsTail: List<String> = emptyList(),
        val timestampIso: String = ""
    )

    fun formatBundle(input: BundleInput): String = buildString {
        appendLine("=========================================")
        appendLine("  GADGETER BUILD DIAGNOSTIC BUNDLE")
        appendLine("=========================================")
        if (input.timestampIso.isNotBlank()) appendLine("Timestamp   : ${input.timestampIso}")
        appendLine("App Version : ${input.appVersion}")
        appendLine("Device      : ${input.deviceModel}")
        appendLine("Android     : ${input.androidRelease} (API ${input.sdkInt})")
        appendLine("ABIs        : ${input.abis}")
        appendLine("Target Pkg  : ${input.packageName.ifBlank { "n/a" }}")
        appendLine("Shizuku     : ${input.shizukuStatus}")
        appendLine()
        appendLine("--- ENGINE TELEMETRY ---")
        appendLine("Engine      : ${input.engineTag}")
        appendLine("Elapsed     : ${String.format(Locale.US, "%.2fs", input.elapsedMs / 1000.0)}")
        appendLine("Throughput  : ${String.format(Locale.US, "%.1f MB/s", input.throughputMbPerSec)} (peak ${String.format(Locale.US, "%.1f MB/s", input.peakMbPerSec)})")
        appendLine("Heap        : ${input.heapUsedMb} / ${input.heapMaxMb} MB")
        if (!input.errorMessage.isNullOrBlank()) {
            appendLine()
            appendLine("--- ERROR ---")
            appendLine(input.errorMessage.trim())
        }
        if (!input.diagnosticReport.isNullOrBlank()) {
            appendLine()
            appendLine("--- MANIFEST & DIFF DIAGNOSTICS ---")
            appendLine(input.diagnosticReport.trim())
        }
        if (input.logsTail.isNotEmpty()) {
            appendLine()
            appendLine("--- LOG TAIL (${input.logsTail.size}) ---")
            input.logsTail.forEach { appendLine(it) }
        }
        appendLine("=========================================")
    }

    fun buildTextFromContext(
        context: Context,
        packageName: String = "",
        errorMessage: String? = null,
        logs: List<String> = emptyList()
    ): String {
        val versionName = runCatching {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "unknown"
        }.getOrDefault("unknown")
        val snap = BuildTelemetry.state.value
        val shizuku = ShizukuBridge.detectStatus(context).name
        val diag = PatchDiagnosticsStore.getSavedTextReport(context)
        val ts = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", Locale.US).format(Date())
        return formatBundle(
            BundleInput(
                appVersion = versionName,
                deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}",
                androidRelease = Build.VERSION.RELEASE ?: "?",
                sdkInt = Build.VERSION.SDK_INT,
                abis = Build.SUPPORTED_ABIS.joinToString(", "),
                packageName = packageName,
                engineTag = snap.engineTag,
                elapsedMs = snap.elapsedMs,
                throughputMbPerSec = snap.throughputMbPerSec,
                peakMbPerSec = snap.peakMbPerSec,
                heapUsedMb = snap.heapUsedMb,
                heapMaxMb = snap.heapMaxMb,
                shizukuStatus = shizuku,
                errorMessage = errorMessage,
                diagnosticReport = diag,
                logsTail = logs.takeLast(80),
                timestampIso = ts
            )
        )
    }

    fun shareBundle(
        context: Context,
        chooserTitle: String,
        packageName: String = "",
        errorMessage: String? = null,
        logs: List<String> = emptyList()
    ): Boolean = runCatching {
        val text = buildTextFromContext(context, packageName, errorMessage, logs)
        val dir = File(context.cacheDir, "bundles").apply { mkdirs() }
        val file = File(dir, "gadgeter_bundle_${System.currentTimeMillis()}.txt")
        file.writeText(text, Charsets.UTF_8)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "Gadgeter Diagnostic Bundle")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, chooserTitle))
        true
    }.getOrDefault(false)
}
