package top.wsdx233.gadgeter.ui.components

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import top.wsdx233.gadgeter.R
import top.wsdx233.gadgeter.ui.theme.EmeraldSuccess
import top.wsdx233.gadgeter.ui.theme.EmeraldSuccessContainer
import top.wsdx233.gadgeter.ui.theme.JetBrainsMonoFontFamily
import top.wsdx233.gadgeter.ui.theme.OnEmeraldSuccessContainer

/**
 * Renders a real app icon bitmap inside a rounded industrial tile, falling back cleanly
 * to the app's first letter or Build icon when unavailable.
 */
@Composable
fun RealAppIconTile(
    iconBitmap: Bitmap?,
    label: String,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    cornerRadius: Dp = 11.dp
) {
    val imageBitmap = remember(iconBitmap) { iconBitmap?.asImageBitmap() }
    Surface(
        modifier = modifier.size(size),
        shape = RoundedCornerShape(cornerRadius),
        color = if (imageBitmap != null) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.primary,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        if (imageBitmap != null) {
            Image(
                bitmap = imageBitmap,
                contentDescription = label,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Box(contentAlignment = Alignment.Center) {
                val initial = label.firstOrNull()?.uppercase()
                if (initial != null) {
                    Text(
                        text = initial,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.Build,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(size * 0.5f)
                    )
                }
            }
        }
    }
}

/**
 * 3D flip-morph container switching smoothly between the original target app icon and
 * an optional custom replacement (Deep Clone) icon.
 */
@Composable
fun MorphingAppIcon(
    originalIcon: Bitmap?,
    customIcon: Bitmap?,
    showCustom: Boolean,
    label: String,
    size: Dp = 68.dp,
    cornerRadius: Dp = 18.dp,
    modifier: Modifier = Modifier
) {
    val effectiveShowCustom = showCustom && customIcon != null
    val rotation by animateFloatAsState(
        targetValue = if (effectiveShowCustom) 180f else 0f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow),
        label = "iconFlipRotation"
    )
    val showingBack = rotation >= 90f

    Box(
        modifier = modifier
            .size(size)
            .graphicsLayer {
                rotationY = if (showingBack) rotation - 180f else rotation
                cameraDistance = 12f * density
            },
        contentAlignment = Alignment.Center
    ) {
        RealAppIconTile(
            iconBitmap = if (showingBack) customIcon else originalIcon,
            label = label,
            size = size,
            cornerRadius = cornerRadius
        )
    }
}

/**
 * Centered hero overlay shown briefly when an app or APK is picked: displays the real icon
 * inside an orbiting Canvas progress arc, active workshop settings badges, then flashes
 * emerald success before handing off straight into inspection/build.
 */
