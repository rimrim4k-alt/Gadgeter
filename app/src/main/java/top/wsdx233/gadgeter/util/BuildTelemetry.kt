package top.wsdx233.gadgeter.util

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Thread-safe real-time telemetry store driving the Live Build Telemetry HUD
 * on `ProcessingScreen` without altering `PatchEngine.Listener`.
 */
object BuildTelemetry {

    private const val MAX_SAMPLES = 30

    data class Snapshot(
        val active: Boolean = false,
        val engineTag: String = "IDLE",
        val startedAtMs: Long = 0L,
        val elapsedMs: Long = 0L,
        val etaMs: Long = 0L,
        val throughputMbPerSec: Double = 0.0,
        val peakMbPerSec: Double = 0.0,
        val entriesProcessed: Int = 0,
        val entriesTotal: Int = 0,
        val heapUsedMb: Int = 0,
        val heapMaxMb: Int = 1,
        val progressSamples: List<Float> = emptyList(),
        val speedSamples: List<Float> = emptyList()
    )

    private val _state = MutableStateFlow(Snapshot())
    val state: StateFlow<Snapshot> = _state.asStateFlow()

    @Volatile
    private var startTimeMs: Long = 0L
    @Volatile
    private var lastUpdateMs: Long = 0L
    @Volatile
    private var peakSpeed: Double = 0.0

    fun beginSession(engineTag: String = "TURBO MAX") {
        val now = System.currentTimeMillis()
        startTimeMs = now
        lastUpdateMs = now
        peakSpeed = 0.0
        val (used, max) = readHeapMb()
        _state.value = Snapshot(
            active = true,
            engineTag = engineTag,
            startedAtMs = now,
            elapsedMs = 0L,
            heapUsedMb = used,
            heapMaxMb = max,
            speedSamples = listOf(0f)
        )
    }

    fun update(
        engineTag: String? = null,
        progress: Float? = null,
        throughputMbPerSec: Double? = null,
        entriesProcessed: Int? = null,
        entriesTotal: Int? = null
    ) {
        val now = System.currentTimeMillis()
        if (startTimeMs == 0L) startTimeMs = now
        val elapsed = (now - startTimeMs).coerceAtLeast(1L)
        val prev = _state.value

        val effectiveSpeed = throughputMbPerSec ?: prev.throughputMbPerSec
        if (effectiveSpeed > peakSpeed) peakSpeed = effectiveSpeed

        val eta = if (progress != null && progress > 0.06f && progress < 0.99f) {
            ((elapsed / progress) - elapsed).toLong().coerceAtLeast(0L)
        } else if (progress != null && progress >= 0.99f) {
            0L
        } else {
            prev.etaMs
        }

        val (used, max) = readHeapMb()
        val addSample = (now - lastUpdateMs) >= 180L || throughputMbPerSec != null || prev.speedSamples.size < 4
        val nextSpeedSamples = if (addSample) {
            lastUpdateMs = now
            (prev.speedSamples + effectiveSpeed.toFloat()).takeLast(MAX_SAMPLES)
        } else {
            prev.speedSamples
        }
        val nextProgSamples = if (addSample && progress != null) {
            (prev.progressSamples + progress.coerceIn(0f, 1f)).takeLast(MAX_SAMPLES)
        } else {
            prev.progressSamples
        }

        _state.value = prev.copy(
            active = true,
            engineTag = engineTag ?: prev.engineTag,
            elapsedMs = elapsed,
            etaMs = eta,
            throughputMbPerSec = effectiveSpeed,
            peakMbPerSec = peakSpeed,
            entriesProcessed = entriesProcessed ?: prev.entriesProcessed,
            entriesTotal = entriesTotal ?: prev.entriesTotal,
            heapUsedMb = used,
            heapMaxMb = max,
            progressSamples = nextProgSamples,
            speedSamples = nextSpeedSamples
        )
    }

    fun finish(engineTag: String = "DONE") {
        val prev = _state.value
        val elapsed = if (startTimeMs > 0L) (System.currentTimeMillis() - startTimeMs).coerceAtLeast(1L) else prev.elapsedMs
        val (used, max) = readHeapMb()
        _state.value = prev.copy(
            active = false,
            engineTag = engineTag,
            elapsedMs = elapsed,
            etaMs = 0L,
            heapUsedMb = used,
            heapMaxMb = max
        )
    }

    private fun readHeapMb(): Pair<Int, Int> {
        val rt = Runtime.getRuntime()
        val used = ((rt.totalMemory() - rt.freeMemory()) / (1024L * 1024L)).toInt().coerceAtLeast(1)
        val max = (rt.maxMemory() / (1024L * 1024L)).toInt().coerceAtLeast(used)
        return used to max
    }
}
