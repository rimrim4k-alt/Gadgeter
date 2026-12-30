package top.wsdx233.gadgeter.ui

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.compose.ui.text.style.TextOverflow
import top.wsdx233.gadgeter.R
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import top.wsdx233.gadgeter.ui.components.GroupedCard
import top.wsdx233.gadgeter.ui.components.GroupedDivider
import top.wsdx233.gadgeter.ui.components.MorphingAppIcon
import top.wsdx233.gadgeter.ui.components.StaggeredReveal
import top.wsdx233.gadgeter.ui.components.ToolHeroBanner
import top.wsdx233.gadgeter.ui.components.WrapFlowRow
import top.wsdx233.gadgeter.ui.components.pressScale
import top.wsdx233.gadgeter.ui.theme.AmberWarning
import top.wsdx233.gadgeter.ui.theme.AmberWarningContainer
import top.wsdx233.gadgeter.ui.theme.ConsoleBackground
import top.wsdx233.gadgeter.ui.theme.ConsoleText
import top.wsdx233.gadgeter.ui.theme.EmeraldSuccess
import top.wsdx233.gadgeter.ui.theme.EmeraldSuccessContainer
import top.wsdx233.gadgeter.ui.theme.JetBrainsMonoFontFamily
import top.wsdx233.gadgeter.ui.theme.OnEmeraldSuccessContainer
import top.wsdx233.gadgeter.util.ActiveTargetIconStore
import top.wsdx233.gadgeter.util.BuildBundleExporter
import top.wsdx233.gadgeter.util.CrashLogAnalyzer
import top.wsdx233.gadgeter.util.PatchDiagnosticsStore
import top.wsdx233.gadgeter.util.PatchStorage
import top.wsdx233.gadgeter.util.ShizukuBridge
import top.wsdx233.gadgeter.util.SmartBuildProfileStore
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ResultScreen(
    apkPath: String,
    onBackHome: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val latestReport = remember(apkPath) { PatchStorage.getLatestReport(context) }
    val latestDiagnostics = remember(apkPath) { PatchDiagnosticsStore.getLatest() }
    val targetSnap by ActiveTargetIconStore.snapshot.collectAsStateWithLifecycle()
    var showDiffSheet by remember { mutableStateOf(false) }
    var showCompanionSheet by remember { mutableStateOf(false) }
    var showShizukuDeck by remember { mutableStateOf(false) }
    var shizukuStatus by remember { mutableStateOf(ShizukuBridge.detectStatus(context)) }
    var shizukuDowngrade by remember { mutableStateOf(true) }
    var shizukuGrantPerms by remember { mutableStateOf(false) }
    var shizukuInstalling by remember { mutableStateOf(false) }
    var shizukuOutcome by remember { mutableStateOf<ShizukuBridge.InstallOutcome?>(null) }
    var smokeTesting by remember { mutableStateOf(false) }
    var smokeResult by remember { mutableStateOf<ShizukuBridge.SmokeTestResult?>(null) }
    var smokeFixAppliedNote by remember { mutableStateOf("") }
    val haptics = LocalHapticFeedback.current
    var entered by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        entered = true
        shizukuStatus = ShizukuBridge.detectStatus(context)
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
    }

    val badgeScale by animateFloatAsState(
        targetValue = if (entered) 1f else 0.5f,
        animationSpec = spring(dampingRatio = 0.52f, stiffness = Spring.StiffnessMediumLow),
        label = "successBadgeScale"
    )
    val checkProgress by animateFloatAsState(
        targetValue = if (entered) 1f else 0f,
        animationSpec = tween(durationMillis = 520, delayMillis = 140, easing = FastOutSlowInEasing),
        label = "checkDrawProgress"
    )
    val infiniteTransition = rememberInfiniteTransition(label = "successHalo")
    val haloScale by infiniteTransition.animateFloat(
        initialValue = 1f,
        targetValue = 1.24f,
        animationSpec = infiniteRepeatable(
            animation = tween(1600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "haloScale"
    )
    val haloAlpha by infiniteTransition.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.08f,
        animationSpec = infiniteRepeatable(
            animation = tween(1600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "haloAlpha"
    )

    val createDocLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/vnd.android.package-archive")
    ) { uri: Uri? ->
        uri?.let { destUri ->
            context.contentResolver.openOutputStream(destUri)?.use { dest ->
                File(apkPath).inputStream().use { src ->
                    src.copyTo(dest)
                }
            }
        }
    }

    fun installApk() {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", File(apkPath))
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    val installLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            if (context.packageManager.canRequestPackageInstalls()) {
                installApk()
            }
        }
    }

    fun requestInstallPermissionAndInstall() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            if (!context.packageManager.canRequestPackageInstalls()) {
                val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                    data = Uri.parse("package:${context.packageName}")
                }
                installLauncher.launch(intent)
            } else {
                installApk()
            }
        } else {
            installApk()
        }
    }

    val selectorTitle = stringResource(R.string.share_apk)

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(
                        onClick = onBackHome,
                        modifier = Modifier.testTag("result_back_arrow_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.back),
                            tint = MaterialTheme.colorScheme.onBackground
                        )
                    }
                },
                title = {
                    Text(
                        text = stringResource(R.string.success),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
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
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 520.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Spring-pop emerald emblem with soft breathing halo
                Box(
                    modifier = Modifier.size(124.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(104.dp)
                            .graphicsLayer {
                                scaleX = haloScale
                                scaleY = haloScale
                                alpha = haloAlpha
                            }
                            .clip(CircleShape)
                            .background(EmeraldSuccess)
                    )
                    Box(
                        modifier = Modifier
                            .size(104.dp)
                            .graphicsLayer {
                                scaleX = badgeScale
                                scaleY = badgeScale
                            }
                            .clip(CircleShape)
                            .background(EmeraldSuccessContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        if (targetSnap.originalIcon != null || targetSnap.customIcon != null) {
                            MorphingAppIcon(
                                originalIcon = targetSnap.originalIcon,
                                customIcon = targetSnap.customIcon,
                                showCustom = entered && targetSnap.customIcon != null,
                                label = targetSnap.appLabel.ifBlank { latestReport?.appLabel.orEmpty() },
                                size = 76.dp,
                                cornerRadius = 20.dp
                            )
                            Canvas(modifier = Modifier.size(104.dp)) {
                                val w = size.width
                                val h = size.height
                                drawCircle(
                                    color = EmeraldSuccess,
                                    radius = w * 0.49f,
                                    center = Offset(w / 2f, h / 2f),
                                    style = Stroke(width = 3.5.dp.toPx())
                                )
                            }
                            Surface(
                                shape = CircleShape,
                                color = EmeraldSuccess,
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(4.dp)
                                    .size(30.dp)
                            ) {
                                Canvas(modifier = Modifier.fillMaxSize().padding(6.dp)) {
                                    val w = size.width
                                    val h = size.height
                                    val fullPath = Path().apply {
                                        moveTo(w * 0.14f, h * 0.54f)
                                        lineTo(w * 0.40f, h * 0.78f)
                                        lineTo(w * 0.86f, h * 0.24f)
                                    }
                                    val partial = Path()
                                    PathMeasure().apply {
                                        setPath(fullPath, false)
                                        getSegment(0f, length * checkProgress, partial, true)
                                    }
                                    drawPath(
                                        path = partial,
                                        color = Color.White,
                                        style = Stroke(
                                            width = 3.dp.toPx(),
                                            cap = StrokeCap.Round,
                                            join = StrokeJoin.Round
                                        )
                                    )
                                }
                            }
                        } else {
                            Canvas(modifier = Modifier.size(54.dp)) {
                                val w = size.width
                                val h = size.height
                                val strokeWidth = 5.5.dp.toPx()
                                val fullPath = Path().apply {
                                    moveTo(w * 0.18f, h * 0.52f)
                                    lineTo(w * 0.41f, h * 0.74f)
                                    lineTo(w * 0.84f, h * 0.28f)
                                }
                                val partial = Path()
                                PathMeasure().apply {
                                    setPath(fullPath, false)
                                    getSegment(0f, length * checkProgress, partial, true)
                                }
                                drawCircle(
                                    color = EmeraldSuccess.copy(alpha = 0.22f),
                                    radius = w * 0.5f,
                                    center = Offset(w / 2f, h / 2f),
                                    style = Stroke(width = 2.dp.toPx())
                                )
                                drawPath(
                                    path = partial,
                                    color = EmeraldSuccess,
                                    style = Stroke(
                                        width = strokeWidth,
                                        cap = StrokeCap.Round,
                                        join = StrokeJoin.Round
                                    )
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(18.dp))

                StaggeredReveal(visible = entered, delayMillis = 70) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = stringResource(R.string.gadget_injected),
                            style = MaterialTheme.typography.displaySmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground,
                            textAlign = TextAlign.Center
                        )

                        Spacer(modifier = Modifier.height(8.dp))

                        Text(
                            text = stringResource(R.string.app_ready_debugging),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )

                        Spacer(modifier = Modifier.height(12.dp))

                        // Verified status badge strip
                        val badges = remember(latestReport, latestDiagnostics) {
                            buildList {
                                add("TURBO")
                                add(
                                    if (latestReport?.signatureSchemes?.isNotEmpty() == true) {
                                        latestReport.signatureSchemes.joinToString("/")
                                    } else {
                                        "SIGNED"
                                    }
                                )
                                add("16KB OK")
                                if ((latestReport?.mergedSplitCount ?: 0) > 0) {
                                    add("SPLIT×${latestReport?.mergedSplitCount}")
                                }
                                latestReport?.fileSizeBytes?.takeIf { it > 0L }?.let { bytes ->
                                    add(String.format("%.1f MB", bytes / (1024f * 1024f)))
                                }
                            }
                        }
                        WrapFlowRow(horizontalSpacing = 6.dp, verticalSpacing = 6.dp) {
                            badges.forEachIndexed { idx, badge ->
                                val isPrimary = idx == 0 || badge == "16KB OK"
                                Surface(
                                    shape = RoundedCornerShape(99.dp),
                                    color = if (isPrimary) EmeraldSuccessContainer else MaterialTheme.colorScheme.surfaceVariant,
                                    border = BorderStroke(
                                        1.dp,
                                        if (isPrimary) EmeraldSuccess.copy(alpha = 0.35f) else MaterialTheme.colorScheme.outline
                                    )
                                ) {
                                    Text(
                                        text = badge,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = JetBrainsMonoFontFamily,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isPrimary) OnEmeraldSuccessContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(22.dp))

                if (latestReport != null) {
                    StaggeredReveal(visible = entered, delayMillis = 110) {
                        GroupedCard(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("result_report_card")
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                ReportSummaryRow(
                                    label = stringResource(R.string.report_hook),
                                    value = "${latestReport.hookedClass.substringAfterLast('.')}::${latestReport.hookMethod} (${latestReport.dexName})",
                                    mono = true
                                )
                                GroupedDivider()
                                ReportSummaryRow(
                                    label = stringResource(R.string.report_abis),
                                    value = latestReport.injectedAbis.joinToString(", ")
                                )
                                GroupedDivider()
                                val sigText = latestReport.signatureSchemes.joinToString("/").ifBlank { "signed" }
                                val sizeText = String.format("%.1f MB", latestReport.fileSizeBytes / (1024f * 1024f))
                                ReportSummaryRow(
                                    label = "${stringResource(R.string.report_signature)} · ${stringResource(R.string.report_size)}",
                                    value = "$sigText · $sizeText"
                                )
                                if (latestReport.mergedSplitCount > 0) {
                                    GroupedDivider()
                                    ReportSummaryRow(
                                        label = stringResource(R.string.report_splits),
                                        value = "${latestReport.mergedSplitCount}"
                                    )
                                }
                                if (latestDiagnostics != null) {
                                    GroupedDivider()
                                    val diffAdded = latestDiagnostics.diff?.addedCount ?: 0
                                    val diffRemoved = latestDiagnostics.diff?.removedCount ?: 0
                                    Surface(
                                        onClick = { showDiffSheet = true },
                                        shape = RoundedCornerShape(10.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp)
                                            .testTag("result_open_diff_button")
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .padding(horizontal = 12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Info,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.onSurface,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                                Text(
                                                    text = stringResource(R.string.diagnostics_and_diff),
                                                    style = MaterialTheme.typography.labelLarge,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = MaterialTheme.colorScheme.onSurface
                                                )
                                            }
                                            Text(
                                                text = "+$diffAdded / -$diffRemoved",
                                                style = MaterialTheme.typography.labelMedium,
                                                fontFamily = JetBrainsMonoFontFamily,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.height(10.dp))
                            Surface(
                                onClick = { showCompanionSheet = true },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("result_open_companion_button"),
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.PlayArrow,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Text(
                                            text = stringResource(R.string.companion_title),
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                    Text(
                                        text = "TCP / CLI",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontFamily = JetBrainsMonoFontFamily,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            val bundleChooserTitle = stringResource(R.string.bundle_share_title)
                            Surface(
                                onClick = {
                                    BuildBundleExporter.shareBundle(
                                        context = context,
                                        chooserTitle = bundleChooserTitle,
                                        packageName = latestReport.packageName
                                    )
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("result_share_bundle_button"),
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Share,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Text(
                                            text = stringResource(R.string.bundle_export_btn),
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                    Text(
                                        text = ".TXT",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontFamily = JetBrainsMonoFontFamily,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(22.dp))
                } else {
                    Spacer(modifier = Modifier.height(18.dp))
                }

                // Staggered 2x2 action button grid with tactile press feedback
                StaggeredReveal(visible = entered, delayMillis = 150) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        ResultActionButton(
                            icon = Icons.Default.Share,
                            title = stringResource(R.string.export_apk),
                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            borderColor = MaterialTheme.colorScheme.outline,
                            modifier = Modifier.weight(1f),
                            testTag = "export_apk_button",
                            onClick = {
                                val exportName = File(apkPath).name.ifBlank { "patched_app.apk" }
                                createDocLauncher.launch(exportName)
                            }
                        )

                        ResultActionButton(
                            icon = Icons.AutoMirrored.Filled.Send,
                            title = stringResource(R.string.share),
                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            borderColor = MaterialTheme.colorScheme.outline,
                            modifier = Modifier.weight(1f),
                            testTag = "share_apk_button",
                            onClick = {
                                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", File(apkPath))
                                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "application/vnd.android.package-archive"
                                    putExtra(Intent.EXTRA_STREAM, uri)
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                context.startActivity(Intent.createChooser(shareIntent, selectorTitle))
                            }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                StaggeredReveal(visible = entered, delayMillis = 220) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        ResultActionButton(
                            icon = Icons.Default.PlayArrow,
                            title = stringResource(R.string.install),
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                            borderColor = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f),
                            testTag = "install_apk_button",
                            onClick = { requestInstallPermissionAndInstall() }
                        )

                        ResultActionButton(
                            icon = Icons.Default.Home,
                            title = stringResource(R.string.home),
                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            borderColor = MaterialTheme.colorScheme.outline,
                            modifier = Modifier.weight(1f),
                            testTag = "result_home_button",
                            onClick = onBackHome
                        )
                    }
                }

                if (shizukuStatus == ShizukuBridge.Status.READY) {
                    Spacer(modifier = Modifier.height(14.dp))
                    StaggeredReveal(visible = entered, delayMillis = 250) {
                        GroupedCard(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("result_shizuku_card")
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                ToolHeroBanner(
                                    imageRes = R.drawable.img_shizuku_deck_banner_1798628172165,
                                    eyebrow = "SHIZUKU · READY",
                                    title = stringResource(R.string.shizuku_silent_install),
                                    accentColor = EmeraldSuccess,
                                    showPulseDot = true,
                                    height = 78.dp
                                )

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Switch(
                                            checked = shizukuDowngrade,
                                            onCheckedChange = { shizukuDowngrade = it }
                                        )
                                        Text(
                                            text = stringResource(R.string.shizuku_downgrade),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.padding(start = 6.dp)
                                        )
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Switch(
                                            checked = shizukuGrantPerms,
                                            onCheckedChange = { shizukuGrantPerms = it }
                                        )
                                        Text(
                                            text = stringResource(R.string.shizuku_grant_perms),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.padding(start = 6.dp)
                                        )
                                    }
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Button(
                                        onClick = {
                                            if (shizukuInstalling) return@Button
                                            shizukuInstalling = true
                                            shizukuOutcome = null
                                            scope.launch {
                                                val out = ShizukuBridge.installApkSilent(
                                                    apkFile = File(apkPath),
                                                    allowDowngrade = shizukuDowngrade,
                                                    grantPermissions = shizukuGrantPerms
                                                )
                                                shizukuOutcome = out
                                                shizukuInstalling = false
                                            }
                                        },
                                        enabled = !shizukuInstalling,
                                        shape = RoundedCornerShape(10.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = MaterialTheme.colorScheme.primary,
                                            contentColor = MaterialTheme.colorScheme.onPrimary
                                        ),
                                        modifier = Modifier
                                            .weight(1.2f)
                                            .height(48.dp)
                                            .testTag("result_shizuku_install_button")
                                    ) {
                                        if (shizukuInstalling) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(16.dp),
                                                strokeWidth = 2.dp,
                                                color = MaterialTheme.colorScheme.onPrimary
                                            )
                                            Spacer(modifier = Modifier.padding(start = 6.dp))
                                            Text(stringResource(R.string.shizuku_installing), maxLines = 1)
                                        } else {
                                            Text(
                                                text = stringResource(R.string.shizuku_silent_install),
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }

                                    OutlinedButton(
                                        onClick = { showShizukuDeck = true },
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier
                                            .weight(0.9f)
                                            .height(48.dp)
                                            .testTag("result_shizuku_deck_button")
                                    ) {
                                        Text(
                                            text = stringResource(R.string.shizuku_deck_button),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }

                                shizukuOutcome?.let { outcome ->
                                    Surface(
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(10.dp),
                                        color = if (outcome.success) EmeraldSuccessContainer else ConsoleBackground,
                                        border = BorderStroke(
                                            1.dp,
                                            if (outcome.success) EmeraldSuccess.copy(alpha = 0.4f) else MaterialTheme.colorScheme.error.copy(alpha = 0.6f)
                                        )
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(10.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Text(
                                                text = if (outcome.success) stringResource(R.string.shizuku_install_ok) else outcome.diagnosticMessage,
                                                style = MaterialTheme.typography.bodySmall,
                                                fontWeight = FontWeight.SemiBold,
                                                color = if (outcome.success) OnEmeraldSuccessContainer else MaterialTheme.colorScheme.error
                                            )
                                            if (!outcome.success && outcome.rawOutput.isNotBlank()) {
                                                Text(
                                                    text = outcome.rawOutput.take(260),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontFamily = JetBrainsMonoFontFamily,
                                                    color = ConsoleText.copy(alpha = 0.85f)
                                                )
                                            }
                                        }
                                    }
                                }

                                val targetPkg = latestReport?.packageName.orEmpty()
                                if (targetPkg.isNotBlank()) {
                                    OutlinedButton(
                                        onClick = {
                                            if (smokeTesting) return@OutlinedButton
                                            smokeTesting = true
                                            smokeResult = null
                                            smokeFixAppliedNote = ""
                                            scope.launch {
                                                val res = ShizukuBridge.runSmokeTest(targetPkg, waitSeconds = 5)
                                                smokeResult = res
                                                when (res.status) {
                                                    ShizukuBridge.SmokeStatus.ALIVE_OK -> {
                                                        val prev = SmartBuildProfileStore.getProfile(context.filesDir, targetPkg)
                                                        SmartBuildProfileStore.recordProfile(
                                                            context.filesDir,
                                                            (prev ?: SmartBuildProfileStore.BuildProfile(packageName = targetPkg))
                                                                .copy(
                                                                    lastStatus = "VERIFIED_LAUNCH",
                                                                    lastCrashCause = "",
                                                                    updatedAtMillis = System.currentTimeMillis()
                                                                )
                                                        )
                                                    }
                                                    ShizukuBridge.SmokeStatus.EXITED_EARLY -> {
                                                        val cause = res.crashReport?.cause
                                                        if (cause != null && cause != CrashLogAnalyzer.Cause.NONE_FOUND) {
                                                            SmartBuildProfileStore.recordCrash(context.filesDir, targetPkg, cause)
                                                        }
                                                    }
                                                    ShizukuBridge.SmokeStatus.INVALID_PACKAGE -> Unit
                                                }
                                                smokeTesting = false
                                            }
                                        },
                                        enabled = !smokeTesting && !shizukuInstalling,
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp)
                                            .testTag("result_shizuku_smoke_button")
                                    ) {
                                        if (smokeTesting) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(16.dp),
                                                strokeWidth = 2.dp,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                            Spacer(modifier = Modifier.padding(start = 6.dp))
                                            Text(stringResource(R.string.smoke_test_running), maxLines = 1)
                                        } else {
                                            Text(
                                                text = stringResource(R.string.smoke_test_btn),
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }

                                smokeResult?.let { sr ->
                                    val isOk = sr.status == ShizukuBridge.SmokeStatus.ALIVE_OK
                                    val fixPreset = sr.crashReport?.let { SmartBuildProfileStore.suggestFix(it.cause) }
                                    Surface(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("result_smoke_card"),
                                        shape = RoundedCornerShape(10.dp),
                                        color = if (isOk) EmeraldSuccessContainer else AmberWarningContainer,
                                        border = BorderStroke(
                                            1.dp,
                                            if (isOk) EmeraldSuccess.copy(alpha = 0.4f) else AmberWarning.copy(alpha = 0.5f)
                                        )
                                    ) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(10.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text(
                                                text = if (isOk) {
                                                    stringResource(R.string.smoke_test_ok, sr.aliveSeconds)
                                                } else {
                                                    stringResource(R.string.smoke_test_failed, sr.aliveSeconds)
                                                },
                                                style = MaterialTheme.typography.bodySmall,
                                                fontWeight = FontWeight.Bold,
                                                color = if (isOk) OnEmeraldSuccessContainer else MaterialTheme.colorScheme.onSurface
                                            )
                                            if (!isOk && sr.detail.isNotBlank()) {
                                                Text(
                                                    text = sr.detail,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontFamily = JetBrainsMonoFontFamily,
                                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f)
                                                )
                                            }
                                            if (!isOk && fixPreset != null) {
                                                OutlinedButton(
                                                    onClick = {
                                                        val applied = SmartBuildProfileStore.applyFixToCache(context.cacheDir, fixPreset)
                                                        smokeFixAppliedNote = applied.joinToString(" · ").ifBlank { fixPreset.summary }
                                                    },
                                                    shape = RoundedCornerShape(10.dp),
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .height(48.dp)
                                                        .testTag("result_smoke_apply_fix_button")
                                                ) {
                                                    Text(stringResource(R.string.crash_fix_apply_btn), fontWeight = FontWeight.SemiBold, maxLines = 1)
                                                }
                                            }
                                            if (smokeFixAppliedNote.isNotBlank()) {
                                                Text(
                                                    text = "${stringResource(R.string.crash_fix_applied)}: $smokeFixAppliedNote",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontFamily = JetBrainsMonoFontFamily,
                                                    color = EmeraldSuccess,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            }
                                        }
                                    }
                                }

                                OutlinedButton(
                                    onClick = { showShizukuDeck = true },
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("result_shizuku_crash_button")
                                ) {
                                    Text(
                                        text = stringResource(R.string.crash_log_result_hint),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showDiffSheet && latestDiagnostics != null) {
        ManifestDiffSheet(
            payload = latestDiagnostics,
            onDismiss = { showDiffSheet = false }
        )
    }

    if (showCompanionSheet) {
        val activeJson = remember {
            File(context.cacheDir, "gadget_config.json")
                .takeIf { it.exists() && it.isFile }
                ?.let { runCatching { it.readText(Charsets.UTF_8) }.getOrNull() }
                .orEmpty()
        }
        val activeScriptName = remember {
            context.getSharedPreferences("gadgeter_config", 0)
                .getString("attached_script_name", null)
                ?.takeIf { it.isNotBlank() } ?: "hook.js"
        }
        RuntimeCompanionSheet(
            gadgetConfigJson = activeJson,
            initialPackageName = latestReport?.packageName.orEmpty(),
            scriptFileName = activeScriptName,
            onDismiss = { showCompanionSheet = false }
        )
    }

    if (showShizukuDeck) {
        ShizukuControlSheet(
            initialPackageName = latestReport?.packageName.orEmpty(),
            onDismiss = {
                showShizukuDeck = false
                shizukuStatus = ShizukuBridge.detectStatus(context)
            }
        )
    }
}

@Composable
fun ResultActionButton(
    icon: ImageVector,
    title: String,
    containerColor: Color,
    contentColor: Color,
    borderColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    testTag: String? = null
) {
    val interactionSource = remember { MutableInteractionSource() }
    Surface(
        onClick = onClick,
        interactionSource = interactionSource,
        modifier = modifier
            .height(124.dp)
            .pressScale(interactionSource, pressedScale = 0.96f)
            .let { if (testTag != null) it.testTag(testTag) else it },
        shape = RoundedCornerShape(18.dp),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = title,
                tint = contentColor,
                modifier = Modifier.size(34.dp)
            )
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = title,
                color = contentColor,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun ReportSummaryRow(
    label: String,
    value: String,
    mono: Boolean = false
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontFamily = if (mono) JetBrainsMonoFontFamily else null,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 12.dp)
        )
    }
}
