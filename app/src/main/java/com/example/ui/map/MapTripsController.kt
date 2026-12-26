package com.example.ui.map

import com.example.core.common.AppResult
import com.example.core.data.repository.FieldDataRepository
import com.example.core.domain.model.SavedTrip
import com.example.core.domain.model.TrackPoint
import com.example.core.domain.util.FieldExportCodec
import com.example.core.domain.util.SavedTripCodec
import com.example.core.domain.util.TrackStatsCalculator
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Snapshot of whichever archived trip is currently overlaid on the map canvas. */
internal data class TripOverlayState(
    val tripId: Long? = null,
    val tripName: String? = null,
    val points: List<TrackPoint> = emptyList(),
)

/**
 * Encapsulates archiving live tracks into named [SavedTrip] records, decoding
 * archived trips into map overlay polylines, renaming/deleting trips, and
 * exporting individual trips as GPX 1.1 XML.
 */
internal class MapTripsController(
    private val repository: FieldDataRepository,
) {
    private val _overlay = MutableStateFlow(TripOverlayState())
    val overlay: StateFlow<TripOverlayState> = _overlay.asStateFlow()

    val savedTrips = repository.observeSavedTrips()

    suspend fun archiveCurrentTrack(
        name: String,
        note: String,
        livePoints: List<TrackPoint>,
    ): AppResult<String> {
        if (livePoints.size < 2) {
            return AppResult.Error("Record at least 2 GNSS points before archiving a trip.")
        }
        val cleanName = name.trim().ifEmpty {
            "Trip ${System.currentTimeMillis() % 10000}"
        }
        val stats = TrackStatsCalculator.compute(livePoints)
        val trip = SavedTrip(
            name = cleanName,
            note = note.trim(),
            createdAtMillis = System.currentTimeMillis(),
            pointCount = stats.pointCount,
            totalDistanceMeters = stats.totalDistanceMeters,
            elapsedMillis = stats.elapsedMillis,
            elevationGainMeters = stats.elevationGainMeters,
            pointsJson = SavedTripCodec.encodePoints(livePoints),
        )
        return when (val result = repository.saveTrip(trip)) {
            is AppResult.Success -> AppResult.Success("Saved trip '$cleanName' (${stats.pointCount} pts)")
            is AppResult.Error -> result
        }
    }

    fun showOverlay(trip: SavedTrip): AppResult<Pair<Double, Double>?> {
        if (_overlay.value.tripId == trip.id) {
            clearOverlay()
            return AppResult.Success(null)
        }
        val decoded = SavedTripCodec.decodePoints(trip.pointsJson)
        if (decoded.size < 2) {
            return AppResult.Error("Saved trip '${trip.name}' contains no valid coordinates.")
        }
        _overlay.value = TripOverlayState(
            tripId = trip.id,
            tripName = trip.name,
            points = decoded,
        )
        val first = decoded.first()
        return AppResult.Success(first.latitude to first.longitude)
    }

    fun clearOverlay() {
        _overlay.value = TripOverlayState()
    }

    suspend fun renameTrip(id: Long, newName: String, newNote: String): AppResult<String> {
        return when (val res = repository.renameTrip(id, newName, newNote)) {
            is AppResult.Success -> {
                val clean = newName.trim().take(60)
                if (_overlay.value.tripId == id) {
                    _overlay.value = _overlay.value.copy(tripName = clean)
                }
                AppResult.Success("Updated trip '$clean'")
            }
            is AppResult.Error -> res
        }
    }

    suspend fun deleteTrip(id: Long): AppResult<String> {
        return when (val res = repository.deleteTrip(id)) {
            is AppResult.Success -> {
                if (_overlay.value.tripId == id) {
                    clearOverlay()
                }
                AppResult.Success("Deleted saved trip")
            }
            is AppResult.Error -> res
        }
    }

    fun buildTripGpx(trip: SavedTrip): String {
        val points = SavedTripCodec.decodePoints(trip.pointsJson)
        return FieldExportCodec.trackPointsToGpx(
            trackPoints = points,
            trackName = trip.name,
        )
    }
}
