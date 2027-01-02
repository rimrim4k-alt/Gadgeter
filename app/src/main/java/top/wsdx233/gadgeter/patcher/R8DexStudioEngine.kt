package top.wsdx233.gadgeter.patcher

import com.android.tools.r8.ByteDataView
import com.android.tools.r8.CompilationMode
import com.android.tools.r8.D8
import com.android.tools.r8.D8Command
import com.android.tools.r8.DexIndexedConsumer
import com.android.tools.r8.DiagnosticsHandler
import com.android.tools.r8.ExtractMarker
import com.android.tools.r8.ExtractMarkerCommand
import com.android.tools.r8.MarkerInfoConsumer
import com.android.tools.r8.MarkerInfoConsumerData
import com.android.tools.r8.origin.Origin
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.zip.ZipFile

/**
 * Powered by official Google R8 / D8 (com.android.tools:r8:8.7.18).
 * Works purely on byte arrays so it runs safely across Android API 24–36
 * without relying on java.nio.file.Path APIs.
 */
object R8DexStudioEngine {

    const val DEX_MAX_METHOD_REFS = 65_536
    private const val MAX_REDEX_INPUT_BYTES = 18L * 1024L * 1024L

    data class CompilerMarker(
        val tool: String,
        val version: String,
        val minApi: Int?,
        val modeLabel: String,
        val r8Flavor: String?,
        val raw: String
    )

    data class DexHeaderMetrics(
        val entryName: String,
        val magicVersion: String,
        val sizeBytes: Int,
        val stringCount: Int,
        val typeCount: Int,
        val fieldCount: Int,
        val methodCount: Int,
        val classCount: Int,
        val markers: List<CompilerMarker>
    ) {
        val methodUsageFraction: Float
            get() = (methodCount.toFloat() / DEX_MAX_METHOD_REFS.toFloat()).coerceIn(0f, 1f)
    }

    data class DexSuiteReport(
        val dexFiles: List<DexHeaderMetrics>,
        val totalSizeBytes: Long,
        val totalMethods: Long,
        val totalClasses: Long,
        val uniqueMarkers: List<CompilerMarker>
    )

    data class ReDexBenchmarkResult(
        val entryName: String,
        val success: Boolean,
        val originalBytes: Long,
        val compiledBytes: Long,
        val outputDexCount: Int,
        val durationMs: Long,
        val errorMessage: String? = null
    ) {
        val deltaBytes: Long get() = compiledBytes - originalBytes
        val deltaPercent: Double
            get() = if (originalBytes > 0L) (deltaBytes * 100.0) / originalBytes else 0.0
    }

    private class DexEntryOrigin(private val name: String) : Origin(Origin.root()) {
        override fun part(): String = name
    }

    fun scanDexSuite(apkFile: File): DexSuiteReport? {
        return runCatching {
            ZipFile(apkFile).use { zip ->
                val dexEntries = ArrayList<String>()
                val en = zip.entries()
                while (en.hasMoreElements()) {
                    val name = en.nextElement().name
                    if (name.matches(Regex("classes\\d*\\.dex"))) {
                        dexEntries.add(name)
                    }
                }
                dexEntries.sortWith(compareBy({ dexOrder(it) }, { it }))

                val reports = ArrayList<DexHeaderMetrics>(dexEntries.size)
                val markerMap = LinkedHashMap<String, CompilerMarker>()

                for (name in dexEntries) {
                    val entry = zip.getEntry(name) ?: continue
                    val bytes = zip.getInputStream(entry).use { it.readBytes() }
                    val header = parseDexHeader(bytes, name) ?: continue
                    val markers = extractMarkersFromDexBytes(bytes, name)
                    markers.forEach { markerMap.putIfAbsent(it.raw, it) }
                    reports.add(header.copy(markers = markers))
                }

                DexSuiteReport(
                    dexFiles = reports,
                    totalSizeBytes = reports.sumOf { it.sizeBytes.toLong() },
                    totalMethods = reports.sumOf { it.methodCount.toLong() },
                    totalClasses = reports.sumOf { it.classCount.toLong() },
                    uniqueMarkers = markerMap.values.toList()
                )
            }
        }.getOrNull()
    }

    fun parseDexHeader(bytes: ByteArray, entryName: String): DexHeaderMetrics? {
        if (bytes.size < 112) return null
        if (bytes[0] != 'd'.code.toByte() || bytes[1] != 'e'.code.toByte() || bytes[2] != 'x'.code.toByte() || bytes[3] != '\n'.code.toByte()) {
            return null
        }
        val magicVer = String(bytes, 4, 3, Charsets.US_ASCII)
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val fileSize = buf.getInt(32).let { if (it > 0) it else bytes.size }
        val stringIdsSize = buf.getInt(56).coerceAtLeast(0)
        val typeIdsSize = buf.getInt(64).coerceAtLeast(0)
        val fieldIdsSize = buf.getInt(80).coerceAtLeast(0)
        val methodIdsSize = buf.getInt(88).coerceAtLeast(0)
        val classDefsSize = buf.getInt(96).coerceAtLeast(0)
        return DexHeaderMetrics(
            entryName = entryName,
            magicVersion = magicVer,
            sizeBytes = fileSize,
            stringCount = stringIdsSize,
            typeCount = typeIdsSize,
            fieldCount = fieldIdsSize,
            methodCount = methodIdsSize,
            classCount = classDefsSize,
            markers = emptyList()
        )
    }

