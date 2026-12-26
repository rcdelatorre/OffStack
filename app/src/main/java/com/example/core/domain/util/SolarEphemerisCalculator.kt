package com.example.core.domain.util

import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.tan

/** High-level illumination regime for a calendar day at a given latitude. */
enum class SolarDayState {
    NORMAL,
    POLAR_DAY,
    POLAR_NIGHT,
}

/**
 * Offline solar ephemeris snapshot for a single local calendar date.
 * All minute-of-day fields are in the requested [timeZoneId] (0..1439, or null
 * when the sun does not cross that zenith threshold during the day).
 */
data class SolarEphemeris(
    val dayState: SolarDayState,
    val sunriseMinutes: Int?,
    val sunsetMinutes: Int?,
    val civilDawnMinutes: Int?,
    val civilDuskMinutes: Int?,
    val solarNoonMinutes: Int,
    val daylightMinutes: Int,
    val timeZoneId: String,
) {
    val isTwilightContinuous: Boolean
        get() = dayState == SolarDayState.NORMAL && (civilDawnMinutes == null || civilDuskMinutes == null)
}

/**
 * Pure-Kotlin offline NOAA General Solar Position calculator computing sunrise,
 * sunset (zenith 90.833° with atmospheric refraction), civil twilight (96°),
 * solar noon, and total daylight duration with zero network dependencies.
 */
object SolarEphemerisCalculator {

    private const val ZENITH_SUNRISE_DEG = 90.833
    private const val ZENITH_CIVIL_TWILIGHT_DEG = 96.0

    /**
     * Computes solar ephemeris for [latitude], [longitude], and the local calendar
     * date containing [epochMillis] in [timeZone].
     */
    fun calculate(
        latitude: Double,
        longitude: Double,
        epochMillis: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault(),
    ): SolarEphemeris? {
        if (!latitude.isFinite() || !longitude.isFinite()) return null
        val safeLat = latitude.coerceIn(-89.9, 89.9)
        val safeLon = ((longitude + 180.0) % 360.0 + 360.0) % 360.0 - 180.0

        val cal = Calendar.getInstance(timeZone).apply { timeInMillis = epochMillis }
        val dayOfYear = cal.get(Calendar.DAY_OF_YEAR)
        val year = cal.get(Calendar.YEAR)
        val daysInYear = if (isLeapYear(year)) 366.0 else 365.0
        val tzOffsetMinutes = timeZone.getOffset(epochMillis) / 60_000.0

        // Fractional year (radians) at local solar noon
        val gamma = (2.0 * PI / daysInYear) * (dayOfYear - 1)
        val eqTime = 229.18 * (
            0.000075 +
                0.001868 * cos(gamma) -
                0.032077 * sin(gamma) -
                0.014615 * cos(2.0 * gamma) -
                0.040849 * sin(2.0 * gamma)
            )
        val declRad = 0.006918 -
            0.399912 * cos(gamma) +
            0.070257 * sin(gamma) -
            0.006758 * cos(2.0 * gamma) +
            0.000907 * sin(2.0 * gamma) -
            0.002697 * cos(3.0 * gamma) +
            0.00148 * sin(3.0 * gamma)

        val solarNoonUtcMin = 720.0 - 4.0 * safeLon - eqTime
        val solarNoonLocal = wrapMinutes(solarNoonUtcMin + tzOffsetMinutes)

        val cosHourAngleRise = cosHourAngle(safeLat, declRad, ZENITH_SUNRISE_DEG)
        val cosHourAngleCivil = cosHourAngle(safeLat, declRad, ZENITH_CIVIL_TWILIGHT_DEG)

        val (dayState, sunriseMin, sunsetMin, daylightMin) = when {
            cosHourAngleRise < -1.0 -> Quad(SolarDayState.POLAR_DAY, null, null, 1440)
            cosHourAngleRise > 1.0 -> Quad(SolarDayState.POLAR_NIGHT, null, null, 0)
            else -> {
                val haDeg = Math.toDegrees(acos(cosHourAngleRise.coerceIn(-1.0, 1.0)))
                val riseUtc = 720.0 - 4.0 * (safeLon + haDeg) - eqTime
                val setUtc = 720.0 - 4.0 * (safeLon - haDeg) - eqTime
                val riseLocal = wrapMinutes(riseUtc + tzOffsetMinutes)
                val setLocal = wrapMinutes(setUtc + tzOffsetMinutes)
                val daylight = (haDeg * 8.0).toInt().coerceIn(0, 1440)
                Quad(SolarDayState.NORMAL, riseLocal, setLocal, daylight)
            }
        }

        val (dawnMin, duskMin) = when {
            cosHourAngleCivil < -1.0 || cosHourAngleCivil > 1.0 -> null to null
            else -> {
                val haDeg = Math.toDegrees(acos(cosHourAngleCivil.coerceIn(-1.0, 1.0)))
                val dawnUtc = 720.0 - 4.0 * (safeLon + haDeg) - eqTime
                val duskUtc = 720.0 - 4.0 * (safeLon - haDeg) - eqTime
                wrapMinutes(dawnUtc + tzOffsetMinutes) to wrapMinutes(duskUtc + tzOffsetMinutes)
            }
        }

        return SolarEphemeris(
            dayState = dayState,
            sunriseMinutes = sunriseMin,
            sunsetMinutes = sunsetMin,
            civilDawnMinutes = dawnMin,
            civilDuskMinutes = duskMin,
            solarNoonMinutes = solarNoonLocal,
            daylightMinutes = daylightMin,
            timeZoneId = timeZone.id,
        )
    }

    /** Formats minutes since midnight (`0..1439`) as `HH:mm`, or `"--:--"` if absent. */
    fun formatClockMinutes(minutes: Int?): String {
        if (minutes == null) return "--:--"
        val wrapped = ((minutes % 1440) + 1440) % 1440
        val h = wrapped / 60
        val m = wrapped % 60
        return String.format(Locale.US, "%02d:%02d", h, m)
    }

    /** Formats total daylight duration as `Xh YYm`. */
    fun formatDaylightDuration(minutes: Int): String {
        val safe = minutes.coerceIn(0, 1440)
        val h = safe / 60
        val m = safe % 60
        return String.format(Locale.US, "%dh %02dm", h, m)
    }

    private fun cosHourAngle(latitudeDeg: Double, declRad: Double, zenithDeg: Double): Double {
        val latRad = Math.toRadians(latitudeDeg)
        val zenRad = Math.toRadians(zenithDeg)
        return (cos(zenRad) / (cos(latRad) * cos(declRad))) - (tan(latRad) * tan(declRad))
    }

    private fun wrapMinutes(minutes: Double): Int {
        val rounded = floor(minutes + 0.5).toInt()
        return ((rounded % 1440) + 1440) % 1440
    }

    private fun isLeapYear(year: Int): Boolean {
        return (year % 4 == 0 && year % 100 != 0) || (year % 400 == 0)
    }

    private data class Quad(
        val state: SolarDayState,
        val sunrise: Int?,
        val sunset: Int?,
        val daylight: Int,
    )
}
