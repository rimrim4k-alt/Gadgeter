package top.wsdx233.gadgeter.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val LightColorScheme = lightColorScheme(
    primary = InkBlack,
    onPrimary = PureWhite,
    primaryContainer = InkBlack,
    onPrimaryContainer = PureWhite,
    secondary = InkBlack,
    onSecondary = PureWhite,
    secondaryContainer = SoftGraySurface,
    onSecondaryContainer = InkBlack,
    tertiary = EmeraldSuccess,
    onTertiary = PureWhite,
    tertiaryContainer = EmeraldSuccessContainer,
    onTertiaryContainer = OnEmeraldSuccessContainer,
    background = PureWhite,
    onBackground = InkBlack,
    surface = PureWhite,
    onSurface = InkBlack,
    surfaceVariant = SoftGraySurface,
    onSurfaceVariant = MutedTextLight,
    surfaceContainerLowest = PureWhite,
    surfaceContainerLow = PureWhite,
    surfaceContainer = SoftGraySurface,
    surfaceContainerHigh = SoftGrayElevated,
    surfaceContainerHighest = SoftGrayElevated,
    outline = BorderGrayLight,
    outlineVariant = OutlineGrayLight,
    error = CoralError,
    onError = PureWhite,
    errorContainer = CoralErrorContainer,
    onErrorContainer = OnCoralErrorContainer
)

private val DarkColorScheme = darkColorScheme(
    primary = OffWhiteDark,
    onPrimary = InkBlack,
    primaryContainer = OffWhiteDark,
    onPrimaryContainer = InkBlack,
    secondary = PrimaryTextDark,
    onSecondary = InkBlack,
    secondaryContainer = DarkElevatedSurface,
    onSecondaryContainer = PrimaryTextDark,
    tertiary = EmeraldSuccess,
    onTertiary = PureWhite,
    tertiaryContainer = DarkElevatedSurface,
    onTertiaryContainer = EmeraldSuccess,
    background = CharcoalBackgroundDark,
    onBackground = PrimaryTextDark,
    surface = DarkCardSurface,
    onSurface = PrimaryTextDark,
    surfaceVariant = DarkCardSurface,
    onSurfaceVariant = MutedTextDark,
    surfaceContainerLowest = CharcoalBackgroundDark,
    surfaceContainerLow = DarkCardSurface,
    surfaceContainer = DarkCardSurface,
    surfaceContainerHigh = DarkElevatedSurface,
    surfaceContainerHighest = DarkElevatedSurface,
    outline = BorderGrayDark,
    outlineVariant = OutlineGrayDark,
    error = CoralError,
    onError = PureWhite,
    errorContainer = DarkElevatedSurface,
    onErrorContainer = ConsoleError
)

private val GadgeterShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

@Composable
fun GadgeterTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        shapes = GadgeterShapes,
        content = content
    )
}