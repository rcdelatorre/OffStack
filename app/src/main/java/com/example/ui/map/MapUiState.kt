package com.example.ui.map

import com.example.core.domain.model.CoordinateFormat
import com.example.core.domain.model.FieldWaypoint
import com.example.core.domain.model.GnssFix
import com.example.core.domain.model.GnssStatus
import com.example.core.domain.model.GpxRoutePoint
import com.example.core.domain.model.OfflineMapInfo
import com.example.core.domain.model.SavedTrip
import com.example.core.domain.model.TrackPoint
import com.example.core.domain.util.ElevationProfile
import com.example.core.domain.util.MagneticDeclinationHelper
import com.example.core.domain.util.TrackStats
import com.example.core.hardware.MbtilesMetadata

/** Immutable UI state for the offline tactical Map screen. */
data class MapUiState(
    val gnssStatus: GnssStatus = GnssStatus.NO_PERMISSION,
    val currentFix: GnssFix? = null,
    val headingDegrees: Float = 0f,
    val declinationDegrees: Float? = null,
    val useTrueNorth: Boolean = false,
    val waypoints: List<FieldWaypoint> = emptyList(),
    val targetWaypointId: Long? = null,
    val importedRoutePoints: List<GpxRoutePoint> = emptyList(),
    val trackPoints: List<TrackPoint> = emptyList(),
    val savedTrips: List<SavedTrip> = emptyList(),
    val activeTripOverlayId: Long? = null,
    val activeTripOverlayName: String? = null,
    val activeTripOverlayPoints: List<TrackPoint> = emptyList(),
    val trackStats: TrackStats = TrackStats(),
    val trackElevationProfile: ElevationProfile = ElevationProfile(),
    val routeElevationProfile: ElevationProfile = ElevationProfile(),
    val isBackgroundLogging: Boolean = false,
    val offlineMapInfo: OfflineMapInfo = OfflineMapInfo(directoryPath = "", archiveFiles = emptyList()),
    val activeMbtiles: MbtilesMetadata? = null,
    val zoomLevel: Double = DEFAULT_ZOOM,
    val panCenterLat: Double? = null,
    val panCenterLon: Double? = null,
    val followGnss: Boolean = true,
    val useMetricUnits: Boolean = true,
    val coordinateFormat: CoordinateFormat = CoordinateFormat.DD,
    val showSetupDialog: Boolean = false,
    val showAddWaypointDialog: Boolean = false,
    val showCoordEntryDialog: Boolean = false,
    val showTripStatsDialog: Boolean = false,
    val showSavedTripsDialog: Boolean = false,
    val showWaypointsSheet: Boolean = false,
    val feedbackMessage: String? = null,
) {
    val targetWaypoint: FieldWaypoint?
        get() = waypoints.firstOrNull { it.id == targetWaypointId }

    val displayHeadingDegrees: Float
        get() = MagneticDeclinationHelper.resolveHeading(
            magneticHeadingDeg = headingDegrees,
            useTrueNorth = useTrueNorth,
            declinationDeg = declinationDegrees,
        )

    val isTrueNorthActive: Boolean
        get() = useTrueNorth && declinationDegrees != null

    companion object {
        const val DEFAULT_ZOOM = 15.0
        const val MIN_ZOOM = 2.0
        const val MAX_ZOOM = 19.0
    }
}
