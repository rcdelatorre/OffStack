package com.example.core.domain.util

import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/** Structured WGS84 Universal Transverse Mercator (UTM) coordinate. */
data class UtmCoordinate(
    val zone: Int,
    val band: Char,
    val hemisphere: Char,
    val easting: Double,
    val northing: Double,
) {
    /** Formats as e.g. `51P 289779E 1605870N`. */
    fun format(): String = String.format(
        Locale.US,
        "%d%c %.0fE %.0fN",
        zone,
        band,
        easting,
        northing,
    )
}

/**
 * Pure-Kotlin WGS84 UTM and MGRS coordinate converter with zero external dependencies.
 * Supports latitudes within `[-80.0°, 84.0°]` (standard UTM/MGRS coverage, excluding
 * UPS polar regions) and includes the Norway (32V) and Svalbard (31X/33X/35X/37X) exceptions.
 */
object MgrsUtmConverter {

    private const val WGS84_A = 6_378_137.0
    private const val WGS84_F = 1.0 / 298.257223563
    private const val WGS84_E2 = WGS84_F * (2.0 - WGS84_F)
    private const val WGS84_E4 = WGS84_E2 * WGS84_E2
    private const val WGS84_E6 = WGS84_E4 * WGS84_E2
    private const val WGS84_EP2 = WGS84_E2 / (1.0 - WGS84_E2)
    private const val K0 = 0.9996
    private const val FALSE_EASTING = 500_000.0
    private const val FALSE_NORTHING_SOUTH = 10_000_000.0
    private const val GRID_SQUARE_M = 100_000.0
    private const val ROW_CYCLE_M = 2_000_000.0

    const val MIN_UTM_LAT = -80.0
    const val MAX_UTM_LAT = 84.0

    private const val LAT_BANDS = "CDEFGHJKLMNPQRSTUVWX"
    private const val COL_LETTERS_SET0 = "ABCDEFGH"
    private const val COL_LETTERS_SET1 = "JKLMNPQR"
    private const val COL_LETTERS_SET2 = "STUVWXYZ"
    private const val ROW_LETTERS = "ABCDEFGHJKLMNPQRSTUV"

    private val UTM_PATTERN = Regex(
        """^\s*(\d{1,2})\s*([C-HJ-NP-Xc-hj-np-x])\s+(\d+(?:\.\d+)?)\s*[Ee]?\s+(\d+(?:\.\d+)?)\s*[Nn]?\s*$""",
    )
    private val MGRS_PATTERN = Regex(
        """^\s*(\d{1,2})\s*([C-HJ-NP-Xc-hj-np-x])\s*([A-HJ-NP-Za-hj-np-z]{2})\s*(\d{2,10})\s*$""",
    )
    private val MGRS_SPACED_PATTERN = Regex(
        """^\s*(\d{1,2})\s*([C-HJ-NP-Xc-hj-np-x])\s*([A-HJ-NP-Za-hj-np-z]{2})\s+(\d{1,5})\s+(\d{1,5})\s*$""",
    )

    /**
     * Converts WGS84 `(lat, lon)` to [UtmCoordinate], or `null` if out of UTM latitude
     * bounds (`[-80°, 84°]`) or non-finite.
     */
    fun latLonToUtm(lat: Double, lon: Double): UtmCoordinate? {
        if (!lat.isFinite() || !lon.isFinite()) return null
        if (lat < MIN_UTM_LAT || lat > MAX_UTM_LAT) return null

        val normLon = normalizeLongitude(lon)
        val zone = computeUtmZone(lat, normLon)
        val band = latitudeBand(lat) ?: return null
        val centralMeridianRad = Math.toRadians(((zone - 1) * 6 - 180 + 3).toDouble())

        val latRad = Math.toRadians(lat)
        val lonRad = Math.toRadians(normLon)
        val sinLat = sin(latRad)
        val cosLat = cos(latRad)
        val tanLat = tan(latRad)

        val n = WGS84_A / sqrt(1.0 - WGS84_E2 * sinLat * sinLat)
        val t = tanLat * tanLat
        val c = WGS84_EP2 * cosLat * cosLat
        val a = cosLat * (lonRad - centralMeridianRad)
        val m = meridionalArc(latRad)

        val easting = FALSE_EASTING + K0 * n * (
            a +
                (1.0 - t + c) * a.pow(3) / 6.0 +
                (5.0 - 18.0 * t + t * t + 72.0 * c - 58.0 * WGS84_EP2) * a.pow(5) / 120.0
            )

        var northing = K0 * (
            m + n * tanLat * (
                a * a / 2.0 +
                    (5.0 - t + 9.0 * c + 4.0 * c * c) * a.pow(4) / 24.0 +
                    (61.0 - 58.0 * t + t * t + 600.0 * c - 330.0 * WGS84_EP2) * a.pow(6) / 720.0
                )
            )

        val hemisphere = if (lat < 0.0) 'S' else 'N'
        if (lat < 0.0) {
            northing += FALSE_NORTHING_SOUTH
        }

        return UtmCoordinate(
            zone = zone,
            band = band,
            hemisphere = hemisphere,
            easting = easting,
            northing = northing,
        )
    }

