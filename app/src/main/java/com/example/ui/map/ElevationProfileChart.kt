package com.example.ui.map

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
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.domain.util.ElevationProfile
import com.example.ui.theme.telemetryColors

/**
 * Compact Compose [Canvas] area chart plotting cumulative distance vs. elevation
 * for either a recorded GNSS track or an imported GPX route.
 */
@Composable
internal fun ElevationProfileChart(
    profile: ElevationProfile,
    useMetricUnits: Boolean,
    modifier: Modifier = Modifier,
) {
    val lineColor = MaterialTheme.telemetryColors.elevation
    val gridColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f)
    val chartDescription = stringResource(R.string.cd_elevation_profile_chart)

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(16.dp),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            if (!profile.hasChartData) {
                Text(
                    text = stringResource(R.string.map_elev_no_data),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 12.dp),
                )
            } else {
                val maxDist = profile.totalDistanceMeters.coerceAtLeast(1.0)
                val rawMin = profile.minElevationMeters
                val rawMax = profile.maxElevationMeters
                val span = (rawMax - rawMin).coerceAtLeast(10.0)
                val padMin = rawMin - span * 0.08
                val padMax = rawMax + span * 0.08
                val padSpan = (padMax - padMin).coerceAtLeast(1.0)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = formatAltitude(rawMax, useMetricUnits),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "+${formatAltitude(profile.gainMeters, useMetricUnits)} / -${formatAltitude(profile.lossMeters, useMetricUnits)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = lineColor,
                    )
                }

                Spacer(modifier = Modifier.height(6.dp))

                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(110.dp)
                        .semantics { contentDescription = chartDescription },
                ) {
                    val width = size.width
                    val height = size.height
                    val dash = PathEffect.dashPathEffect(floatArrayOf(8f, 8f))

                    // Horizontal reference lines
                    listOf(0f, 0.5f, 1f).forEach { frac ->
                        val y = height * frac
                        drawLine(
                            color = gridColor,
                            start = Offset(0f, y),
                            end = Offset(width, y),
                            strokeWidth = 1.dp.toPx(),
                            pathEffect = dash,
                        )
                    }

                    val linePath = Path()
                    val fillPath = Path()

                    profile.points.forEachIndexed { idx, sample ->
                        val x = ((sample.distanceMeters / maxDist).coerceIn(0.0, 1.0) * width).toFloat()
                        val normY = ((sample.elevationMeters - padMin) / padSpan).coerceIn(0.0, 1.0).toFloat()
                        val y = height * (1f - normY)
                        if (idx == 0) {
                            linePath.moveTo(x, y)
                            fillPath.moveTo(x, height)
                            fillPath.lineTo(x, y)
                        } else {
                            linePath.lineTo(x, y)
                            fillPath.lineTo(x, y)
                        }
                    }

                    val lastX = ((profile.points.last().distanceMeters / maxDist).coerceIn(0.0, 1.0) * width).toFloat()
                    fillPath.lineTo(lastX, height)
                    fillPath.close()

                    drawPath(
                        path = fillPath,
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                lineColor.copy(alpha = 0.32f),
                                lineColor.copy(alpha = 0.02f),
                            ),
                        ),
                    )
                    drawPath(
                        path = linePath,
                        color = lineColor,
                        style = Stroke(
                            width = 2.2.dp.toPx(),
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round,
                        ),
                    )
                }

                Spacer(modifier = Modifier.height(4.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = formatAltitude(rawMin, useMetricUnits),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = formatDistance(profile.totalDistanceMeters, useMetricUnits),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
