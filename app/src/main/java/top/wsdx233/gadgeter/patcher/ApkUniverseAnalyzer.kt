package top.wsdx233.gadgeter.patcher

import java.io.File
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log2
import kotlin.math.sin

/**
 * Pure-Kotlin zero-unpack Binary DNA, Entropy, Hex Microscope, and Dependency Constellation
 * engine for APK / ZIP archives. Reads bounded slices directly from ZipFile without extracting
 * full multi-GB games to disk.
 */
object ApkUniverseAnalyzer {

    enum class EntryCategory(val label: String) {
        MANIFEST("MANIFEST"),
        DEX("DEX"),
        NATIVE("NATIVE"),
        RES("RES"),
        ASSETS("ASSETS"),
        META("META"),
        OTHER("OTHER")
    }

    enum class NodeKind {
        ROOT,
        DEX,
        COMPONENT,
        NATIVE_LIB,
        MISSING_DEP
    }

    data class DnaBand(
        val entryName: String,
        val category: EntryCategory,
        val sizeBytes: Long,
        val compressedBytes: Long,
        val stored: Boolean,
        val entropy: Double,
        val magicLabel: String
    ) {
        val compressionRatio: Double
            get() = if (sizeBytes <= 0L) 1.0 else (compressedBytes.toDouble() / sizeBytes.toDouble()).coerceIn(0.0, 2.0)
    }

    data class CategorySummary(
        val category: EntryCategory,
        val entryCount: Int,
        val totalBytes: Long,
        val avgEntropy: Double
    )

    data class UniverseSnapshot(
        val fileName: String,
        val totalEntries: Int,
        val totalUncompressedBytes: Long,
        val totalCompressedBytes: Long,
        val avgEntropy: Double,
        val categories: List<CategorySummary>,
        val dnaBands: List<DnaBand>,
        val topInspectableEntries: List<String>
    )

    data class HexRow(
        val offsetHex: String,
        val hexBytes: String,
        val asciiText: String
    )

    data class HexSlice(
        val entryName: String,
        val totalSizeBytes: Long,
        val offset: Long,
        val length: Int,
        val entropy: Double,
        val magicLabel: String,
        val rows: List<HexRow>
    )

    data class GraphNode(
        val id: String,
        val label: String,
        val fullName: String,
        val kind: NodeKind,
        val detail: String,
        val x: Float,
        val y: Float,
        val weight: Float = 1f
    )

    data class GraphEdge(
        val fromId: String,
        val toId: String,
        val label: String = "",
        val isWarning: Boolean = false
    )

    data class ConstellationGraph(
        val nodes: List<GraphNode>,
        val edges: List<GraphEdge>,
        val primaryAbi: String
    )

    private const val SAMPLE_BYTES = 16 * 1024
    private const val MAX_DNA_BANDS = 72
    private const val MAX_HEX_SLICE = 512
    private const val MAX_HEX_SKIP_SCAN = 64L * 1024L * 1024L

    fun scanUniverse(apkFile: File, maxBands: Int = MAX_DNA_BANDS): UniverseSnapshot {
        val rawBands = ArrayList<DnaBand>()
        var totalEntries = 0
        var totalUncompressed = 0L
        var totalCompressed = 0L

        ZipFile(apkFile).use { zip ->
            val entries = zip.entries()
            val sampleBuf = ByteArray(SAMPLE_BYTES)
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                if (entry.isDirectory) continue
                totalEntries++
                val name = entry.name
                val size = entry.size.coerceAtLeast(0L)
                val cSize = entry.compressedSize.coerceAtLeast(0L)
                totalUncompressed += size
                totalCompressed += cSize

                val cat = classifyEntry(name)
                val shouldSample = rawBands.size < maxBands * 2 ||
                    cat == EntryCategory.MANIFEST ||
                    cat == EntryCategory.DEX ||
                    cat == EntryCategory.NATIVE ||
                    size >= 64L * 1024L

                var entropy = 0.0
                var magic = ""
                if (shouldSample && size > 0L) {
                    val read = runCatching {
                        zip.getInputStream(entry).use { input ->
                            var filled = 0
                            while (filled < sampleBuf.size) {
                                val n = input.read(sampleBuf, filled, sampleBuf.size - filled)
                                if (n <= 0) break
                                filled += n
                            }
                            filled
                        }
                    }.getOrDefault(0)
                    if (read > 0) {
                        entropy = shannonEntropy(sampleBuf, read)
                        magic = detectMagic(sampleBuf, read, name)
                    }
                } else {
                    magic = detectMagic(ByteArray(0), 0, name)
                }

                rawBands.add(
                    DnaBand(
                        entryName = name,
                        category = cat,
                        sizeBytes = size,
                        compressedBytes = cSize,
                        stored = entry.method == ZipEntry.STORED,
                        entropy = entropy,
                        magicLabel = magic
                    )
                )
            }
        }

