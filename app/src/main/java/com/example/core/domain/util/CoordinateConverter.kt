package com.example.core.domain.util

import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure Kotlin geodesic and unit conversion math for the offline Converter tool
 * and tactical map grid distance calculations.
 */
object CoordinateConverter {

    private const val EARTH_RADIUS_METERS = 6_371_000.0

    /** Converts a signed decimal degree coordinate into Degrees° Minutes' Seconds" format. */
    fun decimalToDms(decimal: Double, isLatitude: Boolean): String {
        val direction = when {
            isLatitude && decimal >= 0 -> "N"
            isLatitude -> "S"
            decimal >= 0 -> "E"
            else -> "W"
        }

        // Round to nearest hundredth of an arcsecond first so 59.999" carries cleanly.
        val totalHundredths = kotlin.math.round(abs(decimal) * 360_000.0).toLong()
        val degrees = totalHundredths / 360_000L
        val remainderAfterDeg = totalHundredths % 360_000L
        val minutes = remainderAfterDeg / 6_000L
        val secondsHundredths = remainderAfterDeg % 6_000L
        val seconds = secondsHundredths / 100.0

        return String.format(Locale.US, "%d° %02d' %05.2f\" %s", degrees, minutes, seconds, direction)
    }

    /** Computes great-circle distance in meters using the haversine formula. */
    fun distanceMeters(
        lat1: Double,
        lon1: Double,
        lat2: Double,
        lon2: Double,
    ): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val rLat1 = Math.toRadians(lat1)
        val rLat2 = Math.toRadians(lat2)

        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(rLat1) * cos(rLat2) * sin(dLon / 2) * sin(dLon / 2)
        val c = 2.0 * kotlin.math.atan2(sqrt(a), sqrt(1.0 - a))

