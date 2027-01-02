package top.wsdx233.gadgeter.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.wsdx233.gadgeter.R
import top.wsdx233.gadgeter.patcher.ApkInspector
import top.wsdx233.gadgeter.patcher.ApkUniverseAnalyzer
import top.wsdx233.gadgeter.patcher.ArscResourceStudioEngine
import top.wsdx233.gadgeter.ui.components.GroupedCard
import top.wsdx233.gadgeter.ui.components.GroupedDivider
import top.wsdx233.gadgeter.ui.components.PulseStatusDot
import top.wsdx233.gadgeter.ui.components.SoraCodeSurface
import top.wsdx233.gadgeter.work.BackgroundIndexWorker
import top.wsdx233.gadgeter.ui.theme.AmberWarning
import top.wsdx233.gadgeter.ui.theme.ConsoleBackground
import top.wsdx233.gadgeter.ui.theme.ConsoleText
import top.wsdx233.gadgeter.ui.theme.EmeraldSuccess
import top.wsdx233.gadgeter.ui.theme.JetBrainsMonoFontFamily
import java.io.File
import java.util.Locale
import kotlin.math.hypot

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ApkUniverseSheet(
    report: ApkInspector.InspectionReport,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var activeTab by remember { mutableIntStateOf(0) } // 0=DNA, 1=GRAPH, 2=HEX
    var snapshot by remember(report.file.absolutePath) { mutableStateOf<ApkUniverseAnalyzer.UniverseSnapshot?>(null) }
    var graph by remember(report.file.absolutePath) { mutableStateOf<ApkUniverseAnalyzer.ConstellationGraph?>(null) }
    var loadingUniverse by remember(report.file.absolutePath) { mutableStateOf(true) }
    var loadingGraph by remember(report.file.absolutePath) { mutableStateOf(false) }

    var selectedBand by remember(report.file.absolutePath) { mutableStateOf<ApkUniverseAnalyzer.DnaBand?>(null) }
    var selectedNode by remember(report.file.absolutePath) { mutableStateOf<ApkUniverseAnalyzer.GraphNode?>(null) }
    var hexEntryName by remember(report.file.absolutePath) { mutableStateOf("AndroidManifest.xml") }
    var hexOffset by remember(report.file.absolutePath) { mutableLongStateOf(0L) }
    var hexSlice by remember(report.file.absolutePath) { mutableStateOf<ApkUniverseAnalyzer.HexSlice?>(null) }
    var loadingHex by remember(report.file.absolutePath) { mutableStateOf(false) }

    LaunchedEffect(report.file.absolutePath) {
        loadingUniverse = true
        val loaded = withContext(Dispatchers.IO) {
            runCatching { ApkUniverseAnalyzer.scanUniverse(report.file) }.getOrNull()
        }
        snapshot = loaded
        selectedBand = loaded?.dnaBands?.firstOrNull()
        if (loaded != null && hexEntryName !in loaded.topInspectableEntries) {
            hexEntryName = loaded.topInspectableEntries.firstOrNull() ?: "AndroidManifest.xml"
        }
        loadingUniverse = false
        // Kick off silent background indexing (WorkManager + Commons Compress + FTS4)
        runCatching { BackgroundIndexWorker.enqueue(context, report.file, force = false) }
    }

    LaunchedEffect(activeTab, report.file.absolutePath) {
        if (activeTab == 1 && graph == null && !loadingGraph) {
            loadingGraph = true
            val scratch = File(context.cacheDir, "universe_elf_tmp").apply { mkdirs() }
            val built = withContext(Dispatchers.IO) {
                runCatching { ApkUniverseAnalyzer.buildConstellation(report.file, report, scratch) }.getOrNull()
                    .also { runCatching { scratch.deleteRecursively() } }
            }
            graph = built
            selectedNode = built?.nodes?.firstOrNull()
            loadingGraph = false
        }
    }

    LaunchedEffect(activeTab, hexEntryName, hexOffset, report.file.absolutePath) {
        if (activeTab == 2) {
            loadingHex = true
            hexSlice = withContext(Dispatchers.IO) {
                ApkUniverseAnalyzer.readHexSlice(report.file, hexEntryName, hexOffset, 256)
            }
            loadingHex = false
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.92f)
                .padding(horizontal = 18.dp)
                .padding(bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Command-center header
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = ConsoleBackground,
                border = BorderStroke(1.dp, EmeraldSuccess.copy(alpha = 0.28f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            PulseStatusDot(active = true, color = EmeraldSuccess)
                            Text(
                                text = "BINARY X-RAY · CONSTELLATION",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = JetBrainsMonoFontFamily,
                                color = EmeraldSuccess,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Text(
                            text = stringResource(R.string.universe_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val meta = snapshot?.let {
                            String.format(
                                Locale.US,
                                "%s · %d entries · %.2f b/B",
                                it.fileName,
                                it.totalEntries,
                                it.avgEntropy
                            )
                        } ?: report.file.name
                        Text(
                            text = meta,
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = JetBrainsMonoFontFamily,
                            color = Color(0xFFB5C0CA),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("universe_close_button")
                    ) {
                        Icon(Icons.Default.Close, contentDescription = stringResource(R.string.cancel), tint = Color.White)
                    }
                }
            }

            // Tab selector (horizontally scrollable for 5 tabs at 48.dp min touch height)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val tabs = listOf(
                    0 to stringResource(R.string.universe_tab_dna),
                    1 to stringResource(R.string.universe_tab_graph),
                    2 to stringResource(R.string.universe_tab_hex),
                    3 to stringResource(R.string.universe_tab_res),
                    4 to stringResource(R.string.universe_tab_elf),
                    5 to stringResource(R.string.universe_tab_dex),
                    6 to stringResource(R.string.universe_tab_java),
                    7 to stringResource(R.string.universe_tab_bg)
                )
                tabs.forEach { (idx, label) ->
                    val selected = activeTab == idx
                    FilterChip(
                        selected = selected,
                        onClick = { activeTab = idx },
                        label = {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primary,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("universe_tab_$idx")
                    )
                }
            }

            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when (activeTab) {
                    0 -> DnaTabContent(
                        snapshot = snapshot,
                        loading = loadingUniverse,
                        selectedBand = selectedBand,
                        onSelectBand = { selectedBand = it },
                        onOpenHex = { entry ->
                            hexEntryName = entry
                            hexOffset = 0L
                            activeTab = 2
                        }
                    )
                    1 -> ConstellationTabContent(
                        graph = graph,
                        loading = loadingGraph,
                        selectedNode = selectedNode,
                        onSelectNode = { selectedNode = it }
                    )
                    2 -> HexMicroscopeTabContent(
                        entries = snapshot?.topInspectableEntries ?: listOf("AndroidManifest.xml"),
                        selectedEntry = hexEntryName,
                        offset = hexOffset,
                        slice = hexSlice,
                        loading = loadingHex,
                        onSelectEntry = {
                            hexEntryName = it
                            hexOffset = 0L
                        },
                        onChangeOffset = { hexOffset = it.coerceAtLeast(0L) }
                    )
                    3 -> ResStudioTabContent(apkFile = report.file)
                    4 -> ElfNativeLabTabContent(apkFile = report.file)
                    5 -> DexR8LabTabContent(apkFile = report.file)
                    6 -> JadxJavaLabTabContent(apkFile = report.file, preferredPackage = report.packageName.orEmpty())
                    7 -> BackgroundIndexLabTabContent(apkFile = report.file)
                }
            }
        }
    }
}

@Composable
private fun DnaTabContent(
    snapshot: ApkUniverseAnalyzer.UniverseSnapshot?,
    loading: Boolean,
    selectedBand: ApkUniverseAnalyzer.DnaBand?,
    onSelectBand: (ApkUniverseAnalyzer.DnaBand) -> Unit,
    onOpenHex: (String) -> Unit
) {
    if (loading) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(strokeWidth = 2.dp)
        }
        return
    }
    if (snapshot == null || snapshot.dnaBands.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(stringResource(R.string.universe_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Binary DNA Barcode Canvas
        Surface(
            modifier = Modifier.fillMaxWidth().testTag("universe_dna_canvas"),
            shape = RoundedCornerShape(16.dp),
            color = ConsoleBackground,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.universe_dna_header),
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        color = ConsoleText
                    )
                    Text(
                        text = stringResource(R.string.universe_dna_tap_hint),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFF94A3B8)
                    )
                }

                val bands = snapshot.dnaBands
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(148.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFF06090C))
                        .pointerInput(bands) {
                            detectTapGestures { offset ->
                                val idx = ((offset.x / size.width.coerceAtLeast(1)) * bands.size)
                                    .toInt()
                                    .coerceIn(0, bands.lastIndex)
                                onSelectBand(bands[idx])
                            }
                        }
                ) {
                    // Subtle horizontal grid lines (entropy 2, 4, 6, 8)
                    val gridColor = Color.White.copy(alpha = 0.08f)
                    for (step in 1..3) {
                        val gy = size.height * (step / 4f)
                        drawLine(gridColor, Offset(0f, gy), Offset(size.width, gy), strokeWidth = 1f)
                    }
                    val stepW = size.width / bands.size.coerceAtLeast(1).toFloat()
                    bands.forEachIndexed { idx, band ->
                        val isSelected = selectedBand?.entryName == band.entryName
                        val normEntropy = (band.entropy / 8.0).toFloat().coerceIn(0.12f, 1f)
                        val barH = size.height * normEntropy
                        val topY = size.height - barH
                        val baseColor = categoryColor(band.category)
                        val drawColor = if (isSelected) Color.White else baseColor
                        drawRoundRect(
                            color = drawColor.copy(alpha = if (isSelected) 0.98f else 0.78f),
                            topLeft = Offset(idx * stepW + 1f, topY),
                            size = Size((stepW - 2f).coerceAtLeast(1.5f), barH),
                            cornerRadius = CornerRadius(2f, 2f)
                        )
                        if (isSelected) {
                            drawLine(
                                color = EmeraldSuccess,
                                start = Offset(idx * stepW + stepW / 2f, 0f),
                                end = Offset(idx * stepW + stepW / 2f, size.height),
                                strokeWidth = 2f
                            )
                        }
                    }
                }

                // Category legend pills
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    ApkUniverseAnalyzer.EntryCategory.entries.forEach { cat ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(categoryColor(cat))
                            )
                            Text(
                                text = cat.label,
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = JetBrainsMonoFontFamily,
                                color = Color(0xFFB5C0CA),
                                fontSize = 10.sp
                            )
                        }
                    }
                }
            }
        }

        // Selected band detail card
        selectedBand?.let { band ->
            GroupedCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = band.entryName,
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = JetBrainsMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).padding(end = 8.dp)
                        )
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = categoryColor(band.category).copy(alpha = 0.2f)
                        ) {
                            Text(
                                text = band.magicLabel,
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = JetBrainsMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                color = categoryColor(band.category),
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }

                    val sizeStr = formatCompactSize(band.sizeBytes)
                    val method = if (band.stored) "STORED" else "DEFLATED"
                    val ratioPct = (band.compressionRatio * 100).toInt()
                    Text(
                        text = String.format(
                            Locale.US,
                            "%s · %s · %d%% · Entropy %.2f / 8.00",
                            sizeStr,
                            method,
                            ratioPct,
                            band.entropy
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    EntropyBar(entropy = band.entropy)

                    OutlinedButton(
                        onClick = { onOpenHex(band.entryName) },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("universe_open_hex_from_dna")
                    ) {
                        Text(stringResource(R.string.universe_inspect_hex_btn), fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        // Category breakdown
        GroupedCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.fillMaxWidth()) {
                snapshot.categories.forEachIndexed { idx, cat ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(categoryColor(cat.category))
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "${cat.category.label} (${cat.entryCount})",
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = JetBrainsMonoFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = String.format(Locale.US, "%s · %.1f b/B", formatCompactSize(cat.totalBytes), cat.avgEntropy),
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = JetBrainsMonoFontFamily,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (idx < snapshot.categories.lastIndex) GroupedDivider()
                }
            }
        }
    }
}

@Composable
private fun ConstellationTabContent(
    graph: ApkUniverseAnalyzer.ConstellationGraph?,
    loading: Boolean,
    selectedNode: ApkUniverseAnalyzer.GraphNode?,
    onSelectNode: (ApkUniverseAnalyzer.GraphNode) -> Unit
) {
    if (loading) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(strokeWidth = 2.dp)
        }
        return
    }
    if (graph == null || graph.nodes.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(stringResource(R.string.universe_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }

    var scale by remember { mutableFloatStateOf(1f) }
    var panX by remember { mutableFloatStateOf(0f) }
    var panY by remember { mutableFloatStateOf(0f) }
    val nodeById = remember(graph) { graph.nodes.associateBy { it.id } }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = ConsoleBackground,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(340.dp)
                        .clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp))
                        .background(
                            Brush.radialGradient(
                                colors = listOf(Color(0xFF101920), Color(0xFF050709))
                            )
                        )
                        .pointerInput(graph) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                scale = (scale * zoom).coerceIn(0.65f, 3.0f)
                                panX += pan.x
                                panY += pan.y
                            }
                        }
                        .pointerInput(graph, scale, panX, panY) {
                            detectTapGestures { tap ->
                                val cx = size.width / 2f
                                val cy = size.height / 2f
                                var nearest: ApkUniverseAnalyzer.GraphNode? = null
                                var bestDist = 56f
                                for (node in graph.nodes) {
                                    val nx = cx + ((node.x - 0.5f) * size.width * scale) + panX
                                    val ny = cy + ((node.y - 0.5f) * size.height * scale) + panY
                                    val d = hypot(tap.x - nx, tap.y - ny)
                                    if (d < bestDist) {
                                        bestDist = d
                                        nearest = node
                                    }
                                }
                                if (nearest != null) onSelectNode(nearest)
                            }
                        }
                        .testTag("universe_constellation_canvas")
                ) {
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    val dashed = PathEffect.dashPathEffect(floatArrayOf(8f, 8f), 0f)
                    // Concentric radar rings
                    drawCircle(
                        color = Color.White.copy(alpha = 0.06f),
                        radius = size.minDimension * 0.25f * scale,
                        center = Offset(cx + panX, cy + panY),
                        style = Stroke(width = 1.5f, pathEffect = dashed)
                    )
                    drawCircle(
                        color = Color.White.copy(alpha = 0.05f),
                        radius = size.minDimension * 0.42f * scale,
                        center = Offset(cx + panX, cy + panY),
                        style = Stroke(width = 1.5f, pathEffect = dashed)
                    )

                    fun project(node: ApkUniverseAnalyzer.GraphNode): Offset = Offset(
                        x = cx + ((node.x - 0.5f) * size.width * scale) + panX,
                        y = cy + ((node.y - 0.5f) * size.height * scale) + panY
                    )

                    // Edges
                    for (edge in graph.edges) {
                        val a = nodeById[edge.fromId] ?: continue
                        val b = nodeById[edge.toId] ?: continue
                        val color = when {
                            edge.isWarning -> Color(0xFFEF4444).copy(alpha = 0.85f)
                            edge.label == "DT_NEEDED" -> EmeraldSuccess.copy(alpha = 0.72f)
                            else -> Color.White.copy(alpha = 0.16f)
                        }
                        drawLine(
                            color = color,
                            start = project(a),
                            end = project(b),
                            strokeWidth = if (edge.label.isNotEmpty()) 2.4f else 1.3f
                        )
                    }

                    // Nodes
                    for (node in graph.nodes) {
                        val pos = project(node)
                        val isSel = selectedNode?.id == node.id
                        val nodeColor = nodeKindColor(node.kind)
                        val radius = (11f * node.weight * scale.coerceAtMost(1.8f)).coerceIn(8f, 34f)
                        // Outer glow halo
                        drawCircle(
                            color = nodeColor.copy(alpha = if (isSel) 0.45f else 0.18f),
                            radius = radius * (if (isSel) 1.75f else 1.4f),
                            center = pos
                        )
                        drawCircle(
                            color = nodeColor,
                            radius = radius,
                            center = pos
                        )
                        if (isSel) {
                            drawCircle(
                                color = Color.White,
                                radius = radius + 4f,
                                center = pos,
                                style = Stroke(width = 2.2f)
                            )
                        }
                    }
                }

                // Zoom controls row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (graph.primaryAbi.isNotBlank()) "${graph.primaryAbi} · ${graph.nodes.size} nodes" else "${graph.nodes.size} nodes",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        color = Color(0xFFB5C0CA),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(
                        onClick = { scale = (scale * 0.8f).coerceAtLeast(0.65f) },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) { Text("−") }
                    OutlinedButton(
                        onClick = { scale = (scale * 1.25f).coerceAtMost(3.0f) },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) { Text("+") }
                    OutlinedButton(
                        onClick = { scale = 1f; panX = 0f; panY = 0f },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) { Text(stringResource(R.string.universe_reset)) }
                }
            }
        }

        // Selected node card
        selectedNode?.let { node ->
            val links = graph.edges.filter { it.fromId == node.id || it.toId == node.id }
            GroupedCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(nodeKindColor(node.kind))
                        )
                        Text(
                            text = node.label,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = node.kind.name,
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = JetBrainsMonoFontFamily,
                            color = nodeKindColor(node.kind)
                        )
                    }
                    Text(
                        text = node.fullName,
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "${node.detail} · ${links.size} link(s)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }

        // Quick tap list for accessibility & precision
        GroupedCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.fillMaxWidth()) {
                graph.nodes.take(10).forEachIndexed { idx, node ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable { onSelectNode(node) }
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(nodeKindColor(node.kind))
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = node.label,
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = JetBrainsMonoFontFamily,
                            fontWeight = if (selectedNode?.id == node.id) FontWeight.Bold else FontWeight.Normal,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = node.detail,
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = JetBrainsMonoFontFamily,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                    if (idx < graph.nodes.take(10).lastIndex) GroupedDivider()
                }
            }
        }
    }
}

