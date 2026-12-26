package com.example.ui.map

import com.example.core.domain.util.CoordinateConverter
import java.util.Locale

internal fun formatDistance(meters: Double, useMetric: Boolean): String {
    return if (useMetric) {
        if (meters >= 1000.0) String.format(Locale.US, "%.2f km", meters / 1000.0)
        else String.format(Locale.US, "%.0f m", meters)
    } else {
        val ft = CoordinateConverter.metersToFeet(meters)
        if (ft >= 5280.0) String.format(Locale.US, "%.2f mi", ft / 5280.0)
        else String.format(Locale.US, "%.0f ft", ft)
    }
}

internal fun formatAltitude(meters: Double, useMetric: Boolean): String {
    return if (useMetric) {
        String.format(Locale.US, "%.0f m", meters)
    } else {
        String.format(Locale.US, "%.0f ft", CoordinateConverter.metersToFeet(meters))
    }
}

internal fun formatSpeed(mps: Double, useMetric: Boolean): String {
    return if (useMetric) {
        String.format(Locale.US, "%.1f km/h", mps * 3.6)
    } else {
        String.format(Locale.US, "%.1f mph", mps * 2.23694)
    }
}

internal fun formatDuration(millis: Long): String {
    val totalSec = (millis / 1000L).coerceAtLeast(0L)
    val hrs = totalSec / 3600L
    val mins = (totalSec % 3600L) / 60L
    val secs = totalSec % 60L
    return if (hrs > 0L) {
        String.format(Locale.US, "%dh %02dm", hrs, mins)
    } else {
        String.format(Locale.US, "%02dm %02ds", mins, secs)
    }
}

internal fun formatBytes(bytes: Long): String {
    return when {
        bytes >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
        bytes >= 1024L -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
        else -> "$bytes B"
    }
}