    /** Converts a WGS84 [UtmCoordinate] back to `(lat, lon)`, or `null` if invalid. */
    fun utmToLatLon(utm: UtmCoordinate): Pair<Double, Double>? {
        if (utm.zone !in 1..60) return null
        if (!utm.easting.isFinite() || !utm.northing.isFinite()) return null
        if (utm.easting !in 100_000.0..900_000.0) return null
        if (utm.northing < 0.0 || utm.northing > 10_000_000.0) return null

        val isSouth = utm.hemisphere.uppercaseChar() == 'S' ||
            (utm.hemisphere.uppercaseChar() != 'N' && utm.band.uppercaseChar() < 'N')
        val x = utm.easting - FALSE_EASTING
        val y = if (isSouth) utm.northing - FALSE_NORTHING_SOUTH else utm.northing

        val e1 = (1.0 - sqrt(1.0 - WGS84_E2)) / (1.0 + sqrt(1.0 - WGS84_E2))
        val m = y / K0
        val mu = m / (WGS84_A * (1.0 - WGS84_E2 / 4.0 - 3.0 * WGS84_E4 / 64.0 - 5.0 * WGS84_E6 / 256.0))

        val phi1 = mu +
            (3.0 * e1 / 2.0 - 27.0 * e1.pow(3) / 32.0) * sin(2.0 * mu) +
            (21.0 * e1 * e1 / 16.0 - 55.0 * e1.pow(4) / 32.0) * sin(4.0 * mu) +
            (151.0 * e1.pow(3) / 96.0) * sin(6.0 * mu) +
            (1097.0 * e1.pow(4) / 512.0) * sin(8.0 * mu)

        val sinPhi = sin(phi1)
        val cosPhi = cos(phi1)
        val tanPhi = tan(phi1)

        val n1 = WGS84_A / sqrt(1.0 - WGS84_E2 * sinPhi * sinPhi)
        val t1 = tanPhi * tanPhi
        val c1 = WGS84_EP2 * cosPhi * cosPhi
        val r1 = WGS84_A * (1.0 - WGS84_E2) / (1.0 - WGS84_E2 * sinPhi * sinPhi).pow(1.5)
        val d = x / (n1 * K0)

        val latRad = phi1 - (n1 * tanPhi / r1) * (
            d * d / 2.0 -
                (5.0 + 3.0 * t1 + 10.0 * c1 - 4.0 * c1 * c1 - 9.0 * WGS84_EP2) * d.pow(4) / 24.0 +
                (61.0 + 90.0 * t1 + 298.0 * c1 + 45.0 * t1 * t1 - 252.0 * WGS84_EP2 - 3.0 * c1 * c1) * d.pow(6) / 720.0
            )

        val centralMeridianRad = Math.toRadians(((utm.zone - 1) * 6 - 180 + 3).toDouble())
        val lonRad = centralMeridianRad + (
            d -
                (1.0 + 2.0 * t1 + c1) * d.pow(3) / 6.0 +
                (5.0 - 2.0 * c1 + 28.0 * t1 - 3.0 * c1 * c1 + 8.0 * WGS84_EP2 + 24.0 * t1 * t1) * d.pow(5) / 120.0
            ) / cosPhi

        val lat = Math.toDegrees(latRad)
        val lon = normalizeLongitude(Math.toDegrees(lonRad))
        if (!lat.isFinite() || !lon.isFinite() || lat !in -90.0..90.0) return null
        return lat to lon
    }

