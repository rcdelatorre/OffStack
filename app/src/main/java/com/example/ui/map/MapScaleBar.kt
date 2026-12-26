package com.example.ui.map

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.common.TelemetryFormatters
import com.example.core.common.TestTags
import com.example.core.domain.model.CoordinateFormat
import com.example.core.domain.util.MapScaleCalculator

/** Compact Web Mercator scale bar drawn as a bracketed rule with a rounded distance label. */
@Composable
internal fun MapScaleBar(
    cameraCenterLat: Double,
    zoomLevel: Double,
    useMetricUnits: Boolean,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val maxWidthPx = with(density) { 108.dp.toPx() }
    val spec = remember(cameraCenterLat, zoomLevel, useMetricUnits, maxWidthPx) {
        MapScaleCalculator.computeScaleBar(
            latitudeDeg = cameraCenterLat,
            zoomLevel = zoomLevel,
            useMetricUnits = useMetricUnits,
            maxWidthPx = maxWidthPx,
        )
    }
    val barWidthDp = with(density) { spec.widthPx.toDp() }
    val lineColor = MaterialTheme.colorScheme.onSurface
    val cdText = stringResource(R.string.cd_map_scale_bar, spec.label)

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.88f),
        modifier = modifier
            .semantics { contentDescription = cdText }
            .testTag(TestTags.MAP_SCALE_BAR),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
            horizontalAlignment = Alignment.Start,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = spec.label,
                style = MaterialTheme.typography.labelSmall,
                color = lineColor,
                maxLines = 1,
            )
            Canvas(
                modifier = Modifier
                    .width(barWidthDp)
                    .height(6.dp),
            ) {
                val stroke = 2.dp.toPx()
                val bottomY = size.height - stroke / 2f
                drawLine(
                    color = lineColor,
                    start = Offset(stroke / 2f, 0f),
                    end = Offset(stroke / 2f, size.height),
                    strokeWidth = stroke,
                )
                drawLine(
                    color = lineColor,
                    start = Offset(size.width - stroke / 2f, 0f),
                    end = Offset(size.width - stroke / 2f, size.height),
                    strokeWidth = stroke,
                )
                drawLine(
                    color = lineColor,
                    start = Offset(0f, bottomY),
                    end = Offset(size.width, bottomY),
                    strokeWidth = stroke,
                )
            }
        }
    }
}

/** Subtle crosshair centered on the map viewport when panned off live GNSS lock. */
@Composable
internal fun MapCenterCrosshair(modifier: Modifier = Modifier) {
    val tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.78f)
    Canvas(modifier = modifier.size(24.dp)) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val stroke = 1.6.dp.toPx()
        val gap = 4.dp.toPx()
        drawLine(tint, Offset(cx, 0f), Offset(cx, cy - gap), strokeWidth = stroke)
        drawLine(tint, Offset(cx, cy + gap), Offset(cx, size.height), strokeWidth = stroke)
        drawLine(tint, Offset(0f, cy), Offset(cx - gap, cy), strokeWidth = stroke)
        drawLine(tint, Offset(cx + gap, cy), Offset(size.width, cy), strokeWidth = stroke)
    }
}

/** Tap-to-copy pill displaying the current map center coordinate when panned off GNSS lock. */
@Composable
internal fun MapCenterCoordPill(
    cameraCenterLat: Double,
    cameraCenterLon: Double,
    coordinateFormat: CoordinateFormat,
    onCopyCoords: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val formatted = remember(cameraCenterLat, cameraCenterLon, coordinateFormat) {
        TelemetryFormatters.formatCoordinates(cameraCenterLat, cameraCenterLon, coordinateFormat)
    }
    val prefix = stringResource(R.string.map_center_prefix)

    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f),
        onClick = { onCopyCoords(formatted) },
        modifier = modifier
            .minimumInteractiveComponentSize()
            .testTag(TestTags.MAP_CENTER_COORD_PILL),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = prefix,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = formatted,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
            )
            Icon(
                imageVector = Icons.Rounded.ContentCopy,
                contentDescription = stringResource(R.string.cd_copy_center_coords),
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(14.dp),
            )
        }
    }
}
