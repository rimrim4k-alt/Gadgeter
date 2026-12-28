package top.wsdx233.gadgeter.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.wsdx233.gadgeter.R
import top.wsdx233.gadgeter.patcher.PatchEngine
import top.wsdx233.gadgeter.util.PatchDiagnosticsStore
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import top.wsdx233.gadgeter.ui.components.GroupedCard
import top.wsdx233.gadgeter.ui.components.LiveTelemetryHud
import top.wsdx233.gadgeter.ui.components.OrbitalAppBuildHero
import top.wsdx233.gadgeter.ui.components.PulseStatusDot
import top.wsdx233.gadgeter.ui.components.SectionHeader
import top.wsdx233.gadgeter.ui.components.StaggeredReveal
import top.wsdx233.gadgeter.ui.components.pressScale
import top.wsdx233.gadgeter.util.ActiveTargetIconStore
import top.wsdx233.gadgeter.util.BuildBundleExporter
import top.wsdx233.gadgeter.util.BuildTelemetry
import top.wsdx233.gadgeter.ui.theme.ConsoleBackground
import top.wsdx233.gadgeter.ui.theme.ConsoleError
import top.wsdx233.gadgeter.ui.theme.ConsolePrompt
import top.wsdx233.gadgeter.ui.theme.ConsoleText
import top.wsdx233.gadgeter.ui.theme.EmeraldSuccess
import top.wsdx233.gadgeter.ui.theme.EmeraldSuccessContainer
import top.wsdx233.gadgeter.ui.theme.JetBrainsMonoFontFamily
import top.wsdx233.gadgeter.ui.theme.OnEmeraldSuccessContainer