    /**
     * Formats WGS84 `(lat, lon)` as an MGRS string (e.g., `51PTS 89779 05870`).
     * [precision] is digits per axis (`1..5`, where `5` is 1m precision).
     * Returns `null` outside `[-80°, 84°]`.
     */
    fun latLonToMgrs(lat: Double, lon: Double, precision: Int = 5): String? {
        val digits = precision.coerceIn(1, 5)
        val utm = latLonToUtm(lat, lon) ?: return null

        val eastingInt = floor(utm.easting).toLong()
        val northingInt = floor(utm.northing).toLong()

        val colIndex = ((eastingInt / 100_000L).toInt()) - 1
        val colSet = columnLettersForZone(utm.zone)
        if (colIndex !in colSet.indices) return null
        val colLetter = colSet[colIndex]

        val rowOffset = if (utm.zone % 2 == 0) 5 else 0
        val rowIndex = ((((northingInt / 100_000L).toInt()) + rowOffset) % ROW_LETTERS.length + ROW_LETTERS.length) %
            ROW_LETTERS.length
        val rowLetter = ROW_LETTERS[rowIndex]

        val remEast = ((eastingInt % 100_000L) + 100_000L) % 100_000L
        val remNorth = ((northingInt % 100_000L) + 100_000L) % 100_000L
        val divisor = 10.0.pow(5 - digits).toLong()

        val eastStr = (remEast / divisor).toString().padStart(digits, '0')
        val northStr = (remNorth / divisor).toString().padStart(digits, '0')
        return "${utm.zone}${utm.band}${colLetter}${rowLetter} $eastStr $northStr"
    }

    /** Parses an MGRS string (spaced or compact) into WGS84 `(lat, lon)`, or `null` if invalid. */
    fun mgrsToLatLon(raw: String): Pair<Double, Double>? {
        val spacedMatch = MGRS_SPACED_PATTERN.matchEntire(raw)
        val zoneStr: String
        val bandChar: Char
        val gridPair: String
        val eastDigits: String
        val northDigits: String

        if (spacedMatch != null) {
            zoneStr = spacedMatch.groupValues[1]
            bandChar = spacedMatch.groupValues[2].first().uppercaseChar()
            gridPair = spacedMatch.groupValues[3].uppercase(Locale.US)
            eastDigits = spacedMatch.groupValues[4]
            northDigits = spacedMatch.groupValues[5]
            if (eastDigits.length != northDigits.length) return null
        } else {
            val match = MGRS_PATTERN.matchEntire(raw) ?: return null
            zoneStr = match.groupValues[1]
            bandChar = match.groupValues[2].first().uppercaseChar()
            gridPair = match.groupValues[3].uppercase(Locale.US)
            val numeric = match.groupValues[4]
            if (numeric.length % 2 != 0) return null
            val half = numeric.length / 2
            eastDigits = numeric.substring(0, half)
            northDigits = numeric.substring(half)
        }

        val zone = zoneStr.toIntOrNull()?.takeIf { it in 1..60 } ?: return null
        if (bandChar !in LAT_BANDS) return null

        val colSet = columnLettersForZone(zone)
        val colIdx = colSet.indexOf(gridPair[0])
        if (colIdx < 0) return null

        val rowRawIdx = ROW_LETTERS.indexOf(gridPair[1])
        if (rowRawIdx < 0) return null

        val scale = 10.0.pow(5 - eastDigits.length)
        val easting = (colIdx + 1) * GRID_SQUARE_M + eastDigits.toLong() * scale
        val remNorthing = northDigits.toLong() * scale

        val rowOffset = if (zone % 2 == 0) 5 else 0
        val rowInCycle = ((rowRawIdx - rowOffset) % ROW_LETTERS.length + ROW_LETTERS.length) % ROW_LETTERS.length
        val baseNorthing = rowInCycle * GRID_SQUARE_M + remNorthing

        val bandMinLat = latitudeBandMinLat(bandChar) ?: return null
        val centralLon = ((zone - 1) * 6 - 180 + 3).toDouble()
        val refUtm = latLonToUtm(bandMinLat, centralLon) ?: return null
        val minBandNorthing = if (bandChar < 'N' && refUtm.hemisphere == 'N') {
            0.0
        } else {
            refUtm.northing
        }

        var northing = baseNorthing
        while (northing < minBandNorthing - GRID_SQUARE_M) {
            northing += ROW_CYCLE_M
        }

        val hemisphere = if (bandChar < 'N') 'S' else 'N'
        if (hemisphere == 'N' && bandChar == 'N' && northing >= ROW_CYCLE_M) {
            // Equatorial band N starts near 0m N.
            northing = baseNorthing
        }

        return utmToLatLon(
            UtmCoordinate(
                zone = zone,
                band = bandChar,
                hemisphere = hemisphere,
                easting = easting,
                northing = northing,
            ),
        )
    }

