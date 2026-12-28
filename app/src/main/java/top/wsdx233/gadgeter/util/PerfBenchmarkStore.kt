package top.wsdx233.gadgeter.util

import android.content.Context
import kotlin.math.roundToInt

/**
 * Stores real before/after cold-start latency and memory (PSS) measurements per package
 * so users can quantify the exact runtime overhead of injected scripts and libraries.
 */
object PerfBenchmarkStore {

    private const val PREFS_NAME = "gadgeter_benchmarks"
    private val TOTAL_TIME_REGEX = Regex("TotalTime:\\s*(\\d+)")
    private val WAIT_TIME_REGEX = Regex("WaitTime:\\s*(\\d+)")
    private val TOTAL_PSS_REGEX = Regex("TOTAL\\s+PSS:\\s*(\\d+)", RegexOption.IGNORE_CASE)
    private val TOTAL_ROW_REGEX = Regex("TOTAL:\\s*(\\d+)", RegexOption.IGNORE_CASE)

    data class Sample(
        val coldStartMs: Long,
        val pssMb: Int,
        val timestampMs: Long = System.currentTimeMillis()
    )

    data class Comparison(
        val baseline: Sample? = null,
        val patched: Sample? = null
    ) {
        val startDeltaMs: Long?
            get() = if (baseline != null && patched != null) patched.coldStartMs - baseline.coldStartMs else null
        val pssDeltaMb: Int?
            get() = if (baseline != null && patched != null) patched.pssMb - baseline.pssMb else null
    }

    fun saveBaseline(context: Context, packageName: String, sample: Sample) {
        saveSlot(context, "${packageName}_base", sample)
    }

    fun savePatched(context: Context, packageName: String, sample: Sample) {
        saveSlot(context, "${packageName}_patched", sample)
    }

    fun load(context: Context, packageName: String): Comparison {
        if (packageName.isBlank()) return Comparison()
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return Comparison(
            baseline = decode(prefs.getString("${packageName}_base", null)),
            patched = decode(prefs.getString("${packageName}_patched", null))
        )
    }

    fun clear(context: Context, packageName: String) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove("${packageName}_base")
            .remove("${packageName}_patched")
            .apply()
    }

    private fun saveSlot(context: Context, key: String, sample: Sample) {
        if (key.startsWith("_")) return
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(key, "${sample.coldStartMs}|${sample.pssMb}|${sample.timestampMs}")
            .apply()
    }

    internal fun decode(raw: String?): Sample? {
        if (raw.isNullOrBlank()) return null
        val parts = raw.split('|')
        if (parts.size < 3) return null
        val ms = parts[0].toLongOrNull() ?: return null
        val pss = parts[1].toIntOrNull() ?: return null
        val ts = parts[2].toLongOrNull() ?: 0L
        return Sample(ms, pss, ts)
    }

    // --- Pure testable parsers ---

    fun parseAmStartTimeMs(stdout: String): Long? {
        TOTAL_TIME_REGEX.find(stdout)?.groupValues?.getOrNull(1)?.toLongOrNull()?.let { return it }
        WAIT_TIME_REGEX.find(stdout)?.groupValues?.getOrNull(1)?.toLongOrNull()?.let { return it }
        return null
    }

    fun parseDumpsysPssMb(stdout: String): Int? {
        val kb = TOTAL_PSS_REGEX.find(stdout)?.groupValues?.getOrNull(1)?.toLongOrNull()
            ?: TOTAL_ROW_REGEX.find(stdout)?.groupValues?.getOrNull(1)?.toLongOrNull()
            ?: return null
        return (kb / 1024.0).roundToInt().coerceAtLeast(1)
    }

    fun formatSignedDelta(delta: Long, unit: String): String =
        if (delta > 0) "+$delta $unit" else "$delta $unit"
}