private enum class StepStatus { Pending, Active, Done, Error }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProcessingScreen(
    apkPath: String,
    onComplete: (String) -> Unit,
    onError: (String) -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val logs = remember { mutableStateListOf<String>() }
    var progress by remember { mutableFloatStateOf(0f) }
    var currentStepIndex by remember { mutableIntStateOf(-1) }
    var currentTask by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var turboBannerText by remember { mutableStateOf<String?>(null) }
    val targetSnap by ActiveTargetIconStore.snapshot.collectAsStateWithLifecycle()
    val telemetrySnap by BuildTelemetry.state.collectAsStateWithLifecycle()
    var retryTrigger by remember { mutableIntStateOf(0) }
    var showDiffSheet by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()

    val reportExportedMsg = stringResource(R.string.report_exported)
    val exportLogLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri != null) {
            runCatching {
                val reportText = PatchDiagnosticsStore.getSavedTextReport(context)
                    ?: logs.joinToString("\n")
                context.contentResolver.openOutputStream(uri)?.use { it.write(reportText.toByteArray()) }
                Toast.makeText(context, reportExportedMsg, Toast.LENGTH_SHORT).show()
            }.onFailure {
                Toast.makeText(context, it.message ?: "Export failed", Toast.LENGTH_SHORT).show()
            }
        }
    }

    var entered by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { entered = true }

    val animatedProgress by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 320),
        label = "processingProgress"
    )

    val initTask = stringResource(R.string.initializing)
    val prepTask = stringResource(R.string.preparing_workspace)
    val extractTask = stringResource(R.string.extracting_apk)
    val analyzeTask = stringResource(R.string.analyzing_apk)
    val injectTask = stringResource(R.string.injecting_smali)
    val fridaTask = stringResource(R.string.preparing_frida_gadget)
    val repackTask = stringResource(R.string.repackaging_apk)
    val signTask = stringResource(R.string.signing_apk)
    val compTask = stringResource(R.string.complete)

    val stepLabels = listOf(
        stringResource(R.string.step_unzip),
        stringResource(R.string.step_analyze),
        stringResource(R.string.step_inject),
        stringResource(R.string.step_gadget),
        stringResource(R.string.step_repack),
        stringResource(R.string.step_sign)
    )

    var activeJob by remember { mutableStateOf<Job?>(null) }

    LaunchedEffect(Unit) {
        currentTask = initTask
    }

    fun log(msg: String) {
        coroutineScope.launch(Dispatchers.Main) {
            logs.add(msg)
            if (logs.isNotEmpty()) {
                listState.animateScrollToItem(logs.lastIndex)
            }
        }
    }

    fun updateProgress(value: Float) {
        progress = value
    }

    val stepTasks = listOf(extractTask, analyzeTask, injectTask, fridaTask, repackTask, signTask, compTask)

    LaunchedEffect(retryTrigger) {
        activeJob?.cancel()
        logs.clear()
        errorMessage = null
        turboBannerText = null
        currentStepIndex = -1
        progress = 0.05f
        currentTask = prepTask
        activeJob = coroutineScope.launch(Dispatchers.IO) {
            try {
                val request = PatchEngine.loadRequestFromCache(context, apkPath)
                val report = PatchEngine.execute(
                    context = context,
                    request = request,
                    externalListener = object : PatchEngine.Listener {
                        override fun onStep(stepIndex: Int, progress: Float, taskLabel: String?) {
                            val clamped = progress.coerceIn(0f, 1f)
                            val tag = when (stepIndex) {
                                0 -> "EXTRACT"
                                1 -> "ANALYZE"
                                2 -> "DEX PATCH"
                                3 -> "GADGET"
                                4 -> "TURBO MAX"
                                5 -> "SIGN v1/2/3"
                                else -> "DONE"
                            }
                            BuildTelemetry.update(engineTag = tag, progress = clamped)
                            coroutineScope.launch(Dispatchers.Main) {
                                currentStepIndex = stepIndex
                                currentTask = taskLabel ?: stepTasks.getOrElse(stepIndex) { compTask }
                                updateProgress(clamped)
                            }
                        }

                        override fun onLog(message: String) {
                            if (message.contains("saved on disk", ignoreCase = true) ||
                                message.startsWith("Streamed ") ||
                                message.startsWith("[RAW-MAX") ||
                                message.startsWith("[STREAM")
                            ) {
                                coroutineScope.launch(Dispatchers.Main) {
                                    turboBannerText = message
                                }
                            }
                            log(message)
                        }
                    }
                )

                withContext(Dispatchers.Main) {
                    currentStepIndex = 6
                    progress = 1.0f
                    currentTask = compTask
                    onComplete(report.outputApk.absolutePath)
                }
            } catch (_: CancellationException) {
                withContext(Dispatchers.Main) {
                    onError("Cancelled")
                }
            } catch (e: Exception) {
                log("ERROR: ${e.message}")
                withContext(Dispatchers.Main) {
                    errorMessage = e.message ?: "Unknown Error"
                    currentTask = context.getString(R.string.error_occurred)
                }
            }
        }
    }

    val backHomeInteraction = remember { MutableInteractionSource() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = if (errorMessage != null) stringResource(R.string.error_occurred)
                        else stringResource(R.string.processing),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                },
                actions = {
                    if (errorMessage == null && currentStepIndex < 6) {
                        TextButton(
                            onClick = { activeJob?.cancel() },
                            modifier = Modifier.testTag("cancel_processing_button")
                        ) {
                            Text(
                                text = stringResource(R.string.cancel_processing),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 600.dp)
                    .fillMaxSize()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Error card
                AnimatedVisibility(
                    visible = errorMessage != null,
                    enter = fadeIn(tween(260)) + expandVertically(spring(dampingRatio = 0.85f)),
                    exit = fadeOut(tween(200)) + shrinkVertically()
                ) {
                    GroupedCard(modifier = Modifier.padding(bottom = 16.dp)) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(18.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.errorContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Warning,
                                    contentDescription = stringResource(R.string.error_occurred),
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(28.dp)
                                )
                            }
                            Spacer(modifier = Modifier.height(10.dp))
                            Text(
                                text = stringResource(R.string.processing_failed),
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.error
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f))
                                    .padding(12.dp)
                            ) {
                                Text(
                                    text = errorMessage ?: "",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    textAlign = TextAlign.Start
                                )
                            }
                            Spacer(modifier = Modifier.height(14.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                OutlinedButton(
                                    onClick = { retryTrigger++ },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("error_retry_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Refresh,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = stringResource(R.string.retry_patch),
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1
                                    )
                                }
                                Button(
                                    onClick = { onError(errorMessage ?: "Unknown Error") },
                                    interactionSource = backHomeInteraction,
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.primary,
                                        contentColor = MaterialTheme.colorScheme.onPrimary
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .pressScale(backHomeInteraction)
                                        .testTag("error_back_home_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Home,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = stringResource(R.string.back_to_home),
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            val errorBundleTitle = stringResource(R.string.bundle_share_title)
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (PatchDiagnosticsStore.getLatest() != null) {
                                    TextButton(
                                        onClick = { showDiffSheet = true },
                                        modifier = Modifier.testTag("error_diagnostics_button")
                                    ) {
                                        Text(
                                            text = stringResource(R.string.diagnostics_and_diff),
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                TextButton(
                                    onClick = {
                                        BuildBundleExporter.shareBundle(
                                            context = context,
                                            chooserTitle = errorBundleTitle,
                                            errorMessage = errorMessage,
                                            logs = logs
                                        )
                                    },
                                    modifier = Modifier.testTag("error_share_bundle_button")
                                ) {
                                    Text(
                                        text = stringResource(R.string.bundle_export_btn),
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }
                }

                // Live Turbo Streaming savings banner
                AnimatedVisibility(
                    visible = turboBannerText != null,
                    enter = fadeIn(tween(240)) + expandVertically(spring(dampingRatio = 0.85f)),
                    exit = fadeOut(tween(160)) + shrinkVertically()
                ) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 12.dp)
                            .testTag("processing_turbo_banner"),
                        shape = RoundedCornerShape(12.dp),
                        color = EmeraldSuccessContainer,
                        border = BorderStroke(1.dp, EmeraldSuccess.copy(alpha = 0.35f))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            PulseStatusDot(
                                active = currentStepIndex < 6 && errorMessage == null,
                                color = EmeraldSuccess,
                                dotSize = 7.dp
                            )
                            Text(
                                text = turboBannerText.orEmpty(),
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = JetBrainsMonoFontFamily,
                                fontWeight = FontWeight.SemiBold,
                                color = OnEmeraldSuccessContainer,
                                maxLines = 2
                            )
                        }
                    }
                }

                // Active progress + animated 6-step checklist card
                StaggeredReveal(visible = entered, delayMillis = 0) {
                    GroupedCard(modifier = Modifier.padding(bottom = 18.dp)) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(18.dp)
                        ) {
                            OrbitalAppBuildHero(
                                originalIcon = targetSnap.originalIcon,
                                customIcon = targetSnap.customIcon,
                                appLabel = targetSnap.appLabel,
                                progress = animatedProgress,
                                showCustomIcon = currentStepIndex >= 4 && targetSnap.customIcon != null,
                                isError = errorMessage != null,
                                modifier = Modifier.padding(bottom = 14.dp)
                            )
                            AnimatedVisibility(visible = errorMessage == null) {
                                Column {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        AnimatedContent(
                                            targetState = currentTask,
                                            transitionSpec = { fadeIn(tween(240)) togetherWith fadeOut(tween(180)) },
                                            modifier = Modifier.weight(1f),
                                            label = "taskLabel"
                                        ) { task ->
                                            Text(
                                                text = task,
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                        }
                                        Spacer(modifier = Modifier.width(12.dp))
                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color = MaterialTheme.colorScheme.primary
                                        ) {
                                            Text(
                                                text = "${(animatedProgress * 100).toInt()}%",
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.onPrimary,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                            )
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(12.dp))
                                    LinearProgressIndicator(
                                        progress = { animatedProgress },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(7.dp)
                                            .clip(RoundedCornerShape(99.dp)),
                                        color = MaterialTheme.colorScheme.primary,
                                        trackColor = MaterialTheme.colorScheme.outline,
                                        strokeCap = StrokeCap.Round
                                    )
                                    Spacer(modifier = Modifier.height(16.dp))
                                }
                            }

                            // 6-step visual checklist in clean 2-column grid for compact elegance
                            val pairs = stepLabels.chunked(2)
                            pairs.forEachIndexed { rowIdx, rowItems ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 5.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    rowItems.forEachIndexed { colIdx, label ->
                                        val idx = rowIdx * 2 + colIdx
                                        val status = when {
                                            errorMessage != null && idx == currentStepIndex -> StepStatus.Error
                                            idx < currentStepIndex -> StepStatus.Done
                                            idx == currentStepIndex -> StepStatus.Active
                                            else -> StepStatus.Pending
                                        }
                                        StepChecklistItem(
                                            label = label,
                                            status = status,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Live Telemetry HUD
                AnimatedVisibility(
                    visible = errorMessage == null && (telemetrySnap.active || telemetrySnap.elapsedMs > 0L),
                    enter = fadeIn(tween(240)) + expandVertically(),
                    exit = fadeOut(tween(160)) + shrinkVertically()
                ) {
                    LiveTelemetryHud(
                        snapshot = telemetrySnap,
                        modifier = Modifier.padding(bottom = 12.dp)
                    )
                }

                // Console output card
                StaggeredReveal(
                    visible = entered,
                    delayMillis = 90,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) {
                    Column(modifier = Modifier.fillMaxSize()) {
                        val logCopiedMsg = stringResource(R.string.log_copied)
                        val shareLogTitle = stringResource(R.string.share_log)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            SectionHeader(text = stringResource(R.string.console_output))
                            if (logs.isNotEmpty()) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    TextButton(
                                        onClick = {
                                            val text = logs.joinToString("\n")
                                            val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                            cb.setPrimaryClip(ClipData.newPlainText("Gadgeter Log", text))
                                            Toast.makeText(context, logCopiedMsg, Toast.LENGTH_SHORT).show()
                                        },
                                        modifier = Modifier.testTag("copy_log_button")
                                    ) {
                                        Text(
                                            text = stringResource(R.string.copy_log),
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    TextButton(
                                        onClick = { exportLogLauncher.launch("gadgeter_diagnostics.txt") },
                                        modifier = Modifier.testTag("export_log_button")
                                    ) {
                                        Text(
                                            text = stringResource(R.string.export_log),
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    TextButton(
                                        onClick = {
                                            val text = logs.joinToString("\n")
                                            val send = Intent(Intent.ACTION_SEND).apply {
                                                type = "text/plain"
                                                putExtra(Intent.EXTRA_TEXT, text)
                                            }
                                            context.startActivity(Intent.createChooser(send, shareLogTitle))
                                        },
                                        modifier = Modifier.testTag("share_log_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Share,
                                            contentDescription = shareLogTitle,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }
                        }
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            shape = RoundedCornerShape(16.dp),
                            color = ConsoleBackground
                        ) {
                            LazyColumn(
                                state = listState,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(14.dp)
                            ) {
                                items(logs) { logMsg ->
                                    val isError = logMsg.startsWith("ERROR:")
                                    Row(modifier = Modifier.padding(vertical = 2.dp)) {
                                        Text(
                                            text = "> ",
                                            color = if (isError) ConsoleError else ConsolePrompt,
                                            fontFamily = JetBrainsMonoFontFamily,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            text = logMsg,
                                            color = if (isError) ConsoleError else ConsoleText,
                                            fontFamily = JetBrainsMonoFontFamily,
                                            fontSize = 12.sp,
                                            lineHeight = 17.sp,
                                            fontWeight = if (isError) FontWeight.Bold else FontWeight.Normal
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
            }
        }
    }

    val latestDiag = PatchDiagnosticsStore.getLatest()
    if (showDiffSheet && latestDiag != null) {
        ManifestDiffSheet(
            payload = latestDiag,
            onDismiss = { showDiffSheet = false }
        )
    }
}

@Composable
private fun StepChecklistItem(
    label: String,
    status: StepStatus,
    modifier: Modifier = Modifier
) {
    val infiniteTransition = rememberInfiniteTransition(label = "stepPulse")
    val pulseScale by infiniteTransition.animateFloat(
        initialValue = 0.85f,
        targetValue = 1.25f,
        animationSpec = infiniteRepeatable(
            animation = tween(750, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulseScale"
    )
    val pulseAlpha by infiniteTransition.animateFloat(
        initialValue = 0.45f,
        targetValue = 0.12f,
        animationSpec = infiniteRepeatable(
            animation = tween(750, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulseAlpha"
    )

    val textColor by animateColorAsState(
        targetValue = when (status) {
            StepStatus.Done, StepStatus.Active -> MaterialTheme.colorScheme.onSurface
            StepStatus.Error -> MaterialTheme.colorScheme.error
            StepStatus.Pending -> MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = tween(220),
        label = "stepTextColor"
    )

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically
    ) {
        AnimatedContent(
            targetState = status,
            transitionSpec = {
                scaleIn(spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMedium)) + fadeIn(tween(180)) togetherWith
                    fadeOut(tween(120))
            },
            label = "stepStatusIcon"
        ) { currentStatus ->
            Box(
                modifier = Modifier.size(22.dp),
                contentAlignment = Alignment.Center
            ) {
                when (currentStatus) {
                    StepStatus.Done -> {
                        Box(
                            modifier = Modifier
                                .size(20.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(12.dp)
                            )
                        }
                    }
                    StepStatus.Active -> {
                        Box(
                            modifier = Modifier
                                .size(20.dp)
                                .graphicsLayer {
                                    scaleX = pulseScale
                                    scaleY = pulseScale
                                    alpha = pulseAlpha
                                }
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary)
                        )
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary)
                        )
                    }
                    StepStatus.Error -> {
                        Box(
                            modifier = Modifier
                                .size(20.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.error),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "!",
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                    StepStatus.Pending -> {
                        Box(
                            modifier = Modifier
                                .size(18.dp)
                                .clip(CircleShape)
                                .border(
                                    width = 1.5.dp,
                                    color = MaterialTheme.colorScheme.outlineVariant,
                                    shape = CircleShape
                                )
                        )
                    }
                }
            }
        }
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = if (status == StepStatus.Active || status == StepStatus.Done) FontWeight.SemiBold else FontWeight.Normal,
            color = textColor,
            maxLines = 1
        )
    }
}
