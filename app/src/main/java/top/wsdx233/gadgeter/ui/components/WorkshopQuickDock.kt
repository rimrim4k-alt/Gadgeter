package top.wsdx233.gadgeter.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.wsdx233.gadgeter.R
import top.wsdx233.gadgeter.ui.theme.AmberWarning
import top.wsdx233.gadgeter.ui.theme.EmeraldSuccess
import top.wsdx233.gadgeter.ui.theme.JetBrainsMonoFontFamily
import top.wsdx233.gadgeter.util.ShizukuBridge

/**
 * Three-tile Swiss-industrial bento command dock placed cleanly inside the Workshop
 * below the target app banner, replacing cramped TopAppBar text/dot buttons.
 */
@Composable
fun WorkshopQuickDock(
    attachedScriptName: String?,
    shizukuStatus: ShizukuBridge.Status,
    recipeCount: Int,
    onOpenLab: () -> Unit,
    onOpenShizuku: () -> Unit,
    onOpenRecipes: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shizukuAccent = when (shizukuStatus) {
        ShizukuBridge.Status.READY -> EmeraldSuccess
        ShizukuBridge.Status.NOT_INSTALLED -> Color(0xFF9BA1A6)
        else -> AmberWarning
    }
    val shizukuBadge = when (shizukuStatus) {
        ShizukuBridge.Status.READY -> "READY"
        ShizukuBridge.Status.PERMISSION_REQUIRED -> "AUTH"
        ShizukuBridge.Status.NOT_RUNNING -> "OFF"
        ShizukuBridge.Status.NOT_INSTALLED -> "OPT"
    }
    val labActive = !attachedScriptName.isNullOrBlank()

    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        DockArtworkTile(
            imageRes = R.drawable.img_script_studio_banner_1797856053511,
            badgeText = if (labActive) "ON" else "JS",
            badgeColor = if (labActive) EmeraldSuccess else Color(0xFFE5E7EB),
            showPulseDot = labActive,
            title = stringResource(R.string.dock_lab_short),
            subtitle = attachedScriptName?.removeSuffix(".js") ?: stringResource(R.string.dock_lab_sub),
            borderColor = if (labActive) EmeraldSuccess.copy(alpha = 0.55f) else MaterialTheme.colorScheme.outline,
            testTag = "open_workshop_lab_button",
            onClick = onOpenLab
        )

        DockArtworkTile(
            imageRes = R.drawable.img_shizuku_deck_banner_1798628172165,
            badgeText = shizukuBadge,
            badgeColor = shizukuAccent,
            showPulseDot = shizukuStatus == ShizukuBridge.Status.READY,
            title = stringResource(R.string.dock_shizuku_short),
            subtitle = when (shizukuStatus) {
                ShizukuBridge.Status.READY -> stringResource(R.string.dock_shizuku_ready_sub)
                ShizukuBridge.Status.PERMISSION_REQUIRED -> stringResource(R.string.dock_shizuku_auth_sub)
                ShizukuBridge.Status.NOT_RUNNING -> stringResource(R.string.dock_shizuku_off_sub)
                ShizukuBridge.Status.NOT_INSTALLED -> stringResource(R.string.dock_shizuku_opt_sub)
            },
            borderColor = if (shizukuStatus == ShizukuBridge.Status.READY) {
                EmeraldSuccess.copy(alpha = 0.55f)
            } else {
                MaterialTheme.colorScheme.outline
            },
            testTag = "open_workshop_shizuku_button",
            onClick = onOpenShizuku
        )

        DockArtworkTile(
            imageRes = R.drawable.img_recipes_banner_1798628173898,
            badgeText = if (recipeCount > 0) "×$recipeCount" else "SET",
            badgeColor = Color(0xFFE5E7EB),
            showPulseDot = false,
            title = stringResource(R.string.recipes_short),
            subtitle = stringResource(R.string.dock_recipes_sub),
            borderColor = MaterialTheme.colorScheme.outline,
            testTag = "open_quick_recipes_button",
            onClick = onOpenRecipes
        )
    }
}

