package top.wsdx233.gadgeter.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.wsdx233.gadgeter.R
import top.wsdx233.gadgeter.patcher.R8DexStudioEngine
import top.wsdx233.gadgeter.ui.components.GroupedCard
import top.wsdx233.gadgeter.ui.components.GroupedDivider
import top.wsdx233.gadgeter.ui.theme.AmberWarning
import top.wsdx233.gadgeter.ui.theme.ConsoleBackground
import top.wsdx233.gadgeter.ui.theme.CoralError
import top.wsdx233.gadgeter.ui.theme.EmeraldSuccess
import top.wsdx233.gadgeter.ui.theme.JetBrainsMonoFontFamily
import java.io.File
import java.util.Locale

@Composable
fun DexR8LabTabContent(apkFile: File) {
    val scope = rememberCoroutineScope()
    var suite by remember(apkFile.absolutePath) { mutableStateOf<R8DexStudioEngine.DexSuiteReport?>(null) }
    var loading by remember(apkFile.absolutePath) { mutableStateOf(true) }
    var runningBench by remember(apkFile.absolutePath) { mutableStateOf<String?>(null) }
    var benchResult by remember(apkFile.absolutePath) { mutableStateOf<R8DexStudioEngine.ReDexBenchmarkResult?>(null) }

    LaunchedEffect(apkFile.absolutePath) {
        loading = true
        suite = withContext(Dispatchers.IO) { R8DexStudioEngine.scanDexSuite(apkFile) }
        loading = false
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Header card
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = ConsoleBackground,
            border = BorderStroke(1.dp, Color(0xFF38BDF8).copy(alpha = 0.35f))
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = "GOOGLE R8 / D8 · COMPILER X-RAY",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = JetBrainsMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF38BDF8)
                )
                val info = suite?.let {
                    String.format(
                        Locale.US,
                        "%d DEX · %,d methods · %,d classes · %s",
                        it.dexFiles.size,
                        it.totalMethods,
                        it.totalClasses,
                        formatDexBytes(it.totalSizeBytes)
                    )
                } ?: stringResource(R.string.dex_r8_scanning)
                Text(
                    text = info,
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = JetBrainsMonoFontFamily,
                    color = Color(0xFFB5C0CA)
                )
            }
        }

        if (loading) {
            Box(modifier = Modifier.fillMaxWidth().padding(28.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(strokeWidth = 2.dp)
            }
            return@Column
        }

        val current = suite
        if (current == null || current.dexFiles.isEmpty()) {
            Box(modifier = Modifier.fillMaxWidth().padding(28.dp), contentAlignment = Alignment.Center) {
                Text(
                    text = stringResource(R.string.dex_r8_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            return@Column
        }

        // Compiler markers card
        if (current.uniqueMarkers.isNotEmpty()) {
            GroupedCard(modifier = Modifier.fillMaxWidth().testTag("dex_r8_markers_card")) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = stringResource(R.string.dex_r8_markers_title),
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        color = EmeraldSuccess
                    )
                    current.uniqueMarkers.forEach { marker ->
                        val minApiText = marker.minApi?.let { "minApi $it" } ?: "minApi ?"
                        val flavorText = marker.r8Flavor?.let { " · $it" }.orEmpty()
                        Text(
                            text = "${marker.tool} ${marker.version} · ${marker.modeLabel}$flavorText · $minApiText",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = JetBrainsMonoFontFamily,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }

        // Benchmark feedback card
        benchResult?.let { res ->
            val accent = if (res.success) EmeraldSuccess else CoralError
            GroupedCard(modifier = Modifier.fillMaxWidth().testTag("dex_r8_bench_card")) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = if (res.success) {
                            stringResource(R.string.dex_r8_bench_ok, res.entryName)
                        } else {
                            stringResource(R.string.dex_r8_bench_fail, res.entryName)
                        },
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = accent
                    )
                    Text(
                        text = if (res.success) {
                            "${formatDexBytes(res.originalBytes)} → ${formatDexBytes(res.compiledBytes)} (${R8DexStudioEngine.formatSignedDelta(res)}) · ${res.outputDexCount} out"
                        } else {
                            res.errorMessage ?: "D8 error"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Per-DEX capacity cards
        GroupedCard(modifier = Modifier.fillMaxWidth().testTag("dex_r8_list")) {
            Column(modifier = Modifier.fillMaxWidth()) {
                current.dexFiles.forEachIndexed { idx, dex ->
                    val frac = dex.methodUsageFraction
                    val barColor = when {
                        frac >= 0.90f -> CoralError
                        frac >= 0.72f -> AmberWarning
                        else -> EmeraldSuccess
                    }
                    val isBusy = runningBench == dex.entryName
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "${dex.entryName}  ·  v${dex.magicVersion}",
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = JetBrainsMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = formatDexBytes(dex.sizeBytes.toLong()),
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = JetBrainsMonoFontFamily,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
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
                                    .fillMaxWidth(frac)
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(barColor)
                            )
                        }
                        Text(
                            text = String.format(
                                Locale.US,
                                "%,d / 65,536 methods · %,d classes · %,d strings",
                                dex.methodCount,
                                dex.classCount,
                                dex.stringCount
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 10.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        val minApi = dex.markers.firstOrNull()?.minApi ?: 24
                        val btnModifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("dex_redex_btn_$idx")
                        if (idx == 0) {
                            Button(
                                onClick = {
                                    runningBench = dex.entryName
                                    scope.launch {
                                        val res = withContext(Dispatchers.IO) {
                                            R8DexStudioEngine.benchmarkReDex(apkFile, dex.entryName, minApi)
                                        }
                                        benchResult = res
                                        runningBench = null
                                    }
                                },
                                enabled = runningBench == null,
                                shape = RoundedCornerShape(10.dp),
                                modifier = btnModifier
                            ) {
                                Text(
                                    text = stringResource(
                                        if (isBusy) R.string.dex_r8_bench_running else R.string.dex_r8_bench_btn
                                    ),
                                    maxLines = 1
                                )
                            }
                        } else {
                            OutlinedButton(
                                onClick = {
                                    runningBench = dex.entryName
                                    scope.launch {
                                        val res = withContext(Dispatchers.IO) {
                                            R8DexStudioEngine.benchmarkReDex(apkFile, dex.entryName, minApi)
                                        }
                                        benchResult = res
                                        runningBench = null
                                    }
                                },
                                enabled = runningBench == null,
                                shape = RoundedCornerShape(10.dp),
                                modifier = btnModifier
                            ) {
                                Text(
                                    text = stringResource(
                                        if (isBusy) R.string.dex_r8_bench_running else R.string.dex_r8_bench_btn
                                    ),
                                    maxLines = 1
                                )
                            }
                        }
                    }
                    if (idx < current.dexFiles.lastIndex) GroupedDivider()
                }
            }
        }
    }
}

private fun formatDexBytes(bytes: Long): String = when {
    bytes >= 1024L * 1024L -> String.format(Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0))
    bytes >= 1024L -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
    else -> "$bytes B"
}
