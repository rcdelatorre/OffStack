package com.example.ui.audio

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.dp
import com.example.ui.theme.telemetryColors

/**
 * Multi-band segmented audio spectrogram rendered directly on Compose [Canvas]
 * matching the blue/amber/coral stacked energy bars of the OffStack prototype.
 */
@Composable
fun SpectrogramCanvas(
    bands: List<Float>,
    modifier: Modifier = Modifier,
    peakHoldBands: List<Float> = emptyList(),
    showPeakHold: Boolean = true,
) {
    val lowColor = MaterialTheme.telemetryColors.elevation
    val midColor = MaterialTheme.telemetryColors.illuminance
    val highColor = MaterialTheme.telemetryColors.thermalAlert
    val peakCapColor = MaterialTheme.colorScheme.onSurface
    val idleTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(128.dp),
    ) {
        val count = bands.size.coerceAtLeast(1)
        val gapPx = 3.dp.toPx()
        val segmentGapPx = 2.dp.toPx()
        val idleHeightPx = 6.dp.toPx()
        val idleTopY = size.height - idleHeightPx
        val barWidth = ((size.width - gapPx * (count - 1)) / count).coerceAtLeast(2f)
        val radius = CornerRadius(barWidth / 2f, barWidth / 2f)
        val capHeightPx = 2.5.dp.toPx()
        val capRadius = CornerRadius(capHeightPx / 2f, capHeightPx / 2f)
        val idleSize = Size(barWidth, idleHeightPx)
        val maxLowHeight = size.height * 0.55f
        val maxMidHeight = size.height * 0.25f
        val peakCapDefault = peakCapColor.copy(alpha = 0.85f)

        for (i in 0 until count) {
            val energy = bands[i].coerceIn(0f, 1f)
            val x = i * (barWidth + gapPx)

            // Subtle baseline bar so silent state still reads cleanly as an instrument.
            drawRoundRect(
                color = idleTrackColor,
                topLeft = Offset(x, idleTopY),
                size = idleSize,
                cornerRadius = radius,
            )

            if (energy > 0.04f) {
                val totalHeight = (energy * size.height).coerceAtLeast(idleHeightPx)
                val lowHeight = totalHeight.coerceAtMost(maxLowHeight)
                val midHeight = (totalHeight - lowHeight).coerceAtLeast(0f).coerceAtMost(maxMidHeight)
                val highHeight = (totalHeight - lowHeight - midHeight).coerceAtLeast(0f)

                var currentBottom = size.height

                // Lower band (glacier blue)
                drawRoundRect(
                    color = lowColor,
                    topLeft = Offset(x, currentBottom - lowHeight),
                    size = Size(barWidth, lowHeight),
                    cornerRadius = radius,
                )
                currentBottom -= (lowHeight + segmentGapPx)

                // Mid band (solar amber)
                if (midHeight > segmentGapPx) {
                    drawRoundRect(
                        color = midColor,
                        topLeft = Offset(x, currentBottom - midHeight),
                        size = Size(barWidth, midHeight),
                        cornerRadius = radius,
                    )
                    currentBottom -= (midHeight + segmentGapPx)
                }

                // Peak band (coral red)
                if (highHeight > segmentGapPx) {
                    drawRoundRect(
                        color = highColor,
                        topLeft = Offset(x, (currentBottom - highHeight).coerceAtLeast(0f)),
                        size = Size(barWidth, highHeight),
                        cornerRadius = radius,
                    )
                }
            }

            if (showPeakHold && i < peakHoldBands.size) {
                val peak = peakHoldBands[i].coerceIn(0f, 1f)
                if (peak > 0.05f) {
                    val peakY = (size.height - peak * size.height - capHeightPx)
                        .coerceIn(0f, size.height - capHeightPx)
                    drawRoundRect(
                        color = if (peak > 0.78f) highColor else peakCapDefault,
                        topLeft = Offset(x, peakY),
                        size = Size(barWidth, capHeightPx),
                        cornerRadius = capRadius,
                    )
                }
            }
        }
    }
}