@Composable
private fun RowScope.DockArtworkTile(
    @DrawableRes imageRes: Int,
    badgeText: String,
    badgeColor: Color,
    showPulseDot: Boolean,
    title: String,
    subtitle: String,
    borderColor: Color,
    testTag: String,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    Surface(
        onClick = onClick,
        interactionSource = interactionSource,
        shape = RoundedCornerShape(16.dp),
        color = Color(0xFF0C0E11),
        border = BorderStroke(1.dp, borderColor),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = Modifier
            .weight(1f)
            .height(92.dp)
            .pressScale(interactionSource, pressedScale = 0.96f)
            .testTag(testTag)
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Image(
                painter = painterResource(id = imageRes),
                contentDescription = title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color(0x66090B0E),
                                Color(0xAA090B0E),
                                Color(0xEC090B0E)
                            )
                        )
                    )
            )
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 10.dp, vertical = 9.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Surface(
                    shape = RoundedCornerShape(99.dp),
                    color = Color(0xB80E1115),
                    border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.48f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (showPulseDot) {
                            PulseStatusDot(active = true, color = badgeColor)
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(5.dp)
                                    .clip(CircleShape)
                                    .background(badgeColor.copy(alpha = 0.85f))
                            )
                        }
                        Text(
                            text = badgeText,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                            fontFamily = JetBrainsMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            color = badgeColor,
                            maxLines = 1
                        )
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp),
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = Color.White.copy(alpha = 0.68f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/**
 * Framed miniature artwork thumbnail for Settings Developer Tools rows.
 */
@Composable
fun ToolArtworkBadge(
    @DrawableRes imageRes: Int,
    contentDescription: String,
    modifier: Modifier = Modifier,
    size: Dp = 46.dp,
    borderColor: Color = MaterialTheme.colorScheme.outline,
    statusDotColor: Color? = null,
    statusPulse: Boolean = false
) {
    Box(
        modifier = modifier.size(size),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            shape = RoundedCornerShape(12.dp),
            color = Color(0xFF0C0E11),
            border = BorderStroke(1.dp, borderColor)
        ) {
            Image(
                painter = painterResource(id = imageRes),
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
        if (statusDotColor != null) {
            Surface(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(14.dp),
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surface
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (statusPulse) {
                        PulseStatusDot(active = true, color = statusDotColor)
                    } else {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(statusDotColor)
                        )
                    }
                }
            }
        }
    }
}

/**
 * Full-bleed dark-metallic hero banner matching ScriptStudioSheet and DeepCloneStudioSheet
 * for tool sheets and result cards.
 */
@Composable
fun ToolHeroBanner(
    @DrawableRes imageRes: Int,
    eyebrow: String,
    title: String,
    subtitle: String? = null,
    accentColor: Color = EmeraldSuccess,
    showPulseDot: Boolean = false,
    height: Dp = 104.dp,
    modifier: Modifier = Modifier,
    trailing: @Composable RowScope.() -> Unit = {}
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .height(height),
        shape = RoundedCornerShape(18.dp),
        color = Color(0xFF0C0E11),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.12f))
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Image(
                painter = painterResource(id = imageRes),
                contentDescription = title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(
                                Color(0xEA090B0E),
                                Color(0xB3090B0E),
                                Color(0x40090B0E)
                            )
                        )
                    )
            )
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.Center
                ) {
                    Surface(
                        shape = RoundedCornerShape(99.dp),
                        color = Color(0xB80E1115),
                        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.5f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            if (showPulseDot) {
                                PulseStatusDot(active = true, color = accentColor)
                            } else {
                                Box(
                                    modifier = Modifier
                                        .size(5.dp)
                                        .clip(CircleShape)
                                        .background(accentColor)
                                )
                            }
                            Text(
                                text = eyebrow,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                                fontFamily = JetBrainsMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                color = accentColor,
                                maxLines = 1
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(5.dp))
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium.copy(fontSize = 18.sp),
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!subtitle.isNullOrBlank()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.72f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    content = trailing
                )
            }
        }
    }
}