        val categories = EntryCategory.entries.mapNotNull { cat ->
            val items = rawBands.filter { it.category == cat }
            if (items.isEmpty()) return@mapNotNull null
            val sampled = items.filter { it.entropy > 0.0 }
            val avg = if (sampled.isEmpty()) 0.0 else sampled.map { it.entropy }.average()
            CategorySummary(
                category = cat,
                entryCount = items.size,
                totalBytes = items.sumOf { it.sizeBytes },
                avgEntropy = avg
            )
        }.sortedByDescending { it.totalBytes }

        // Keep manifest + top largest bands grouped cleanly by category for the visual barcode
        val sortedBands = rawBands
            .sortedByDescending { band ->
                val priority = when (band.category) {
                    EntryCategory.MANIFEST -> 1_000_000_000L
                    EntryCategory.DEX -> 500_000_000L
                    EntryCategory.NATIVE -> 200_000_000L
                    else -> 0L
                }
                priority + band.sizeBytes
            }
            .take(maxBands.coerceIn(12, 120))
            .sortedWith(compareBy({ it.category.ordinal }, { -it.sizeBytes }))

        val sampledAll = rawBands.filter { it.entropy > 0.0 }
        val avgEntropy = if (sampledAll.isEmpty()) 0.0 else sampledAll.map { it.entropy }.average()

        val inspectable = rawBands
            .sortedWith(
                compareBy<DnaBand> {
                    when (it.category) {
                        EntryCategory.MANIFEST -> 0
                        EntryCategory.DEX -> 1
                        EntryCategory.NATIVE -> 2
                        EntryCategory.ASSETS -> 3
                        EntryCategory.RES -> 4
                        EntryCategory.META -> 5
                        EntryCategory.OTHER -> 6
                    }
                }.thenByDescending { it.sizeBytes }
            )
            .map { it.entryName }
            .take(40)

