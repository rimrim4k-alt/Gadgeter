package top.wsdx233.gadgeter.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Crisp Canvas-drawn circular country flags so every flag renders sharply and uniformly
 * across all Android devices and emulators without relying on system emoji fonts.
 */
@Composable
fun CircularFlagIcon(
    countryCode: String,
    modifier: Modifier = Modifier,
    size: Dp = 32.dp
) {
    val borderColor = MaterialTheme.colorScheme.outline
    Canvas(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .border(0.75.dp, borderColor, CircleShape)
    ) {
        val w = this.size.width
        val h = this.size.height

        when (countryCode.uppercase()) {
            "GLOBAL" -> {
                drawRect(color = Color(0xFF1E293B))
                val stroke = Stroke(width = w * 0.06f)
                drawCircle(color = Color.White, radius = w * 0.34f, style = stroke)
                drawLine(Color.White, Offset(w * 0.16f, h * 0.5f), Offset(w * 0.84f, h * 0.5f), strokeWidth = w * 0.055f)
                drawLine(Color.White, Offset(w * 0.5f, h * 0.16f), Offset(w * 0.5f, h * 0.84f), strokeWidth = w * 0.055f)
                drawOval(
                    color = Color.White,
                    topLeft = Offset(w * 0.32f, h * 0.16f),
                    size = Size(w * 0.36f, h * 0.68f),
                    style = Stroke(width = w * 0.055f)
                )
            }
            "GB" -> {
                // United Kingdom
                drawRect(color = Color(0xFF012169))
                val diagStroke = w * 0.15f
                drawLine(Color.White, Offset(0f, 0f), Offset(w, h), strokeWidth = diagStroke)
                drawLine(Color.White, Offset(w, 0f), Offset(0f, h), strokeWidth = diagStroke)
                val diagRed = w * 0.07f
                drawLine(Color(0xFFC8102E), Offset(0f, 0f), Offset(w, h), strokeWidth = diagRed)
                drawLine(Color(0xFFC8102E), Offset(w, 0f), Offset(0f, h), strokeWidth = diagRed)
                drawRect(Color.White, Offset(w * 0.38f, 0f), Size(w * 0.24f, h))
                drawRect(Color.White, Offset(0f, h * 0.38f), Size(w, h * 0.24f))
                drawRect(Color(0xFFC8102E), Offset(w * 0.43f, 0f), Size(w * 0.14f, h))
                drawRect(Color(0xFFC8102E), Offset(0f, h * 0.43f), Size(w, h * 0.14f))
            }
            "SA" -> {
                // Saudi Arabia
                drawRect(color = Color(0xFF006C35))
                // Stylized white sword and calligraphy bars
                drawRoundRect(
                    color = Color.White,
                    topLeft = Offset(w * 0.22f, h * 0.34f),
                    size = Size(w * 0.56f, h * 0.14f),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(w * 0.04f)
                )
                drawRect(
                    color = Color.White,
                    topLeft = Offset(w * 0.24f, h * 0.60f),
                    size = Size(w * 0.48f, h * 0.07f)
                )
                drawRect(
                    color = Color.White,
                    topLeft = Offset(w * 0.68f, h * 0.56f),
                    size = Size(w * 0.06f, h * 0.15f)
                )
            }
            "CN" -> {
                // China
                drawRect(color = Color(0xFFDE2910))
                drawCircle(color = Color(0xFFFFDE00), radius = w * 0.11f, center = Offset(w * 0.32f, h * 0.36f))
                drawCircle(color = Color(0xFFFFDE00), radius = w * 0.042f, center = Offset(w * 0.48f, h * 0.22f))
                drawCircle(color = Color(0xFFFFDE00), radius = w * 0.042f, center = Offset(w * 0.55f, h * 0.31f))
                drawCircle(color = Color(0xFFFFDE00), radius = w * 0.042f, center = Offset(w * 0.54f, h * 0.43f))
                drawCircle(color = Color(0xFFFFDE00), radius = w * 0.042f, center = Offset(w * 0.46f, h * 0.51f))
            }
            "IN" -> {
                // India
                drawRect(Color(0xFFFF9933), Offset(0f, 0f), Size(w, h / 3f))
                drawRect(Color.White, Offset(0f, h / 3f), Size(w, h / 3f))
                drawRect(Color(0xFF138808), Offset(0f, 2f * h / 3f), Size(w, h / 3f))
                drawCircle(Color(0xFF000080), radius = w * 0.12f, style = Stroke(width = w * 0.035f))
                drawCircle(Color(0xFF000080), radius = w * 0.035f)
            }
            "ID" -> {
                // Indonesia
                drawRect(Color(0xFFCE1126), Offset(0f, 0f), Size(w, h / 2f))
                drawRect(Color.White, Offset(0f, h / 2f), Size(w, h / 2f))
            }
            "PT" -> {
                // Portugal
                drawRect(Color(0xFF006600), Offset(0f, 0f), Size(w * 0.42f, h))
                drawRect(Color(0xFFFF0000), Offset(w * 0.42f, 0f), Size(w * 0.58f, h))
                drawCircle(Color(0xFFFFD600), radius = w * 0.16f, center = Offset(w * 0.42f, h * 0.5f))
                drawCircle(Color(0xFFCE1126), radius = w * 0.09f, center = Offset(w * 0.42f, h * 0.5f))
                drawCircle(Color.White, radius = w * 0.055f, center = Offset(w * 0.42f, h * 0.5f))
            }
            "ES" -> {
                // Spain
                drawRect(Color(0xFFAA151B), Offset(0f, 0f), Size(w, h * 0.25f))
                drawRect(Color(0xFFF1BF00), Offset(0f, h * 0.25f), Size(w, h * 0.5f))
                drawRect(Color(0xFFAA151B), Offset(0f, h * 0.75f), Size(w, h * 0.25f))
                drawRoundRect(
                    color = Color(0xFFAA151B),
                    topLeft = Offset(w * 0.26f, h * 0.36f),
                    size = Size(w * 0.16f, h * 0.26f),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(w * 0.05f)
                )
            }
            "JP" -> {
                // Japan
                drawRect(Color.White)
                drawCircle(Color(0xFFBC002D), radius = w * 0.27f)
            }
            "FR" -> {
                // France
                drawRect(Color(0xFF002395), Offset(0f, 0f), Size(w / 3f, h))
                drawRect(Color.White, Offset(w / 3f, 0f), Size(w / 3f, h))
                drawRect(Color(0xFFED2939), Offset(2f * w / 3f, 0f), Size(w / 3f, h))
            }
            "DE" -> {
                // Germany
                drawRect(Color(0xFF111111), Offset(0f, 0f), Size(w, h / 3f))
                drawRect(Color(0xFFDD0000), Offset(0f, h / 3f), Size(w, h / 3f))
                drawRect(Color(0xFFFFCE00), Offset(0f, 2f * h / 3f), Size(w, h / 3f))
            }
            "RU" -> {
                // Russia
                drawRect(Color.White, Offset(0f, 0f), Size(w, h / 3f))
                drawRect(Color(0xFF0039A6), Offset(0f, h / 3f), Size(w, h / 3f))
                drawRect(Color(0xFFD52B1E), Offset(0f, 2f * h / 3f), Size(w, h / 3f))
            }
            "TR" -> {
                // Turkey
                drawRect(Color(0xFFE30A17))
                drawCircle(Color.White, radius = w * 0.22f, center = Offset(w * 0.42f, h * 0.5f))
                drawCircle(Color(0xFFE30A17), radius = w * 0.175f, center = Offset(w * 0.48f, h * 0.5f))
                val star = Path().apply {
                    moveTo(w * 0.65f, h * 0.42f)
                    lineTo(w * 0.68f, h * 0.50f)
                    lineTo(w * 0.76f, h * 0.50f)
                    lineTo(w * 0.695f, h * 0.545f)
                    lineTo(w * 0.72f, h * 0.62f)
                    lineTo(w * 0.65f, h * 0.575f)
                    lineTo(w * 0.58f, h * 0.62f)
                    lineTo(w * 0.605f, h * 0.545f)
                    lineTo(w * 0.54f, h * 0.50f)
                    lineTo(w * 0.62f, h * 0.50f)
                    close()
                }
                drawPath(star, color = Color.White)
            }
            else -> {
                drawRect(color = Color(0xFF64748B))
            }
        }
    }
}