@Composable
private fun HexMicroscopeTabContent(
    entries: List<String>,
    selectedEntry: String,
    offset: Long,
    slice: ApkUniverseAnalyzer.HexSlice?,
    loading: Boolean,
    onSelectEntry: (String) -> Unit,
    onChangeOffset: (Long) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Entry picker pills
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            entries.forEach { entry ->
                val isSel = entry == selectedEntry
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (isSel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .clickable { onSelectEntry(entry) }
                ) {
                    Box(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = entry.substringAfterLast('/'),
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = JetBrainsMonoFontFamily,
                            fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                            color = if (isSel) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1
                        )
                    }
                }
            }
        }

        // Offset controls
        val totalSize = slice?.totalSizeBytes ?: 0L
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            OutlinedButton(
                onClick = { onChangeOffset(0L) },
                enabled = offset > 0L,
                modifier = Modifier.weight(1f).heightIn(min = 48.dp)
            ) { Text("0x0", maxLines = 1) }
            OutlinedButton(
                onClick = { onChangeOffset((offset - 256L).coerceAtLeast(0L)) },
                enabled = offset > 0L,
                modifier = Modifier.weight(1f).heightIn(min = 48.dp)
            ) { Text("-256", maxLines = 1) }
            OutlinedButton(
                onClick = { onChangeOffset((offset + 256L).coerceAtMost((totalSize - 16L).coerceAtLeast(0L))) },
                enabled = totalSize > offset + 256L,
                modifier = Modifier.weight(1f).heightIn(min = 48.dp)
            ) { Text("+256", maxLines = 1) }
            OutlinedButton(
                onClick = { onChangeOffset((totalSize / 2L).coerceAtLeast(0L)) },
                enabled = totalSize > 512L,
                modifier = Modifier.weight(1f).heightIn(min = 48.dp)
            ) { Text("MID", maxLines = 1) }
        }

        if (loading) {
            Box(modifier = Modifier.fillMaxWidth().padding(28.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(strokeWidth = 2.dp)
            }
            return@Column
        }

        if (slice == null) {
            Text(stringResource(R.string.universe_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
            return@Column
        }

        GroupedCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${slice.magicLabel} · ${formatCompactSize(slice.totalSizeBytes)}",
                        style = MaterialTheme.typography.labelMedium,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = String.format(Locale.US, "Entropy %.2f b/B", slice.entropy),
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        color = EmeraldSuccess
                    )
                }
                EntropyBar(entropy = slice.entropy)
            }
        }

        // Hex table
        Surface(
            modifier = Modifier.fillMaxWidth().testTag("universe_hex_table"),
            shape = RoundedCornerShape(14.dp),
            color = ConsoleBackground,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                slice.rows.forEach { row ->
                    Text(
                        text = "${row.offsetHex}  ${row.hexBytes.padEnd(48)}  ${row.asciiText}",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 11.sp,
                        color = ConsoleText,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun EntropyBar(entropy: Double) {
    val fraction = (entropy / 8.0).toFloat().coerceIn(0f, 1f)
    val barColor = when {
        entropy >= 7.2 -> AmberWarning
        entropy >= 4.5 -> Color(0xFF38BDF8)
        else -> EmeraldSuccess
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(6.dp)
            .clip(RoundedCornerShape(3.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(fraction)
                .fillMaxHeight()
                .clip(RoundedCornerShape(3.dp))
                .background(barColor)
        )
    }
}

private fun categoryColor(cat: ApkUniverseAnalyzer.EntryCategory): Color = when (cat) {
    ApkUniverseAnalyzer.EntryCategory.MANIFEST -> EmeraldSuccess
    ApkUniverseAnalyzer.EntryCategory.DEX -> Color(0xFF38BDF8)
    ApkUniverseAnalyzer.EntryCategory.NATIVE -> AmberWarning
    ApkUniverseAnalyzer.EntryCategory.ASSETS -> Color(0xFFA78BFA)
    ApkUniverseAnalyzer.EntryCategory.RES -> Color(0xFF94A3B8)
    ApkUniverseAnalyzer.EntryCategory.META -> Color(0xFF64748B)
    ApkUniverseAnalyzer.EntryCategory.OTHER -> Color(0xFF475569)
}

private fun nodeKindColor(kind: ApkUniverseAnalyzer.NodeKind): Color = when (kind) {
    ApkUniverseAnalyzer.NodeKind.ROOT -> EmeraldSuccess
    ApkUniverseAnalyzer.NodeKind.DEX -> Color(0xFF38BDF8)
    ApkUniverseAnalyzer.NodeKind.COMPONENT -> Color(0xFFA78BFA)
    ApkUniverseAnalyzer.NodeKind.NATIVE_LIB -> AmberWarning
    ApkUniverseAnalyzer.NodeKind.MISSING_DEP -> Color(0xFFEF4444)
}

private fun formatCompactSize(bytes: Long): String = when {
    bytes >= 1024L * 1024L -> String.format(Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0))
    bytes >= 1024L -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
    else -> "$bytes B"
}

@Composable
private fun ResStudioTabContent(apkFile: File) {
    val clipboard = LocalClipboardManager.current
    var mode by remember { mutableIntStateOf(0) } // 0 = ARSC Table, 1 = Decoded XML
    var filterType by remember(apkFile.absolutePath) { mutableStateOf("") }
    var query by remember(apkFile.absolutePath) { mutableStateOf("") }
    var resSnapshot by remember(apkFile.absolutePath) {
        mutableStateOf<ArscResourceStudioEngine.ResourceTableSnapshot?>(null)
    }
    var loadingTable by remember(apkFile.absolutePath) { mutableStateOf(true) }

    var selectedXmlEntry by remember(apkFile.absolutePath) { mutableStateOf("AndroidManifest.xml") }
    var decodedXml by remember(apkFile.absolutePath) { mutableStateOf<String?>(null) }
    var loadingXml by remember(apkFile.absolutePath) { mutableStateOf(false) }
    var copiedFeedback by remember { mutableStateOf(false) }
    var wrapXml by remember { mutableStateOf(false) }

    LaunchedEffect(apkFile.absolutePath, filterType, query) {
        loadingTable = true
        resSnapshot = withContext(Dispatchers.IO) {
            ArscResourceStudioEngine.scanResources(apkFile, filterType = filterType, query = query)
        }
        loadingTable = false
    }

    LaunchedEffect(mode, selectedXmlEntry, apkFile.absolutePath) {
        if (mode == 1) {
            loadingXml = true
            copiedFeedback = false
            decodedXml = withContext(Dispatchers.IO) {
                ArscResourceStudioEngine.decodeBinaryXml(apkFile, selectedXmlEntry)
            }
            loadingXml = false
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Mode header card with ARSCLib badge
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = ConsoleBackground,
            border = BorderStroke(1.dp, EmeraldSuccess.copy(alpha = 0.25f))
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "ARSCLib · aapt2-FREE",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        color = EmeraldSuccess
                    )
                    val info = resSnapshot?.let {
                        "${it.totalTypes} types · ${it.totalEntries} entries"
                    } ?: "Scanning resources.arsc…"
                    Text(
                        text = info,
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        color = Color(0xFFB5C0CA),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                FilterChip(
                    selected = mode == 0,
                    onClick = { mode = 0 },
                    label = { Text(stringResource(R.string.res_studio_table), maxLines = 1) },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("res_mode_table")
                )
                FilterChip(
                    selected = mode == 1,
                    onClick = { mode = 1 },
                    label = { Text(stringResource(R.string.res_studio_xml), maxLines = 1) },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("res_mode_xml")
                )
            }
        }

        if (mode == 0) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text(stringResource(R.string.res_studio_search_hint)) },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().testTag("res_studio_search")
            )

            // Type filter chips
            resSnapshot?.types?.takeIf { it.isNotEmpty() }?.let { typeList ->
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = filterType.isEmpty(),
                        onClick = { filterType = "" },
                        label = { Text(stringResource(R.string.res_studio_all_types), maxLines = 1) },
                        modifier = Modifier.heightIn(min = 48.dp)
                    )
                    typeList.take(12).forEach { summary ->
                        FilterChip(
                            selected = filterType == summary.typeName,
                            onClick = { filterType = summary.typeName },
                            label = {
                                Text(
                                    text = ArscResourceStudioEngine.formatTypeBadgeLabel(summary.typeName, summary.entryCount),
                                    fontFamily = JetBrainsMonoFontFamily,
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1
                                )
                            },
                            modifier = Modifier.heightIn(min = 48.dp)
                        )
                    }
                }
            }

            if (loadingTable) {
                Box(modifier = Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(strokeWidth = 2.dp)
                }
            } else {
                val items = resSnapshot?.items.orEmpty()
                if (items.isEmpty()) {
                    Text(
                        text = stringResource(R.string.res_studio_empty),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(12.dp)
                    )
                } else {
                    GroupedCard(modifier = Modifier.fillMaxWidth().testTag("res_studio_list")) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            items.take(80).forEachIndexed { idx, item ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    if (item.colorArgb != null) {
                                        Surface(
                                            modifier = Modifier.size(24.dp),
                                            shape = RoundedCornerShape(6.dp),
                                            color = Color(item.colorArgb),
                                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                                        ) {}
                                    }
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text(
                                                text = item.name,
                                                style = MaterialTheme.typography.bodySmall,
                                                fontFamily = JetBrainsMonoFontFamily,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f, fill = false)
                                            )
                                            Text(
                                                text = item.typeName,
                                                style = MaterialTheme.typography.labelSmall,
                                                fontFamily = JetBrainsMonoFontFamily,
                                                color = EmeraldSuccess
                                            )
                                        }
                                        if (item.valuePreview.isNotBlank()) {
                                            Text(
                                                text = item.valuePreview,
                                                style = MaterialTheme.typography.labelSmall,
                                                fontFamily = JetBrainsMonoFontFamily,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    Text(
                                        text = "${item.resourceIdHex.removePrefix("0x")}${if (item.configCount > 1) "\n${item.configCount} cfg" else ""}",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = JetBrainsMonoFontFamily,
                                        fontSize = 10.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (idx < items.take(80).lastIndex) GroupedDivider()
                            }
                        }
                    }
                }
            }
        } else {
            // Decoded Binary XML viewer via ARSCLib
            val xmlList = resSnapshot?.xmlEntries ?: listOf("AndroidManifest.xml")
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                xmlList.forEach { entry ->
                    val isSel = entry == selectedXmlEntry
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (isSel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .clickable { selectedXmlEntry = entry }
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = entry.substringAfterLast('/'),
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = JetBrainsMonoFontFamily,
                                fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                                color = if (isSel) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            if (loadingXml) {
                Box(modifier = Modifier.fillMaxWidth().padding(28.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(strokeWidth = 2.dp)
                }
            } else {
                val xmlText = decodedXml.orEmpty()
                if (xmlText.isBlank()) {
                    Text(
                        text = stringResource(R.string.res_studio_empty),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = {
                                clipboard.setText(AnnotatedString(xmlText))
                                copiedFeedback = true
                            },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("res_copy_xml_button")
                        ) {
                            Text(
                                text = stringResource(
                                    if (copiedFeedback) R.string.res_studio_copied else R.string.res_studio_copy_xml
                                ),
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                        }
                        FilterChip(
                            selected = wrapXml,
                            onClick = { wrapXml = !wrapXml },
                            label = { Text(stringResource(R.string.res_studio_wrap), maxLines = 1) },
                            modifier = Modifier.heightIn(min = 48.dp).testTag("res_wrap_xml_toggle")
                        )
                    }
                    SoraCodeSurface(
                        code = xmlText,
                        height = 390.dp,
                        editable = false,
                        wordWrap = wrapXml,
                        modifier = Modifier.testTag("res_decoded_xml_view")
                    )
                }
            }
        }
    }
}
