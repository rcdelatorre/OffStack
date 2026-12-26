package com.example.ui.sensors

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.common.TelemetryFormatters
import com.example.ui.theme.telemetryColors
import kotlin.math.roundToInt

/**
 * Circular artificial-horizon inclinometer gauge rendered on Compose [Canvas]
 * with draw-phase spring interpolation so pitch/roll updates run at the
 * display's full refresh rate without triggering layout or recomposition.
 */
@Composable
fun VehicleLevelGauge(
    pitchDegrees: Float,
    rollDegrees: Float,
    modifier: Modifier = Modifier,
) {
    val skyColor = MaterialTheme.telemetryColors.elevation.copy(alpha = 0.28f)
    val groundColor = MaterialTheme.telemetryColors.signalGood.copy(alpha = 0.28f)
    val horizonLineColor = MaterialTheme.telemetryColors.signalGood
    val reticleColor = MaterialTheme.colorScheme.onSurface
    val ringColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
    val centerCutoutColor = MaterialTheme.colorScheme.surface
    val bgColor = MaterialTheme.colorScheme.surfaceContainerHighest

    val animatedPitchState = animateFloatAsState(
        targetValue = pitchDegrees.coerceIn(-45f, 45f),
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "gauge_pitch",
    )
    val animatedRollState = animateFloatAsState(
        targetValue = rollDegrees.coerceIn(-60f, 60f),
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "gauge_roll",
    )

    val roundedPitch = pitchDegrees.roundToInt()
    val roundedRoll = rollDegrees.roundToInt()
    val pitchText = remember(roundedPitch) { TelemetryFormatters.formatAngle(roundedPitch.toFloat()) }
    val rollText = remember(roundedRoll) { TelemetryFormatters.formatAngle(roundedRoll.toFloat()) }
    val gaugeDesc = stringResource(
        id = R.string.cd_level_gauge,
        pitchText,
        rollText,
    )

    Box(
        modifier = modifier
            .size(144.dp)
            .clip(CircleShape)
            .background(bgColor)
            .semantics { contentDescription = gaugeDesc },
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val width = size.width
            val height = size.height
            val center = Offset(width / 2f, height / 2f)
            val pitchOffsetPx = (animatedPitchState.value / 45f) * (height * 0.38f)

            rotate(degrees = -animatedRollState.value, pivot = center) {
                // Upper sky hemisphere
                drawRect(
                    color = skyColor,
                    topLeft = Offset(-width, -height + pitchOffsetPx),
                    size = Size(width * 3f, height * 1.5f),
                )

                // Lower terrain hemisphere
                drawRect(
                    color = groundColor,
                    topLeft = Offset(-width, center.y + pitchOffsetPx),
                    size = Size(width * 3f, height * 1.5f),
                )

                // Crisp horizon line dividing sky and ground
                drawLine(
                    color = horizonLineColor,
                    start = Offset(-width, center.y + pitchOffsetPx),
                    end = Offset(width * 2f, center.y + pitchOffsetPx),
                    strokeWidth = 3.5.dp.toPx(),
                )
            }

            // Outer reference ring ticks (every 30 deg)
            drawCircle(
                color = ringColor,
                radius = (width / 2f) - 2.dp.toPx(),
                style = Stroke(width = 1.5.dp.toPx()),
            )

            // Fixed aircraft/vehicle reticle crosshair
            drawLine(
                color = reticleColor,
                start = Offset(center.x - 40.dp.toPx(), center.y),
                end = Offset(center.x - 10.dp.toPx(), center.y),
                strokeWidth = 3.dp.toPx(),
                cap = StrokeCap.Round,
            )
            drawLine(
                color = reticleColor,
                start = Offset(center.x + 10.dp.toPx(), center.y),
                end = Offset(center.x + 40.dp.toPx(), center.y),
                strokeWidth = 3.dp.toPx(),
                cap = StrokeCap.Round,
            )
            drawLine(
                color = reticleColor,
                start = Offset(center.x, center.y - 12.dp.toPx()),
                end = Offset(center.x, center.y - 6.dp.toPx()),
                strokeWidth = 2.5.dp.toPx(),
                cap = StrokeCap.Round,
            )

            drawCircle(
                color = centerCutoutColor,
                radius = 7.dp.toPx(),
                center = center,
            )
            drawCircle(
                color = reticleColor,
                radius = 4.5.dp.toPx(),
                center = center,
            )
        }
    }
}
