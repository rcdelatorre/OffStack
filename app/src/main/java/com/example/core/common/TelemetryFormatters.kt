package com.example.core.common

import com.example.core.domain.model.CoordinateFormat
import com.example.core.domain.util.CoordinateConverter
import com.example.core.domain.util.MgrsUtmConverter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

/**
 * Pure formatting helpers for field telemetry values, timestamps, byte sizes,
 * and durations so UI composables stay free of formatting math.
 */
object TelemetryFormatters {

    private const val METERS_TO_FEET = 3.28084f
    private const val BYTES_IN_KB = 1024L
    private const val BYTES_IN_MB = 1024L * 1024L
    private const val BYTES_IN_GB = 1024L * 1024L * 1024L

    /** Formats an elevation measurement in meters or feet based on unit preference. */
    fun formatElevation(meters: Float?, metric: Boolean): String {
        if (meters == null || !meters.isFinite()) return "--"

        val value = if (metric) meters else meters * METERS_TO_FEET
        return String.format(Locale.US, "%.1f", value)
    }

    /** Formats a temperature value in Celsius or Fahrenheit. */
    fun formatTemperature(celsius: Float?, metric: Boolean): String {
        if (celsius == null || !celsius.isFinite()) return "--"

        val value = if (metric) celsius else (celsius * 9f / 5f) + 32f
        return String.format(Locale.US, "%.1f°", value)
    }

    /** Formats magnetic flux density in microteslas. */
    fun formatEmf(microTeslas: Float?): String {
        if (microTeslas == null || !microTeslas.isFinite()) return "--"

        return String.format(Locale.US, "%.0f", abs(microTeslas))
    }

    /** Formats illuminance in lux, condensing values >= 1,000 into compact "k" form. */
    fun formatLux(lux: Float?): String {
        if (lux == null || !lux.isFinite()) return "--"

        return if (lux >= 1000f) {
            String.format(Locale.US, "%.1fk", lux / 1000f)
        } else {
            String.format(Locale.US, "%.0f", lux)
        }
    }

    /** Formats angular inclination (pitch/roll) to one decimal place. */
    fun formatAngle(degrees: Float): String {
        return String.format(Locale.US, "%.1f°", degrees)
    }

    /** Formats a barometric pressure reading in hectopascals. */
    fun formatPressure(hpa: Float): String {
        return String.format(Locale.US, "%.1f", hpa)
    }

    /** Formats elapsed recording duration as HH:MM:SS. */
    fun formatDuration(totalMillis: Long): String {
        val totalSeconds = (totalMillis / 1000L).coerceAtLeast(0L)
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L

        return String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds)
    }

    /** Formats byte counts into a compact human-readable string. */
    fun formatBytes(bytes: Long): String {
        val safeBytes = bytes.coerceAtLeast(0L)
        return when {
            safeBytes >= BYTES_IN_GB -> String.format(Locale.US, "%.2f GB", safeBytes.toDouble() / BYTES_IN_GB)
            safeBytes >= BYTES_IN_MB -> String.format(Locale.US, "%.1f MB", safeBytes.toDouble() / BYTES_IN_MB)
            safeBytes >= BYTES_IN_KB -> String.format(Locale.US, "%.0f KB", safeBytes.toDouble() / BYTES_IN_KB)
            else -> "$safeBytes B"
        }
    }

    /** Formats an epoch timestamp into 24-hour clock time (HH:mm). */
    fun formatClockTime(epochMillis: Long): String {
        val formatter = SimpleDateFormat("HH:mm", Locale.US)
        return formatter.format(Date(epochMillis))
    }

    /** Formats an epoch timestamp into compact date + time for logbooks. */
    fun formatLogTimestamp(epochMillis: Long): String {
        val formatter = SimpleDateFormat("MMM d • HH:mm:ss", Locale.US)
        return formatter.format(Date(epochMillis))
    }

    /** Formats decimal latitude/longitude with cardinal hemisphere suffix. */
    fun formatCoordPair(latitude: Double, longitude: Double): String {
        val latDir = if (latitude >= 0) "N" else "S"
        val lonDir = if (longitude >= 0) "E" else "W"

        return String.format(
            Locale.US,
            "%.5f° %s, %.5f° %s",
            abs(latitude),
            latDir,
            abs(longitude),
            lonDir,
        )
    }

    /** Formats coordinates in the chosen [CoordinateFormat], falling back to DD outside UTM/MGRS polar bounds. */
    fun formatCoordinates(
        latitude: Double,
        longitude: Double,
        format: CoordinateFormat,
    ): String = when (format) {
        CoordinateFormat.DD -> formatCoordPair(latitude, longitude)
        CoordinateFormat.DMS -> "${CoordinateConverter.decimalToDms(latitude, true)}, ${CoordinateConverter.decimalToDms(longitude, false)}"
        CoordinateFormat.UTM -> MgrsUtmConverter.latLonToUtm(latitude, longitude)?.format()
            ?: formatCoordPair(latitude, longitude)
        CoordinateFormat.MGRS -> MgrsUtmConverter.latLonToMgrs(latitude, longitude)
            ?: formatCoordPair(latitude, longitude)
    }
}