@Composable
fun HeroPrepareOverlay(
    appLabel: String,
    packageName: String,
    originalIcon: Bitmap?,
    customIcon: Bitmap?,
    activeTags: List<String>,
    onReady: () -> Unit
) {
    val haptics = LocalHapticFeedback.current
    var isReady by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        delay(850)
        isReady = true
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        delay(520)
        onReady()
    }

    val spinTransition = rememberInfiniteTransition(label = "prepareOrbit")
    val orbitAngle by spinTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1250, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "orbitAngle"
    )
    val cardScale by animateFloatAsState(
        targetValue = 1f,
        animationSpec = spring(dampingRatio = 0.75f, stiffness = Spring.StiffnessMedium),
        label = "cardScale"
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
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    scaleX = cardScale
                    scaleY = cardScale
                },
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.background,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 26.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Orbiting progress ring wrapping the real app icon
                Box(
                    modifier = Modifier.size(116.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val stroke = 3.5.dp.toPx()
                        drawCircle(
                            color = if (isReady) EmeraldSuccess.copy(alpha = 0.28f) else trackColor,
                            style = Stroke(width = stroke)
                        )
                        if (isReady) {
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
                                startAngle = orbitAngle,
                                sweepAngle = 110f,
                                useCenter = false,
                                style = Stroke(width = stroke, cap = StrokeCap.Round)
                            )
                        }
                    }
                    MorphingAppIcon(
                        originalIcon = originalIcon,
                        customIcon = customIcon,
                        showCustom = isReady && customIcon != null,
                        label = appLabel,
                        size = 70.dp,
                        cornerRadius = 18.dp
                    )
                    androidx.compose.animation.AnimatedVisibility(
                        visible = isReady,
                        enter = scaleIn(spring(dampingRatio = 0.55f)) + fadeIn(),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = 10.dp, bottom = 10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(26.dp)
                                .clip(CircleShape)
                                .background(EmeraldSuccess),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                AnimatedContent(
                    targetState = isReady,
                    transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(140)) },
                    label = "prepareStatus"
                ) { ready ->
                    Text(
                        text = stringResource(
                            if (ready) R.string.preparing_target_ready else R.string.preparing_target_fetching
                        ),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (ready) EmeraldSuccess else MaterialTheme.colorScheme.onBackground,
                        textAlign = TextAlign.Center
                    )
                }

                if (appLabel.isNotBlank()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = appLabel,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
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

                if (activeTags.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(14.dp))
                    Text(
                        text = stringResource(R.string.preparing_target_settings),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    WrapFlowRow(horizontalSpacing = 6.dp, verticalSpacing = 6.dp) {
                        activeTags.take(8).forEach { tag ->
                            Surface(
                                shape = RoundedCornerShape(99.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                            ) {
                                Text(
                                    text = tag,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Hero circular progress ring rendered around the real target app icon during APK patching,
 * morphing into the custom Clone icon automatically during repack/sign steps.
 */
@Composable
fun OrbitalAppBuildHero(
    originalIcon: Bitmap?,
    customIcon: Bitmap?,
    appLabel: String,
    progress: Float,
    showCustomIcon: Boolean,
    isError: Boolean,
    modifier: Modifier = Modifier
) {
    val primaryColor = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    val trackColor = MaterialTheme.colorScheme.outline
    val sweep = (progress.coerceIn(0f, 1f)) * 360f
    val pulseTransition = rememberInfiniteTransition(label = "buildPulse")
    val pulseScale by pulseTransition.animateFloat(
        initialValue = 1f,
        targetValue = 1.045f,
        animationSpec = infiniteRepeatable(
            animation = tween(1100, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "buildPulseScale"
    )

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(110.dp)
                .graphicsLayer {
                    val s = if (!isError && progress < 1f) pulseScale else 1f
                    scaleX = s
                    scaleY = s
                },
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val stroke = 4.5.dp.toPx()
                drawCircle(
                    color = trackColor,
                    style = Stroke(width = stroke)
                )
                drawArc(
                    color = primaryColor,
                    startAngle = -90f,
                    sweepAngle = sweep,
                    useCenter = false,
                    style = Stroke(width = stroke, cap = StrokeCap.Round)
                )
            }
            MorphingAppIcon(
                originalIcon = originalIcon,
                customIcon = customIcon,
                showCustom = showCustomIcon,
                label = appLabel,
                size = 68.dp,
                cornerRadius = 18.dp
            )
        }
        if (showCustomIcon && customIcon != null) {
            Spacer(modifier = Modifier.height(6.dp))
            Surface(
                shape = RoundedCornerShape(99.dp),
                color = EmeraldSuccessContainer,
                border = BorderStroke(1.dp, EmeraldSuccess.copy(alpha = 0.35f))
            ) {
                Text(
                    text = stringResource(R.string.morph_icon_changed),
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = JetBrainsMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    color = OnEmeraldSuccessContainer,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                )
            }
        }
    }
}

/**
 * Monochrome shimmer skeleton row shown while installed apps are being scanned.
 */
@Composable
fun InstalledAppSkeletonRow(modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .shimmerPlaceholder(cornerRadius = 11.dp)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.55f)
                    .height(14.dp)
                    .shimmerPlaceholder(cornerRadius = 6.dp)
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.82f)
                    .height(11.dp)
                    .shimmerPlaceholder(cornerRadius = 6.dp)
            )
        }
    }
}
