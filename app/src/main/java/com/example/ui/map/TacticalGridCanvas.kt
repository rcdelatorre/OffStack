package com.example.ui.map

import android.graphics.Bitmap
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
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
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Interactive offline Web Mercator map and tactical coordinate grid rendered on
 * layered Compose [Canvas]es. Heavy map geometry (async cached MBTiles tiles,
 * grid lines, routes, tracks, waypoints) is separated from the live compass cone
 * and pulsing GNSS dot so animations run at the display's full refresh rate
 * without redrawing the underlying map.
 */
@Composable
fun TacticalGridCanvas(
    currentFix: GnssFix?,
    headingDegrees: Float,
    waypoints: List<FieldWaypoint>,
    targetWaypoint: FieldWaypoint? = null,
    routePoints: List<GpxRoutePoint> = emptyList(),
    trackPoints: List<TrackPoint> = emptyList(),
    overlayTripPoints: List<TrackPoint> = emptyList(),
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
    archiveKey: String? = null,
) {
    val gridLineColor = MaterialTheme.colorScheme.onSurface.copy(alpha = if (hasMbtiles) 0.10f else 0.08f)
    val ringColor = MaterialTheme.colorScheme.primary.copy(alpha = if (hasMbtiles) 0.28f else 0.20f)
    val primaryColor = MaterialTheme.colorScheme.primary
    val surfaceColor = MaterialTheme.colorScheme.surfaceContainerLowest
    val telemetry = MaterialTheme.telemetryColors
    val routeColor = telemetry.illuminance
    val bearingColor = telemetry.thermalAlert
    val trackColor = telemetry.elevation
    val overlayTripColor = telemetry.signalGood
    val description = stringResource(R.string.cd_tactical_map)

    // Keep gesture callbacks fresh without restarting pointerInput mid-drag/pinch.
    val latestLat by rememberUpdatedState(cameraCenterLat)
    val latestLon by rememberUpdatedState(cameraCenterLon)
    val latestZoom by rememberUpdatedState(zoomLevel)
    val latestOnTransform by rememberUpdatedState(onCameraTransform)
    val latestTileProvider by rememberUpdatedState(tileProvider)

    var tileLoadVersion by remember { mutableIntStateOf(0) }
    val tileCache = remember {
        AsyncMapTileCache(
            tileProvider = { z, x, y -> latestTileProvider(z, x, y) },
            onTileReady = { tileLoadVersion++ },
        )
    }
    LaunchedEffect(hasMbtiles, archiveKey) {
        tileCache.bindArchive(if (hasMbtiles) archiveKey ?: "__active__" else null)
    }
    DisposableEffect(tileCache) {
        onDispose { tileCache.dispose() }
    }

    // Hoist reusable dash effects and Path objects so zero allocations occur during draw.
    val ringDashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(12f, 10f)) }
    val tripDashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(14f, 10f)) }
    val bearingDashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(18f, 12f)) }
    val northMarkerPath = remember { Path() }
    val routePath = remember { Path() }
    val tripPath = remember { Path() }
    val trackPath = remember { Path() }

    val groupedRoutes = remember(routePoints) {
        if (routePoints.size >= 2) routePoints.groupBy { it.segmentIndex }.values.toList() else emptyList()
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .semantics { contentDescription = description }
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, gestureZoom, _ ->
                    val zoomDelta = if (gestureZoom != 1f && gestureZoom > 0f) {
                        ln(gestureZoom.toDouble()) / ln(2.0)
                    } else {
                        0.0
                    }
                    val nextZoom = (latestZoom + zoomDelta).coerceIn(MapUiState.MIN_ZOOM, MapUiState.MAX_ZOOM)
                    val (originWorldX, originWorldY) = CoordinateConverter.latLonToWorldPx(
                        lat = latestLat,
                        lon = latestLon,
                        zoom = nextZoom,
                    )
                    val (newLat, newLon) = CoordinateConverter.worldPxToLatLon(
                        worldX = originWorldX - pan.x,
                        worldY = originWorldY - pan.y,
                        zoom = nextZoom,
                    )
                    latestOnTransform(newLat, newLon, nextZoom)
                }
            },
    ) {
        // Layer 1: Static map base (tiles, grid, range rings, routes, tracks, bearing line, waypoints)
        Canvas(modifier = Modifier.fillMaxSize()) {
            // Read tileLoadVersion so async tile completions trigger a clean redraw.
            @Suppress("UNUSED_EXPRESSION")
            tileLoadVersion

            val center = Offset(size.width / 2f, size.height / 2f)
            val (camWorldX, camWorldY) = CoordinateConverter.latLonToWorldPx(
                lat = cameraCenterLat,
                lon = cameraCenterLon,
                zoom = zoomLevel,
            )

            // 1. Cached offline MBTiles raster layer (non-blocking IO fetch on miss)
            if (hasMbtiles) {
                val intZoom = zoomLevel.roundToInt().coerceIn(0, 19)
                val tileScale = 2.0.pow(zoomLevel - intZoom).toFloat()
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
                        val image = tileCache.getOrRequest(intZoom, wrappedTx, ty) ?: continue
                        val screenX = center.x + ((tx * 256.0 - camTileWorldX) * tileScale).toFloat()
                        val screenY = center.y + ((ty * 256.0 - camTileWorldY) * tileScale).toFloat()
                        drawImage(
                            image = image,
                            dstOffset = IntOffset(screenX.roundToInt(), screenY.roundToInt()),
                            dstSize = tileIntSize,
                        )
                    }
                }
            }

            // 2. Tactical coordinate grid lines
            val stepPx = 42.dp.toPx()
            val gridStrokePx = 1.dp.toPx()
            var x = 0f
            while (x <= size.width) {
                drawLine(gridLineColor, Offset(x, 0f), Offset(x, size.height), gridStrokePx)
                x += stepPx
            }
            var y = 0f
            while (y <= size.height) {
                drawLine(gridLineColor, Offset(0f, y), Offset(size.width, y), gridStrokePx)
                y += stepPx
            }

            // 3. Concentric range rings & North tick around viewport center
            val maxRingRadius = minOf(size.width, size.height) * 0.40f
            val ringStroke = Stroke(width = 1.2.dp.toPx(), pathEffect = ringDashEffect)
            drawCircle(ringColor, maxRingRadius * 0.35f, center, style = ringStroke)
            drawCircle(ringColor, maxRingRadius * 0.68f, center, style = ringStroke)
            drawCircle(ringColor, maxRingRadius, center, style = ringStroke)

            val northTip = Offset(center.x, center.y - maxRingRadius - 10.dp.toPx())
            northMarkerPath.rewind()
            northMarkerPath.moveTo(northTip.x, northTip.y)
            northMarkerPath.lineTo(northTip.x - 6.dp.toPx(), northTip.y + 10.dp.toPx())
            northMarkerPath.lineTo(northTip.x + 6.dp.toPx(), northTip.y + 10.dp.toPx())
            northMarkerPath.close()
            drawPath(path = northMarkerPath, color = primaryColor.copy(alpha = 0.78f))

            fun project(lat: Double, lon: Double): Offset {
                val (wx, wy) = CoordinateConverter.latLonToWorldPx(lat, lon, zoomLevel)
                return Offset(
                    x = (center.x + (wx - camWorldX)).toFloat(),
                    y = (center.y + (wy - camWorldY)).toFloat(),
                )
            }

            // 4. Imported GPX route/track segments (Solar Amber)
            if (groupedRoutes.isNotEmpty()) {
                val routeStroke = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                groupedRoutes.forEach { pts ->
                    if (pts.size < 2) return@forEach
                    routePath.rewind()
                    pts.forEachIndexed { idx, pt ->
                        val offset = project(pt.latitude, pt.longitude)
                        if (idx == 0) routePath.moveTo(offset.x, offset.y) else routePath.lineTo(offset.x, offset.y)
                    }
                    drawPath(path = routePath, color = routeColor.copy(alpha = 0.88f), style = routeStroke)
                }
            }

            // 4b. Archived saved-trip overlay (dashed Sage Mint)
            if (overlayTripPoints.size >= 2) {
                tripPath.rewind()
                overlayTripPoints.forEachIndexed { idx, pt ->
                    val offset = project(pt.latitude, pt.longitude)
                    if (idx == 0) tripPath.moveTo(offset.x, offset.y) else tripPath.lineTo(offset.x, offset.y)
                }
                drawPath(
                    path = tripPath,
                    color = overlayTripColor.copy(alpha = 0.88f),
                    style = Stroke(
                        width = 3.dp.toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round,
                        pathEffect = tripDashEffect,
                    ),
                )
            }

            // 5. Foreground-service recorded GPS breadcrumb track
            if (trackPoints.size >= 2) {
                trackPath.rewind()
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
                    pathEffect = bearingDashEffect,
                )
            }

            // 7. Saved waypoints
            val targetOuterRadius = 15.dp.toPx()
            val targetRingRadius = 10.dp.toPx()
            val targetRingStroke = Stroke(width = 2.dp.toPx())
            val wpBgRadius = 8.dp.toPx()
            val wpDotRadius = 5.5.dp.toPx()
            waypoints.forEach { wp ->
                val pinOffset = project(wp.latitude, wp.longitude)
                val isTarget = wp.id == targetWaypoint?.id

                if (isTarget) {
                    drawCircle(bearingColor.copy(alpha = 0.28f), targetOuterRadius, pinOffset)
                    drawCircle(bearingColor, targetRingRadius, pinOffset, style = targetRingStroke)
                }
                drawCircle(surfaceColor, wpBgRadius, pinOffset)
                drawCircle(
                    color = if (isTarget) bearingColor else telemetry.waypointColor(wp.category),
                    radius = wpDotRadius,
                    center = pinOffset,
                )
            }
        }

        // Layer 2: Lightweight animated heading cone + pulsing GNSS marker (never redraws Layer 1)
        GnssPositionOverlay(
            currentFix = currentFix,
            headingDegrees = headingDegrees,
            cameraCenterLat = cameraCenterLat,
            cameraCenterLon = cameraCenterLon,
            zoomLevel = zoomLevel,
            primaryColor = primaryColor,
            surfaceColor = surfaceColor,
        )
    }
}

