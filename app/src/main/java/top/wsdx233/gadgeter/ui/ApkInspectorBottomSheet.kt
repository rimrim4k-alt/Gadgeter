package top.wsdx233.gadgeter.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.runtime.rememberCoroutineScope
import top.wsdx233.gadgeter.R
import top.wsdx233.gadgeter.patcher.ApkInspector
import top.wsdx233.gadgeter.patcher.PreBuildCompatibilityChecker
import java.io.File
import java.io.FileOutputStream
import top.wsdx233.gadgeter.ui.components.GroupedCard
import top.wsdx233.gadgeter.ui.components.GroupedDivider
import top.wsdx233.gadgeter.ui.components.SelectionCheckIndicator
import top.wsdx233.gadgeter.ui.theme.AmberWarning
import top.wsdx233.gadgeter.ui.theme.AmberWarningContainer
import top.wsdx233.gadgeter.ui.theme.EmeraldSuccess
import top.wsdx233.gadgeter.ui.theme.EmeraldSuccessContainer
import top.wsdx233.gadgeter.ui.theme.JetBrainsMonoFontFamily
import top.wsdx233.gadgeter.ui.theme.OnAmberWarningContainer

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ApkInspectorBottomSheet(
    report: ApkInspector.InspectionReport?,
    isLoading: Boolean,
    onStartPatching: (preferredClass: String?, preferredHook: String, safeWrapper: Boolean) -> Unit,
    onQueueXRayDeletes: ((List<String>) -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selectedClass by remember(report) { mutableStateOf<String?>(null) } // null = Auto
    var selectedHook by remember(report) { mutableStateOf("auto") }
    var safeWrapper by remember(report) { mutableStateOf(false) }
    var browseDexMode by remember(report) { mutableStateOf(false) }
    var dexQuery by remember(report) { mutableStateOf("") }
    var dexResults by remember(report) { mutableStateOf<List<String>>(emptyList()) }
    var dexScanning by remember(report) { mutableStateOf(false) }
    var dexError by remember(report) { mutableStateOf<String?>(null) }
    var showElfAnalyzer by remember(report) { mutableStateOf(false) }
    var showXRaySheet by remember(report) { mutableStateOf(false) }
    var showRadarSheet by remember(report) { mutableStateOf(false) }
    var showUniverseSheet by remember(report) { mutableStateOf(false) }
    var diffCompareFile by remember(report) { mutableStateOf<File?>(null) }

    val diffPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch(Dispatchers.IO) {
                val dest = File(context.cacheDir, "diff_compare_target.apk")
                runCatching {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        FileOutputStream(dest).use { output -> input.copyTo(output, 128 * 1024) }
                    }
                    diffCompareFile = dest
                }
            }
        }
    }

    LaunchedEffect(report, browseDexMode, dexQuery) {
        if (report == null || !browseDexMode || report.isBundleArchive) return@LaunchedEffect
        dexScanning = true
        dexError = null
        delay(180L)
        val res = ApkInspector.browseDexClasses(
            apkFile = report.file,
            query = dexQuery,
            preferredPackage = report.packageName,
            maxResults = 120,
            tempDir = context.cacheDir.resolve("dex_browser_tmp").apply { mkdirs() }
        )
        dexResults = res.classes
        dexError = res.error
        dexScanning = false
    }

    val hookOptions = listOf(
        "auto" to stringResource(R.string.summary_auto),
        "clinit" to "<clinit>",
        "attachBaseContext" to "attachBase",
        "onCreate" to "onCreate"
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.9f)
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stringResource(R.string.inspector_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground
                )
                if (report != null && !isLoading) {
                    val (badgeBg, badgeFg) = when (report.feasibilityLevel) {
                        "HIGH" -> EmeraldSuccessContainer to EmeraldSuccess
                        "MEDIUM" -> AmberWarningContainer to AmberWarning
                        else -> MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.error
                    }
                    Surface(
                        shape = RoundedCornerShape(99.dp),
                        color = badgeBg
                    ) {
                        Text(
                            text = "${stringResource(R.string.inspector_score_short)} ${report.feasibilityScore}",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = JetBrainsMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            color = badgeFg,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(12.dp))

            if (isLoading || report == null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = stringResource(R.string.loading),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                // Summary header card
                GroupedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(MaterialTheme.colorScheme.primary),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = report.displayName.firstOrNull()?.uppercase() ?: "A",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = report.displayName,
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val subtitle = buildString {
                                    if (report.packageName.isNotBlank()) append(report.packageName)
                                    else append(report.file.name)
                                    if (report.versionName.isNotBlank()) append(" · v${report.versionName}")
                                }
                                Text(
                                    text = subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        GroupedDivider()

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            InspectorStat(
                                label = "SDK",
                                value = if (report.minSdkVersion.isNotBlank()) "${report.minSdkVersion} / ${report.targetSdkVersion}" else "—",
                                modifier = Modifier.weight(1f)
                            )
                            InspectorStat(
                                label = stringResource(R.string.report_size),
                                value = String.format("%.1f MB", report.fileSizeBytes / (1024f * 1024f)),
                                modifier = Modifier.weight(1f)
                            )
                            InspectorStat(
                                label = if (report.isBundleArchive) stringResource(R.string.report_splits) else "DEX",
                                value = if (report.isBundleArchive) "${report.splitCount + 1}" else "${report.dexCount}",
                                modifier = Modifier.weight(1f)
                            )
                        }

                        if (report.abis.isNotEmpty()) {
                            Text(
                                text = "${stringResource(R.string.report_abis)}: ${report.abis.joinToString(", ")}",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = JetBrainsMonoFontFamily,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        if (!report.isBundleArchive) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Surface(
                                    onClick = { showUniverseSheet = true },
                                    shape = RoundedCornerShape(10.dp),
                                    color = EmeraldSuccessContainer,
                                    border = BorderStroke(1.dp, EmeraldSuccess.copy(alpha = 0.55f)),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("inspector_open_universe_button")
                                ) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier.padding(horizontal = 12.dp)
                                    ) {
                                        Text(
                                            text = stringResource(R.string.universe_button),
                                            style = MaterialTheme.typography.labelSmall,
                                            fontFamily = JetBrainsMonoFontFamily,
                                            fontWeight = FontWeight.Bold,
                                            color = EmeraldSuccess,
                                            maxLines = 1
                                        )
                                    }
                                }
                                InspectorToolPill(
                                    label = stringResource(R.string.elf_analyzer_button),
                                    testTag = "inspector_open_elf_analyzer_button",
                                    onClick = { showElfAnalyzer = true }
                                )
                                InspectorToolPill(
                                    label = stringResource(R.string.xray_button),
                                    testTag = "inspector_open_xray_button",
                                    onClick = { showXRaySheet = true }
                                )
                                InspectorToolPill(
                                    label = stringResource(R.string.radar_button),
                                    testTag = "inspector_open_radar_button",
                                    onClick = { showRadarSheet = true }
                                )
                                InspectorToolPill(
                                    label = stringResource(R.string.diff_button),
                                    testTag = "inspector_open_diff_button",
                                    onClick = { diffPickerLauncher.launch(arrayOf("application/vnd.android.package-archive", "*/*")) }
                                )
                            }
                        }

                        if (report.detectedFrameworks.isNotEmpty()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                report.detectedFrameworks.forEach { fw ->
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant
                                    ) {
                                        Text(
                                            text = fw,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                if (report.detectedPackerHint != null) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        color = AmberWarningContainer
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Warning,
                                contentDescription = null,
                                tint = AmberWarning,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = stringResource(R.string.inspector_packer_hint, report.detectedPackerHint),
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                color = OnAmberWarningContainer
                            )
                        }
                    }
                }

                report.compatibilityReport?.let { compat ->
                    Spacer(modifier = Modifier.height(8.dp))
                    val (cardBg, accentFg, levelLabel) = when (compat.level) {
                        PreBuildCompatibilityChecker.Level.HIGH -> Triple(
                            EmeraldSuccessContainer,
                            EmeraldSuccess,
                            stringResource(R.string.compat_level_high)
                        )
                        PreBuildCompatibilityChecker.Level.MODERATE -> Triple(
                            AmberWarningContainer,
                            AmberWarning,
                            stringResource(R.string.compat_level_medium)
                        )
                        PreBuildCompatibilityChecker.Level.LIMITED -> Triple(
                            MaterialTheme.colorScheme.errorContainer,
                            MaterialTheme.colorScheme.error,
                            stringResource(R.string.compat_level_low)
                        )
                    }
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("inspector_compat_card"),
                        shape = RoundedCornerShape(12.dp),
                        color = cardBg,
                        border = BorderStroke(1.dp, accentFg.copy(alpha = 0.35f))
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = stringResource(R.string.compat_card_title),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "${compat.score}/100 · $levelLabel",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    color = accentFg
                                )
                            }
                            compat.findings.take(4).forEach { f ->
                                val dotColor = when (f.severity) {
                                    PreBuildCompatibilityChecker.Severity.OK -> EmeraldSuccess
                                    PreBuildCompatibilityChecker.Severity.CRITICAL -> MaterialTheme.colorScheme.error
                                    PreBuildCompatibilityChecker.Severity.WARN -> AmberWarning
                                    PreBuildCompatibilityChecker.Severity.INFO -> MaterialTheme.colorScheme.onSurfaceVariant
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(6.dp)
                                            .clip(CircleShape)
                                            .background(dotColor)
                                    )
                                    Text(
                                        text = f.message,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.88f),
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            Text(
                                text = compat.autoTuneNote,
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = JetBrainsMonoFontFamily,
                                color = accentFg,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Anti-crash safe loadLibrary wrapper switch
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { safeWrapper = !safeWrapper }
                        .testTag("inspector_safe_wrapper_row")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(
                                text = stringResource(R.string.inspector_safe_wrapper_title),
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = stringResource(R.string.inspector_safe_wrapper_desc),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Switch(
                            checked = safeWrapper,
                            onCheckedChange = { safeWrapper = it },
                            modifier = Modifier.testTag("inspector_safe_wrapper_switch")
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Hook Method selector
                Text(
                    text = stringResource(R.string.inspector_hook_method),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    hookOptions.forEach { (key, label) ->
                        val active = selectedHook == key
                        Surface(
                            onClick = { selectedHook = key },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("hook_option_$key"),
                            shape = RoundedCornerShape(10.dp),
                            color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                            border = BorderStroke(
                                1.dp,
                                if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                            )
                        ) {
                            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 4.dp)) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                    color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Target class header + Manifest / Browse DEX toggle
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = stringResource(R.string.inspector_target_class),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (!report.isBundleArchive) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(
                                selected = !browseDexMode,
                                onClick = { browseDexMode = false },
                                label = { Text(stringResource(R.string.inspector_tab_manifest)) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primary,
                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                                ),
                                modifier = Modifier.testTag("inspector_tab_manifest_chip")
                            )
                            FilterChip(
                                selected = browseDexMode,
                                onClick = { browseDexMode = true },
                                label = { Text(stringResource(R.string.inspector_tab_dex)) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primary,
                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                                ),
                                modifier = Modifier.testTag("inspector_tab_dex_chip")
                            )
                        }
                    }
                }

                if (browseDexMode) {
                    Spacer(modifier = Modifier.height(6.dp))
                    OutlinedTextField(
                        value = dexQuery,
                        onValueChange = { dexQuery = it },
                        placeholder = { Text(stringResource(R.string.inspector_dex_search_hint)) },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("inspector_dex_search_input")
                    )
                }

                Spacer(modifier = Modifier.height(6.dp))

                val autoTargetLabel = stringResource(R.string.inspector_auto_target)
                val manifestOptions: List<Pair<String?, String>> = remember(report, autoTargetLabel) {
                    buildList {
                        add(null to autoTargetLabel)
                        report.candidateClasses.take(25).forEach { cls ->
                            add(cls to cls)
                        }
                    }
                }

                GroupedCard(modifier = Modifier.weight(1f, fill = true)) {
                    when {
                        browseDexMode && dexScanning -> {
                            Box(
                                modifier = Modifier.fillMaxWidth().padding(24.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(26.dp), strokeWidth = 2.dp)
                            }
                        }
                        browseDexMode && dexError != null -> {
                            Box(
                                modifier = Modifier.fillMaxWidth().padding(20.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = dexError ?: "",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                        browseDexMode -> {
                            LazyColumn(modifier = Modifier.fillMaxWidth()) {
                                if (dexResults.isEmpty()) {
                                    item {
                                        Box(
                                            modifier = Modifier.fillMaxWidth().padding(24.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = stringResource(R.string.inspector_dex_empty),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                } else {
                                    itemsIndexed(dexResults) { idx, cls ->
                                        val isSelected = selectedClass == cls
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .heightIn(min = 50.dp)
                                                .clickable { selectedClass = cls }
                                                .padding(horizontal = 14.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = cls.substringAfterLast('.'),
                                                    style = MaterialTheme.typography.bodySmall,
                                                    fontFamily = JetBrainsMonoFontFamily,
                                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = cls.substringBeforeLast('.', ""),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontFamily = JetBrainsMonoFontFamily,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            SelectionCheckIndicator(selected = isSelected)
                                        }
                                        if (idx < dexResults.lastIndex) GroupedDivider()
                                    }
                                }
                            }
                        }
                        else -> {
                            LazyColumn(modifier = Modifier.fillMaxWidth()) {
                                itemsIndexed(manifestOptions) { idx, (clsKey, label) ->
                                    val isSelected = selectedClass == clsKey
                                    val tag = when {
                                        clsKey == null -> "AUTO"
                                        clsKey == report.applicationClass -> "APP"
                                        clsKey in report.launcherActivities -> "LAUNCHER"
                                        else -> "ACT"
                                    }
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 50.dp)
                                            .clickable { selectedClass = clsKey }
                                            .padding(horizontal = 14.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = MaterialTheme.colorScheme.background
                                        ) {
                                            Text(
                                                text = tag,
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                        Spacer(modifier = Modifier.width(10.dp))
                                        Text(
                                            text = if (clsKey == null) label else label.substringAfterLast('.'),
                                            style = MaterialTheme.typography.bodySmall,
                                            fontFamily = if (clsKey != null) JetBrainsMonoFontFamily else null,
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        SelectionCheckIndicator(selected = isSelected)
                                    }
                                    if (idx < manifestOptions.lastIndex) GroupedDivider()
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 50.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.cancel),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Button(
                        onClick = { onStartPatching(selectedClass, selectedHook, safeWrapper) },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        modifier = Modifier
                            .weight(1.4f)
                            .heightIn(min = 50.dp)
                            .testTag("inspector_start_patch_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.inspector_start_patching),
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }

    if (showElfAnalyzer && report != null && !report.isBundleArchive) {
        ElfAnalyzerSheet(
            apkFile = report.file,
            onDismiss = { showElfAnalyzer = false }
        )
    }

    if (showXRaySheet && report != null && !report.isBundleArchive) {
        ApkXRaySheet(
            apkFile = report.file,
            onQueueDeletes = onQueueXRayDeletes,
            onDismiss = { showXRaySheet = false }
        )
    }

    if (showRadarSheet && report != null && !report.isBundleArchive) {
        ManifestRadarSheet(
            apkFile = report.file,
            onSelectTargetClass = { cls -> selectedClass = cls },
            onDismiss = { showRadarSheet = false }
        )
    }

    if (showUniverseSheet && report != null && !report.isBundleArchive) {
        ApkUniverseSheet(
            report = report,
            onDismiss = { showUniverseSheet = false }
        )
    }

    val compareFile = diffCompareFile
    if (compareFile != null && report != null) {
        ApkDiffSheet(
            baseApk = report.file,
            targetApk = compareFile,
            onDismiss = { diffCompareFile = null }
        )
    }
}

@Composable
private fun InspectorToolPill(
    label: String,
    testTag: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .heightIn(min = 48.dp)
            .testTag(testTag)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 12.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontFamily = JetBrainsMonoFontFamily,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun InspectorStat(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
