package com.example.core.domain.model

/**
 * Live GNSS fix emitted by [android.location.LocationManager].
 */
data class GnssFix(
    val latitude: Double,
    val longitude: Double,
    val altitudeMeters: Double?,
    val accuracyMeters: Float,
    val bearingDegrees: Float?,
    val speedMetersPerSecond: Float?,
    val provider: String,
    val timestampMillis: Long,
)

/** High-level GNSS receiver status displayed on the Map header chip. */
enum class GnssStatus {
    NO_PERMISSION,
    PROVIDER_DISABLED,
    SEARCHING,
    LOCKED,
}

/** Predefined field categories providing color-coding and filtering for saved waypoints. */
enum class WaypointCategory(val label: String) {
    GENERAL("General"),
    CAMP("Camp"),
    WATER("Water"),
    HAZARD("Hazard"),
    SUMMIT("Summit"),
    VEHICLE("Vehicle"),
    CACHE("Cache");

    companion object {
        fun fromStorage(raw: String?): WaypointCategory {
            if (raw.isNullOrBlank()) return GENERAL
            return entries.firstOrNull { it.name.equals(raw.trim(), ignoreCase = true) } ?: GENERAL
        }
    }
}

/** Saved offline field waypoint persisted in Room. */
data class FieldWaypoint(
    val id: Long = 0L,
    val label: String,
    val note: String,
    val latitude: Double,
    val longitude: Double,
    val altitudeMeters: Double?,
    val createdAtMillis: Long,
    val category: WaypointCategory = WaypointCategory.GENERAL,
)

/** Detailed metadata for a saved `.mbtiles` or `.sqlite` archive on disk. */
data class MapArchiveEntry(
    val fileName: String,
    val filePath: String,
    val sizeBytes: Long,
)

/** Local offline map archive summary inspected inside app-specific storage. */
data class OfflineMapInfo(
    val directoryPath: String,
    val archiveFiles: List<String>,
    val archiveEntries: List<MapArchiveEntry> = emptyList(),
)

/** Vertex of an imported GPX route or track segment drawn over the tactical grid. */
data class GpxRoutePoint(
    val latitude: Double,
    val longitude: Double,
    val segmentIndex: Int = 0,
    val elevationMeters: Double? = null,
)

/** Recorded GNSS breadcrumb point persisted during foreground track logging. */
data class TrackPoint(
    val id: Long = 0L,
    val latitude: Double,
    val longitude: Double,
    val altitudeMeters: Double?,
    val accuracyMeters: Float,
    val timestampMillis: Long,
)

/** Archived named trip snapshot saved independently of the live recorded track. */
data class SavedTrip(
    val id: Long = 0L,
    val name: String,
    val note: String = "",
    val createdAtMillis: Long,
    val pointCount: Int,
    val totalDistanceMeters: Double,
    val elapsedMillis: Long,
    val elevationGainMeters: Double,
    val pointsJson: String,
)

