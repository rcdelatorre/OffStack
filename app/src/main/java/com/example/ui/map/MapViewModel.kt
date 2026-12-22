package com.example.ui.map

import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.common.AppResult
import com.example.core.data.preferences.OffStackPreferences
import com.example.core.data.repository.FieldDataRepository
import com.example.core.domain.model.FieldWaypoint
import com.example.core.domain.model.GnssFix
import com.example.core.domain.model.GnssStatus
import com.example.core.domain.model.GpxRoutePoint
import com.example.core.domain.model.MapArchiveEntry
import com.example.core.domain.model.OfflineMapInfo
import com.example.core.domain.model.TrackPoint
import com.example.core.domain.model.WaypointCategory
import com.example.core.domain.util.FieldExportCodec
import com.example.core.domain.util.GpxRouteParser
import com.example.core.domain.util.MagneticDeclinationHelper
import com.example.core.domain.util.TrackStatsCalculator
import com.example.core.hardware.LocationSource
import com.example.core.hardware.MbtilesMetadata
import com.example.core.hardware.MbtilesTileReader
import com.example.core.hardware.SensorTelemetrySource
import com.example.core.hardware.StorageInspector
import com.example.core.service.FieldLoggingService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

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
    private var tileReader: MbtilesTileReader? = null

    private data class LocalMapState(
        val offlineMapInfo: OfflineMapInfo = OfflineMapInfo("", emptyList()),
        val activeMbtiles: MbtilesMetadata? = null,
        val importedRoutePoints: List<GpxRoutePoint> = emptyList(),
        val targetWaypointId: Long? = null,
        val zoomLevel: Double = MapUiState.DEFAULT_ZOOM,
        val panCenterLat: Double? = null,
        val panCenterLon: Double? = null,
        val followGnss: Boolean = true,
        val showSetupDialog: Boolean = false,
        val showAddWaypointDialog: Boolean = false,
        val showCoordEntryDialog: Boolean = false,
        val showTripStatsDialog: Boolean = false,
        val showWaypointsSheet: Boolean = false,
        val feedbackMessage: String? = null,
    )

    private val locationFlow = permissionTick.flatMapLatest {
        locationSource.observeLocation()
    }

    private val headingFlow = sensorSource?.observeTelemetry()?.map { it.azimuthDegrees }
        ?: MutableStateFlow(0f)

    private val baseDataFlow = combine(
        locationFlow,
        headingFlow,
        repository.observeWaypoints(),
        repository.observeTrackPoints(),
        preferences.preferencesFlow,
    ) { locPair, heading, waypoints, trackPoints, prefs ->
        BaseMapData(locPair, heading, waypoints, trackPoints, prefs.useMetricUnits, prefs.useTrueNorth)
    }

    private data class BaseMapData(
        val locPair: Pair<GnssStatus, GnssFix?>,
        val heading: Float,
        val waypoints: List<FieldWaypoint>,
        val trackPoints: List<TrackPoint>,
        val useMetricUnits: Boolean,
        val useTrueNorth: Boolean,
    )

    val uiState: StateFlow<MapUiState> = combine(
        baseDataFlow,
        FieldLoggingService.isRunning,
        localDialogState,
    ) { base, isLogging, local ->
        val (status, fix) = base.locPair
        val validTargetId = local.targetWaypointId?.takeIf { id ->
            base.waypoints.any { it.id == id }
        }
        val declination = fix?.let {
            MagneticDeclinationHelper.computeDeclinationDegrees(
                latitude = it.latitude,
                longitude = it.longitude,
                altitudeMeters = it.altitudeMeters,
                timeMillis = it.timestampMillis,
            )
        }

        MapUiState(
            gnssStatus = status,
            currentFix = fix,
            headingDegrees = base.heading,
            declinationDegrees = declination,
            useTrueNorth = base.useTrueNorth,
            waypoints = base.waypoints,
            targetWaypointId = validTargetId,
            importedRoutePoints = local.importedRoutePoints,
            trackPoints = base.trackPoints,
            trackStats = TrackStatsCalculator.compute(base.trackPoints),
            trackElevationProfile = TrackStatsCalculator.computeTrackElevationProfile(base.trackPoints),
            routeElevationProfile = TrackStatsCalculator.computeRouteElevationProfile(local.importedRoutePoints),
            isBackgroundLogging = isLogging,
            offlineMapInfo = local.offlineMapInfo,
            activeMbtiles = local.activeMbtiles,
            zoomLevel = local.zoomLevel,
            panCenterLat = local.panCenterLat,
            panCenterLon = local.panCenterLon,
            followGnss = local.followGnss,
            useMetricUnits = base.useMetricUnits,
            showSetupDialog = local.showSetupDialog,
            showAddWaypointDialog = local.showAddWaypointDialog,
            showCoordEntryDialog = local.showCoordEntryDialog,
            showTripStatsDialog = local.showTripStatsDialog,
            showWaypointsSheet = local.showWaypointsSheet,
            feedbackMessage = local.feedbackMessage,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = MapUiState(),
    )

    init {
        refreshOfflineMapInfo(autoLoadFirstArchive = true)
    }

    /** Supplies a decoded MBTiles raster tile for the given XYZ coordinate if available. */
    fun getTileBitmap(zoom: Int, x: Int, y: Int): Bitmap? {
        return tileReader?.getTile(zoom, x, y)
    }

    fun onLocationPermissionResult() {
        permissionTick.update { it + 1 }
    }

    fun refreshOfflineMapInfo(autoLoadFirstArchive: Boolean = false) {
        viewModelScope.launch {
            val info = storageInspector.inspectOfflineMaps()
            localDialogState.update { it.copy(offlineMapInfo = info) }

            if (autoLoadFirstArchive && tileReader == null) {
                val firstMbtiles = info.archiveFiles.firstOrNull {
                    it.endsWith(".mbtiles", ignoreCase = true) || it.endsWith(".sqlite", ignoreCase = true)
                }
                if (firstMbtiles != null) {
                    val file = File(info.directoryPath, firstMbtiles)
                    openMbtilesArchive(file, silentIfMissing = true)
                }
            }
        }
    }

    /** Opens an `.mbtiles` or `.sqlite` archive from disk and centers the camera on it. */
    fun openMbtilesArchive(file: File, silentIfMissing: Boolean = false) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { MbtilesTileReader.open(file) }
            when (result) {
                is AppResult.Success -> {
                    tileReader?.close()
                    tileReader = result.data
                    val meta = result.data.metadata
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
        tileReader?.close()
        tileReader = null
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
            val activePath = localDialogState.value.activeMbtiles?.filePath
            if (activePath == entry.filePath) {
                tileReader?.close()
                tileReader = null
                localDialogState.update { it.copy(activeMbtiles = null) }
            }
            val deleted = storageInspector.deleteOfflineMapArchive(entry.fileName)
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

    fun setTripStatsDialogVisible(visible: Boolean) {
        localDialogState.update { it.copy(showTripStatsDialog = visible) }
    }

    fun setWaypointsSheetVisible(visible: Boolean) {
        localDialogState.update { it.copy(showWaypointsSheet = visible) }
    }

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
            repository.saveWaypoint(
                FieldWaypoint(
                    label = cleanLabel,
                    note = note.trim(),
                    latitude = safeLat,
                    longitude = safeLon,
                    altitudeMeters = null,
                    createdAtMillis = System.currentTimeMillis(),
                ),
            )
            localDialogState.update {
                it.copy(
                    panCenterLat = safeLat.coerceIn(-85.0, 85.0),
                    panCenterLon = safeLon,
                    followGnss = false,
                    showCoordEntryDialog = false,
                    feedbackMessage = "Saved waypoint '$cleanLabel'",
                )
            }
        }
    }

    fun saveWaypoint(
        label: String,
        note: String,
        category: WaypointCategory = WaypointCategory.GENERAL,
    ) {
        val fix = uiState.value.currentFix
        if (fix == null) {
            localDialogState.update {
                it.copy(
                    showAddWaypointDialog = false,
                    feedbackMessage = "Waiting for GNSS fix before saving waypoint.",
                )
            }
            return
        }

        val cleanLabel = label.trim().ifEmpty { "Pin ${uiState.value.waypoints.size + 1}" }
        viewModelScope.launch {
            repository.saveWaypoint(
                FieldWaypoint(
                    label = cleanLabel,
                    note = note.trim(),
                    latitude = fix.latitude,
                    longitude = fix.longitude,
                    altitudeMeters = fix.altitudeMeters,
                    createdAtMillis = System.currentTimeMillis(),
                    category = category,
                ),
            )
            localDialogState.update {
                it.copy(
                    showAddWaypointDialog = false,
                    feedbackMessage = "Saved waypoint '$cleanLabel'",
                )
            }
        }
    }

    /** Updates an existing saved waypoint's label, field note, and category in Room. */
    fun updateWaypoint(
        waypoint: FieldWaypoint,
        newLabel: String,
        newNote: String,
        newCategory: WaypointCategory,
    ) {
        val cleanLabel = newLabel.trim().ifEmpty { waypoint.label }
        viewModelScope.launch {
            repository.saveWaypoint(
                waypoint.copy(
                    label = cleanLabel,
                    note = newNote.trim(),
                    category = newCategory,
                ),
            )
            localDialogState.update {
                it.copy(feedbackMessage = "Updated waypoint '$cleanLabel'")
            }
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

    fun deleteWaypoint(id: Long) {
        viewModelScope.launch {
            repository.deleteWaypoint(id)
            if (localDialogState.value.targetWaypointId == id) {
                localDialogState.update { it.copy(targetWaypointId = null) }
            }
        }
    }

    fun consumeFeedback() {
        localDialogState.update { it.copy(feedbackMessage = null) }
    }

    override fun onCleared() {
        tileReader?.close()
        tileReader = null
        super.onCleared()
    }
}
