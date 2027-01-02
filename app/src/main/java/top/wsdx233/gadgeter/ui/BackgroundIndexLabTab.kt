package top.wsdx233.gadgeter.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.work.WorkInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.wsdx233.gadgeter.R
import top.wsdx233.gadgeter.data.BackgroundSearchIndexStore
import top.wsdx233.gadgeter.ui.components.GroupedCard
import top.wsdx233.gadgeter.ui.components.GroupedDivider
import top.wsdx233.gadgeter.ui.components.PulseStatusDot
import top.wsdx233.gadgeter.ui.theme.AmberWarning
import top.wsdx233.gadgeter.ui.theme.ConsoleBackground
import top.wsdx233.gadgeter.ui.theme.EmeraldSuccess
import top.wsdx233.gadgeter.ui.theme.JetBrainsMonoFontFamily
import top.wsdx233.gadgeter.work.BackgroundIndexWorker
import java.io.File

@Composable
fun BackgroundIndexLabTabContent(apkFile: File) {
    val context = LocalContext.current
    val apkKey = remember(apkFile.absolutePath, apkFile.length(), apkFile.lastModified()) {
        BackgroundSearchIndexStore.computeApkKey(apkFile)
    }

    val workInfos by remember(apkKey) {
        BackgroundIndexWorker.observe(context, apkKey)
    }.collectAsState(initial = emptyList())
    val activeInfo = workInfos.firstOrNull()
    val isRunning = activeInfo?.state == WorkInfo.State.RUNNING || activeInfo?.state == WorkInfo.State.ENQUEUED
    val progressPct = activeInfo?.progress?.getInt(BackgroundIndexWorker.KEY_PROGRESS, 0) ?: 0
    val stageName = activeInfo?.progress?.getString(BackgroundIndexWorker.KEY_STAGE).orEmpty()

    var summary by remember(apkKey) { mutableStateOf<BackgroundSearchIndexStore.IndexSummary?>(null) }
    var searchQuery by remember(apkKey) { mutableStateOf("") }
    var category by remember(apkKey) { mutableStateOf("ALL") }
    var results by remember(apkKey) { mutableStateOf<List<BackgroundSearchIndexStore.IndexedToken>>(emptyList()) }

    LaunchedEffect(apkKey, activeInfo?.state) {
        summary = withContext(Dispatchers.IO) {
            BackgroundSearchIndexStore(context).use { it.getSummary(apkKey) }
        }
    }

    LaunchedEffect(apkKey, searchQuery, category, summary?.indexedAtMs) {
        if (summary == null) {
            results = emptyList()
            return@LaunchedEffect
        }
        results = withContext(Dispatchers.IO) {
            BackgroundSearchIndexStore(context).use {
                it.search(apkKey, query = searchQuery, categoryFilter = category, limit = 100)
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Command header card
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = ConsoleBackground,
            border = BorderStroke(
                1.dp,
                (if (isRunning) AmberWarning else EmeraldSuccess).copy(alpha = 0.35f)
            )
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    PulseStatusDot(
                        active = isRunning || summary != null,
                        color = if (isRunning) AmberWarning else EmeraldSuccess
                    )
                    Text(
                        text = "WORKMANAGER · FTS4 · COMPRESS",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        color = if (isRunning) AmberWarning else EmeraldSuccess
                    )
                }
                val meta = when {
                    isRunning -> stringResource(R.string.bg_status_running, stageName.ifBlank { "INIT" }, progressPct)
                    summary != null -> stringResource(
                        R.string.bg_status_ready,
                        summary!!.totalTokens,
                        summary!!.elapsedMs
                    )
                    else -> stringResource(R.string.bg_status_idle)
                }
                Text(
                    text = meta,
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = JetBrainsMonoFontFamily,
                    color = Color(0xFFB5C0CA)
                )
                if (isRunning) {
                    LinearProgressIndicator(
                        progress = { (progressPct / 100f).coerceIn(0.05f, 1f) },
                        color = AmberWarning,
                        trackColor = Color.White.copy(alpha = 0.12f),
                        modifier = Modifier.fillMaxWidth().height(5.dp)
                    )
                }
            }
        }

        // Manual re-index trigger
        Button(
            onClick = { BackgroundIndexWorker.enqueue(context, apkFile, force = true) },
            enabled = !isRunning,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("bg_index_trigger_btn")
        ) {
            Text(
                text = stringResource(
                    if (isRunning) R.string.bg_indexing_btn else R.string.bg_reindex_btn
                ),
                maxLines = 1
            )
        }

        // Archive audit card (powered by Apache Commons Compress)
        summary?.let { s ->
            GroupedCard(modifier = Modifier.fillMaxWidth().testTag("bg_archive_audit_card")) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = stringResource(R.string.bg_audit_title),
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        color = EmeraldSuccess
                    )
                    Text(
                        text = "${s.totalEntries} entries · ${s.compressionRatioPercent}% saved · ${s.duplicateEntries} dup · ${s.encryptedEntries} enc · ${s.symlinkEntries} link",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        color = if (s.duplicateEntries > 0 || s.encryptedEntries > 0) AmberWarning else MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }

        // Unified FTS4 instant search bar
        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = { Text(stringResource(R.string.bg_search_hint)) },
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth().testTag("bg_fts_search_input")
        )

        // Category pills
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf("ALL", "RES", "ELF", "DEX", "ARCHIVE").forEach { cat ->
                FilterChip(
                    selected = category == cat,
                    onClick = { category = cat },
                    label = { Text(cat, fontFamily = JetBrainsMonoFontFamily, maxLines = 1) },
                    modifier = Modifier.heightIn(min = 48.dp)
                )
            }
        }

        if (results.isEmpty()) {
            Box(modifier = Modifier.fillMaxWidth().padding(20.dp), contentAlignment = Alignment.Center) {
                Text(
                    text = stringResource(R.string.bg_no_results),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            GroupedCard(modifier = Modifier.fillMaxWidth().testTag("bg_fts_results_list")) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    results.take(80).forEachIndexed { idx, tok ->
                        val catColor = when (tok.category) {
                            "RES" -> EmeraldSuccess
                            "ELF" -> AmberWarning
                            "DEX" -> Color(0xFF38BDF8)
                            else -> Color(0xFFA78BFA)
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(5.dp),
                                color = catColor.copy(alpha = 0.16f)
                            ) {
                                Text(
                                    text = tok.category,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = catColor,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                Text(
                                    text = tok.title,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (tok.detail.isNotBlank()) {
                                    Text(
                                        text = tok.detail,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = JetBrainsMonoFontFamily,
                                        fontSize = 10.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                        if (idx < results.take(80).lastIndex) GroupedDivider()
                    }
                }
            }
        }
    }
}
