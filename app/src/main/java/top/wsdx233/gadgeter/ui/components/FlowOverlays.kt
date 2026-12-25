package top.wsdx233.gadgeter.ui.components

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import top.wsdx233.gadgeter.R
import top.wsdx233.gadgeter.patcher.ApkInspector
import top.wsdx233.gadgeter.ui.theme.EmeraldSuccess
import top.wsdx233.gadgeter.ui.theme.EmeraldSuccessContainer
import top.wsdx233.gadgeter.ui.theme.JetBrainsMonoFontFamily
import top.wsdx233.gadgeter.ui.theme.OnEmeraldSuccessContainer

/**
 * Large centered Swiss-industrial launch card for Stage 1 (Target Picker Hub).
 */
@Composable
fun PickerHubCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    isPrimary: Boolean,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val haptics = LocalHapticFeedback.current
    val containerColor = if (isPrimary) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant
    val contentColor = if (isPrimary) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
    val subtitleColor = if (isPrimary) {
        MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.78f)
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    val iconBg = if (isPrimary) {
        MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.14f)
    } else {
        MaterialTheme.colorScheme.background
    }
    val borderColor = if (isPrimary) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.outline
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 104.dp)
            .pressScale(interactionSource)
            .clip(RoundedCornerShape(22.dp))
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(),
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onClick()
                }
            )
            .testTag(testTag),
        shape = RoundedCornerShape(22.dp),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 22.dp, vertical = 22.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(iconBg),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(28.dp)
                )
            }
            Spacer(modifier = Modifier.width(18.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = contentColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = subtitleColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.width(10.dp))
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(iconBg),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

/**
 * Compact selected target summary pinned at the top of Stage 2 (Workshop),
 * keeping the real target icon (or morphed Clone icon) continuously visible.
 */
@Composable
fun SelectedTargetBanner(
    originalIcon: Bitmap?,
    customIcon: Bitmap?,
    showCustomIcon: Boolean,
    appLabel: String,
    packageName: String,
    fileSizeBytes: Long,
    abis: List<String>,
    dexCount: Int,
    splitCount: Int,
    onInspect: () -> Unit,
    onChange: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                MorphingAppIcon(
                    originalIcon = originalIcon,
                    customIcon = customIcon,
                    showCustom = showCustomIcon && customIcon != null,
                    label = appLabel,
                    size = 48.dp,
                    cornerRadius = 13.dp
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = appLabel.ifBlank { packageName },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (packageName.isNotBlank()) {
                        Text(
                            text = packageName,
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = JetBrainsMonoFontFamily,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                IconButton(
                    onClick = onInspect,
                    modifier = Modifier.testTag("inspect_target_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Info,
                        contentDescription = stringResource(R.string.inspect_target),
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(
                    onClick = onChange,
                    modifier = Modifier.testTag("change_target_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = stringResource(R.string.change_target),
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
            WrapFlowRow(
                horizontalSpacing = 6.dp,
                verticalSpacing = 6.dp,
                modifier = Modifier.padding(end = 8.dp)
            ) {
                if (fileSizeBytes > 0L) {
                    TargetMetaChip(text = formatCompactBytes(fileSizeBytes))
                }
                if (abis.isNotEmpty()) {
                    TargetMetaChip(text = abis.take(2).joinToString(" · ") + if (abis.size > 2) " +${abis.size - 2}" else "")
                }
                if (dexCount > 0) {
                    TargetMetaChip(text = "$dexCount DEX")
                }
                if (splitCount > 1) {
                    TargetMetaChip(text = "$splitCount splits")
                }
                TargetMetaChip(text = "TURBO", isAccent = true)
            }
        }
    }
}

@Composable
private fun TargetMetaChip(
    text: String,
    isAccent: Boolean = false
) {
    Surface(
        shape = RoundedCornerShape(99.dp),
        color = if (isAccent) EmeraldSuccessContainer else MaterialTheme.colorScheme.background,
        border = BorderStroke(
            1.dp,
            if (isAccent) EmeraldSuccess.copy(alpha = 0.4f) else MaterialTheme.colorScheme.outline
        )
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontFamily = JetBrainsMonoFontFamily,
            fontWeight = if (isAccent) FontWeight.Bold else FontWeight.Medium,
            color = if (isAccent) OnEmeraldSuccessContainer else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
        )
    }
}

/**
 * Animated pre-flight verification overlay shown immediately after picking an APK or app.
 * Waits for real [ApkInspector.inspect] completion with size-proportional snappy pacing,
 * flashes emerald verified state + "Transitioning…" pill, then enters Stage 2 (Workshop).
 */
@Composable
fun TargetVerifyOverlay(
    appLabel: String,
    packageName: String,
    fileSizeBytes: Long,
    originalIcon: Bitmap?,
    customIcon: Bitmap?,
    report: ApkInspector.InspectionReport?,
    isInspecting: Boolean,
    onTransitionComplete: () -> Unit
) {
    val haptics = LocalHapticFeedback.current
    var completedSteps by remember { mutableIntStateOf(0) }
    var isTransitioning by remember { mutableStateOf(false) }

    // Size-scaled per-step pacing (snappy: 180–320ms/step, never drags for huge APKs)
    val sizeMb = (fileSizeBytes / (1024L * 1024L)).coerceAtLeast(0L)
    val stepDelayMs = remember(sizeMb) { (180L + (sizeMb * 2L).coerceAtMost(140L)) }

    LaunchedEffect(Unit) {
        completedSteps = 1
        delay(stepDelayMs)
        completedSteps = 2
        delay(stepDelayMs)
    }

    LaunchedEffect(isInspecting, report) {
        if (!isInspecting && report != null) {
            if (completedSteps < 2) {
                delay(stepDelayMs)
                completedSteps = 2
            }
            delay(stepDelayMs)
            completedSteps = 3
            delay(stepDelayMs)
            completedSteps = 4
            isTransitioning = true
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            delay(560L)
            onTransitionComplete()
        }
    }

    val step1Detail = report?.let {
        val pkg = it.packageName.ifBlank { packageName }
        if (it.versionName.isNotBlank()) "v${it.versionName} · $pkg" else pkg
    } ?: packageName.ifBlank { formatCompactBytes(fileSizeBytes) }

    val step2Detail = report?.let {
        val abiStr = if (it.abis.isNotEmpty()) it.abis.joinToString(", ") else "no native libs"
        "$abiStr · ${it.dexCount} DEX"
    }

    val step3Detail = report?.let {
        buildList {
            if (it.splitCount > 1) add("${it.splitCount} splits") else add("Single APK")
            if (it.detectedFrameworks.isNotEmpty()) add(it.detectedFrameworks.first())
            if (it.detectedPackerHint != null) add(it.detectedPackerHint)
        }.joinToString(" · ")
    }

    val step4Detail = report?.let {
        val sig = if (it.signatureSchemes.isNotEmpty()) it.signatureSchemes.joinToString("/") else "unsigned"
        "$sig · Turbo ${it.feasibilityScore}%"
    }

    val steps = listOf(
        Triple(stringResource(R.string.verify_step_package), step1Detail, 1),
        Triple(stringResource(R.string.verify_step_abi_dex), step2Detail, 2),
        Triple(stringResource(R.string.verify_step_manifest), step3Detail, 3),
        Triple(stringResource(R.string.verify_step_turbo), step4Detail, 4)
    )

    val spinTransition = rememberInfiniteTransition(label = "verifyOrbit")
    val orbitAngle by spinTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "verifyOrbitAngle"
    )
    val ringProgress by animateFloatAsState(
        targetValue = (completedSteps / 4f).coerceIn(0f, 1f),
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "verifyRingProgress"
    )
    val primaryColor = MaterialTheme.colorScheme.primary
    val trackColor = MaterialTheme.colorScheme.outline

    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false
        )
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.background,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 22.dp, vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier.size(106.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val stroke = 3.5.dp.toPx()
                        drawCircle(
                            color = if (isTransitioning) EmeraldSuccess.copy(alpha = 0.28f) else trackColor,
                            style = Stroke(width = stroke)
                        )
                        if (isTransitioning) {
                            drawArc(
                                color = EmeraldSuccess,
                                startAngle = 0f,
                                sweepAngle = 360f,
                                useCenter = false,
                                style = Stroke(width = stroke, cap = StrokeCap.Round)
                            )
                        } else {
                            drawArc(
                                color = primaryColor,
                                startAngle = -90f,
                                sweepAngle = (ringProgress * 360f).coerceAtLeast(24f),
                                useCenter = false,
                                style = Stroke(width = stroke, cap = StrokeCap.Round)
                            )
                            drawArc(
                                color = primaryColor.copy(alpha = 0.35f),
                                startAngle = orbitAngle,
                                sweepAngle = 70f,
                                useCenter = false,
                                style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
                            )
                        }
                    }
                    MorphingAppIcon(
                        originalIcon = originalIcon,
                        customIcon = customIcon,
                        showCustom = isTransitioning && customIcon != null,
                        label = appLabel,
                        size = 64.dp,
                        cornerRadius = 17.dp
                    )
                    androidx.compose.animation.AnimatedVisibility(
                        visible = isTransitioning,
                        enter = scaleIn(spring(dampingRatio = 0.55f)) + fadeIn(),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = 8.dp, bottom = 8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(EmeraldSuccess),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                AnimatedContent(
                    targetState = isTransitioning,
                    transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(130)) },
                    label = "verifyTitleAnim"
                ) { transitioning ->
                    Text(
                        text = stringResource(
                            if (transitioning) R.string.verify_transitioning else R.string.verify_title
                        ),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (transitioning) EmeraldSuccess else MaterialTheme.colorScheme.onBackground,
                        textAlign = TextAlign.Center
                    )
                }

                if (appLabel.isNotBlank()) {
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = appLabel,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        steps.forEach { (title, detail, index) ->
                            val isDone = completedSteps >= index
                            val isActive = completedSteps == index - 1 || (index == 4 && completedSteps == 3 && !isTransitioning)
                            AnimatedCheckRow(
                                title = title,
                                detail = if (isDone) detail else null,
                                isDone = isDone,
                                isActive = !isDone && isActive
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Centered animated pre-build checklist dialog shown when tapping "Inject Now".
 * Lists every selected option in order—or activates a Smart Auto Mode banner when the
 * user kept all defaults—then hands off directly into ProcessingScreen.
 */
@Composable
fun LaunchVerifyOverlay(
    appLabel: String,
    packageName: String,
    originalIcon: Bitmap?,
    customIcon: Bitmap?,
    isSmartAutoMode: Boolean,
    items: List<Pair<String, String>>,
    onLaunchBuild: () -> Unit
) {
    val haptics = LocalHapticFeedback.current
    var checkedCount by remember { mutableIntStateOf(0) }
    var isLaunching by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        val total = items.size
        for (i in 1..total) {
            delay(175L)
            checkedCount = i
        }
        isLaunching = true
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        delay(500L)
        onLaunchBuild()
    }

    val ringProgress by animateFloatAsState(
        targetValue = if (items.isEmpty()) 1f else (checkedCount.toFloat() / items.size.toFloat()).coerceIn(0f, 1f),
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "launchRingProgress"
    )
    val primaryColor = MaterialTheme.colorScheme.primary
    val trackColor = MaterialTheme.colorScheme.outline

    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false
        )
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.background,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 22.dp, vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier.size(106.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val stroke = 3.5.dp.toPx()
                        drawCircle(
                            color = if (isLaunching) EmeraldSuccess.copy(alpha = 0.28f) else trackColor,
                            style = Stroke(width = stroke)
                        )
                        drawArc(
                            color = if (isLaunching) EmeraldSuccess else primaryColor,
                            startAngle = -90f,
                            sweepAngle = (ringProgress * 360f).coerceAtLeast(24f),
                            useCenter = false,
                            style = Stroke(width = stroke, cap = StrokeCap.Round)
                        )
                    }
                    MorphingAppIcon(
                        originalIcon = originalIcon,
                        customIcon = customIcon,
                        showCustom = customIcon != null && checkedCount >= 1,
                        label = appLabel,
                        size = 64.dp,
                        cornerRadius = 17.dp
                    )
                    androidx.compose.animation.AnimatedVisibility(
                        visible = isLaunching,
                        enter = scaleIn(spring(dampingRatio = 0.55f)) + fadeIn(),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = 8.dp, bottom = 8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(EmeraldSuccess),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                AnimatedContent(
                    targetState = isLaunching,
                    transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(130)) },
                    label = "launchTitleAnim"
                ) { launching ->
                    Text(
                        text = stringResource(
                            if (launching) R.string.launch_starting_build else R.string.launch_verify_title
                        ),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (launching) EmeraldSuccess else MaterialTheme.colorScheme.onBackground,
                        textAlign = TextAlign.Center
                    )
                }

                if (appLabel.isNotBlank() || packageName.isNotBlank()) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = appLabel.ifBlank { packageName },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (isSmartAutoMode) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        color = EmeraldSuccessContainer,
                        border = BorderStroke(1.dp, EmeraldSuccess.copy(alpha = 0.4f))
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                PulseStatusDot(active = true, color = EmeraldSuccess)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = stringResource(R.string.launch_smart_auto_title),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = OnEmeraldSuccessContainer
                                )
                            }
                            Spacer(modifier = Modifier.height(3.dp))
                            Text(
                                text = stringResource(R.string.launch_smart_auto_desc),
                                style = MaterialTheme.typography.labelSmall,
                                color = OnEmeraldSuccessContainer.copy(alpha = 0.88f)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(9.dp)
                    ) {
                        items.forEachIndexed { idx, (label, detail) ->
                            val isDone = checkedCount > idx
                            val isActive = checkedCount == idx
                            AnimatedCheckRow(
                                title = label,
                                detail = detail,
                                isDone = isDone,
                                isActive = isActive
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AnimatedCheckRow(
    title: String,
    detail: String?,
    isDone: Boolean,
    isActive: Boolean
) {
    val badgeBg by animateColorAsState(
        targetValue = when {
            isDone -> EmeraldSuccess
            isActive -> MaterialTheme.colorScheme.primary
            else -> MaterialTheme.colorScheme.outline
        },
        animationSpec = tween(200),
        label = "checkRowBadgeBg"
    )
    val rowAlpha by animateFloatAsState(
        targetValue = if (isDone || isActive) 1f else 0.5f,
        animationSpec = tween(200),
        label = "checkRowAlpha"
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer { alpha = rowAlpha },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(22.dp)
                .clip(CircleShape)
                .background(badgeBg),
            contentAlignment = Alignment.Center
        ) {
            when {
                isDone -> Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(13.dp)
                )
                isActive -> CircularProgressIndicator(
                    modifier = Modifier.size(12.dp),
                    strokeWidth = 1.8.dp,
                    color = MaterialTheme.colorScheme.onPrimary
                )
            }
        }
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = if (isDone || isActive) FontWeight.SemiBold else FontWeight.Normal,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!detail.isNullOrBlank()) {
                Text(
                    text = detail,
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = JetBrainsMonoFontFamily,
                    color = if (isDone) EmeraldSuccess else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

private fun formatCompactBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val kb = bytes / 1024.0
    val mb = kb / 1024.0
    val gb = mb / 1024.0
    return when {
        gb >= 1.0 -> String.format(java.util.Locale.US, "%.2f GB", gb)
        mb >= 1.0 -> String.format(java.util.Locale.US, "%.1f MB", mb)
        else -> String.format(java.util.Locale.US, "%.0f KB", kb)
    }
}
