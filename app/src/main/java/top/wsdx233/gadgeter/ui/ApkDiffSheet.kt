package top.wsdx233.gadgeter.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.wsdx233.gadgeter.R
import top.wsdx233.gadgeter.patcher.ApkDiffEngine
import top.wsdx233.gadgeter.patcher.TurboStreamingEngine
import top.wsdx233.gadgeter.ui.components.GroupedCard
import top.wsdx233.gadgeter.ui.components.GroupedDivider
import top.wsdx233.gadgeter.ui.components.WrapFlowRow
import top.wsdx233.gadgeter.ui.theme.AmberWarning
import top.wsdx233.gadgeter.ui.theme.AmberWarningContainer
import top.wsdx233.gadgeter.ui.theme.EmeraldSuccess
import top.wsdx233.gadgeter.ui.theme.EmeraldSuccessContainer
import top.wsdx233.gadgeter.ui.theme.JetBrainsMonoFontFamily
import java.io.File
import java.util.Locale
import kotlin.math.abs

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ApkDiffSheet(
    baseApk: File,
    targetApk: File,
    onDismiss: () -> Unit
) {
    var report by remember(baseApk, targetApk) { mutableStateOf<ApkDiffEngine.DiffReport?>(null) }
    var loading by remember(baseApk, targetApk) { mutableStateOf(true) }
    var query by remember(baseApk, targetApk) { mutableStateOf("") }

    LaunchedEffect(baseApk, targetApk) {
        loading = true
        report = withContext(Dispatchers.IO) { ApkDiffEngine.compare(baseApk, targetApk) }
        loading = false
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
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.diff_title),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "${baseApk.name} → ${targetApk.name}",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = onDismiss, modifier = Modifier.testTag("diff_close_button")) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.cancel),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            val current = report
            when {
                loading || current == null -> {
                    Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                    }
                }
                current.error != null -> {
                    Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                        Text(current.error, color = MaterialTheme.colorScheme.error)
                    }
                }
                else -> {
                    // Summary metrics card
                    GroupedCard(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                DiffStat("+${current.addedCount}", "ADD", EmeraldSuccess, Modifier.weight(1f))
                                DiffStat("-${current.removedCount}", "DEL", MaterialTheme.colorScheme.error, Modifier.weight(1f))
                                DiffStat("~${current.modifiedCount}", "MOD", AmberWarning, Modifier.weight(1f))
                                val deltaLabel = (if (current.sizeDeltaBytes >= 0) "+" else "-") +
                                    TurboStreamingEngine.formatBytes(abs(current.sizeDeltaBytes))
                                DiffStat(deltaLabel, "DELTA", MaterialTheme.colorScheme.onSurface, Modifier.weight(1.3f))
                            }

                            if (current.baseVersion != current.targetVersion || current.abisAdded.isNotEmpty() || current.abisRemoved.isNotEmpty()) {
                                GroupedDivider()
                                WrapFlowRow(horizontalSpacing = 6.dp, verticalSpacing = 6.dp) {
                                    if (current.baseVersion.isNotBlank() || current.targetVersion.isNotBlank()) {
                                        Text(
                                            text = "v${current.baseVersion.ifBlank { "?" }} → v${current.targetVersion.ifBlank { "?" }}",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontFamily = JetBrainsMonoFontFamily,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    current.abisAdded.forEach { abi ->
                                        DeltaChip("+$abi", EmeraldSuccessContainer, EmeraldSuccess)
                                    }
                                    current.abisRemoved.forEach { abi ->
                                        DeltaChip("-$abi", MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.error)
                                    }
                                }
                            }

                            if (current.permissionsAdded.isNotEmpty() || current.permissionsRemoved.isNotEmpty()) {
                                GroupedDivider()
                                WrapFlowRow(horizontalSpacing = 6.dp, verticalSpacing = 6.dp) {
                                    current.permissionsAdded.forEach { p ->
                                        DeltaChip("+${p.substringAfterLast('.')}", AmberWarningContainer, AmberWarning)
                                    }
                                    current.permissionsRemoved.forEach { p ->
                                        DeltaChip("-${p.substringAfterLast('.')}", EmeraldSuccessContainer, EmeraldSuccess)
                                    }
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = { Text(stringResource(R.string.diff_search_hint)) },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("diff_search_input")
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    val q = query.trim().lowercase(Locale.US)
                    val filtered = remember(current.changes, q) {
                        if (q.isEmpty()) current.changes
                        else current.changes.filter { it.path.lowercase(Locale.US).contains(q) }
                    }

                    if (filtered.isEmpty()) {
                        Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                            Text(
                                text = stringResource(R.string.diff_no_changes),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else {
                        GroupedCard(modifier = Modifier.weight(1f)) {
                            LazyColumn(modifier = Modifier.fillMaxWidth()) {
                                itemsIndexed(filtered) { idx, item ->
                                    val (tag, bg, fg) = when (item.kind) {
                                        ApkDiffEngine.ChangeKind.ADDED -> Triple("+", EmeraldSuccessContainer, EmeraldSuccess)
                                        ApkDiffEngine.ChangeKind.REMOVED -> Triple("-", MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.error)
                                        ApkDiffEngine.ChangeKind.MODIFIED -> Triple("~", AmberWarningContainer, AmberWarning)
                                    }
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 9.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Surface(shape = RoundedCornerShape(5.dp), color = bg) {
                                            Text(
                                                text = tag,
                                                style = MaterialTheme.typography.labelSmall,
                                                fontFamily = JetBrainsMonoFontFamily,
                                                fontWeight = FontWeight.Bold,
                                                color = fg,
                                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                            )
                                        }
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = item.path.substringAfterLast('/'),
                                                style = MaterialTheme.typography.bodySmall,
                                                fontFamily = JetBrainsMonoFontFamily,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = item.path,
                                                style = MaterialTheme.typography.labelSmall,
                                                fontFamily = JetBrainsMonoFontFamily,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        Spacer(modifier = Modifier.width(8.dp))
                                        val deltaText = (if (item.deltaBytes >= 0) "+" else "-") +
                                            TurboStreamingEngine.formatBytes(abs(item.deltaBytes))
                                        Text(
                                            text = deltaText,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontFamily = JetBrainsMonoFontFamily,
                                            fontWeight = FontWeight.Bold,
                                            color = fg
                                        )
                                    }
                                    if (idx < filtered.lastIndex) GroupedDivider()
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
private fun DiffStat(value: String, label: String, color: androidx.compose.ui.graphics.Color, modifier: Modifier = Modifier) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            fontFamily = JetBrainsMonoFontFamily,
            fontWeight = FontWeight.Bold,
            color = color,
            maxLines = 1
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun DeltaChip(text: String, bg: androidx.compose.ui.graphics.Color, fg: androidx.compose.ui.graphics.Color) {
    Surface(shape = RoundedCornerShape(6.dp), color = bg) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontFamily = JetBrainsMonoFontFamily,
            fontWeight = FontWeight.SemiBold,
            color = fg,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
        )
    }
}