    fun extractMarkersFromDexBytes(bytes: ByteArray, entryName: String): List<CompilerMarker> {
        val collected = ArrayList<CompilerMarker>()
        runCatching {
            val consumer = object : MarkerInfoConsumer {
                override fun acceptMarkerInfo(data: MarkerInfoConsumerData) {
                    if (!data.hasMarkers()) return
                    for (info in data.markers) {
                        val tool = info.tool.orEmpty().ifBlank {
                            when {
                                info.isR8 -> "R8"
                                info.isD8 -> "D8"
                                info.isL8 -> "L8"
                                else -> "DEX"
                            }
                        }
                        val mode = when {
                            info.hasCompilationMode() && info.isCompilationModeRelease -> "RELEASE"
                            info.hasCompilationMode() && info.isCompilationModeDebug -> "DEBUG"
                            else -> "UNKNOWN"
                        }
                        val flavor = when {
                            info.isR8 && info.isR8ModeFull -> "FULL"
                            info.isR8 && info.isR8ModeCompatibility -> "COMPAT"
                            else -> null
                        }
                        val minApi = info.minApi.takeIf { it > 0 }
                        collected.add(
                            CompilerMarker(
                                tool = tool,
                                version = info.version.orEmpty(),
                                minApi = minApi,
                                modeLabel = mode,
                                r8Flavor = flavor,
                                raw = info.rawEncoding.orEmpty()
                            )
                        )
                    }
                }

                override fun finished() = Unit
            }

            val cmd = ExtractMarkerCommand.builder()
                .addDexProgramData(bytes, DexEntryOrigin(entryName))
                .setMarkerInfoConsumer(consumer)
                .build()
            ExtractMarker.run(cmd)
        }
        return collected
    }

    fun benchmarkReDex(
        apkFile: File,
        entryName: String,
        minApiLevel: Int = 24
    ): ReDexBenchmarkResult {
        val start = System.currentTimeMillis()
        return try {
            val bytes = ZipFile(apkFile).use { zip ->
                val entry = zip.getEntry(entryName)
                    ?: return ReDexBenchmarkResult(entryName, false, 0L, 0L, 0, 0L, "DEX entry missing")
                if (entry.size > MAX_REDEX_INPUT_BYTES) {
                    return ReDexBenchmarkResult(
                        entryName,
                        false,
                        entry.size.coerceAtLeast(0L),
                        0L,
                        0,
                        0L,
                        "DEX exceeds 18 MB safe on-device benchmark limit"
                    )
                }
                zip.getInputStream(entry).use { it.readBytes() }
            }

            var outputBytes = 0L
            var outputCount = 0
            val consumer = object : DexIndexedConsumer.ForwardingConsumer(null) {
                override fun accept(
                    fileIndex: Int,
                    data: ByteDataView,
                    descriptors: MutableSet<String>,
                    handler: DiagnosticsHandler
                ) {
                    outputBytes += data.length.toLong()
                    outputCount++
                }
            }

            val command = D8Command.builder()
                .addDexProgramData(bytes, DexEntryOrigin(entryName))
                .setMinApiLevel(minApiLevel.coerceIn(21, 35))
                .setMode(CompilationMode.RELEASE)
                .setDisableDesugaring(true)
                .setProgramConsumer(consumer)
                .build()
            D8.run(command)

            ReDexBenchmarkResult(
                entryName = entryName,
                success = outputCount > 0,
                originalBytes = bytes.size.toLong(),
                compiledBytes = outputBytes,
                outputDexCount = outputCount,
                durationMs = System.currentTimeMillis() - start
            )
        } catch (t: Throwable) {
            ReDexBenchmarkResult(
                entryName = entryName,
                success = false,
                originalBytes = 0L,
                compiledBytes = 0L,
                outputDexCount = 0,
                durationMs = System.currentTimeMillis() - start,
                errorMessage = t.message?.take(140) ?: t::class.java.simpleName
            )
        }
    }

    fun formatSignedDelta(result: ReDexBenchmarkResult): String {
        val sign = if (result.deltaBytes > 0L) "+" else ""
        return String.format(Locale.US, "%s%.1f%% · %d ms", sign, result.deltaPercent, result.durationMs)
    }

    private fun dexOrder(name: String): Int {
        if (name == "classes.dex") return 1
        return name.removePrefix("classes").removeSuffix(".dex").toIntOrNull() ?: Int.MAX_VALUE
    }
}
