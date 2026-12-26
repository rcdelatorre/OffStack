package com.example.core.domain.util

import com.example.core.domain.model.GnssFix
import kotlin.math.abs

/**
 * Caches WMM magnetic declination lookups per ~1 km geographic cell (~0.01 deg)
 * and 100 m altitude band so frequent GNSS/compass emissions avoid redundant
 * `GeomagneticField` calculations.
 */
class DeclinationCache {
    private var lastLat = Double.NaN
    private var lastLon = Double.NaN
    private var lastAlt = Double.NaN
    private var cached: Float? = null

    @Synchronized
    fun resolve(fix: GnssFix?): Float? {
        if (fix == null) return cached
        val alt = fix.altitudeMeters ?: 0.0
        val moved = lastLat.isNaN() ||
            abs(fix.latitude - lastLat) >= COORD_THRESHOLD_DEG ||
            abs(fix.longitude - lastLon) >= COORD_THRESHOLD_DEG ||
            abs(alt - lastAlt) >= ALT_THRESHOLD_M
        if (moved) {
            lastLat = fix.latitude
            lastLon = fix.longitude
            lastAlt = alt
            cached = MagneticDeclinationHelper.computeDeclinationDegrees(
                latitude = fix.latitude,
                longitude = fix.longitude,
                altitudeMeters = fix.altitudeMeters,
                timeMillis = fix.timestampMillis,
            ) ?: cached
        }
        return cached
    }

    private companion object {
        const val COORD_THRESHOLD_DEG = 0.01
        const val ALT_THRESHOLD_M = 100.0
    }
}
