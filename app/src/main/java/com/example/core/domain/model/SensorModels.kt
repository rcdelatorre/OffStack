package com.example.core.domain.model

/**
 * Snapshot of all environmental and attitude telemetry exposed to the Sensors
 * dashboard. Nullable fields explicitly represent unavailable hardware rather
 * than synthesized fallback numbers.
 */
data class SensorTelemetry(
    val elevationMeters: Float? = null,
    val elevationSource: ElevationSource = ElevationSource.UNAVAILABLE,
    val pressureHpa: Float? = null,
    val temperatureCelsius: Float? = null,
    val temperatureSource: TemperatureSource = TemperatureSource.UNAVAILABLE,
    val magneticFieldUt: Float? = null,
    val peakMagneticFieldUt: Float = 0f,
    val illuminanceLux: Float? = null,
    val pitchDegrees: Float = 0f,
    val rollDegrees: Float = 0f,
    val azimuthDegrees: Float = 0f,
    val hasBarometer: Boolean = false,
    val hasAmbientTemp: Boolean = false,
    val hasMagnetometer: Boolean = false,
    val hasLightSensor: Boolean = false,
    val hasAttitudeSensor: Boolean = false,
    val updatedAtMillis: Long = System.currentTimeMillis(),
)

/** Describes which physical source produced the current elevation value. */
enum class ElevationSource {
    BAROMETER,
    GNSS,
    UNAVAILABLE,
}

/** Describes whether temperature comes from an ambient probe or battery sensor. */
enum class TemperatureSource {
    AMBIENT_SENSOR,
    BATTERY_THERMAL,
    UNAVAILABLE,
}

/** Persisted telemetry log entry written to Room. */
data class SensorLogEntry(
    val id: Long = 0L,
    val timestampMillis: Long,
    val elevationMeters: Float?,
    val pressureHpa: Float?,
    val temperatureCelsius: Float?,
    val magneticFieldUt: Float?,
    val illuminanceLux: Float?,
    val pitchDegrees: Float,
    val rollDegrees: Float,
)

/** Hardware sensor metadata surfaced inside the Settings hardware inventory. */
data class HardwareSensorInfo(
    val name: String,
    val vendor: String,
    val typeLabel: String,
    val maxRange: Float,
    val resolution: Float,
    val powerMa: Float,
)
