package com.example.ui.map

import android.Manifest
import android.content.ClipData
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.domain.model.FieldWaypoint
import com.example.core.domain.model.MapArchiveEntry
import com.example.core.domain.model.SavedTrip
import com.example.core.domain.model.WaypointCategory
import com.example.core.domain.util.GpxRouteParser
import com.example.core.domain.util.SavedTripCodec
import com.example.core.service.FieldLoggingService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Interactive offline Map screen combining real `.mbtiles` SQLite raster tiles,
 * pan/zoom tactical grid overlays, live compass heading, target-waypoint
 * bearing guidance, GPX import/export, and foreground breadcrumb logging.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MapScreen(
    uiState: MapUiState,
    tileProvider: (zoom: Int, x: Int, y: Int) -> Bitmap?,
    onPermissionResult: () -> Unit,
    onCameraTransform: (Double, Double, Double) -> Unit,
    onAdjustZoom: (Double) -> Unit,
    onRecenter: () -> Unit,
    onOpenMbtilesFile: (File) -> Unit,
    onCloseMbtiles: () -> Unit,
    onDeleteMbtilesArchive: (MapArchiveEntry) -> Unit = {},
    onSetTargetWaypoint: (Long?) -> Unit,
    onSetSetupDialogVisible: (Boolean) -> Unit,
    onSetAddWaypointDialogVisible: (Boolean) -> Unit,
    onSetCoordEntryDialogVisible: (Boolean) -> Unit = {},
    onSetTripStatsDialogVisible: (Boolean) -> Unit = {},
    onSetWaypointsSheetVisible: (Boolean) -> Unit,
    onSaveWaypoint: (String, String) -> Unit,
    onSaveWaypointWithCategory: (String, String, WaypointCategory) -> Unit = { label, note, _ -> onSaveWaypoint(label, note) },
    onUpdateWaypoint: (FieldWaypoint, String, String, WaypointCategory) -> Unit = { _, _, _, _ -> },
    onSaveWaypointAtCoordinate: (String, String, Double, Double) -> Unit = { _, _, _, _ -> },
    onJumpToCoordinate: (Double, Double) -> Unit = { _, _ -> },
    onDeleteWaypoint: (Long) -> Unit,
    onImportGpx: (String) -> Unit,
    onBuildGpxExport: () -> String,
    onClearRoute: () -> Unit,
    onClearTrack: () -> Unit,
    onShowMessage: (String) -> Unit,
    onConsumeFeedback: () -> Unit,
    onToggleTrueNorth: () -> Unit = {},
    onCycleCoordinateFormat: () -> Unit = {},
    onSetSavedTripsDialogVisible: (Boolean) -> Unit = {},
    onSaveCurrentTrackAsTrip: (String, String) -> Unit = { _, _ -> },
    onToggleTripOverlay: (SavedTrip) -> Unit = {},
    onClearTripOverlay: () -> Unit = {},
    onRenameTrip: (Long, String, String) -> Unit = { _, _, _ -> },
    onDeleteTrip: (Long) -> Unit = {},
    onBuildTripGpxExport: (SavedTrip) -> String = { "" },
    modifier: Modifier = Modifier,
) {
    val clipboard = LocalClipboard.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val copiedMsg = stringResource(R.string.action_copied)
    val gpxExportSavedMsg = stringResource(R.string.map_gpx_export_saved)
    val gpxExportFailedMsg = stringResource(R.string.map_gpx_export_failed)
    val gpxImportFailedMsg = stringResource(R.string.map_gpx_import_failed)
    val gpxTooLargeMsg = stringResource(R.string.map_gpx_import_too_large)
    val tripGpxSavedMsg = stringResource(R.string.map_trip_gpx_exported)
    val tripGpxFailedMsg = stringResource(R.string.map_trip_gpx_failed)
    val mbtilesCopyFailedMsg = stringResource(R.string.map_mbtiles_copy_failed)
    val mbtilesInvalidMsg = stringResource(R.string.map_mbtiles_invalid_archive)
    val mbtilesTooLargeMsg = stringResource(R.string.map_mbtiles_too_large)
    var tripPendingExport by remember { mutableStateOf<SavedTrip?>(null) }

    val copyPlainText: (String) -> Unit = { value ->
        scope.launch {
            val clipEntry = ClipEntry(ClipData.newPlainText("OffStack", value))
            clipboard.setClipEntry(clipEntry)
            onShowMessage(copiedMsg)
        }
    }

    val locationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        onPermissionResult()
    }

    val notificationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) {
        FieldLoggingService.start(context)
    }

    val importGpxLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val readResult = withContext(Dispatchers.IO) {
                runCatching {
                    val stream = context.contentResolver.openInputStream(uri)
                        ?: return@runCatching null
                    stream.use { input ->
                        val maxBytes = GpxRouteParser.MAX_INPUT_CHARS * 2
                        val buffer = ByteArray(8192)
                        val out = ByteArrayOutputStream()
                        var total = 0
                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            total += read
                            if (total > maxBytes) {
                                return@runCatching TOO_LARGE_SENTINEL
                            }
                            out.write(buffer, 0, read)
                        }
                        out.toString(Charsets.UTF_8.name())
                    }
                }.getOrNull()
            }

            when (readResult) {
                null -> onShowMessage(gpxImportFailedMsg)
                TOO_LARGE_SENTINEL -> onShowMessage(gpxTooLargeMsg)
                else -> onImportGpx(readResult)
            }
        }
    }

    val exportGpxLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/gpx+xml"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val gpxXml = onBuildGpxExport()
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(gpxXml.toByteArray(Charsets.UTF_8))
                        out.flush()
                        true
                    } ?: false
                }.getOrDefault(false)
            }
            onShowMessage(if (ok) gpxExportSavedMsg else gpxExportFailedMsg)
        }
    }

    val exportTripGpxLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/gpx+xml"),
    ) { uri ->
        val trip = tripPendingExport
        tripPendingExport = null
        if (uri == null || trip == null) return@rememberLauncherForActivityResult
        val gpxXml = onBuildTripGpxExport(trip)
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(gpxXml.toByteArray(Charsets.UTF_8))
                        out.flush()
                        true
                    } ?: false
                }.getOrDefault(false)
            }
            onShowMessage(if (ok) tripGpxSavedMsg else tripGpxFailedMsg)
        }
    }

    val loadMbtilesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val mapDir = File(context.getExternalFilesDir(null) ?: context.filesDir, "osmdroid")
            when (val copyResult = MapArchiveController.copyMbtilesFromUri(context.contentResolver, uri, mapDir)) {
                MbtilesCopyResult.Failed -> onShowMessage(mbtilesCopyFailedMsg)
                MbtilesCopyResult.InvalidArchive -> onShowMessage(mbtilesInvalidMsg)
                MbtilesCopyResult.TooLarge -> onShowMessage(mbtilesTooLargeMsg)
                is MbtilesCopyResult.Success -> {
                    onOpenMbtilesFile(copyResult.file)
                    onSetSetupDialogVisible(false)
                }
            }
        }
    }

    LaunchedEffect(uiState.feedbackMessage) {
        uiState.feedbackMessage?.let { msg ->
            onShowMessage(msg)
            onConsumeFeedback()
        }
    }

    val cameraLat = if (uiState.followGnss && uiState.currentFix != null) {
        uiState.currentFix.latitude
    } else {
        uiState.panCenterLat
            ?: uiState.currentFix?.latitude
            ?: uiState.targetWaypoint?.latitude
            ?: uiState.importedRoutePoints.firstOrNull()?.latitude
            ?: uiState.waypoints.firstOrNull()?.latitude
            ?: 0.0
    }

    val cameraLon = if (uiState.followGnss && uiState.currentFix != null) {
        uiState.currentFix.longitude
    } else {
        uiState.panCenterLon
            ?: uiState.currentFix?.longitude
            ?: uiState.targetWaypoint?.longitude
            ?: uiState.importedRoutePoints.firstOrNull()?.longitude
            ?: uiState.waypoints.firstOrNull()?.longitude
            ?: 0.0
    }

    val targetWp = uiState.targetWaypoint

    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.surfaceContainerLowest),
    ) {
        TacticalGridCanvas(
            currentFix = uiState.currentFix,
            headingDegrees = uiState.displayHeadingDegrees,
            waypoints = uiState.waypoints,
            targetWaypoint = targetWp,
            routePoints = uiState.importedRoutePoints,
            trackPoints = uiState.trackPoints,
            overlayTripPoints = uiState.activeTripOverlayPoints,
            zoomLevel = uiState.zoomLevel,
            cameraCenterLat = cameraLat,
            cameraCenterLon = cameraLon,
            hasMbtiles = uiState.activeMbtiles != null,
            tileProvider = tileProvider,
            onCameraTransform = onCameraTransform,
            archiveKey = uiState.activeMbtiles?.filePath,
        )

        if (!uiState.followGnss) {
            MapCenterCrosshair(modifier = Modifier.align(Alignment.Center))
            MapCenterCoordPill(
                cameraCenterLat = cameraLat,
                cameraCenterLon = cameraLon,
                coordinateFormat = uiState.coordinateFormat,
                onCopyCoords = copyPlainText,
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 12.dp, top = 72.dp),
            )
        }

        MapScaleBar(
            cameraCenterLat = cameraLat,
            zoomLevel = uiState.zoomLevel,
            useMetricUnits = uiState.useMetricUnits,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(
                    start = 14.dp,
                    bottom = if (uiState.importedRoutePoints.isNotEmpty() || uiState.activeTripOverlayName != null) 186.dp else 134.dp,
                ),
        )

        MapTopHud(
            uiState = uiState,
            cameraLat = cameraLat,
            cameraLon = cameraLon,
            targetWp = targetWp,
            onOpenTripStats = { onSetTripStatsDialogVisible(true) },
            onCopyCoords = copyPlainText,
            onToggleTrueNorth = onToggleTrueNorth,
            onCycleCoordinateFormat = onCycleCoordinateFormat,
            modifier = Modifier.align(Alignment.TopCenter),
        )

        MapSideControls(
            uiState = uiState,
            onAdjustZoom = onAdjustZoom,
            onRecenter = onRecenter,
            onToggleBackgroundLogging = { needsNotifPerm ->
                when {
                    uiState.isBackgroundLogging -> FieldLoggingService.stop(context)
                    needsNotifPerm -> notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    else -> FieldLoggingService.start(context)
                }
            },
            onOpenCoordEntry = { onSetCoordEntryDialogVisible(true) },
            onShowMessage = onShowMessage,
            modifier = Modifier.align(Alignment.CenterEnd),
        )

        MapBottomControls(
            uiState = uiState,
            onRequestLocation = { locationLauncher.launch(it) },
            onDropWaypoint = { onSetAddWaypointDialogVisible(true) },
            onOpenWaypoints = { onSetWaypointsSheetVisible(true) },
            onOpenArchiveManager = { onSetSetupDialogVisible(true) },
            onClearRoute = onClearRoute,
            onClearTripOverlay = onClearTripOverlay,
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }

    if (uiState.showSetupDialog) {
        OfflineMapManagerDialog(
            directoryPath = uiState.offlineMapInfo.directoryPath,
            entries = uiState.offlineMapInfo.archiveEntries,
            activeArchivePath = uiState.activeMbtiles?.filePath,
            activeArchiveName = uiState.activeMbtiles?.archiveName,
            onLoadMbtiles = { loadMbtilesLauncher.launch(arrayOf("*/*")) },
            onSelectArchive = onOpenMbtilesFile,
            onDeleteArchive = onDeleteMbtilesArchive,
            onCloseActiveMap = onCloseMbtiles,
            onDismiss = { onSetSetupDialogVisible(false) },
            onCopyPath = { copyPlainText(uiState.offlineMapInfo.directoryPath) },
        )
    }

    if (uiState.showAddWaypointDialog) {
        AddWaypointDialog(
            onDismiss = { onSetAddWaypointDialogVisible(false) },
            onSave = onSaveWaypointWithCategory,
        )
    }

    if (uiState.showCoordEntryDialog) {
        CoordinateEntryDialog(
            onJump = onJumpToCoordinate,
            onSaveWaypoint = onSaveWaypointAtCoordinate,
            onDismiss = { onSetCoordEntryDialogVisible(false) },
        )
    }

    if (uiState.showTripStatsDialog) {
        TripStatsDialog(
            stats = uiState.trackStats,
            useMetricUnits = uiState.useMetricUnits,
            onClearTrack = onClearTrack,
            onDismiss = { onSetTripStatsDialogVisible(false) },
            trackProfile = uiState.trackElevationProfile,
            routeProfile = uiState.routeElevationProfile,
            savedTripCount = uiState.savedTrips.size,
            onOpenSavedTrips = { onSetSavedTripsDialogVisible(true) },
        )
    }

    if (uiState.showSavedTripsDialog) {
        SavedTripsDialog(
            liveTrackPointCount = uiState.trackPoints.size,
            savedTrips = uiState.savedTrips,
            activeOverlayTripId = uiState.activeTripOverlayId,
            useMetricUnits = uiState.useMetricUnits,
            onArchiveCurrentTrack = onSaveCurrentTrackAsTrip,
            onToggleOverlay = onToggleTripOverlay,
            onExportTripGpx = { trip ->
                tripPendingExport = trip
                exportTripGpxLauncher.launch("${SavedTripCodec.sanitizeFileStem(trip.name)}.gpx")
            },
            onRenameTrip = onRenameTrip,
            onDeleteTrip = onDeleteTrip,
            onDismiss = { onSetSavedTripsDialogVisible(false) },
        )
    }

    if (uiState.showWaypointsSheet) {
        ModalBottomSheet(
            onDismissRequest = { onSetWaypointsSheetVisible(false) },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            WaypointsSheetContent(
                waypoints = uiState.waypoints,
                targetWaypointId = uiState.targetWaypointId,
                trackPointCount = uiState.trackPoints.size,
                currentLat = uiState.currentFix?.latitude,
                currentLon = uiState.currentFix?.longitude,
                coordinateFormat = uiState.coordinateFormat,
                onCopyCoords = copyPlainText,
                onSelectTarget = onSetTargetWaypoint,
                onEdit = onUpdateWaypoint,
                onDelete = onDeleteWaypoint,
                onClearTrack = onClearTrack,
                onImportGpx = {
                    importGpxLauncher.launch(
                        arrayOf("application/gpx+xml", "text/xml", "application/xml", "*/*"),
                    )
                },
                onExportGpx = {
                    val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
                    exportGpxLauncher.launch("offstack_field_$stamp.gpx")
                },
            )
        }
    }
}

private const val TOO_LARGE_SENTINEL = "__GPX_TOO_LARGE__"
