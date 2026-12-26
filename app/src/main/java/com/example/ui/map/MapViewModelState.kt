package com.example.ui.map

import com.example.core.domain.model.CoordinateFormat
import com.example.core.domain.model.FieldWaypoint
import com.example.core.domain.model.GnssFix
import com.example.core.domain.model.GnssStatus
import com.example.core.domain.model.GpxRoutePoint
import com.example.core.domain.model.OfflineMapInfo
import com.example.core.domain.model.TrackPoint
import com.example.core.domain.util.ElevationProfile
import com.example.core.domain.util.TrackStats
import com.example.core.hardware.MbtilesMetadata

/** Internal mutable dialog/camera state owned by [MapViewModel]. */
internal data class LocalMapState(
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
    val showSavedTripsDialog: Boolean = false,
    val showWaypointsSheet: Boolean = false,
    val feedbackMessage: String? = null,
)

internal data class TrackMetrics(
    val points: List<TrackPoint>,
    val stats: TrackStats,
    val profile: ElevationProfile,
)

internal data class MapPrefs(
    val useMetric: Boolean,
    val useTrueNorth: Boolean,
    val coordFmt: CoordinateFormat,
)

internal data class BaseMapData(
    val locPair: Pair<GnssStatus, GnssFix?>,
    val heading: Float,
    val waypoints: List<FieldWaypoint>,
    val trackMetrics: TrackMetrics,
    val prefs: MapPrefs,
)