        return UniverseSnapshot(
            fileName = apkFile.name,
            totalEntries = totalEntries,
            totalUncompressedBytes = totalUncompressed,
            totalCompressedBytes = totalCompressed,
            avgEntropy = avgEntropy,
            categories = categories,
            dnaBands = sortedBands,
            topInspectableEntries = inspectable
        )
    }

    fun readHexSlice(
        apkFile: File,
        entryName: String,
        offset: Long = 0L,
        maxLength: Int = 256
    ): HexSlice? {
        val wantLen = maxLength.coerceIn(16, MAX_HEX_SLICE)
        val safeOffset = offset.coerceIn(0L, MAX_HEX_SKIP_SCAN)

        return runCatching {
            ZipFile(apkFile).use { zip ->
                val entry = zip.getEntry(entryName) ?: return null
                val totalSize = entry.size.coerceAtLeast(0L)
                val clampedOffset = if (totalSize > 0L) safeOffset.coerceAtMost((totalSize - 1).coerceAtLeast(0L)) else 0L

                val head = ByteArray(16)
                var headRead = 0
                val slice = ByteArray(wantLen)
                var read = 0

                zip.getInputStream(entry).use { input ->
                    if (clampedOffset == 0L) {
                        while (read < wantLen) {
                            val n = input.read(slice, read, wantLen - read)
                            if (n <= 0) break
                            read += n
                        }
                        headRead = read.coerceAtMost(head.size)
                        System.arraycopy(slice, 0, head, 0, headRead)
                    } else {
                        while (headRead < head.size) {
                            val n = input.read(head, headRead, head.size - headRead)
                            if (n <= 0) break
                            headRead += n
                        }
                        var toSkip = clampedOffset - headRead
                        val drain = ByteArray(8192)
                        while (toSkip > 0L) {
                            val chunk = minOf(toSkip, drain.size.toLong()).toInt()
                            val n = input.read(drain, 0, chunk)
                            if (n <= 0) break
                            toSkip -= n
                        }
                        while (read < wantLen) {
                            val n = input.read(slice, read, wantLen - read)
                            if (n <= 0) break
                            read += n
                        }
                    }
                }

                HexSlice(
                    entryName = entryName,
                    totalSizeBytes = totalSize,
                    offset = clampedOffset,
                    length = read,
                    entropy = if (read > 0) shannonEntropy(slice, read) else 0.0,
                    magicLabel = detectMagic(head, headRead, entryName),
                    rows = formatHexRows(slice, read, clampedOffset)
                )
            }
        }.getOrNull()
    }

    fun formatHexRows(data: ByteArray, length: Int, startOffset: Long = 0L): List<HexRow> {
        val safeLen = length.coerceIn(0, data.size)
        val rows = ArrayList<HexRow>((safeLen + 15) / 16)
        var pos = 0
        while (pos < safeLen) {
            val end = (pos + 16).coerceAtMost(safeLen)
            val hex = StringBuilder(48)
            val ascii = StringBuilder(16)
            for (i in pos until end) {
                val b = data[i].toInt() and 0xFF
                hex.append(String.format(Locale.US, "%02X", b))
                if (i != end - 1) hex.append(' ')
                if (i == pos + 7 && end > pos + 8) hex.append(' ')
                ascii.append(if (b in 32..126) b.toChar() else '.')
            }
            rows.add(
                HexRow(
                    offsetHex = String.format(Locale.US, "%06X", startOffset + pos),
                    hexBytes = hex.toString(),
                    asciiText = ascii.toString()
                )
            )
            pos += 16
        }
        return rows
    }

    fun buildConstellation(
        apkFile: File,
        report: ApkInspector.InspectionReport,
        scratchDir: File
    ): ConstellationGraph {
        val nodes = ArrayList<GraphNode>()
        val edges = ArrayList<GraphEdge>()

        val rootId = "root"
        val rootLabel = report.displayName.ifBlank { report.packageName.ifBlank { apkFile.nameWithoutExtension } }
        nodes.add(
            GraphNode(
                id = rootId,
                label = rootLabel.take(16),
                fullName = report.packageName.ifBlank { apkFile.name },
                kind = NodeKind.ROOT,
                detail = "SDK ${report.minSdkVersion.ifBlank { "?" }}–${report.targetSdkVersion.ifBlank { "?" }} · ${report.dexCount} DEX",
                x = 0.5f,
                y = 0.5f,
                weight = 1.45f
            )
        )

        // Orbit 1: DEX shards + Application + Launcher Activities
        val compItems = ArrayList<Triple<String, String, NodeKind>>()
        val dexEntries = ArrayList<String>()
        val nativeByAbi = LinkedHashMap<String, MutableList<Pair<String, Long>>>()

        runCatching {
            ZipFile(apkFile).use { zip ->
                val en = zip.entries()
                while (en.hasMoreElements()) {
                    val e = en.nextElement()
                    val n = e.name
                    if (!n.contains('/') && n.startsWith("classes") && n.endsWith(".dex")) {
                        dexEntries.add(n)
                    } else if (n.startsWith("lib/") && n.endsWith(".so", ignoreCase = true)) {
                        val parts = n.split('/')
                        if (parts.size == 3) {
                            nativeByAbi.getOrPut(parts[1]) { ArrayList() }
                                .add(n to e.size.coerceAtLeast(0L))
                        }
                    }
                }
            }
        }

        dexEntries.sorted().take(6).forEach { dexName ->
            compItems.add(Triple(dexName, dexName, NodeKind.DEX))
        }
        report.applicationClass?.takeIf { it.isNotBlank() }?.let { app ->
            compItems.add(Triple(app.substringAfterLast('.'), app, NodeKind.COMPONENT))
        }
        report.launcherActivities.take(4).forEach { act ->
            compItems.add(Triple(act.substringAfterLast('.'), act, NodeKind.COMPONENT))
        }

        val innerRadius = 0.25f
        val innerCount = compItems.size.coerceAtLeast(1)
        compItems.forEachIndexed { i, (label, full, kind) ->
            val angle = (2.0 * PI * i / innerCount) - (PI / 2.0)
            val id = "c_$i"
            nodes.add(
                GraphNode(
                    id = id,
                    label = label.take(14),
                    fullName = full,
                    kind = kind,
                    detail = if (kind == NodeKind.DEX) "DEX shard" else "Entry component",
                    x = (0.5 + innerRadius * cos(angle)).toFloat(),
                    y = (0.5 + innerRadius * sin(angle)).toFloat(),
                    weight = if (kind == NodeKind.DEX) 1.0f else 1.1f
                )
            )
            edges.add(GraphEdge(rootId, id))
        }

        // Orbit 2: Primary ABI native libraries & DT_NEEDED dependency links
        val primaryAbi = when {
            "arm64-v8a" in nativeByAbi -> "arm64-v8a"
            "armeabi-v7a" in nativeByAbi -> "armeabi-v7a"
            else -> nativeByAbi.keys.firstOrNull().orEmpty()
        }
        val abiLibs = nativeByAbi[primaryAbi].orEmpty().sortedByDescending { it.second }
        val bundledNames = abiLibs.map { it.first.substringAfterLast('/') }.toSet()
        val chosenLibs = abiLibs.take(6)

        val outerRadius = 0.42f
        val libIdByName = HashMap<String, String>()
        chosenLibs.forEachIndexed { i, (entryPath, size) ->
            val baseName = entryPath.substringAfterLast('/')
            val angle = (2.0 * PI * i / chosenLibs.size.coerceAtLeast(1)) - (PI / 4.0)
            val id = "so_$i"
            libIdByName[baseName] = id
            val kb = (size / 1024L).coerceAtLeast(1L)
            nodes.add(
                GraphNode(
                    id = id,
                    label = baseName.removePrefix("lib").removeSuffix(".so").take(14),
                    fullName = entryPath,
                    kind = NodeKind.NATIVE_LIB,
                    detail = "$primaryAbi · ${kb} KB",
                    x = (0.5 + outerRadius * cos(angle)).toFloat(),
                    y = (0.5 + outerRadius * sin(angle)).toFloat(),
                    weight = 1.05f
                )
            )
            edges.add(GraphEdge(rootId, id))
        }

        val missingIds = HashMap<String, String>()
        chosenLibs.forEach { (entryPath, _) ->
            val baseName = entryPath.substringAfterLast('/')
            val fromId = libIdByName[baseName] ?: return@forEach
            val elf = runCatching {
                ElfAnalyzer.analyzeApkNativeLib(apkFile, entryPath, scratchDir)
            }.getOrNull() ?: return@forEach

            for (dep in elf.neededLibraries) {
                val targetLibId = libIdByName[dep]
                if (targetLibId != null && targetLibId != fromId) {
                    edges.add(GraphEdge(fromId, targetLibId, label = "DT_NEEDED"))
                }
            }
            val missing = ApkIntegrityVerifier.findMissingNeededDependencies(
                neededLibraries = elf.neededLibraries,
                bundledAbiLibNames = bundledNames
            )
            for (m in missing.take(3)) {
                val missId = missingIds.getOrPut(m) {
                    val idx = missingIds.size
                    val angle = (PI * 0.15) + (idx * 0.35)
                    val id = "miss_$idx"
                    nodes.add(
                        GraphNode(
                            id = id,
                            label = m.take(14),
                            fullName = m,
                            kind = NodeKind.MISSING_DEP,
                            detail = "Missing DT_NEEDED in $primaryAbi",
                            x = (0.5 + 0.45 * cos(angle)).toFloat().coerceIn(0.08f, 0.92f),
                            y = (0.5 + 0.45 * sin(angle)).toFloat().coerceIn(0.08f, 0.92f),
                            weight = 0.9f
                        )
                    )
                    id
                }
                edges.add(GraphEdge(fromId, missId, label = "MISSING", isWarning = true))
            }
        }

        return ConstellationGraph(
            nodes = nodes,
            edges = edges,
            primaryAbi = primaryAbi
        )
    }

    fun classifyEntry(name: String): EntryCategory = when {
        name == "AndroidManifest.xml" -> EntryCategory.MANIFEST
        !name.contains('/') && name.startsWith("classes") && name.endsWith(".dex") -> EntryCategory.DEX
        name.startsWith("lib/") && name.endsWith(".so", ignoreCase = true) -> EntryCategory.NATIVE
        name.startsWith("assets/") -> EntryCategory.ASSETS
        name.startsWith("res/") || name == "resources.arsc" -> EntryCategory.RES
        name.startsWith("META-INF/") -> EntryCategory.META
        else -> EntryCategory.OTHER
    }

    fun shannonEntropy(bytes: ByteArray, length: Int = bytes.size): Double {
        val safeLen = length.coerceIn(0, bytes.size)
        if (safeLen == 0) return 0.0
        val counts = IntArray(256)
        for (i in 0 until safeLen) {
            counts[bytes[i].toInt() and 0xFF]++
        }
        var entropy = 0.0
        val total = safeLen.toDouble()
        for (c in counts) {
            if (c == 0) continue
            val p = c / total
            entropy -= p * log2(p)
        }
        return entropy.coerceIn(0.0, 8.0)
    }

    fun detectMagic(head: ByteArray, length: Int, entryName: String): String {
        if (length >= 4) {
            val b0 = head[0].toInt() and 0xFF
            val b1 = head[1].toInt() and 0xFF
            val b2 = head[2].toInt() and 0xFF
            val b3 = head[3].toInt() and 0xFF
            when {
                b0 == 0x7F && b1 == 0x45 && b2 == 0x4C && b3 == 0x46 -> return "ELF"
                b0 == 0x64 && b1 == 0x65 && b2 == 0x78 && b3 == 0x0A -> return "DEX"
                b0 == 0x03 && b1 == 0x00 && b2 == 0x08 && b3 == 0x00 -> return "AXML"
                b0 == 0x02 && b1 == 0x00 && b2 == 0x0C && b3 == 0x00 -> return "ARSC"
                b0 == 0x89 && b1 == 0x50 && b2 == 0x4E && b3 == 0x47 -> return "PNG"
                b0 == 0xFF && b1 == 0xD8 && b2 == 0xFF -> return "JPEG"
                b0 == 0x50 && b1 == 0x4B && b2 == 0x03 && b3 == 0x04 -> return "ZIP"
                b0 == 0x52 && b1 == 0x49 && b2 == 0x46 && b3 == 0x46 -> return "RIFF/WEBP"
                b0 == '{'.code || b0 == '['.code -> return "JSON"
                b0 == '<'.code -> return "XML/TXT"
            }
        }
        val ext = entryName.substringAfterLast('.', "").uppercase(Locale.US)
        return ext.ifBlank { "BIN" }
    }
}