@Composable
private fun GnssPositionOverlay(
    currentFix: GnssFix?,
    headingDegrees: Float,
    cameraCenterLat: Double,
    cameraCenterLon: Double,
    zoomLevel: Double,
    primaryColor: Color,
    surfaceColor: Color,
) {
    val infiniteTransition = rememberInfiniteTransition(label = "gnss_pulse")
    val pulseState = infiniteTransition.animateFloat(
        initialValue = 0.2f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1900, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "pulse_radius",
    )

    // Track unwrapped heading angle so 359° -> 1° rotates smoothly across North.
    var unwrappedHeading by remember { mutableFloatStateOf(headingDegrees) }
    SideEffect {
        val currentMod = ((unwrappedHeading % 360f) + 360f) % 360f
        var delta = ((headingDegrees % 360f) + 360f) % 360f - currentMod
        if (delta > 180f) delta -= 360f
        if (delta < -180f) delta += 360f
        unwrappedHeading += delta
    }
    val animatedHeadingState = animateFloatAsState(
        targetValue = unwrappedHeading,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "heading_cone",
    )

    val conePath = remember { Path() }
    val arrowPath = remember { Path() }

    Canvas(modifier = Modifier.fillMaxSize()) {
        val center = Offset(size.width / 2f, size.height / 2f)
        val originOffset = if (currentFix != null) {
            val (camWorldX, camWorldY) = CoordinateConverter.latLonToWorldPx(cameraCenterLat, cameraCenterLon, zoomLevel)
            val (fx, fy) = CoordinateConverter.latLonToWorldPx(currentFix.latitude, currentFix.longitude, zoomLevel)
            Offset((center.x + (fx - camWorldX)).toFloat(), (center.y + (fy - camWorldY)).toFloat())
        } else {
            center
        }

        rotate(degrees = animatedHeadingState.value, pivot = originOffset) {
            conePath.rewind()
            conePath.moveTo(originOffset.x, originOffset.y)
            conePath.lineTo(originOffset.x - 18.dp.toPx(), originOffset.y - 44.dp.toPx())
            conePath.lineTo(originOffset.x + 18.dp.toPx(), originOffset.y - 44.dp.toPx())
            conePath.close()
            drawPath(path = conePath, color = primaryColor.copy(alpha = 0.18f))

            arrowPath.rewind()
            arrowPath.moveTo(originOffset.x, originOffset.y - 26.dp.toPx())
            arrowPath.lineTo(originOffset.x - 8.dp.toPx(), originOffset.y - 6.dp.toPx())
            arrowPath.lineTo(originOffset.x, originOffset.y - 11.dp.toPx())
            arrowPath.lineTo(originOffset.x + 8.dp.toPx(), originOffset.y - 6.dp.toPx())
            arrowPath.close()
            drawPath(path = arrowPath, color = primaryColor)
        }

        val pulseFactor = pulseState.value
        drawCircle(
            color = primaryColor.copy(alpha = (1f - pulseFactor) * 0.42f),
            radius = 38.dp.toPx() * pulseFactor,
            center = originOffset,
        )
        drawCircle(color = primaryColor, radius = 11.dp.toPx(), center = originOffset)
        drawCircle(color = surfaceColor, radius = 6.5.dp.toPx(), center = originOffset)
        drawCircle(color = primaryColor, radius = 4.dp.toPx(), center = originOffset)
    }
}
