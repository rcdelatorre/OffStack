package com.example.core.domain.util

import android.hardware.GeomagneticField
import java.util.Locale
import kotlin.math.abs

/**
 * Offline geomagnetic declination helper converting between magnetic north
 * azimuths reported by Android's rotation vector and true geographic north
 * using the built-in World Magnetic Model ([GeomagneticField]).
 */
object MagneticDeclinationHelper {

    /** Normalizes any finite angle in degrees into `[0, 360)`. */
    fun normalizeDegrees(degrees: Float): Float {
        if (!degrees.isFinite()) return 0f
        return ((degrees % 360f) + 360f) % 360f
    }

    /** Applies signed magnetic declination (east positive) to convert magnetic -> true heading. */
    fun adjustToTrueNorth(magneticHeadingDeg: Float, declinationDeg: Float): Float {
        val safeDeclination = if (declinationDeg.isFinite()) declinationDeg else 0f
        return normalizeDegrees(magneticHeadingDeg + safeDeclination)
    }

    /** Resolves displayed heading according to user preference and available declination fix. */
    fun resolveHeading(
        magneticHeadingDeg: Float,
        useTrueNorth: Boolean,
        declinationDeg: Float?,
    ): Float {
        return if (useTrueNorth && declinationDeg != null && declinationDeg.isFinite()) {
            adjustToTrueNorth(magneticHeadingDeg, declinationDeg)
        } else {
            normalizeDegrees(magneticHeadingDeg)
        }
    }

    /** Formats signed declination with hemisphere suffix, e.g. `+13.2° E` or `-8.5° W`. */
    fun formatDeclination(declinationDeg: Float): String {
        if (!declinationDeg.isFinite()) return "0.0°"
        val hemi = when {
            declinationDeg > 0.05f -> " E"
            declinationDeg < -0.05f -> " W"
            else -> ""
        }
        return String.format(Locale.US, "%+.1f°%s", if (abs(declinationDeg) < 0.05f) 0f else declinationDeg, hemi)
    }

    /**
     * Queries Android's offline [GeomagneticField] model for the given WGS84 fix.
     * Returns `null` when coordinates are invalid or the WMM table is unavailable.
     */
    fun computeDeclinationDegrees(
        latitude: Double,
        longitude: Double,
        altitudeMeters: Double?,
        timeMillis: Long = System.currentTimeMillis(),
    ): Float? {
        if (!latitude.isFinite() || !longitude.isFinite() || latitude !in -90.0..90.0 || longitude !in -180.0..180.0) {
            return null
        }
        val alt = altitudeMeters?.takeIf { it.isFinite() }?.toFloat() ?: 0f
        return runCatching {
            GeomagneticField(
                latitude.toFloat(),
                longitude.toFloat(),
                alt,
                timeMillis,
            ).declination.takeIf { it.isFinite() }
        }.getOrNull()
    }
}
