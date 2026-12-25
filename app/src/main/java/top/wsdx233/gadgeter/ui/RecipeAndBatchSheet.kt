package top.wsdx233.gadgeter.ui

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.wsdx233.gadgeter.R
import top.wsdx233.gadgeter.patcher.ApkSignerUtil
import top.wsdx233.gadgeter.patcher.GpackRecipeEngine
import top.wsdx233.gadgeter.patcher.GpackRecipeEngine.BatchItemStatus
import top.wsdx233.gadgeter.patcher.GpackRecipeEngine.BatchOutcome
import top.wsdx233.gadgeter.patcher.GpackRecipeEngine.BatchQueueItem
import top.wsdx233.gadgeter.patcher.GpackRecipeEngine.BatchSummary
import top.wsdx233.gadgeter.patcher.GpackRecipeEngine.RecipeBundle
import top.wsdx233.gadgeter.patcher.PatchEngine
import top.wsdx233.gadgeter.ui.components.GroupedCard
import top.wsdx233.gadgeter.ui.components.GroupedDivider
import top.wsdx233.gadgeter.ui.components.SectionHeader
import top.wsdx233.gadgeter.ui.theme.JetBrainsMonoFontFamily
import java.io.File
import java.util.Locale
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecipeAndBatchSheet(
    buildCurrentBundle: (name: String, description: String) -> RecipeBundle,
    onApplyImportedBundle: (GpackRecipeEngine.ImportResult) -> Unit,
    onFlushCurrentConfigToCache: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var selectedTab by remember { mutableIntStateOf(0) } // 0 = .gpack, 1 = Batch
    var recipeName by remember { mutableStateOf("Gadgeter Recipe") }
    var recipeDesc by remember { mutableStateOf("") }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var statusIsError by remember { mutableStateOf(false) }

    var batchItems by remember { mutableStateOf<List<BatchQueueItem>>(emptyList()) }
    var isRunningBatch by remember { mutableStateOf(false) }
    var batchSummary by remember { mutableStateOf<BatchSummary?>(null) }
    var batchJob by remember { mutableStateOf<Job?>(null) }
    var pendingSaveApkPath by remember { mutableStateOf<String?>(null) }

    var previewRefreshKey by remember { mutableIntStateOf(0) }
    var previewBundle by remember { mutableStateOf<RecipeBundle?>(null) }
    var signingInfo by remember { mutableStateOf<ApkSignerUtil.SigningIdentityInfo?>(null) }

    LaunchedEffect(previewRefreshKey) {
        val loaded = withContext(Dispatchers.IO) {
            val b = buildCurrentBundle(
                recipeName.trim().ifBlank { "Gadgeter Recipe" },
                recipeDesc.trim()
            )
            val s = runCatching { ApkSignerUtil.getSigningInfo(context) }.getOrNull()
            b to s
        }
        previewBundle = loaded.first
        signingInfo = loaded.second
    }

    val exportOkTemplate = stringResource(R.string.gpack_export_ok)
    val importOkTemplate = stringResource(R.string.gpack_import_ok)
    val importErrTemplate = stringResource(R.string.gpack_import_error)
    val savedApkTemplate = stringResource(R.string.batch_saved_apk)
    val savedReportMsg = stringResource(R.string.batch_saved_report)

    val exportRecipeLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            runCatching {
                val bundle = withContext(Dispatchers.IO) {
                    val base = buildCurrentBundle(
                        recipeName.trim().ifBlank { "Gadgeter Recipe" },
                        recipeDesc.trim()
                    )
                    base.copy(
                        meta = base.meta.copy(
                            preferredKeystoreLabel = signingInfo?.label.orEmpty(),
                            preferredKeystoreSha256 = signingInfo?.sha256.orEmpty()
                        )
                    )
                }
                val tmp = File(context.cacheDir, "export_${System.currentTimeMillis()}.gpack")
                try {
                    val summary = withContext(Dispatchers.IO) {
                        val s = GpackRecipeEngine.exportGpack(bundle, tmp)
                        context.contentResolver.openOutputStream(uri)?.use { out ->
                            tmp.inputStream().use { inp -> inp.copyTo(out) }
                        } ?: error("Unable to open destination URI")
                        s
                    }
                    val kb = ((summary.archiveBytes + 1023L) / 1024L).toInt().coerceAtLeast(1)
                    statusIsError = false
                    statusMessage = String.format(Locale.US, exportOkTemplate, summary.entryCount, kb)
                } finally {
                    tmp.delete()
                }
            }.onFailure { e ->
                statusIsError = true
                statusMessage = String.format(Locale.US, importErrTemplate, e.message ?: e.javaClass.simpleName)
            }
        }
    }

    val importRecipeLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val tmp = File(context.cacheDir, "import_${System.currentTimeMillis()}.gpack")
            try {
                val result = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { inp ->
                        tmp.outputStream().use { out -> inp.copyTo(out) }
                    } ?: error("Unable to read selected file")
                    val payloadDest = File(context.filesDir, "payload_lab/imported_${System.currentTimeMillis()}")
                    GpackRecipeEngine.importGpack(tmp, payloadDest)
                }
                recipeName = result.bundle.meta.name
                recipeDesc = result.bundle.meta.description
                onApplyImportedBundle(result)
                previewRefreshKey++
                statusIsError = false
                statusMessage = String.format(Locale.US, importOkTemplate, result.bundle.meta.name)
            } catch (e: Exception) {
                statusIsError = true
                statusMessage = String.format(Locale.US, importErrTemplate, e.message ?: e.javaClass.simpleName)
            } finally {
                tmp.delete()
            }
        }
    }

    val addApksLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris: List<Uri> ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            val added = withContext(Dispatchers.IO) {
                val dir = File(context.cacheDir, "batch_in").apply { mkdirs() }
                uris.mapNotNull { uri ->
                    runCatching {
                        val rawName = queryDisplayName(context, uri) ?: "app_${System.currentTimeMillis()}.apk"
                        val safeName = GpackRecipeEngine.sanitizeEntryName(rawName)
                        val dest = File(dir, "${UUID.randomUUID().toString().take(8)}_$safeName")
                        context.contentResolver.openInputStream(uri)?.use { inp ->
                            dest.outputStream().use { out -> inp.copyTo(out) }
                        } ?: return@mapNotNull null
                        BatchQueueItem(
                            id = UUID.randomUUID().toString(),
                            displayName = rawName,
                            inputPath = dest.absolutePath
                        )
                    }.getOrNull()
                }
            }
            if (added.isNotEmpty()) {
                batchItems = batchItems + added
                batchSummary = null
            }
        }
    }

    val saveApkLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/vnd.android.package-archive")
    ) { uri: Uri? ->
        val srcPath = pendingSaveApkPath
        pendingSaveApkPath = null
        if (uri == null || srcPath.isNullOrBlank()) return@rememberLauncherForActivityResult
        scope.launch {
            runCatching {
                val src = File(srcPath)
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        src.inputStream().use { inp -> inp.copyTo(out) }
                    } ?: error("Unable to open destination URI")
                }
                statusIsError = false
                statusMessage = String.format(Locale.US, savedApkTemplate, src.name)
            }.onFailure { e ->
                statusIsError = true
                statusMessage = e.message ?: e.javaClass.simpleName
            }
        }
    }

    val exportReportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { uri: Uri? ->
        val summary = batchSummary ?: return@rememberLauncherForActivityResult
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            runCatching {
                val text = GpackRecipeEngine.formatReport(summary, recipeName.ifBlank { "Active Config" })
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(text.toByteArray(Charsets.UTF_8))
                    } ?: error("Unable to open report URI")
                }
                statusIsError = false
                statusMessage = savedReportMsg
            }
        }
    }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = MaterialTheme.colorScheme.primary,
        unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
        focusedLabelColor = MaterialTheme.colorScheme.primary,
        unfocusedLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
        cursorColor = MaterialTheme.colorScheme.primary
    )

    ModalBottomSheet(
        onDismissRequest = { if (!isRunningBatch) onDismiss() },
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        dragHandle = null
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.gpack_title),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(R.string.gpack_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(
                    onClick = { if (!isRunningBatch) onDismiss() },
                    enabled = !isRunningBatch
                ) {
                    Icon(Icons.Default.Close, contentDescription = stringResource(R.string.cancel))
                }
            }

            // Segmented Tabs
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Row(modifier = Modifier.padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(
                        stringResource(R.string.gpack_tab_recipe),
                        stringResource(R.string.gpack_tab_batch) + if (batchItems.isNotEmpty()) " (${batchItems.size})" else ""
                    ).forEachIndexed { idx, label ->
                        val active = selectedTab == idx
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .clickable { selectedTab = idx }
                                .testTag(if (idx == 0) "gpack_tab_recipe" else "gpack_tab_batch"),
                            shape = RoundedCornerShape(8.dp),
                            color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                    color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            statusMessage?.let { msg ->
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    color = if (statusIsError) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (statusIsError) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                    )
                }
            }

            if (selectedTab == 0) {
                OutlinedTextField(
                    value = recipeName,
                    onValueChange = { recipeName = it },
                    label = { Text(stringResource(R.string.gpack_name_label)) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth().testTag("gpack_name_input")
                )
                OutlinedTextField(
                    value = recipeDesc,
                    onValueChange = { recipeDesc = it },
                    label = { Text(stringResource(R.string.gpack_desc_label)) },
                    maxLines = 2,
                    shape = RoundedCornerShape(12.dp),
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth().testTag("gpack_desc_input")
                )

                SectionHeader(text = stringResource(R.string.gpack_bundle_summary))
                GroupedCard {
                    val pb = previewBundle
                    Column(modifier = Modifier.padding(vertical = 4.dp)) {
                        RecipeSummaryRow("Gadget JSON", if (pb?.gadgetConfigJson?.isNotBlank() == true) "ON" else "—")
                        GroupedDivider()
                        RecipeSummaryRow("Frida Script", if (pb?.scriptCode?.isNotBlank() == true) pb.meta.attachedScriptName.ifBlank { "script.js" } else "—")
                        GroupedDivider()
                        RecipeSummaryRow("Custom CA Cert", if (pb?.customCaPem != null) "PEM" else "—")
                        GroupedDivider()
                        RecipeSummaryRow("Clone Icon", if (pb?.cloneIconPngBytes != null) "PNG" else "—")
                        GroupedDivider()
                        RecipeSummaryRow("Smali Rules", (pb?.smaliConfig?.activeCount() ?: 0).toString())
                        GroupedDivider()
                        RecipeSummaryRow("Payload Lab", (pb?.payloadConfig?.activeCount() ?: 0).toString())
                        GroupedDivider()
                        RecipeSummaryRow("Manifest Surgeon", (pb?.surgeonConfig?.activeCount() ?: 0).toString())
                        GroupedDivider()
                        RecipeSummaryRow("Keystore Meta", signingInfo?.label ?: "Default")
                    }
                }

                Text(
                    text = stringResource(R.string.gpack_no_keys_note),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { importRecipeLauncher.launch(arrayOf("*/*")) },
                        modifier = Modifier.weight(1f).heightIn(min = 50.dp).testTag("gpack_import_button"),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Text(stringResource(R.string.gpack_import_btn), maxLines = 1)
                    }
                    Button(
                        onClick = {
                            val safeBase = GpackRecipeEngine.sanitizeEntryName(
                                recipeName.trim().ifBlank { "gadgeter_recipe" }
                            ).removeSuffix(".gpack")
                            exportRecipeLauncher.launch("$safeBase.gpack")
                        },
                        modifier = Modifier.weight(1f).heightIn(min = 50.dp).testTag("gpack_export_button"),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        )
                    ) {
                        Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.gpack_export_btn), maxLines = 1)
                    }
                }
            } else {
                // Batch Queue Controls
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { addApksLauncher.launch(arrayOf("application/vnd.android.package-archive", "*/*")) },
                        enabled = !isRunningBatch,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("batch_add_apks_button"),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.batch_add_apks), maxLines = 1)
                    }

                    if (isRunningBatch) {
                        Button(
                            onClick = { batchJob?.cancel() },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("batch_cancel_button"),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error,
                                contentColor = MaterialTheme.colorScheme.onError
                            )
                        ) {
                            Icon(Icons.Default.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.batch_cancel_queue), maxLines = 1)
                        }
                    } else {
                        Button(
                            onClick = {
                                if (batchItems.isEmpty()) return@Button
                                isRunningBatch = true
                                batchSummary = null
                                statusMessage = null
                                val snapshot = batchItems
                                batchJob = scope.launch {
                                    try {
                                        val outDir = withContext(Dispatchers.IO) {
                                            onFlushCurrentConfigToCache()
                                            File(context.filesDir, "batch_outputs").apply { mkdirs() }
                                        }
                                        val summary = GpackRecipeEngine.runBatch(
                                            initialItems = snapshot,
                                            onUpdate = { updated ->
                                                scope.launch(Dispatchers.Main.immediate) {
                                                    batchItems = updated
                                                }
                                            },
                                            processor = { item, onProgress ->
                                                val req = withContext(Dispatchers.IO) {
                                                    PatchEngine.loadRequestFromCache(context, item.inputPath)
                                                }
                                                val report = PatchEngine.execute(
                                                    context = context,
                                                    request = req,
                                                    externalListener = object : PatchEngine.Listener {
                                                        override fun onStep(stepIndex: Int, progress: Float, taskLabel: String?) {
                                                            onProgress(progress, taskLabel ?: "Step ${stepIndex + 1}/7")
                                                        }
                                                        override fun onLog(message: String) = Unit
                                                    }
                                                )
                                                val safeName = "${item.id.take(6)}_${report.outputApk.name}"
                                                val savedOut = File(outDir, safeName)
                                                withContext(Dispatchers.IO) {
                                                    report.outputApk.copyTo(savedOut, overwrite = true)
                                                }
                                                BatchOutcome(
                                                    success = true,
                                                    outputPath = savedOut.absolutePath,
                                                    packageName = report.packageName,
                                                    summary = "${report.hookedClass.substringAfterLast('.')} · ${report.injectedAbis.joinToString(",")}"
                                                )
                                            }
                                        )
                                        batchSummary = summary
                                    } catch (_: CancellationException) {
                                        // Items marked CANCELLED by runBatch
                                    } finally {
                                        isRunningBatch = false
                                        batchJob = null
                                    }
                                }
                            },
                            enabled = batchItems.isNotEmpty(),
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("batch_run_button"),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            )
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.batch_run_queue), maxLines = 1)
                        }
                    }
                }

                batchSummary?.let { summary ->
                    GroupedCard {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(
                                    R.string.batch_summary_line,
                                    summary.succeeded,
                                    summary.failed,
                                    summary.cancelled
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedButton(
                                onClick = { exportReportLauncher.launch("gadgeter_batch_report.txt") },
                                modifier = Modifier.heightIn(min = 48.dp),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text(stringResource(R.string.batch_export_report), style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }

                if (batchItems.isEmpty()) {
                    GroupedCard {
                        Text(
                            text = stringResource(R.string.batch_empty_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                } else {
                    GroupedCard {
                        Column {
                            batchItems.forEachIndexed { idx, item ->
                                val badgeLabel = when (item.status) {
                                    BatchItemStatus.QUEUED -> stringResource(R.string.batch_status_queued)
                                    BatchItemStatus.RUNNING -> stringResource(R.string.batch_status_running)
                                    BatchItemStatus.SUCCESS -> stringResource(R.string.batch_status_success)
                                    BatchItemStatus.FAILED -> stringResource(R.string.batch_status_failed)
                                    BatchItemStatus.CANCELLED -> stringResource(R.string.batch_status_cancelled)
                                }
                                val badgeBg = when (item.status) {
                                    BatchItemStatus.SUCCESS -> MaterialTheme.colorScheme.primary
                                    BatchItemStatus.FAILED -> MaterialTheme.colorScheme.errorContainer
                                    BatchItemStatus.RUNNING -> MaterialTheme.colorScheme.primary
                                    else -> MaterialTheme.colorScheme.outline
                                }
                                val badgeFg = when (item.status) {
                                    BatchItemStatus.SUCCESS, BatchItemStatus.RUNNING -> MaterialTheme.colorScheme.onPrimary
                                    BatchItemStatus.FAILED -> MaterialTheme.colorScheme.onErrorContainer
                                    else -> MaterialTheme.colorScheme.onSurface
                                }

                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Surface(shape = RoundedCornerShape(6.dp), color = badgeBg) {
                                            Text(
                                                text = badgeLabel,
                                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                                fontFamily = JetBrainsMonoFontFamily,
                                                fontWeight = FontWeight.Bold,
                                                color = badgeFg,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = item.displayName,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            val subtitle = when (item.status) {
                                                BatchItemStatus.FAILED -> item.errorMessage
                                                BatchItemStatus.SUCCESS -> item.summary
                                                BatchItemStatus.RUNNING -> item.summary
                                                else -> item.packageName
                                            }
                                            if (subtitle.isNotBlank()) {
                                                Text(
                                                    text = subtitle,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = if (item.status == BatchItemStatus.FAILED) {
                                                        MaterialTheme.colorScheme.error
                                                    } else {
                                                        MaterialTheme.colorScheme.onSurfaceVariant
                                                    },
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                        if (item.status == BatchItemStatus.SUCCESS && !item.outputPath.isNullOrBlank()) {
                                            OutlinedButton(
                                                onClick = {
                                                    pendingSaveApkPath = item.outputPath
                                                    saveApkLauncher.launch(File(item.outputPath).name)
                                                },
                                                modifier = Modifier.heightIn(min = 48.dp),
                                                shape = RoundedCornerShape(8.dp)
                                            ) {
                                                Text(stringResource(R.string.batch_save_apk), style = MaterialTheme.typography.labelSmall)
                                            }
                                        } else if (!isRunningBatch) {
                                            IconButton(
                                                onClick = {
                                                    batchItems = batchItems.filterNot { it.id == item.id }
                                                }
                                            ) {
                                                Icon(
                                                    Icons.Default.Delete,
                                                    contentDescription = stringResource(R.string.keystore_remove),
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                        }
                                    }
                                    if (item.status == BatchItemStatus.RUNNING) {
                                        LinearProgressIndicator(
                                            progress = { item.progress.coerceIn(0f, 1f) },
                                            modifier = Modifier.fillMaxWidth().height(4.dp)
                                        )
                                    }
                                }
                                if (idx < batchItems.lastIndex) GroupedDivider()
                            }
                        }
                    }

                    if (!isRunningBatch) {
                        OutlinedButton(
                            onClick = {
                                batchItems = emptyList()
                                batchSummary = null
                            },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text(stringResource(R.string.batch_clear_queue))
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
        }
    }
}

@Composable
private fun RecipeSummaryRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelSmall,
            fontFamily = JetBrainsMonoFontFamily,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

private fun queryDisplayName(context: Context, uri: Uri): String? =
    runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull()
