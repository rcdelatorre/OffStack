package com.example.ui.map

import android.graphics.Bitmap
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.domain.model.FieldWaypoint
import com.example.core.domain.model.GnssFix
import com.example.core.domain.model.GpxRoutePoint
import com.example.core.domain.model.TrackPoint
import com.example.core.domain.util.CoordinateConverter
import com.example.ui.theme.telemetryColors
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.roundToInt

/**
 * Interactive offline Web Mercator map and tactical coordinate grid rendered on
 * Compose [Canvas]. Supports pinch-to-zoom, drag panning, local `.mbtiles`
 * raster tiles, live recorded GPS breadcrumb tracks, imported GPX routes,
 * saved waypoints, compass heading cone, and a target-waypoint bearing line.
 */
@Composable
fun TacticalGridCanvas(
    currentFix: GnssFix?,
    headingDegrees: Float,
    waypoints: List<FieldWaypoint>,
    targetWaypoint: FieldWaypoint? = null,
    routePoints: List<GpxRoutePoint> = emptyList(),
    trackPoints: List<TrackPoint> = emptyList(),
    zoomLevel: Double = MapUiState.DEFAULT_ZOOM,
    cameraCenterLat: Double = currentFix?.latitude
        ?: targetWaypoint?.latitude
        ?: routePoints.firstOrNull()?.latitude
        ?: waypoints.firstOrNull()?.latitude
        ?: 0.0,
    cameraCenterLon: Double = currentFix?.longitude
        ?: targetWaypoint?.longitude
        ?: routePoints.firstOrNull()?.longitude
        ?: waypoints.firstOrNull()?.longitude
        ?: 0.0,
    hasMbtiles: Boolean = false,
    tileProvider: (zoom: Int, x: Int, y: Int) -> Bitmap? = { _, _, _ -> null },
    onCameraTransform: (newCenterLat: Double, newCenterLon: Double, newZoom: Double) -> Unit = { _, _, _ -> },
    modifier: Modifier = Modifier,
) {
    val infiniteTransition = rememberInfiniteTransition(label = "gnss_pulse")
    val pulseRadiusFactor by infiniteTransition.animateFloat(
        initialValue = 0.2f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1900, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "pulse_radius",
    )

    val gridLineColor = MaterialTheme.colorScheme.onSurface.copy(alpha = if (hasMbtiles) 0.10f else 0.08f)
    val ringColor = MaterialTheme.colorScheme.primary.copy(alpha = if (hasMbtiles) 0.28f else 0.20f)
    val primaryColor = MaterialTheme.colorScheme.primary
    val surfaceColor = MaterialTheme.colorScheme.surfaceContainerLowest
    val telemetry = MaterialTheme.telemetryColors
    val routeColor = telemetry.illuminance
    val bearingColor = telemetry.thermalAlert
    val trackColor = telemetry.elevation
    val description = stringResource(R.string.cd_tactical_map)

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .semantics { contentDescription = description }
            .pointerInput(cameraCenterLat, cameraCenterLon, zoomLevel) {
                detectTransformGestures { _, pan, gestureZoom, _ ->
                    val zoomDelta = if (gestureZoom != 1f && gestureZoom > 0f) {
                        ln(gestureZoom.toDouble()) / ln(2.0)
                    } else {
                        0.0
                    }
                    val nextZoom = (zoomLevel + zoomDelta).coerceIn(MapUiState.MIN_ZOOM, MapUiState.MAX_ZOOM)
                    val (originWorldX, originWorldY) = CoordinateConverter.latLonToWorldPx(
                        lat = cameraCenterLat,
                        lon = cameraCenterLon,
                        zoom = nextZoom,
                    )
                    val (newLat, newLon) = CoordinateConverter.worldPxToLatLon(
                        worldX = originWorldX - pan.x,
                        worldY = originWorldY - pan.y,
                        zoom = nextZoom,
                    )
                    onCameraTransform(newLat, newLon, nextZoom)
                }
            },
    ) {
        val center = Offset(size.width / 2f, size.height / 2f)
        val (camWorldX, camWorldY) = CoordinateConverter.latLonToWorldPx(
            lat = cameraCenterLat,
            lon = cameraCenterLon,
            zoom = zoomLevel,
        )

        // 1. Real offline MBTiles raster layer (when an archive is loaded)
        if (hasMbtiles) {
            val intZoom = zoomLevel.roundToInt().coerceIn(0, 19)
            val tileScale = Math.pow(2.0, zoomLevel - intZoom).toFloat()
            val drawTilePx = (256.0 * tileScale).coerceAtLeast(32.0)
            val tileIntSize = IntSize(drawTilePx.roundToInt() + 1, drawTilePx.roundToInt() + 1)

            val (camTileWorldX, camTileWorldY) = CoordinateConverter.latLonToWorldPx(
                lat = cameraCenterLat,
                lon = cameraCenterLon,
                zoom = intZoom.toDouble(),
            )
            val tileCountPerSide = 1 shl intZoom
            val leftWorld = camTileWorldX - (size.width / 2.0) / tileScale
            val topWorld = camTileWorldY - (size.height / 2.0) / tileScale
            val rightWorld = camTileWorldX + (size.width / 2.0) / tileScale
            val bottomWorld = camTileWorldY + (size.height / 2.0) / tileScale

            val startTileX = floor(leftWorld / 256.0).toInt()
            val endTileX = floor(rightWorld / 256.0).toInt()
            val startTileY = floor(topWorld / 256.0).toInt().coerceAtLeast(0)
            val endTileY = floor(bottomWorld / 256.0).toInt().coerceAtMost(tileCountPerSide - 1)

            for (tx in startTileX..endTileX) {
                val wrappedTx = ((tx % tileCountPerSide) + tileCountPerSide) % tileCountPerSide
                for (ty in startTileY..endTileY) {
                    val bitmap = tileProvider(intZoom, wrappedTx, ty) ?: continue
                    val screenX = center.x + ((tx * 256.0 - camTileWorldX) * tileScale).toFloat()
                    val screenY = center.y + ((ty * 256.0 - camTileWorldY) * tileScale).toFloat()
                    drawImage(
                        image = bitmap.asImageBitmap(),
                        dstOffset = IntOffset(screenX.roundToInt(), screenY.roundToInt()),
                        dstSize = tileIntSize,
                    )
                }
            }
        }

        // 2. Tactical coordinate grid lines (subtle over tiles, primary over Obsidian canvas)
        val stepPx = 42.dp.toPx()
        var x = 0f
        while (x <= size.width) {
            drawLine(
                color = gridLineColor,
                start = Offset(x, 0f),
                end = Offset(x, size.height),
                strokeWidth = 1.dp.toPx(),
            )
            x += stepPx
        }
        var y = 0f
        while (y <= size.height) {
            drawLine(
                color = gridLineColor,
                start = Offset(0f, y),
                end = Offset(size.width, y),
                strokeWidth = 1.dp.toPx(),
            )
            y += stepPx
        }

        // 3. Concentric range rings & North tick around viewport center
        val maxRingRadius = minOf(size.width, size.height) * 0.40f
        val dash = PathEffect.dashPathEffect(floatArrayOf(12f, 10f))
        listOf(0.35f, 0.68f, 1.0f).forEach { factor ->
            drawCircle(
                color = ringColor,
                radius = maxRingRadius * factor,
                center = center,
                style = Stroke(width = 1.2.dp.toPx(), pathEffect = dash),
            )
        }

        val northTip = Offset(center.x, center.y - maxRingRadius - 10.dp.toPx())
        val northMarker = Path().apply {
            moveTo(northTip.x, northTip.y)
            lineTo(northTip.x - 6.dp.toPx(), northTip.y + 10.dp.toPx())
            lineTo(northTip.x + 6.dp.toPx(), northTip.y + 10.dp.toPx())
            close()
        }
        drawPath(path = northMarker, color = primaryColor.copy(alpha = 0.78f))

        fun project(lat: Double, lon: Double): Offset {
            val (wx, wy) = CoordinateConverter.latLonToWorldPx(lat, lon, zoomLevel)
            return Offset(
                x = (center.x + (wx - camWorldX)).toFloat(),
                y = (center.y + (wy - camWorldY)).toFloat(),
            )
        }

        // 4. Imported GPX route/track segments (Solar Amber)
        if (routePoints.size >= 2) {
            routePoints.groupBy { it.segmentIndex }.values.forEach { pts ->
                if (pts.size < 2) return@forEach
                val routePath = Path()
                pts.forEachIndexed { idx, pt ->
                    val offset = project(pt.latitude, pt.longitude)
                    if (idx == 0) routePath.moveTo(offset.x, offset.y) else routePath.lineTo(offset.x, offset.y)
                }
                drawPath(
                    path = routePath,
                    color = routeColor.copy(alpha = 0.88f),
                    style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                )
            }
        }

        // 5. Foreground-service recorded GPS breadcrumb track (Cyan/Elevation accent)
        if (trackPoints.size >= 2) {
            val trackPath = Path()
            trackPoints.forEachIndexed { idx, pt ->
                val offset = project(pt.latitude, pt.longitude)
                if (idx == 0) trackPath.moveTo(offset.x, offset.y) else trackPath.lineTo(offset.x, offset.y)
            }
            drawPath(
                path = trackPath,
                color = trackColor.copy(alpha = 0.90f),
                style = Stroke(width = 3.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }

        // 6. Active bearing line from current fix (or camera center) to target waypoint
        val originOffset = currentFix?.let { project(it.latitude, it.longitude) } ?: center
        if (targetWaypoint != null) {
            val targetOffset = project(targetWaypoint.latitude, targetWaypoint.longitude)
            drawLine(
                color = bearingColor.copy(alpha = 0.92f),
                start = originOffset,
                end = targetOffset,
                strokeWidth = 2.6.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(18f, 12f)),
            )
        }

        // 7. Saved waypoints
        waypoints.forEach { wp ->
            val pinOffset = project(wp.latitude, wp.longitude)
            val isTarget = wp.id == targetWaypoint?.id

            if (isTarget) {
                drawCircle(
                    color = bearingColor.copy(alpha = 0.28f),
                    radius = 15.dp.toPx(),
                    center = pinOffset,
                )
                drawCircle(
                    color = bearingColor,
                    radius = 10.dp.toPx(),
                    center = pinOffset,
                    style = Stroke(width = 2.dp.toPx()),
                )
            }
            drawCircle(
                color = surfaceColor,
                radius = 8.dp.toPx(),
                center = pinOffset,
            )
            drawCircle(
                color = if (isTarget) bearingColor else telemetry.waypointColor(wp.category),
                radius = 5.5.dp.toPx(),
                center = pinOffset,
            )
        }

        // 8. Live compass heading cone + directional pointer arrow + pulsing GNSS marker
        rotate(degrees = headingDegrees, pivot = originOffset) {
            val conePath = Path().apply {
                moveTo(originOffset.x, originOffset.y)
                lineTo(originOffset.x - 18.dp.toPx(), originOffset.y - 44.dp.toPx())
                lineTo(originOffset.x + 18.dp.toPx(), originOffset.y - 44.dp.toPx())
                close()
            }
            drawPath(path = conePath, color = primaryColor.copy(alpha = 0.18f))

            val arrowPath = Path().apply {
                moveTo(originOffset.x, originOffset.y - 26.dp.toPx())
                lineTo(originOffset.x - 8.dp.toPx(), originOffset.y - 6.dp.toPx())
                lineTo(originOffset.x, originOffset.y - 11.dp.toPx())
                lineTo(originOffset.x + 8.dp.toPx(), originOffset.y - 6.dp.toPx())
                close()
            }
            drawPath(path = arrowPath, color = primaryColor)
        }

        drawCircle(
            color = primaryColor.copy(alpha = (1f - pulseRadiusFactor) * 0.42f),
            radius = 38.dp.toPx() * pulseRadiusFactor,
            center = originOffset,
        )
        drawCircle(
            color = primaryColor,
            radius = 11.dp.toPx(),
            center = originOffset,
        )
        drawCircle(
            color = surfaceColor,
            radius = 6.5.dp.toPx(),
            center = originOffset,
        )
        drawCircle(
            color = primaryColor,
            radius = 4.dp.toPx(),
            center = originOffset,
        )
    }
}
