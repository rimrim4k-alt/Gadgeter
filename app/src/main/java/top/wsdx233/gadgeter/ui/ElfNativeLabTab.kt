package top.wsdx233.gadgeter.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.wsdx233.gadgeter.R
import top.wsdx233.gadgeter.patcher.JelfNativeAnalyzer
import top.wsdx233.gadgeter.ui.components.GroupedCard
import top.wsdx233.gadgeter.ui.components.GroupedDivider
import top.wsdx233.gadgeter.ui.theme.AmberWarning
import top.wsdx233.gadgeter.ui.theme.ConsoleBackground
import top.wsdx233.gadgeter.ui.theme.EmeraldSuccess
import top.wsdx233.gadgeter.ui.theme.JetBrainsMonoFontFamily
import java.io.File
import java.util.Locale

@Composable
fun ElfNativeLabTabContent(apkFile: File) {
    var libs by remember(apkFile.absolutePath) { mutableStateOf<List<JelfNativeAnalyzer.NativeLibEntry>>(emptyList()) }
    var loadingLibs by remember(apkFile.absolutePath) { mutableStateOf(true) }
    var selectedPath by remember(apkFile.absolutePath) { mutableStateOf<String?>(null) }
    var report by remember(apkFile.absolutePath) { mutableStateOf<JelfNativeAnalyzer.NativeLibReport?>(null) }
    var loadingReport by remember(apkFile.absolutePath) { mutableStateOf(false) }
    var symbolQuery by remember(apkFile.absolutePath) { mutableStateOf("") }
    var funcsOnly by remember(apkFile.absolutePath) { mutableStateOf(false) }

    LaunchedEffect(apkFile.absolutePath) {
        loadingLibs = true
        val found = withContext(Dispatchers.IO) { JelfNativeAnalyzer.listNativeLibs(apkFile) }
        libs = found
        selectedPath = found.firstOrNull()?.entryPath
        loadingLibs = false
    }

    LaunchedEffect(selectedPath, apkFile.absolutePath) {
        val target = selectedPath ?: run {
            report = null
            return@LaunchedEffect
        }
        loadingReport = true
        report = withContext(Dispatchers.IO) { JelfNativeAnalyzer.inspectNativeLib(apkFile, target) }
        loadingReport = false
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // JELF Header Card
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = ConsoleBackground,
            border = BorderStroke(1.dp, AmberWarning.copy(alpha = 0.35f))
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "JELF · NATIVE X-RAY",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        color = AmberWarning
                    )
                    Text(
                        text = "${libs.size} .so binaries",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        color = Color(0xFFB5C0CA)
                    )
                }
                report?.let { r ->
                    val badgeColor = if (r.is16KbAligned) EmeraldSuccess else AmberWarning
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = badgeColor.copy(alpha = 0.18f),
                        border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.5f))
                    ) {
                        Text(
                            text = stringResource(
                                if (r.is16KbAligned) R.string.elf_align_16kb_ok else R.string.elf_align_4kb_warn
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = JetBrainsMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            color = badgeColor,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }
        }

        if (loadingLibs) {
            Box(modifier = Modifier.fillMaxWidth().padding(28.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(strokeWidth = 2.dp)
            }
            return@Column
        }

        if (libs.isEmpty()) {
            Box(modifier = Modifier.fillMaxWidth().padding(28.dp), contentAlignment = Alignment.Center) {
                Text(
                    text = stringResource(R.string.elf_no_native_libs),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            return@Column
        }

        // .so file picker pills
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            libs.take(24).forEach { lib ->
                val isSel = lib.entryPath == selectedPath
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (isSel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .clickable { selectedPath = lib.entryPath }
                        .testTag("elf_lib_pill_${lib.fileName}")
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text(
                            text = lib.fileName,
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = JetBrainsMonoFontFamily,
                            fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                            color = if (isSel) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1
                        )
                        Text(
                            text = "${lib.abi} · ${formatElfBytes(lib.sizeBytes)}",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 10.sp,
                            color = if (isSel) {
                                MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.78f)
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 1
                        )
                    }
                }
            }
        }

        if (loadingReport) {
            Box(modifier = Modifier.fillMaxWidth().padding(28.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(strokeWidth = 2.dp)
            }
            return@Column
        }

        val current = report ?: return@Column

        // ELF Header summary card
        GroupedCard(modifier = Modifier.fillMaxWidth().testTag("elf_header_card")) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "${current.archLabel} · ${current.classLabel} · ${current.endianLabel}",
                    style = MaterialTheme.typography.titleSmall,
                    fontFamily = JetBrainsMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "${current.typeLabel} · PIE: ${if (current.isPie) "YES" else "NO"} · Entry ${current.entryPointHex}",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = JetBrainsMonoFontFamily,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "PT_LOAD min align: ${JelfNativeAnalyzer.formatAlignLabel(current.minLoadAlignBytes)} · ${current.totalSymbols} exported symbols",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = JetBrainsMonoFontFamily,
                    color = if (current.is16KbAligned) EmeraldSuccess else AmberWarning
                )
            }
        }

        // DT_NEEDED dependencies
        if (current.neededLibraries.isNotEmpty()) {
            GroupedCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = stringResource(R.string.elf_needed_section),
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        color = EmeraldSuccess
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        current.neededLibraries.forEach { dep ->
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                            ) {
                                Text(
                                    text = dep,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        // PT_LOAD segments
        if (current.loadSegments.isNotEmpty()) {
            GroupedCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = stringResource(R.string.elf_segments_section),
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        color = AmberWarning,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                    )
                    GroupedDivider()
                    current.loadSegments.forEachIndexed { idx, seg ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = seg.flags,
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = JetBrainsMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                color = if (seg.flags.contains('X')) AmberWarning else MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = "${seg.vAddrHex} · ${formatElfBytes(seg.memSizeBytes)}",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = JetBrainsMonoFontFamily,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = JelfNativeAnalyzer.formatAlignLabel(seg.alignBytes),
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = JetBrainsMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                color = if (seg.is16KbAligned) EmeraldSuccess else AmberWarning
                            )
                        }
                        if (idx < current.loadSegments.lastIndex) GroupedDivider()
                    }
                }
            }
        }

        // Exported symbols search
        if (current.exportedSymbols.isNotEmpty()) {
            OutlinedTextField(
                value = symbolQuery,
                onValueChange = { symbolQuery = it },
                placeholder = { Text(stringResource(R.string.elf_search_symbols_hint)) },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().testTag("elf_symbol_search")
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilterChip(
                    selected = !funcsOnly,
                    onClick = { funcsOnly = false },
                    label = { Text(stringResource(R.string.elf_filter_all), maxLines = 1) },
                    modifier = Modifier.heightIn(min = 48.dp)
                )
                FilterChip(
                    selected = funcsOnly,
                    onClick = { funcsOnly = true },
                    label = { Text(stringResource(R.string.elf_filter_func), maxLines = 1) },
                    modifier = Modifier.heightIn(min = 48.dp)
                )
            }

            val normQ = symbolQuery.trim().lowercase(Locale.US)
            val filtered = current.exportedSymbols.filter { sym ->
                (!funcsOnly || sym.typeLabel == "FUNC") &&
                    (normQ.isEmpty() || sym.name.lowercase(Locale.US).contains(normQ))
            }

            GroupedCard(modifier = Modifier.fillMaxWidth().testTag("elf_symbols_list")) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    filtered.take(80).forEachIndexed { idx, sym ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(5.dp),
                                color = (if (sym.typeLabel == "FUNC") EmeraldSuccess else AmberWarning).copy(alpha = 0.16f)
                            ) {
                                Text(
                                    text = sym.typeLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (sym.typeLabel == "FUNC") EmeraldSuccess else AmberWarning,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                            Text(
                                text = sym.name,
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = JetBrainsMonoFontFamily,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = sym.addressHex,
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 10.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (idx < filtered.take(80).lastIndex) GroupedDivider()
                    }
                }
            }
        }
    }
}

private fun formatElfBytes(bytes: Long): String = when {
    bytes >= 1024L * 1024L -> String.format(Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0))
    bytes >= 1024L -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
    else -> "$bytes B"
}
