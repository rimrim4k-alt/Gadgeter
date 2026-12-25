package top.wsdx233.gadgeter.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.wsdx233.gadgeter.R
import top.wsdx233.gadgeter.patcher.ManifestDiffBuilder
import top.wsdx233.gadgeter.ui.theme.ConsoleBackground
import top.wsdx233.gadgeter.ui.theme.ConsoleError
import top.wsdx233.gadgeter.ui.theme.ConsolePrompt
import top.wsdx233.gadgeter.ui.theme.ConsoleText
import top.wsdx233.gadgeter.ui.theme.JetBrainsMonoFontFamily

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ManifestDiffSheet(
    payload: ManifestDiffBuilder.DiagnosticPayload,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var changesOnly by remember { mutableStateOf(true) }

    val diff = payload.diff
    val displayedLines = remember(diff, changesOnly) {
        if (diff == null) emptyList()
        else if (changesOnly) ManifestDiffBuilder.filterWithContext(diff.lines, contextLines = 2)
        else diff.lines
    }

    val diffCopiedMsg = stringResource(R.string.manifest_diff_copied)
    val reportExportedMsg = stringResource(R.string.report_exported)

    val exportTxtLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri != null) {
            runCatching {
                val content = ManifestDiffBuilder.formatDiagnosticText(payload)
                context.contentResolver.openOutputStream(uri)?.use { it.write(content.toByteArray()) }
                Toast.makeText(context, reportExportedMsg, Toast.LENGTH_SHORT).show()
            }.onFailure {
                Toast.makeText(context, it.message ?: "Export failed", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val exportJsonLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            runCatching {
                val content = ManifestDiffBuilder.formatDiagnosticJson(payload)
                context.contentResolver.openOutputStream(uri)?.use { it.write(content.toByteArray()) }
                Toast.makeText(context, reportExportedMsg, Toast.LENGTH_SHORT).show()
            }.onFailure {
                Toast.makeText(context, it.message ?: "Export failed", Toast.LENGTH_SHORT).show()
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.manifest_diff_title),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    val added = diff?.addedCount ?: 0
                    val removed = diff?.removedCount ?: 0
                    Text(
                        text = "+$added / -$removed · ${payload.packageName.ifBlank { "APK" }}",
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("close_manifest_diff_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.cancel),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Split merge & conflicts summary when applicable
            if (payload.mergedSplitNames.isNotEmpty() || payload.skippedConflicts.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "${stringResource(R.string.split_merge_details)} (${payload.bundleType})",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = payload.mergedSplitNames.joinToString(", "),
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = JetBrainsMonoFontFamily,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (payload.skippedConflicts.isNotEmpty()) {
                            Text(
                                text = stringResource(R.string.split_conflicts_count, payload.skippedConflicts.size),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }

            // Changes only / Full toggle
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilterChip(
                    selected = changesOnly,
                    onClick = { changesOnly = true },
                    label = { Text(stringResource(R.string.manifest_diff_changes_only)) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primary,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    modifier = Modifier.testTag("diff_changes_only_chip")
                )
                FilterChip(
                    selected = !changesOnly,
                    onClick = { changesOnly = false },
                    label = { Text(stringResource(R.string.manifest_diff_full)) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primary,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    modifier = Modifier.testTag("diff_full_chip")
                )
            }

            // Diff console view
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = ConsoleBackground,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 160.dp, max = 340.dp)
            ) {
                if (displayedLines.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = stringResource(R.string.manifest_diff_no_changes),
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = JetBrainsMonoFontFamily,
                            color = ConsoleText
                        )
                    }
                } else {
                    val hScroll = rememberScrollState()
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(hScroll)
                            .padding(vertical = 8.dp)
                    ) {
                        items(displayedLines) { line ->
                            val bg = when (line.kind) {
                                ManifestDiffBuilder.DiffKind.ADDED -> Color(0xFF0A3A2A)
                                ManifestDiffBuilder.DiffKind.REMOVED -> Color(0xFF421A1A)
                                ManifestDiffBuilder.DiffKind.UNCHANGED -> Color.Transparent
                            }
                            val prefix = when (line.kind) {
                                ManifestDiffBuilder.DiffKind.ADDED -> "+"
                                ManifestDiffBuilder.DiffKind.REMOVED -> "-"
                                ManifestDiffBuilder.DiffKind.UNCHANGED -> " "
                            }
                            val fg = when (line.kind) {
                                ManifestDiffBuilder.DiffKind.ADDED -> ConsolePrompt
                                ManifestDiffBuilder.DiffKind.REMOVED -> ConsoleError
                                ManifestDiffBuilder.DiffKind.UNCHANGED -> ConsoleText
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(bg)
                                    .padding(horizontal = 12.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "$prefix ",
                                    color = fg,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = line.text,
                                    color = fg,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontSize = 11.sp,
                                    softWrap = false
                                )
                            }
                        }
                    }
                }
            }

            // Actions row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        val txt = if (diff != null) ManifestDiffBuilder.formatDiffAsText(diff, changesOnly)
                        else ManifestDiffBuilder.formatDiagnosticText(payload)
                        val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cb.setPrimaryClip(ClipData.newPlainText("Manifest Diff", txt))
                        Toast.makeText(context, diffCopiedMsg, Toast.LENGTH_SHORT).show()
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("copy_manifest_diff_button")
                ) {
                    Text(
                        text = stringResource(R.string.manifest_diff_copy),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }

                OutlinedButton(
                    onClick = {
                        val baseName = payload.packageName.ifBlank { "gadgeter" }.replace(Regex("[^A-Za-z0-9._-]"), "_")
                        exportTxtLauncher.launch("${baseName}_diagnostics.txt")
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("export_diag_txt_button")
                ) {
                    Text(
                        text = stringResource(R.string.export_report_txt),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }

                Button(
                    onClick = {
                        val baseName = payload.packageName.ifBlank { "gadgeter" }.replace(Regex("[^A-Za-z0-9._-]"), "_")
                        exportJsonLauncher.launch("${baseName}_diagnostics.json")
                    },
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("export_diag_json_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Share,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.export_report_json),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
            }
        }
    }
}
