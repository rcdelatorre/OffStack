package com.example.ui.map

import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.common.AppResult
import com.example.core.data.preferences.OffStackPreferences
import com.example.core.data.repository.FieldDataRepository
import com.example.core.domain.model.FieldWaypoint
import com.example.core.domain.model.MapArchiveEntry
import com.example.core.domain.model.SavedTrip
import com.example.core.domain.model.WaypointCategory
import com.example.core.domain.util.DeclinationCache
import com.example.core.domain.util.FieldExportCodec
import com.example.core.domain.util.GpxRouteParser
import com.example.core.domain.util.TrackStatsCalculator
import com.example.core.hardware.LocationSource
import com.example.core.hardware.SensorTelemetrySource
import com.example.core.hardware.StorageInspector
import com.example.core.service.FieldLoggingService
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.abs

/**
 * Streams real GNSS fixes from [LocationSource], live compass heading from
 * [SensorTelemetrySource], background-recorded GPS breadcrumbs, offline
 * waypoints, GPX overlays, target-waypoint bearing guidance, pan/zoom camera
 * state, and zero-dependency SQLite `.mbtiles` raster tile rendering.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MapViewModel(
    private val locationSource: LocationSource,
    private val repository: FieldDataRepository,
    private val storageInspector: StorageInspector,
    private val preferences: OffStackPreferences,
    sensorSource: SensorTelemetrySource? = null,
) : ViewModel() {

    private val permissionTick = MutableStateFlow(0)
    private val localDialogState = MutableStateFlow(LocalMapState())
    private val archiveController = MapArchiveController(storageInspector)
    private val tripsController = MapTripsController(repository)
    private val declinationCache = DeclinationCache()

    private val locationFlow = combine(
        permissionTick,
        preferences.preferencesFlow.map { it.gpsOnlyMode }.distinctUntilChanged(),
    ) { _, gpsOnly -> gpsOnly }.flatMapLatest { gpsOnly -> locationSource.observeLocation(gpsOnly) }

    private val headingFlow = sensorSource?.observeTelemetry()
        ?.map { it.azimuthDegrees }
        ?.distinctUntilChanged { old, new ->
            abs(((new - old + 540f) % 360f) - 180f) < 0.2f
        }
        ?: MutableStateFlow(0f)

    private val trackMetricsFlow = repository.observeTrackPoints()
        .distinctUntilChanged()
        .map { pts ->
            TrackMetrics(
                points = pts,
                stats = TrackStatsCalculator.compute(pts),
                profile = TrackStatsCalculator.computeTrackElevationProfile(pts),
            )
        }

    private val routeProfileFlow = localDialogState
        .map { it.importedRoutePoints }
        .distinctUntilChanged()
        .map { TrackStatsCalculator.computeRouteElevationProfile(it) }

    private val mapPrefsFlow = preferences.preferencesFlow
        .map { MapPrefs(it.useMetricUnits, it.useTrueNorth, it.coordinateFormat) }
        .distinctUntilChanged()

    private val baseDataFlow = combine(
        locationFlow,
        headingFlow,
        repository.observeWaypoints().distinctUntilChanged(),
        trackMetricsFlow,
        mapPrefsFlow,
    ) { locPair, heading, waypoints, trackMetrics, prefs ->
        BaseMapData(locPair, heading, waypoints, trackMetrics, prefs)
    }

    private val tripsCombinedFlow = combine(tripsController.savedTrips, tripsController.overlay) { trips, overlay ->
        trips to overlay
    }

    val uiState: StateFlow<MapUiState> = combine(
        baseDataFlow,
        FieldLoggingService.isRunning,
        localDialogState,
        tripsCombinedFlow,
        routeProfileFlow,
    ) { base, isLogging, local, (savedTrips, overlay), routeProfile ->
        val (status, fix) = base.locPair
        val validTargetId = local.targetWaypointId?.takeIf { id -> base.waypoints.any { it.id == id } }
        MapUiState(
            gnssStatus = status,
            currentFix = fix,
            headingDegrees = base.heading,
            declinationDegrees = declinationCache.resolve(fix),
            useTrueNorth = base.prefs.useTrueNorth,
            waypoints = base.waypoints,
            targetWaypointId = validTargetId,
            importedRoutePoints = local.importedRoutePoints,
            trackPoints = base.trackMetrics.points,
            savedTrips = savedTrips,
            activeTripOverlayId = overlay.tripId,
            activeTripOverlayName = overlay.tripName,
            activeTripOverlayPoints = overlay.points,
            trackStats = base.trackMetrics.stats,
            trackElevationProfile = base.trackMetrics.profile,
            routeElevationProfile = routeProfile,
            isBackgroundLogging = isLogging,
            offlineMapInfo = local.offlineMapInfo,
            activeMbtiles = local.activeMbtiles,
            zoomLevel = local.zoomLevel,
            panCenterLat = local.panCenterLat,
            panCenterLon = local.panCenterLon,
            followGnss = local.followGnss,
            useMetricUnits = base.prefs.useMetric,
            coordinateFormat = base.prefs.coordFmt,
            showSetupDialog = local.showSetupDialog,
            showAddWaypointDialog = local.showAddWaypointDialog,
            showCoordEntryDialog = local.showCoordEntryDialog,
            showTripStatsDialog = local.showTripStatsDialog,
            showSavedTripsDialog = local.showSavedTripsDialog,
            showWaypointsSheet = local.showWaypointsSheet,
            feedbackMessage = local.feedbackMessage,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(1_500L), MapUiState())

    init {
        refreshOfflineMapInfo(autoLoadFirstArchive = true)
    }

    /** Supplies a decoded MBTiles raster tile for the given XYZ coordinate if available. */
    fun getTileBitmap(zoom: Int, x: Int, y: Int): Bitmap? = archiveController.getTile(zoom, x, y)

    fun onLocationPermissionResult() {
        permissionTick.update { it + 1 }
    }

    fun refreshOfflineMapInfo(autoLoadFirstArchive: Boolean = false) {
        viewModelScope.launch {
            val info = archiveController.inspect()
            localDialogState.update { it.copy(offlineMapInfo = info) }

            if (autoLoadFirstArchive && !archiveController.hasOpenReader()) {
                archiveController.findFirstMbtiles(info)?.let { file ->
                    openMbtilesArchive(file, silentIfMissing = true)
                }
            }
        }
    }

    /** Opens an `.mbtiles` or `.sqlite` archive from disk and centers the camera on it. */
    fun openMbtilesArchive(file: File, silentIfMissing: Boolean = false) {
        viewModelScope.launch {
            when (val result = archiveController.openArchive(file)) {
                is AppResult.Success -> {
                    val meta = result.data
                    localDialogState.update { state ->
                        state.copy(
                            activeMbtiles = meta,
                            zoomLevel = (meta.centerZoom?.toDouble() ?: state.zoomLevel)
                                .coerceIn(meta.minZoom.toDouble(), meta.maxZoom.toDouble()),
                            panCenterLat = meta.centerLat ?: state.panCenterLat,
                            panCenterLon = meta.centerLon ?: state.panCenterLon,
                            followGnss = meta.centerLat == null && meta.centerLon == null,
                            feedbackMessage = "Loaded map '${meta.archiveName}' (z${meta.minZoom}–${meta.maxZoom})",
                        )
                    }
                    refreshOfflineMapInfo(autoLoadFirstArchive = false)
                }

                is AppResult.Error -> {
                    if (!silentIfMissing) {
                        localDialogState.update { it.copy(feedbackMessage = result.message) }
                    }
                }
            }
        }
    }

    /** Unloads the active MBTiles archive and returns to the vector tactical grid. */
    fun closeActiveMbtiles() {
        archiveController.close()
        localDialogState.update {
            it.copy(
                activeMbtiles = null,
                feedbackMessage = "Switched back to tactical range grid",
            )
        }
    }

    /** Removes a saved offline map archive from app storage and refreshes the manager list. */
    fun deleteMbtilesArchive(entry: MapArchiveEntry) {
        viewModelScope.launch {
            val (closedActive, deleted) = archiveController.deleteArchive(
                entry = entry,
                activePath = localDialogState.value.activeMbtiles?.filePath,
            )
            if (closedActive) {
                localDialogState.update { it.copy(activeMbtiles = null) }
            }
            refreshOfflineMapInfo(autoLoadFirstArchive = false)
            localDialogState.update {
                it.copy(
                    feedbackMessage = if (deleted) {
                        "Deleted archive '${entry.fileName}'"
                    } else {
                        "Unable to delete '${entry.fileName}'"
                    },
                )
            }
        }
    }

    /** Updates camera center and zoom from touch pan/pinch gestures. */
    fun updateCamera(centerLat: Double, centerLon: Double, zoomLevel: Double) {
        val clampedZoom = zoomLevel.coerceIn(MapUiState.MIN_ZOOM, MapUiState.MAX_ZOOM)
        localDialogState.update {
            it.copy(
                panCenterLat = centerLat.coerceIn(-85.0, 85.0),
                panCenterLon = ((centerLon + 180.0) % 360.0 + 360.0) % 360.0 - 180.0,
                zoomLevel = clampedZoom,
                followGnss = false,
            )
        }
    }

    fun adjustZoom(delta: Double) {
        localDialogState.update {
            it.copy(zoomLevel = (it.zoomLevel + delta).coerceIn(MapUiState.MIN_ZOOM, MapUiState.MAX_ZOOM))
        }
    }

    fun recenterOnGnss() {
        val fix = uiState.value.currentFix
        localDialogState.update {
            it.copy(
                panCenterLat = fix?.latitude,
                panCenterLon = fix?.longitude,
                followGnss = true,
            )
        }
    }

    fun toggleTrueNorth() {
        val next = !uiState.value.useTrueNorth
        viewModelScope.launch {
            preferences.setUseTrueNorth(next)
            val label = if (next) "True North heading enabled" else "Magnetic North heading enabled"
            localDialogState.update { it.copy(feedbackMessage = label) }
        }
    }

    /** Sets or clears the active waypoint used for the bearing guidance line. */
    fun setTargetWaypoint(waypointId: Long?) {
        localDialogState.update { state ->
            val next = if (state.targetWaypointId == waypointId) null else waypointId
            val label = uiState.value.waypoints.firstOrNull { it.id == next }?.label
            state.copy(
                targetWaypointId = next,
                showWaypointsSheet = false,
                feedbackMessage = if (label != null) {
                    "Navigating toward '$label'"
                } else {
                    "Cleared bearing target"
                },
            )
        }
    }

    fun setSetupDialogVisible(visible: Boolean) {
        if (visible) refreshOfflineMapInfo()
        localDialogState.update { it.copy(showSetupDialog = visible) }
    }

    fun setAddWaypointDialogVisible(visible: Boolean) {
        localDialogState.update { it.copy(showAddWaypointDialog = visible) }
    }

    fun setCoordEntryDialogVisible(visible: Boolean) {
        localDialogState.update { it.copy(showCoordEntryDialog = visible) }
    }

    fun setTripStatsDialogVisible(visible: Boolean) = localDialogState.update { it.copy(showTripStatsDialog = visible) }
    fun setSavedTripsDialogVisible(visible: Boolean) = localDialogState.update { it.copy(showSavedTripsDialog = visible) }
    fun setWaypointsSheetVisible(visible: Boolean) = localDialogState.update { it.copy(showWaypointsSheet = visible) }

    /** Pans the map camera directly to a manually entered WGS84 coordinate. */
    fun jumpToCoordinate(latitude: Double, longitude: Double) {
        val safeLat = latitude.coerceIn(-85.0, 85.0)
        val safeLon = ((longitude + 180.0) % 360.0 + 360.0) % 360.0 - 180.0
        localDialogState.update {
            it.copy(
                panCenterLat = safeLat,
                panCenterLon = safeLon,
                followGnss = false,
                showCoordEntryDialog = false,
                feedbackMessage = "Centered map on $safeLat, $safeLon",
            )
        }
    }

    /** Saves a waypoint at an explicit manually entered coordinate and jumps to it. */
    fun saveWaypointAtCoordinate(label: String, note: String, latitude: Double, longitude: Double) {
        val safeLat = latitude.coerceIn(-90.0, 90.0)
        val safeLon = longitude.coerceIn(-180.0, 180.0)
        val cleanLabel = label.trim().ifEmpty { "Coord ${uiState.value.waypoints.size + 1}" }
        viewModelScope.launch {
            repository.saveWaypoint(FieldWaypoint(label = cleanLabel, note = note.trim(), latitude = safeLat, longitude = safeLon, altitudeMeters = null, createdAtMillis = System.currentTimeMillis()))
            localDialogState.update { it.copy(panCenterLat = safeLat.coerceIn(-85.0, 85.0), panCenterLon = safeLon, followGnss = false, showCoordEntryDialog = false, feedbackMessage = "Saved waypoint '$cleanLabel'") }
        }
    }

    fun saveWaypoint(label: String, note: String, category: WaypointCategory = WaypointCategory.GENERAL) {
        val fix = uiState.value.currentFix ?: run {
            localDialogState.update { it.copy(showAddWaypointDialog = false, feedbackMessage = "Waiting for GNSS fix before saving waypoint.") }
            return
        }
        val cleanLabel = label.trim().ifEmpty { "Pin ${uiState.value.waypoints.size + 1}" }
        viewModelScope.launch {
            repository.saveWaypoint(FieldWaypoint(label = cleanLabel, note = note.trim(), latitude = fix.latitude, longitude = fix.longitude, altitudeMeters = fix.altitudeMeters, createdAtMillis = System.currentTimeMillis(), category = category))
            localDialogState.update { it.copy(showAddWaypointDialog = false, feedbackMessage = "Saved waypoint '$cleanLabel'") }
        }
    }

    /** Updates an existing saved waypoint's label, field note, and category in Room. */
    fun updateWaypoint(waypoint: FieldWaypoint, newLabel: String, newNote: String, newCategory: WaypointCategory) {
        val cleanLabel = newLabel.trim().ifEmpty { waypoint.label }
        viewModelScope.launch {
            repository.saveWaypoint(waypoint.copy(label = cleanLabel, note = newNote.trim(), category = newCategory))
            localDialogState.update { it.copy(feedbackMessage = "Updated waypoint '$cleanLabel'") }
        }
    }

    /** Parses a user-selected GPX XML document, persists waypoints, and overlays routes. */
    fun importGpxContent(xmlContent: String) {
        viewModelScope.launch {
            when (val parsed = GpxRouteParser.parse(xmlContent)) {
                is AppResult.Success -> {
                    parsed.data.waypoints.forEach { wp ->
                        repository.saveWaypoint(wp)
                    }
                    localDialogState.update {
                        it.copy(
                            importedRoutePoints = parsed.data.routePoints,
                            feedbackMessage = "Imported ${parsed.data.waypoints.size} waypoint(s) & ${parsed.data.routePoints.size} route point(s)",
                        )
                    }
                }

                is AppResult.Error -> {
                    localDialogState.update { it.copy(feedbackMessage = parsed.message) }
                }
            }
        }
    }

    /** Exports saved waypoints and recorded track breadcrumbs together as GPX 1.1. */
    fun buildGpxExport(): String {
        val state = uiState.value
        return FieldExportCodec.waypointsAndTrackToGpx(
            waypoints = state.waypoints,
            trackPoints = state.trackPoints,
        )
    }

    fun clearImportedRoute() {
        localDialogState.update {
            it.copy(
                importedRoutePoints = emptyList(),
                feedbackMessage = "Cleared imported GPX route overlay",
            )
        }
    }

    fun clearTrackPoints() {
        viewModelScope.launch {
            repository.clearTrackPoints()
            localDialogState.update { it.copy(feedbackMessage = "Cleared recorded GPS track") }
        }
    }

    fun saveCurrentTrackAsTrip(name: String, note: String) {
        val points = uiState.value.trackPoints
        viewModelScope.launch {
            val msg = when (val res = tripsController.archiveCurrentTrack(name, note, points)) {
                is AppResult.Success -> res.data
                is AppResult.Error -> res.message
            }
            localDialogState.update { it.copy(feedbackMessage = msg) }
        }
    }

    fun toggleTripOverlay(trip: SavedTrip) {
        when (val res = tripsController.showOverlay(trip)) {
            is AppResult.Success -> {
                val target = res.data
                localDialogState.update {
                    it.copy(
                        panCenterLat = target?.first ?: it.panCenterLat,
                        panCenterLon = target?.second ?: it.panCenterLon,
                        followGnss = target == null && it.followGnss,
                        feedbackMessage = if (target != null) "Overlaying '${trip.name}'" else "Hidden trip overlay",
                    )
                }
            }
            is AppResult.Error -> localDialogState.update { it.copy(feedbackMessage = res.message) }
        }
    }

    fun clearTripOverlay() {
        tripsController.clearOverlay()
        localDialogState.update { it.copy(feedbackMessage = "Hidden trip overlay") }
    }

    fun renameTrip(id: Long, newName: String, newNote: String) {
        viewModelScope.launch {
            val msg = when (val res = tripsController.renameTrip(id, newName, newNote)) {
                is AppResult.Success -> res.data
                is AppResult.Error -> res.message
            }
            localDialogState.update { it.copy(feedbackMessage = msg) }
        }
    }

    fun deleteTrip(id: Long) {
        viewModelScope.launch {
            val msg = when (val res = tripsController.deleteTrip(id)) {
                is AppResult.Success -> res.data
                is AppResult.Error -> res.message
            }
            localDialogState.update { it.copy(feedbackMessage = msg) }
        }
    }

    fun buildTripGpxExport(trip: SavedTrip): String = tripsController.buildTripGpx(trip)

    fun deleteWaypoint(id: Long) {
        viewModelScope.launch {
            repository.deleteWaypoint(id)
            if (localDialogState.value.targetWaypointId == id) {
                localDialogState.update { it.copy(targetWaypointId = null) }
            }
        }
    }

    fun cycleCoordinateFormat() {
        val next = uiState.value.coordinateFormat.next()
        viewModelScope.launch { preferences.setCoordinateFormat(next) }
    }

    fun consumeFeedback() {
        localDialogState.update { it.copy(feedbackMessage = null) }
    }

    override fun onCleared() {
        archiveController.close()
        super.onCleared()
    }
}
