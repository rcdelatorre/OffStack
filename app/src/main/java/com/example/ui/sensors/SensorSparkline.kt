package com.example.ui.sensors

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

/**
 * Lightweight rolling trend sparkline drawn on Compose [Canvas] inside Sensor
 * tiles so field operators can spot rising/falling pressure, EMF spikes, or
 * thermal drift at a glance.
 */
@Composable
fun SensorSparkline(
    samples: List<Float>,
    strokeColor: Color,
    modifier: Modifier = Modifier,
) {
    val baselineColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(26.dp),
    ) {
        if (samples.size < 2) {
            drawLine(
                color = baselineColor,
                start = Offset(0f, size.height * 0.72f),
                end = Offset(size.width, size.height * 0.72f),
                strokeWidth = 1.5.dp.toPx(),
                cap = StrokeCap.Round,
            )
            return@Canvas
        }

        val minVal = samples.minOrNull() ?: 0f
        val maxVal = samples.maxOrNull() ?: 0f
        val range = (maxVal - minVal).takeIf { it > 0.001f } ?: 1f

        val padY = 3.dp.toPx()
        val usableHeight = (size.height - padY * 2f).coerceAtLeast(1f)
        val stepX = size.width / (samples.size - 1).coerceAtLeast(1)

        val linePath = Path()
        val fillPath = Path()

        samples.forEachIndexed { index, value ->
            val x = index * stepX
            val normalized = ((value - minVal) / range).coerceIn(0f, 1f)
            val y = padY + (1f - normalized) * usableHeight

            if (index == 0) {
                linePath.moveTo(x, y)
                fillPath.moveTo(x, size.height)
                fillPath.lineTo(x, y)
            } else {
                linePath.lineTo(x, y)
                fillPath.lineTo(x, y)
            }
        }

        fillPath.lineTo(size.width, size.height)
        fillPath.close()

        drawPath(
            path = fillPath,
            brush = Brush.verticalGradient(
                colors = listOf(strokeColor.copy(alpha = 0.24f), Color.Transparent),
            ),
        )

        drawPath(
            path = linePath,
            color = strokeColor,
            style = Stroke(
                width = 2.dp.toPx(),
                cap = StrokeCap.Round,
                join = StrokeJoin.Round,
            ),
        )
    }
}