    /** Parses a UTM coordinate string (e.g. `51P 289779E 1605870N`) into WGS84 `(lat, lon)`. */
    fun parseUtm(raw: String): Pair<Double, Double>? {
        val match = UTM_PATTERN.matchEntire(raw) ?: return null
        val zone = match.groupValues[1].toIntOrNull()?.takeIf { it in 1..60 } ?: return null
        val band = match.groupValues[2].first().uppercaseChar()
        if (band !in LAT_BANDS) return null
        val easting = match.groupValues[3].toDoubleOrNull() ?: return null
        val northing = match.groupValues[4].toDoubleOrNull() ?: return null
        val hemisphere = if (band < 'N') 'S' else 'N'
        return utmToLatLon(UtmCoordinate(zone, band, hemisphere, easting, northing))
    }

    private fun computeUtmZone(lat: Double, lon: Double): Int {
        // Norway exception (zone 32V).
        if (lat >= 56.0 && lat < 64.0 && lon >= 3.0 && lon < 12.0) return 32
        // Svalbard exception (zones 31X, 33X, 35X, 37X).
        if (lat >= 72.0 && lat <= 84.0 && lon >= 0.0 && lon < 42.0) {
            return when {
                lon < 9.0 -> 31
                lon < 21.0 -> 33
                lon < 33.0 -> 35
                else -> 37
            }
        }
        val raw = floor((lon + 180.0) / 6.0).toInt() + 1
        return raw.coerceIn(1, 60)
    }

    private fun latitudeBand(lat: Double): Char? {
        if (lat < MIN_UTM_LAT || lat > MAX_UTM_LAT) return null
        if (lat >= 72.0) return 'X'
        val index = floor((lat + 80.0) / 8.0).toInt().coerceIn(0, LAT_BANDS.lastIndex)
        return LAT_BANDS[index]
    }

    private fun latitudeBandMinLat(band: Char): Double? {
        val idx = LAT_BANDS.indexOf(band.uppercaseChar())
        if (idx < 0) return null
        return -80.0 + idx * 8.0
    }

    private fun columnLettersForZone(zone: Int): String = when ((zone - 1) % 3) {
        0 -> COL_LETTERS_SET0
        1 -> COL_LETTERS_SET1
        else -> COL_LETTERS_SET2
    }

    private fun meridionalArc(latRad: Double): Double = WGS84_A * (
        (1.0 - WGS84_E2 / 4.0 - 3.0 * WGS84_E4 / 64.0 - 5.0 * WGS84_E6 / 256.0) * latRad -
            (3.0 * WGS84_E2 / 8.0 + 3.0 * WGS84_E4 / 32.0 + 45.0 * WGS84_E6 / 1024.0) * sin(2.0 * latRad) +
            (15.0 * WGS84_E4 / 256.0 + 45.0 * WGS84_E6 / 1024.0) * sin(4.0 * latRad) -
            (35.0 * WGS84_E6 / 3072.0) * sin(6.0 * latRad)
        )

    private fun normalizeLongitude(lon: Double): Double {
        var normalized = ((lon + 180.0) % 360.0 + 360.0) % 360.0 - 180.0
        if (abs(lon - 180.0) < 1e-12) normalized = 180.0
        return normalized
    }
}
