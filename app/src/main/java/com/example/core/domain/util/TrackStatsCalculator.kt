package com.example.core.domain.util

import com.example.core.domain.model.GpxRoutePoint
import com.example.core.domain.model.TrackPoint

/** Single distance-elevation sample used to render an elevation profile chart. */
data class ElevationProfilePoint(
    val distanceMeters: Double,
    val elevationMeters: Double,
)

/** Computed elevation profile series and summary metrics for a track or GPX route. */
data class ElevationProfile(
    val points: List<ElevationProfilePoint> = emptyList(),
    val totalDistanceMeters: Double = 0.0,
    val minElevationMeters: Double = 0.0,
    val maxElevationMeters: Double = 0.0,
    val gainMeters: Double = 0.0,
    val lossMeters: Double = 0.0,
) {
    val hasChartData: Boolean get() = points.size >= 2
}

/** Aggregated telemetry statistics computed from a sequence of GNSS track points. */
data class TrackStats(
    val pointCount: Int = 0,
    val totalDistanceMeters: Double = 0.0,
    val elapsedMillis: Long = 0L,
    val averageSpeedMps: Double = 0.0,
    val elevationGainMeters: Double = 0.0,
    val elevationLossMeters: Double = 0.0,
    val minAltitudeMeters: Double? = null,
    val maxAltitudeMeters: Double? = null,
)

/**
 * Pure Kotlin analyzer computing distance, duration, average speed, noise-filtered
 * elevation gain/loss, and distance-vs-elevation profile curves from recorded
 * [TrackPoint] breadcrumbs and imported [GpxRoutePoint] routes.
 */
object TrackStatsCalculator {

    private const val ELEVATION_DEADBAND_METERS = 2.0

    fun compute(points: List<TrackPoint>): TrackStats {
        if (points.isEmpty()) return TrackStats()

        val ordered = points.sortedBy { it.timestampMillis }
        var totalDistance = 0.0
        var gain = 0.0
        var loss = 0.0
        var minAlt: Double? = null
        var maxAlt: Double? = null
        var lastStableAlt: Double? = null

        ordered.first().altitudeMeters?.takeIf { it.isFinite() }?.let { alt ->
            minAlt = alt
            maxAlt = alt
            lastStableAlt = alt
        }

        for (i in 1 until ordered.size) {
            val prev = ordered[i - 1]
            val curr = ordered[i]

            val seg = CoordinateConverter.distanceMeters(
                prev.latitude,
                prev.longitude,
                curr.latitude,
                curr.longitude,
            )
            if (seg.isFinite() && seg >= 0.0) {
                totalDistance += seg
            }

            curr.altitudeMeters?.takeIf { it.isFinite() }?.let { alt ->
                val currentMin = minAlt
                val currentMax = maxAlt
                minAlt = if (currentMin == null) alt else minOf(currentMin, alt)
                maxAlt = if (currentMax == null) alt else maxOf(currentMax, alt)

                val anchor = lastStableAlt
                if (anchor == null) {
                    lastStableAlt = alt
                } else {
                    val delta = alt - anchor
                    if (delta >= ELEVATION_DEADBAND_METERS) {
                        gain += delta
                        lastStableAlt = alt
                    } else if (delta <= -ELEVATION_DEADBAND_METERS) {
                        loss += -delta
                        lastStableAlt = alt
                    }
                }
            }
        }

        val elapsed = (ordered.last().timestampMillis - ordered.first().timestampMillis).coerceAtLeast(0L)
        val avgSpeed = if (elapsed > 0L) totalDistance / (elapsed / 1000.0) else 0.0

        return TrackStats(
            pointCount = ordered.size,
            totalDistanceMeters = totalDistance,
            elapsedMillis = elapsed,
            averageSpeedMps = avgSpeed,
            elevationGainMeters = gain,
            elevationLossMeters = loss,
            minAltitudeMeters = minAlt,
            maxAltitudeMeters = maxAlt,
        )
    }

    /** Builds a distance-elevation profile curve from recorded GNSS breadcrumbs. */
    fun computeTrackElevationProfile(points: List<TrackPoint>): ElevationProfile {
        if (points.isEmpty()) return ElevationProfile()
        val ordered = points.sortedBy { it.timestampMillis }
        return buildProfile(
            count = ordered.size,
            latAt = { ordered[it].latitude },
            lonAt = { ordered[it].longitude },
            eleAt = { ordered[it].altitudeMeters },
            segmentAt = { 0 },
        )
    }

    /** Builds a distance-elevation profile curve from an imported GPX route/track. */
    fun computeRouteElevationProfile(points: List<GpxRoutePoint>): ElevationProfile {
        if (points.isEmpty()) return ElevationProfile()
        return buildProfile(
            count = points.size,
            latAt = { points[it].latitude },
            lonAt = { points[it].longitude },
            eleAt = { points[it].elevationMeters },
            segmentAt = { points[it].segmentIndex },
        )
    }

    private fun buildProfile(
        count: Int,
        latAt: (Int) -> Double,
        lonAt: (Int) -> Double,
        eleAt: (Int) -> Double?,
        segmentAt: (Int) -> Int,
    ): ElevationProfile {
        val samples = ArrayList<ElevationProfilePoint>(count)
        var cumulativeDistance = 0.0
        var gain = 0.0
        var loss = 0.0
        var minEle: Double? = null
        var maxEle: Double? = null
        var lastStableEle: Double? = null

        for (i in 0 until count) {
            if (i > 0 && segmentAt(i) == segmentAt(i - 1)) {
                val seg = CoordinateConverter.distanceMeters(
                    latAt(i - 1),
                    lonAt(i - 1),
                    latAt(i),
                    lonAt(i),
                )
                if (seg.isFinite() && seg >= 0.0) {
                    cumulativeDistance += seg
                }
            }

            val ele = eleAt(i)?.takeIf { it.isFinite() } ?: continue
            samples.add(ElevationProfilePoint(cumulativeDistance, ele))
            val curMin = minEle
            val curMax = maxEle
            minEle = if (curMin == null) ele else minOf(curMin, ele)
            maxEle = if (curMax == null) ele else maxOf(curMax, ele)

            val anchor = lastStableEle
            if (anchor == null) {
                lastStableEle = ele
            } else {
                val delta = ele - anchor
                if (delta >= ELEVATION_DEADBAND_METERS) {
                    gain += delta
                    lastStableEle = ele
                } else if (delta <= -ELEVATION_DEADBAND_METERS) {
                    loss += -delta
                    lastStableEle = ele
                }
            }
        }

        if (samples.isEmpty()) return ElevationProfile()
        return ElevationProfile(
            points = samples,
            totalDistanceMeters = cumulativeDistance,
            minElevationMeters = minEle ?: 0.0,
            maxElevationMeters = maxEle ?: 0.0,
            gainMeters = gain,
            lossMeters = loss,
        )
    }
}
