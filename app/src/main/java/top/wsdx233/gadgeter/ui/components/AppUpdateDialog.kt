package top.wsdx233.gadgeter.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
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
import top.wsdx233.gadgeter.R
import top.wsdx233.gadgeter.ui.theme.AmberWarning
import top.wsdx233.gadgeter.ui.theme.AmberWarningContainer
import top.wsdx233.gadgeter.ui.theme.EmeraldSuccess
import top.wsdx233.gadgeter.ui.theme.EmeraldSuccessContainer
import top.wsdx233.gadgeter.ui.theme.JetBrainsMonoFontFamily
import top.wsdx233.gadgeter.ui.theme.OnAmberWarningContainer
import top.wsdx233.gadgeter.ui.theme.OnEmeraldSuccessContainer
import top.wsdx233.gadgeter.util.AppUpdater
import java.util.Locale

/**
 * Animated in-app update dialog styled in Gadgeter's monochrome Swiss-industrial design system.
 * Displays ordered GitHub release notes, version transition pill, APK size, live percentage ring,
 * streaming speed & ETA telemetry, and compact balanced Update / Later buttons.
 */
@Composable
fun AppUpdateDialog(
    state: AppUpdater.UpdateState,
    installPermissionHint: Boolean,
    onUpdateNow: (AppUpdater.UpdateInfo) -> Unit,
    onLater: () -> Unit,
    onCancelDownload: () -> Unit,
    onInstallNow: (AppUpdater.UpdateInfo, java.io.File) -> Unit,
    onRetry: (AppUpdater.UpdateInfo?) -> Unit
) {
    val info: AppUpdater.UpdateInfo? = when (state) {
        is AppUpdater.UpdateState.Available -> state.info
        is AppUpdater.UpdateState.Downloading -> state.info
        is AppUpdater.UpdateState.ReadyToInstall -> state.info
        is AppUpdater.UpdateState.Error -> state.info
        else -> null
    }
    if (state !is AppUpdater.UpdateState.Available &&
        state !is AppUpdater.UpdateState.Downloading &&
        state !is AppUpdater.UpdateState.ReadyToInstall &&
        state !is AppUpdater.UpdateState.Error
    ) {
        return
    }

    val haptics = LocalHapticFeedback.current
    var entered by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { entered = true }
    LaunchedEffect(state is AppUpdater.UpdateState.ReadyToInstall) {
        if (state is AppUpdater.UpdateState.ReadyToInstall) {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        }
    }

    val isDownloading = state is AppUpdater.UpdateState.Downloading
    val isReady = state is AppUpdater.UpdateState.ReadyToInstall
    val isError = state is AppUpdater.UpdateState.Error

    val downloadProgress = if (state is AppUpdater.UpdateState.Downloading) state.progress else if (isReady) 1f else 0f
    val animatedProgress by animateFloatAsState(
        targetValue = downloadProgress,
        animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
        label = "updateDownloadProgress"
    )

    val spinTransition = rememberInfiniteTransition(label = "updateOrbit")
    val orbitAngle by spinTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1500, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "updateOrbitAngle"
    )

    val primaryColor = MaterialTheme.colorScheme.primary
    val trackColor = MaterialTheme.colorScheme.outline
    val errorColor = MaterialTheme.colorScheme.error

    Dialog(
        onDismissRequest = { if (!isDownloading) onLater() },
        properties = DialogProperties(
            dismissOnBackPress = !isDownloading,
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
                    .padding(horizontal = 20.dp, vertical = 22.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Status pill
                Surface(
                    shape = RoundedCornerShape(99.dp),
                    color = when {
                        isReady -> EmeraldSuccessContainer
                        isError -> MaterialTheme.colorScheme.errorContainer
                        else -> MaterialTheme.colorScheme.surfaceVariant
                    },
                    border = BorderStroke(
                        1.dp,
                        when {
                            isReady -> EmeraldSuccess.copy(alpha = 0.4f)
                            isError -> errorColor.copy(alpha = 0.4f)
                            else -> MaterialTheme.colorScheme.outline
                        }
                    )
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        PulseStatusDot(
                            active = !isError,
                            color = when {
                                isReady -> EmeraldSuccess
                                isError -> errorColor
                                isDownloading -> primaryColor
                                else -> EmeraldSuccess
                            }
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(
                                when {
                                    isReady -> R.string.update_badge_ready
                                    isDownloading -> R.string.update_badge_downloading
                                    isError -> R.string.update_badge_error
                                    else -> R.string.update_badge_new
                                }
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = JetBrainsMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            color = when {
                                isReady -> OnEmeraldSuccessContainer
                                isError -> MaterialTheme.colorScheme.onErrorContainer
                                else -> MaterialTheme.colorScheme.onSurface
                            }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Orbital visual hero / live percentage gauge
                Box(
                    modifier = Modifier.size(92.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val stroke = 4.dp.toPx()
                        drawCircle(
                            color = if (isReady) EmeraldSuccess.copy(alpha = 0.25f) else trackColor,
                            style = Stroke(width = stroke)
                        )
                        when {
                            isReady -> drawArc(
                                color = EmeraldSuccess,
                                startAngle = 0f,
                                sweepAngle = 360f,
                                useCenter = false,
                                style = Stroke(width = stroke, cap = StrokeCap.Round)
                            )
                            isDownloading -> drawArc(
                                color = primaryColor,
                                startAngle = -90f,
                                sweepAngle = (animatedProgress * 360f).coerceAtLeast(18f),
                                useCenter = false,
                                style = Stroke(width = stroke, cap = StrokeCap.Round)
                            )
                            isError -> drawArc(
                                color = errorColor,
                                startAngle = 0f,
                                sweepAngle = 360f,
                                useCenter = false,
                                style = Stroke(width = stroke, cap = StrokeCap.Round)
                            )
                            else -> drawArc(
                                color = primaryColor,
                                startAngle = orbitAngle,
                                sweepAngle = 95f,
                                useCenter = false,
                                style = Stroke(width = stroke, cap = StrokeCap.Round)
                            )
                        }
                    }

                    AnimatedContent(
                        targetState = Triple(isReady, isDownloading, isError),
                        transitionSpec = {
                            (scaleIn(spring(dampingRatio = 0.6f)) + fadeIn()) togetherWith fadeOut(tween(120))
                        },
                        label = "updateHeroCenter"
                    ) { (ready, downloading, error) ->
                        when {
                            ready -> Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .background(EmeraldSuccess),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(26.dp)
                                )
                            }
                            downloading -> Text(
                                text = "${(animatedProgress * 100f).toInt().coerceIn(0, 100)}%",
                                style = MaterialTheme.typography.titleLarge,
                                fontFamily = JetBrainsMonoFontFamily,
                                fontWeight = FontWeight.Black,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            error -> Icon(
                                imageVector = Icons.Default.Warning,
                                contentDescription = null,
                                tint = errorColor,
                                modifier = Modifier.size(34.dp)
                            )
                            else -> Box(
                                modifier = Modifier
                                    .size(50.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(MaterialTheme.colorScheme.primary),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(26.dp)
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                Text(
                    text = stringResource(
                        when {
                            isReady -> R.string.update_ready_title
                            isDownloading -> R.string.update_downloading_title
                            isError -> R.string.update_error_title
                            else -> R.string.update_available_title
                        }
                    ),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground,
                    textAlign = TextAlign.Center
                )

                // Version transition + size chips
                if (info != null) {
                    Spacer(modifier = Modifier.height(8.dp))
                    WrapFlowRow(horizontalSpacing = 6.dp, verticalSpacing = 6.dp) {
                        Surface(
                            shape = RoundedCornerShape(99.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "v${info.currentVersionName}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                                    contentDescription = null,
                                    tint = EmeraldSuccess,
                                    modifier = Modifier
                                        .padding(horizontal = 4.dp)
                                        .size(12.dp)
                                )
                                Text(
                                    text = "v${info.versionName}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    color = EmeraldSuccess
                                )
                            }
                        }
                        if (info.apkSizeBytes > 0L) {
                            UpdateMetaChip(text = formatUpdateBytes(info.apkSizeBytes))
                        }
                        if (info.publishedDate.isNotBlank()) {
                            UpdateMetaChip(text = info.publishedDate)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Dynamic center body: Changelog / Download telemetry / Ready notice / Error
                AnimatedContent(
                    targetState = state::class,
                    transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(130)) },
                    label = "updateBodyContent"
                ) { _ ->
                    when (state) {
                        is AppUpdater.UpdateState.Available -> {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(max = 210.dp)
                                        .verticalScroll(rememberScrollState())
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(9.dp)
                                ) {
                                    Text(
                                        text = stringResource(R.string.update_changelog_header),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    val items = state.info.changes.ifEmpty {
                                        listOf(AppUpdater.ChangeItem("NEW", stringResource(R.string.update_default_note)))
                                    }
                                    items.forEachIndexed { idx, item ->
                                        StaggeredReveal(visible = entered, delayMillis = idx * 45) {
                                            ChangelogRow(item = item)
                                        }
                                    }
                                }
                            }
                        }

                        is AppUpdater.UpdateState.Downloading -> {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 14.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    // Sleek rounded linear progress bar
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(8.dp)
                                            .clip(RoundedCornerShape(99.dp))
                                            .background(MaterialTheme.colorScheme.outline)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth(animatedProgress.coerceIn(0.02f, 1f))
                                                .height(8.dp)
                                                .clip(RoundedCornerShape(99.dp))
                                                .background(MaterialTheme.colorScheme.primary)
                                        )
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        val downloadedLabel = formatUpdateBytes(state.downloadedBytes)
                                        val totalLabel = if (state.totalBytes > 0L) formatUpdateBytes(state.totalBytes) else "—"
                                        Text(
                                            text = "$downloadedLabel / $totalLabel",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontFamily = JetBrainsMonoFontFamily,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        val speedLabel = if (state.speedBytesPerSec > 0L) {
                                            "${formatUpdateBytes(state.speedBytesPerSec)}/s"
                                        } else {
                                            "…"
                                        }
                                        Text(
                                            text = speedLabel,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontFamily = JetBrainsMonoFontFamily,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }

                                    if (state.etaSeconds >= 0L) {
                                        Text(
                                            text = stringResource(R.string.update_eta_format, formatEta(state.etaSeconds)),
                                            style = MaterialTheme.typography.labelSmall,
                                            fontFamily = JetBrainsMonoFontFamily,
                                            color = EmeraldSuccess,
                                            textAlign = TextAlign.Center,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                }
                            }
                        }

                        is AppUpdater.UpdateState.ReadyToInstall -> {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(16.dp),
                                color = if (installPermissionHint) AmberWarningContainer else EmeraldSuccessContainer,
                                border = BorderStroke(
                                    1.dp,
                                    if (installPermissionHint) AmberWarning.copy(alpha = 0.4f) else EmeraldSuccess.copy(alpha = 0.4f)
                                )
                            ) {
                                Text(
                                    text = stringResource(
                                        if (installPermissionHint) R.string.update_install_permission_hint
                                        else R.string.update_ready_desc
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (installPermissionHint) OnAmberWarningContainer else OnEmeraldSuccessContainer,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 12.dp)
                                )
                            }
                        }

                        is AppUpdater.UpdateState.Error -> {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.errorContainer,
                                border = BorderStroke(1.dp, errorColor.copy(alpha = 0.35f))
                            ) {
                                Text(
                                    text = state.message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 12.dp)
                                )
                            }
                        }

                        else -> Unit
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // Compact, seamlessly integrated action buttons (48.dp min touch targets)
                val primaryInteraction = remember { MutableInteractionSource() }
                val secondaryInteraction = remember { MutableInteractionSource() }

                when (state) {
                    is AppUpdater.UpdateState.Downloading -> {
                        OutlinedButton(
                            onClick = onCancelDownload,
                            interactionSource = secondaryInteraction,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .pressScale(secondaryInteraction)
                                .testTag("update_cancel_button")
                        ) {
                            Text(
                                text = stringResource(R.string.cancel),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }

                    else -> {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedButton(
                                onClick = onLater,
                                interactionSource = secondaryInteraction,
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                modifier = Modifier
                                    .weight(0.9f)
                                    .heightIn(min = 48.dp)
                                    .pressScale(secondaryInteraction)
                                    .testTag("update_later_button")
                            ) {
                                Text(
                                    text = stringResource(R.string.update_later),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            Button(
                                onClick = {
                                    when (state) {
                                        is AppUpdater.UpdateState.Available -> onUpdateNow(state.info)
                                        is AppUpdater.UpdateState.ReadyToInstall -> onInstallNow(state.info, state.apkFile)
                                        is AppUpdater.UpdateState.Error -> onRetry(state.info)
                                        else -> Unit
                                    }
                                },
                                interactionSource = primaryInteraction,
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (isReady) EmeraldSuccess else MaterialTheme.colorScheme.primary,
                                    contentColor = if (isReady) Color.White else MaterialTheme.colorScheme.onPrimary
                                ),
                                modifier = Modifier
                                    .weight(1.1f)
                                    .heightIn(min = 48.dp)
                                    .pressScale(primaryInteraction)
                                    .testTag("update_now_button")
                            ) {
                                Text(
                                    text = stringResource(
                                        when {
                                            isReady -> R.string.update_install_now
                                            isError -> R.string.update_retry
                                            else -> R.string.update_now
                                        }
                                    ),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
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

@Composable
private fun ChangelogRow(item: AppUpdater.ChangeItem) {
    val (bg, fg) = when (item.tag) {
        "NEW" -> EmeraldSuccessContainer to OnEmeraldSuccessContainer
        "FIX" -> AmberWarningContainer to OnAmberWarningContainer
        "UI", "PERF" -> MaterialTheme.colorScheme.primary to MaterialTheme.colorScheme.onPrimary
        else -> MaterialTheme.colorScheme.background to MaterialTheme.colorScheme.onSurfaceVariant
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top
    ) {
        Surface(
            shape = RoundedCornerShape(6.dp),
            color = bg,
            border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))
        ) {
            Text(
                text = item.tag,
                style = MaterialTheme.typography.labelSmall,
                fontFamily = JetBrainsMonoFontFamily,
                fontWeight = FontWeight.Bold,
                color = fg,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }
        Spacer(modifier = Modifier.width(9.dp))
        Text(
            text = item.text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier
                .weight(1f)
                .graphicsLayer { alpha = 0.94f }
        )
    }
}

@Composable
private fun UpdateMetaChip(text: String) {
    Surface(
        shape = RoundedCornerShape(99.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontFamily = JetBrainsMonoFontFamily,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
        )
    }
}

private fun formatUpdateBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val kb = bytes / 1024.0
    val mb = kb / 1024.0
    return when {
        mb >= 1.0 -> String.format(Locale.US, "%.1f MB", mb)
        kb >= 1.0 -> String.format(Locale.US, "%.0f KB", kb)
        else -> "$bytes B"
    }
}

private fun formatEta(seconds: Long): String {
    if (seconds <= 0L) return "0s"
    val mins = seconds / 60L
    val secs = seconds % 60L
    return if (mins > 0L) "${mins}m ${secs}s" else "${secs}s"
}
