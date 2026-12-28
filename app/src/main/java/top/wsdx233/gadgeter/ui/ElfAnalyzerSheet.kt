package top.wsdx233.gadgeter.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.wsdx233.gadgeter.R
import top.wsdx233.gadgeter.patcher.ElfAnalyzer
import top.wsdx233.gadgeter.patcher.TurboStreamingEngine
import top.wsdx233.gadgeter.ui.components.GroupedCard
import top.wsdx233.gadgeter.ui.components.GroupedDivider
import top.wsdx233.gadgeter.ui.components.WrapFlowRow
import top.wsdx233.gadgeter.ui.theme.AmberWarning
import top.wsdx233.gadgeter.ui.theme.AmberWarningContainer
import top.wsdx233.gadgeter.ui.theme.EmeraldSuccess
import top.wsdx233.gadgeter.ui.theme.EmeraldSuccessContainer
import top.wsdx233.gadgeter.ui.theme.JetBrainsMonoFontFamily
import top.wsdx233.gadgeter.ui.theme.OnAmberWarningContainer
import java.io.File
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ElfAnalyzerSheet(
    apkFile: File,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var libs by remember(apkFile) { mutableStateOf<List<ElfAnalyzer.ApkLibEntry>>(emptyList()) }
    var loadingLibs by remember(apkFile) { mutableStateOf(true) }
    var selectedAbi by remember(apkFile) { mutableStateOf<String?>(null) }
    var libQuery by remember(apkFile) { mutableStateOf("") }

    var activeLib by remember(apkFile) { mutableStateOf<ElfAnalyzer.ApkLibEntry?>(null) }
    var activeReport by remember(activeLib) { mutableStateOf<ElfAnalyzer.ElfReport?>(null) }
    var analyzingLib by remember(activeLib) { mutableStateOf(false) }
    var symbolQuery by remember(activeLib) { mutableStateOf("") }

    LaunchedEffect(apkFile) {
        loadingLibs = true
        libs = withContext(Dispatchers.IO) { ElfAnalyzer.listApkNativeLibs(apkFile) }
        loadingLibs = false
    }

    LaunchedEffect(activeLib) {
        val target = activeLib ?: return@LaunchedEffect
        analyzingLib = true
        val report = withContext(Dispatchers.IO) {
            val scratch = File(context.cacheDir, "elf_inspect_tmp")
            ElfAnalyzer.analyzeApkNativeLib(apkFile, target.path, scratch)
        }
        activeReport = report
        analyzingLib = false
    }

    val availableAbis = remember(libs) { libs.map { it.abi }.distinct().sorted() }
    val filteredLibs = remember(libs, selectedAbi, libQuery) {
        val q = libQuery.trim().lowercase(Locale.US)
        libs.filter { entry ->
            (selectedAbi == null || entry.abi == selectedAbi) &&
                (q.isEmpty() || entry.fileName.lowercase(Locale.US).contains(q) || entry.abi.lowercase(Locale.US).contains(q))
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
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp)
        ) {
            // Header row
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (activeLib != null) {
                    IconButton(
                        onClick = { activeLib = null },
                        modifier = Modifier.testTag("elf_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.elf_back_to_libs),
                            tint = MaterialTheme.colorScheme.onBackground
                        )
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = activeLib?.fileName ?: stringResource(R.string.elf_analyzer_title),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (activeLib != null) {
                        Text(
                            text = activeLib?.path.orEmpty(),
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = JetBrainsMonoFontFamily,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("elf_close_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.cancel),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            AnimatedContent(
                targetState = activeLib,
                transitionSpec = {
                    val forward = targetState != null
                    (slideInHorizontally(tween(220)) { if (forward) it / 4 else -it / 4 } + fadeIn(tween(180))) togetherWith
                        (slideOutHorizontally(tween(180)) { if (forward) -it / 4 else it / 4 } + fadeOut(tween(140)))
                },
                modifier = Modifier.weight(1f),
                label = "elf_content_switch"
            ) { currentLib ->
                if (currentLib == null) {
                    // Library list view
                    Column(modifier = Modifier.fillMaxWidth()) {
                        OutlinedTextField(
                            value = libQuery,
                            onValueChange = { libQuery = it },
                            placeholder = { Text(stringResource(R.string.elf_search_libs_hint)) },
                            leadingIcon = {
                                Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("elf_search_libs_input")
                        )
                        if (availableAbis.size > 1) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                FilterChip(
                                    selected = selectedAbi == null,
                                    onClick = { selectedAbi = null },
                                    label = { Text(stringResource(R.string.elf_abi_all)) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = MaterialTheme.colorScheme.primary,
                                        selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                                    )
                                )
                                availableAbis.forEach { abi ->
                                    FilterChip(
                                        selected = selectedAbi == abi,
                                        onClick = { selectedAbi = if (selectedAbi == abi) null else abi },
                                        label = {
                                            Text(abi, fontFamily = JetBrainsMonoFontFamily)
                                        },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = MaterialTheme.colorScheme.primary,
                                            selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                                        )
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        when {
                            loadingLibs -> {
                                Box(
                                    modifier = Modifier.fillMaxWidth().padding(36.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                                }
                            }
                            filteredLibs.isEmpty() -> {
                                Box(
                                    modifier = Modifier.fillMaxWidth().padding(36.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = stringResource(R.string.elf_no_libs),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            else -> {
                                GroupedCard(modifier = Modifier.fillMaxWidth()) {
                                    LazyColumn(modifier = Modifier.fillMaxWidth()) {
                                        itemsIndexed(filteredLibs) { idx, entry ->
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .heightIn(min = 56.dp)
                                                    .clickable { activeLib = entry }
                                                    .padding(horizontal = 14.dp, vertical = 10.dp)
                                                    .testTag("elf_lib_row_$idx"),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Surface(
                                                    shape = RoundedCornerShape(6.dp),
                                                    color = MaterialTheme.colorScheme.surfaceVariant
                                                ) {
                                                    Text(
                                                        text = entry.abi,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        fontFamily = JetBrainsMonoFontFamily,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = MaterialTheme.colorScheme.onSurface,
                                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                                    )
                                                }
                                                Spacer(modifier = Modifier.width(10.dp))
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = entry.fileName,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        fontFamily = JetBrainsMonoFontFamily,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = MaterialTheme.colorScheme.onSurface,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    Text(
                                                        text = TurboStreamingEngine.formatBytes(entry.uncompressedSize),
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                                Icon(
                                                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                            if (idx < filteredLibs.lastIndex) GroupedDivider()
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else {
                    // Detail view for selected .so
                    val report = activeReport
                    if (analyzingLib || report == null) {
                        Box(
                            modifier = Modifier.fillMaxWidth().padding(48.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                        }
                    } else if (!report.isValidElf) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            color = AmberWarningContainer
                        ) {
                            Row(
                                modifier = Modifier.padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(Icons.Default.Warning, contentDescription = null, tint = AmberWarning)
                                Text(
                                    text = report.error ?: stringResource(R.string.elf_invalid_binary),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = OnAmberWarningContainer
                                )
                            }
                        }
                    } else {
                        val filteredSymbols = remember(report.exportedSymbols, symbolQuery) {
                            val q = symbolQuery.trim().lowercase(Locale.US)
                            if (q.isEmpty()) report.exportedSymbols
                            else report.exportedSymbols.filter { it.name.lowercase(Locale.US).contains(q) }
                        }

                        LazyColumn(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            // Summary & 16KB Alignment Status
                            item {
                                GroupedCard(modifier = Modifier.fillMaxWidth()) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        WrapFlowRow(
                                            horizontalSpacing = 6.dp,
                                            verticalSpacing = 6.dp
                                        ) {
                                            ElfBadge(
                                                text = report.detectedAbi.ifEmpty { report.machineName },
                                                bg = MaterialTheme.colorScheme.surfaceVariant,
                                                fg = MaterialTheme.colorScheme.onSurface
                                            )
                                            ElfBadge(
                                                text = if (report.is64Bit) "ELF64" else "ELF32",
                                                bg = MaterialTheme.colorScheme.surfaceVariant,
                                                fg = MaterialTheme.colorScheme.onSurface
                                            )
                                            ElfBadge(
                                                text = if (report.isLittleEndian) "LE" else "BE",
                                                bg = MaterialTheme.colorScheme.surfaceVariant,
                                                fg = MaterialTheme.colorScheme.onSurface
                                            )
                                            val ok16 = report.is16KbAligned
                                            Surface(
                                                shape = RoundedCornerShape(6.dp),
                                                color = if (ok16) EmeraldSuccessContainer else AmberWarningContainer
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                                ) {
                                                    Icon(
                                                        imageVector = if (ok16) Icons.Default.CheckCircle else Icons.Default.Warning,
                                                        contentDescription = null,
                                                        tint = if (ok16) EmeraldSuccess else AmberWarning,
                                                        modifier = Modifier.size(13.dp)
                                                    )
                                                    Text(
                                                        text = stringResource(
                                                            if (ok16) R.string.elf_status_16kb_ok else R.string.elf_status_4kb_only
                                                        ),
                                                        style = MaterialTheme.typography.labelSmall,
                                                        fontFamily = JetBrainsMonoFontFamily,
                                                        fontWeight = FontWeight.Bold,
                                                        color = if (ok16) EmeraldSuccess else AmberWarning
                                                    )
                                                }
                                            }
                                        }

                                        GroupedDivider()

                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                                        ) {
                                            ElfStat("TYPE", report.elfType, Modifier.weight(1f))
                                            ElfStat("SIZE", TurboStreamingEngine.formatBytes(report.fileSizeBytes), Modifier.weight(1f))
                                            ElfStat("ENTRY", report.entryPointHex, Modifier.weight(1f))
                                        }

                                        if (!report.soname.isNullOrBlank()) {
                                            GroupedDivider()
                                            ElfStat(stringResource(R.string.elf_soname), report.soname, Modifier.fillMaxWidth())
                                        }
                                    }
                                }
                            }

                            // DT_NEEDED dependencies
                            if (report.neededLibraries.isNotEmpty()) {
                                item {
                                    Text(
                                        text = "${stringResource(R.string.elf_dependencies)} (${report.neededLibraries.size})",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Spacer(modifier = Modifier.height(6.dp))
                                    WrapFlowRow(
                                        horizontalSpacing = 6.dp,
                                        verticalSpacing = 6.dp
                                    ) {
                                        report.neededLibraries.forEach { dep ->
                                            Surface(
                                                shape = RoundedCornerShape(8.dp),
                                                color = MaterialTheme.colorScheme.surfaceVariant,
                                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                                            ) {
                                                Text(
                                                    text = dep,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontFamily = JetBrainsMonoFontFamily,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            // PT_LOAD alignment table
                            if (report.loadSegments.isNotEmpty()) {
                                item {
                                    Text(
                                        text = "${stringResource(R.string.elf_segments)} (${report.loadSegments.size})",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Spacer(modifier = Modifier.height(6.dp))
                                    GroupedCard(modifier = Modifier.fillMaxWidth()) {
                                        Column(modifier = Modifier.fillMaxWidth()) {
                                            report.loadSegments.forEachIndexed { idx, seg ->
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(horizontal = 12.dp, vertical = 9.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.SpaceBetween
                                                ) {
                                                    Column(modifier = Modifier.weight(1f)) {
                                                        Text(
                                                            text = "LOAD #${seg.index}  ${seg.flagsLabel}  ${seg.vaddrHex}",
                                                            style = MaterialTheme.typography.labelSmall,
                                                            fontFamily = JetBrainsMonoFontFamily,
                                                            fontWeight = FontWeight.Bold,
                                                            color = MaterialTheme.colorScheme.onSurface
                                                        )
                                                        Text(
                                                            text = "off ${seg.offsetHex} · ${TurboStreamingEngine.formatBytes(seg.fileSizeBytes)}",
                                                            style = MaterialTheme.typography.labelSmall,
                                                            fontFamily = JetBrainsMonoFontFamily,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                                        )
                                                    }
                                                    Text(
                                                        text = "0x${java.lang.Long.toHexString(seg.alignment)}",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        fontFamily = JetBrainsMonoFontFamily,
                                                        fontWeight = FontWeight.Bold,
                                                        color = if (seg.is16KbAligned) EmeraldSuccess else AmberWarning
                                                    )
                                                }
                                                if (idx < report.loadSegments.lastIndex) GroupedDivider()
                                            }
                                        }
                                    }
                                }
                            }

                            // Exported symbols search & list
                            item {
                                Text(
                                    text = "${stringResource(R.string.elf_symbols)} (${report.totalExportedSymbols})",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                OutlinedTextField(
                                    value = symbolQuery,
                                    onValueChange = { symbolQuery = it },
                                    placeholder = { Text(stringResource(R.string.elf_search_symbols_hint)) },
                                    leadingIcon = {
                                        Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                                    },
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("elf_search_symbols_input")
                                )
                            }

                            if (filteredSymbols.isEmpty()) {
                                item {
                                    Text(
                                        text = stringResource(R.string.elf_no_symbols),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(vertical = 12.dp)
                                    )
                                }
                            } else {
                                item {
                                    GroupedCard(modifier = Modifier.fillMaxWidth()) {
                                        Column(modifier = Modifier.fillMaxWidth()) {
                                            filteredSymbols.forEachIndexed { idx, sym ->
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Surface(
                                                        shape = RoundedCornerShape(5.dp),
                                                        color = MaterialTheme.colorScheme.surfaceVariant
                                                    ) {
                                                        Text(
                                                            text = sym.type,
                                                            style = MaterialTheme.typography.labelSmall,
                                                            fontFamily = JetBrainsMonoFontFamily,
                                                            fontWeight = FontWeight.Bold,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                                        )
                                                    }
                                                    Spacer(modifier = Modifier.width(8.dp))
                                                    Column(modifier = Modifier.weight(1f)) {
                                                        Text(
                                                            text = sym.name,
                                                            style = MaterialTheme.typography.labelSmall,
                                                            fontFamily = JetBrainsMonoFontFamily,
                                                            fontWeight = FontWeight.SemiBold,
                                                            color = MaterialTheme.colorScheme.onSurface,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                        Text(
                                                            text = "${sym.binding} · ${sym.addressHex} · ${sym.sizeBytes}B",
                                                            style = MaterialTheme.typography.labelSmall,
                                                            fontFamily = JetBrainsMonoFontFamily,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                                        )
                                                    }
                                                }
                                                if (idx < filteredSymbols.lastIndex) GroupedDivider()
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ElfBadge(text: String, bg: androidx.compose.ui.graphics.Color, fg: androidx.compose.ui.graphics.Color) {
    Surface(shape = RoundedCornerShape(6.dp), color = bg) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontFamily = JetBrainsMonoFontFamily,
            fontWeight = FontWeight.SemiBold,
            color = fg,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun ElfStat(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            fontFamily = JetBrainsMonoFontFamily,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