        return EARTH_RADIUS_METERS * c
    }

    /** Computes local East/North offset in meters relative to an origin coordinate. */
    fun localOffsetMeters(
        originLat: Double,
        originLon: Double,
        targetLat: Double,
        targetLon: Double,
    ): Pair<Double, Double> {
        var deltaLon = targetLon - originLon
        while (deltaLon > 180.0) deltaLon -= 360.0
        while (deltaLon < -180.0) deltaLon += 360.0

        val northMeters = Math.toRadians(targetLat - originLat) * EARTH_RADIUS_METERS
        val eastMeters = Math.toRadians(deltaLon) *
            EARTH_RADIUS_METERS *
            cos(Math.toRadians(originLat))

        return eastMeters to northMeters
    }

    /** Computes initial true bearing in degrees `[0, 360)` from origin to target. */
    fun bearingDegrees(
        lat1: Double,
        lon1: Double,
        lat2: Double,
        lon2: Double,
    ): Double {
        val phi1 = Math.toRadians(lat1)
        val phi2 = Math.toRadians(lat2)
        val dLambda = Math.toRadians(lon2 - lon1)

        val y = sin(dLambda) * cos(phi2)
        val x = cos(phi1) * sin(phi2) - sin(phi1) * cos(phi2) * cos(dLambda)
        val raw = Math.toDegrees(kotlin.math.atan2(y, x))
        return ((raw % 360.0) + 360.0) % 360.0
    }

    /** Converts a heading or bearing in degrees to an 8-point cardinal direction. */
    fun cardinalDirection(degrees: Double): String {
        val normalized = ((degrees % 360.0) + 360.0) % 360.0
        val sectors = arrayOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
        val index = (((normalized + 22.5) / 45.0).toInt()) % sectors.size
        return sectors[index]
    }

    /** Projects WGS84 coordinates into Web Mercator world pixels at [zoom]. */
    fun latLonToWorldPx(
        lat: Double,
        lon: Double,
        zoom: Double,
        tileSizePx: Double = 256.0,
    ): Pair<Double, Double> {
        val clampedLat = lat.coerceIn(-MAX_MERCATOR_LAT, MAX_MERCATOR_LAT)
        val worldSize = tileSizePx * Math.pow(2.0, zoom)
        val x = ((lon + 180.0) / 360.0) * worldSize
        val latRad = Math.toRadians(clampedLat)
        val mercN = kotlin.math.ln(kotlin.math.tan(Math.PI / 4.0 + latRad / 2.0))
        val y = (0.5 - mercN / (2.0 * Math.PI)) * worldSize
        return x to y
    }

    /** Inverse-projects Web Mercator world pixels back to WGS84 `(lat, lon)`. */
    fun worldPxToLatLon(
        worldX: Double,
        worldY: Double,
        zoom: Double,
        tileSizePx: Double = 256.0,
    ): Pair<Double, Double> {
        val worldSize = tileSizePx * Math.pow(2.0, zoom)
        val wrappedX = ((worldX % worldSize) + worldSize) % worldSize
        val lon = (wrappedX / worldSize) * 360.0 - 180.0
        val n = Math.PI - 2.0 * Math.PI * (worldY / worldSize)
        val lat = Math.toDegrees(kotlin.math.atan(kotlin.math.sinh(n)))
            .coerceIn(-MAX_MERCATOR_LAT, MAX_MERCATOR_LAT)
        return lat to lon
    }

    /** Computes ground resolution (meters per Web Mercator pixel) at [lat] and [zoom]. */
    fun metersPerPixel(lat: Double, zoom: Double, tileSizePx: Double = 256.0): Double {
        val equatorCircumference = 2.0 * Math.PI * EARTH_RADIUS_METERS
        val clampedLat = lat.coerceIn(-MAX_MERCATOR_LAT, MAX_MERCATOR_LAT)
        return (equatorCircumference * cos(Math.toRadians(clampedLat))) / (tileSizePx * Math.pow(2.0, zoom))
    }

    fun metersToFeet(meters: Double): Double = meters * 3.28084
    fun feetToMeters(feet: Double): Double = feet / 3.28084

    fun celsiusToFahrenheit(celsius: Double): Double = (celsius * 9.0 / 5.0) + 32.0
    fun fahrenheitToCelsius(fahrenheit: Double): Double = (fahrenheit - 32.0) * 5.0 / 9.0

    fun hpaToInHg(hpa: Double): Double = hpa * 0.02953
    fun inHgToHpa(inHg: Double): Double = inHg / 0.02953

    private val DMS_PATTERN = Regex(
        """(\d{1,3})\s*[°d]\s*(\d{1,2})\s*['m]\s*(\d{1,2}(?:\.\d+)?)\s*["s]?\s*([NSEWnsew])""",
    )

    /**
     * Parses a user-entered coordinate pair in decimal degrees
     * (`37.7749, -122.4194`), DMS (`37° 46' 29.6" N, 122° 25' 9.8" W`),
     * UTM (`51P 289779E 1605870N`), or MGRS (`51PTS 89779 05870`).
     * Returns `null` when malformed or outside WGS84 bounds.
     */
    fun parseCoordinatePair(raw: String): Pair<Double, Double>? {
        val text = raw.trim()
        if (text.isEmpty()) return null

        val dmsMatches = DMS_PATTERN.findAll(text).toList()
        if (dmsMatches.size == 2) {
            val first = parseDmsMatch(dmsMatches[0]) ?: return null
            val second = parseDmsMatch(dmsMatches[1]) ?: return null
            val (lat, lon) = if (first.second && !second.second) {
                first.first to second.first
            } else if (!first.second && second.second) {
                second.first to first.first
            } else {
                return null
            }
            return if (lat in -90.0..90.0 && lon in -180.0..180.0) lat to lon else null
        }

        MgrsUtmConverter.mgrsToLatLon(text)?.let { return it }
        MgrsUtmConverter.parseUtm(text)?.let { return it }

        val cleaned = text.replace(",", " ").trim()
        val tokens = cleaned.split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (tokens.size != 2) return null

        val lat = tokens[0].toDoubleOrNull()?.takeIf { it.isFinite() && it in -90.0..90.0 } ?: return null
        val lon = tokens[1].toDoubleOrNull()?.takeIf { it.isFinite() && it in -180.0..180.0 } ?: return null
        return lat to lon
    }

    private fun parseDmsMatch(match: MatchResult): Pair<Double, Boolean>? {
        val deg = match.groupValues[1].toDoubleOrNull() ?: return null
        val min = match.groupValues[2].toDoubleOrNull() ?: return null
        val sec = match.groupValues[3].toDoubleOrNull() ?: return null
        val hemi = match.groupValues[4].uppercase(Locale.US)
        if (min >= 60.0 || sec >= 60.0) return null

        val decimal = deg + (min / 60.0) + (sec / 3600.0)
        return when (hemi) {
            "N" -> decimal to true
            "S" -> -decimal to true
            "E" -> decimal to false
            "W" -> -decimal to false
            else -> null
        }
    }

    const val MAX_MERCATOR_LAT = 85.05112878
}
