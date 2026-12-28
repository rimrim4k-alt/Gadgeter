package top.wsdx233.gadgeter.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import top.wsdx233.gadgeter.R
import top.wsdx233.gadgeter.ui.theme.JetBrainsMonoFontFamily
import top.wsdx233.gadgeter.util.BuildTelemetry
import java.util.Locale

/**
 * Monochrome Swiss-industrial Live Build Telemetry HUD displaying real-time
 * engine tag, rolling throughput sparkline, elapsed/ETA, and JVM heap usage.
 */
@Composable
fun LiveTelemetryHud(
    snapshot: BuildTelemetry.Snapshot,
    modifier: Modifier = Modifier
) {
    val lineColor = MaterialTheme.colorScheme.primary
    val fillTop = lineColor.copy(alpha = 0.22f)
    val fillBottom = lineColor.copy(alpha = 0.01f)
    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("live_telemetry_hud"),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    PulseStatusDot(
                        active = snapshot.active,
                        color = lineColor,
                        dotSize = 7.dp
                    )
                    Text(
                        text = stringResource(R.string.telemetry_title),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = MaterialTheme.colorScheme.background
                ) {
                    Text(
                        text = snapshot.engineTag,
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                    )
                }
            }

            // Sparkline chart (throughput or progress curve)
            val data = if (snapshot.speedSamples.any { it > 0f }) {
                snapshot.speedSamples
            } else {
                snapshot.progressSamples
            }
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(34.dp)
            ) {
                val w = size.width
                val h = size.height
                drawLine(
                    color = gridColor,
                    start = Offset(0f, h * 0.5f),
                    end = Offset(w, h * 0.5f),
                    strokeWidth = 1.dp.toPx()
                )
                drawLine(
                    color = gridColor,
                    start = Offset(0f, h - 1.dp.toPx()),
                    end = Offset(w, h - 1.dp.toPx()),
                    strokeWidth = 1.dp.toPx()
                )
                if (data.size >= 2) {
                    val maxVal = (data.maxOrNull() ?: 1f).coerceAtLeast(0.01f)
                    val stepX = w / (data.size - 1).coerceAtLeast(1)
                    val linePath = Path()
                    val fillPath = Path()
                    data.forEachIndexed { idx, value ->
                        val x = idx * stepX
                        val norm = (value / maxVal).coerceIn(0f, 1f)
                        val y = h - 3.dp.toPx() - norm * (h - 7.dp.toPx())
                        if (idx == 0) {
                            linePath.moveTo(x, y)
                            fillPath.moveTo(x, h)
                            fillPath.lineTo(x, y)
                        } else {
                            linePath.lineTo(x, y)
                            fillPath.lineTo(x, y)
                        }
                    }
                    fillPath.lineTo(w, h)
                    fillPath.close()
                    drawPath(
                        path = fillPath,
                        brush = Brush.verticalGradient(colors = listOf(fillTop, fillBottom))
                    )
                    drawPath(
                        path = linePath,
                        color = lineColor,
                        style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                TelemetryMetric(
                    label = stringResource(R.string.telemetry_speed),
                    value = if (snapshot.throughputMbPerSec > 0.0) {
                        String.format(Locale.US, "%.1f MB/s", snapshot.throughputMbPerSec)
                    } else "—"
                )
                TelemetryMetric(
                    label = stringResource(R.string.telemetry_elapsed),
                    value = formatShortMs(snapshot.elapsedMs)
                )
                TelemetryMetric(
                    label = stringResource(R.string.telemetry_eta),
                    value = if (snapshot.etaMs > 0L) "~${formatShortMs(snapshot.etaMs)}" else "—"
                )
                TelemetryMetric(
                    label = stringResource(R.string.telemetry_ram),
                    value = "${snapshot.heapUsedMb}M"
                )
            }
        }
    }
}

@Composable
private fun TelemetryMetric(label: String, value: String) {
    Column(horizontalAlignment = Alignment.Start) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(1.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.labelSmall,
            fontFamily = JetBrainsMonoFontFamily,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

private fun formatShortMs(ms: Long): String {
    val sec = (ms / 1000L).coerceAtLeast(0L)
    return if (sec >= 60L) {
        String.format(Locale.US, "%d:%02d", sec / 60L, sec % 60L)
    } else {
        String.format(Locale.US, "%.1fs", ms / 1000.0)
    }
}
