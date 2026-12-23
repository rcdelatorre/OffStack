package com.example.ui.sensors

import android.hardware.SensorManager
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.common.AppResult
import com.example.core.data.preferences.OffStackPreferences
import com.example.core.data.repository.FieldDataRepository
import com.example.core.domain.model.ElevationSource
import com.example.core.domain.model.SensorLogEntry
import com.example.core.domain.model.SensorTelemetry
import com.example.core.domain.util.MagneticDeclinationHelper
import com.example.core.hardware.LocationSource
import com.example.core.hardware.SensorTelemetrySource
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Rolling trend histories (capped at 24 samples) rendered as sparklines. */
data class TelemetryHistory(
    val elevation: List<Float> = emptyList(),
    val temperature: List<Float> = emptyList(),
    val emf: List<Float> = emptyList(),
    val illuminance: List<Float> = emptyList(),
)

/** Immutable UI state rendered by [SensorsScreen]. */
data class SensorsUiState(
    val telemetry: SensorTelemetry = SensorTelemetry(),
    val history: TelemetryHistory = TelemetryHistory(),
    val qnhPressureHpa: Float = OffStackPreferences.STANDARD_QNH_HPA,
    val useMetricUnits: Boolean = true,
    val autoSaveEnabled: Boolean = false,
    val pitchTareOffset: Float = 0f,
    val rollTareOffset: Float = 0f,
    val peakEmfUt: Float = 0f,
    val useTrueNorth: Boolean = false,
    val declinationDegrees: Float? = null,
    val showQnhDialog: Boolean = false,
    val lastSnapshotFeedback: String? = null,
) {
    val calibratedPitch: Float get() = telemetry.pitchDegrees - pitchTareOffset
    val calibratedRoll: Float get() = telemetry.rollDegrees - rollTareOffset
    val isTared: Boolean get() = pitchTareOffset != 0f || rollTareOffset != 0f
    val displayHeadingDegrees: Float
        get() = MagneticDeclinationHelper.resolveHeading(
            magneticHeadingDeg = telemetry.azimuthDegrees,
            useTrueNorth = useTrueNorth,
            declinationDeg = declinationDegrees,
        )
    val isTrueNorthActive: Boolean
        get() = useTrueNorth && declinationDegrees != null
}

/**
 * Coordinates real hardware telemetry from [SensorTelemetrySource], QNH sea-level
 * barometric calibration, rolling sparkline histories, optional GNSS altitude
 * fallback, inclinometer tare calibration, and Room snapshot logging.
 */
class SensorsViewModel(
    sensorSource: SensorTelemetrySource,
    locationSource: LocationSource,
    private val preferences: OffStackPreferences,
    private val repository: FieldDataRepository,
) : ViewModel() {

    private val localState = MutableStateFlow(LocalCalibrationState())

    private data class LocalCalibrationState(
        val pitchTare: Float = 0f,
        val rollTare: Float = 0f,
        val gnssAltitudeFallback: Float? = null,
        val declinationDegrees: Float? = null,
        val snapshotFeedback: String? = null,
        val peakEmf: Float = 0f,
        val showQnhDialog: Boolean = false,
        val history: TelemetryHistory = TelemetryHistory(),
        val lastHistoryPushMs: Long = 0L,
    )

    val uiState: StateFlow<SensorsUiState> = combine(
        sensorSource.observeTelemetry(),
        preferences.preferencesFlow,
        localState,
    ) { rawTelemetry, prefs, calibration ->
        // Recompute barometric elevation using the user's calibrated QNH reference pressure.
        val calibratedBaroAltitude = rawTelemetry.pressureHpa?.let { hpa ->
            SensorManager.getAltitude(prefs.seaLevelPressureHpa, hpa)
        }

        val resolvedElevation = calibratedBaroAltitude ?: calibration.gnssAltitudeFallback
        val resolvedSource = when {
            calibratedBaroAltitude != null -> ElevationSource.BAROMETER
            calibration.gnssAltitudeFallback != null -> ElevationSource.GNSS
            else -> ElevationSource.UNAVAILABLE
        }

        val currentPeak = maxOf(calibration.peakEmf, rawTelemetry.peakMagneticFieldUt)
        val now = System.currentTimeMillis()
        if (currentPeak > calibration.peakEmf || now - calibration.lastHistoryPushMs >= HISTORY_SAMPLE_INTERVAL_MS) {
            localState.update { prev ->
                val shouldSample = now - prev.lastHistoryPushMs >= HISTORY_SAMPLE_INTERVAL_MS
                val nextHistory = if (shouldSample) {
                    TelemetryHistory(
                        elevation = appendSample(prev.history.elevation, resolvedElevation),
                        temperature = appendSample(prev.history.temperature, rawTelemetry.temperatureCelsius),
                        emf = appendSample(prev.history.emf, rawTelemetry.magneticFieldUt),
                        illuminance = appendSample(prev.history.illuminance, rawTelemetry.illuminanceLux),
                    )
                } else {
                    prev.history
                }
                prev.copy(
                    peakEmf = maxOf(prev.peakEmf, rawTelemetry.peakMagneticFieldUt),
                    history = nextHistory,
                    lastHistoryPushMs = if (shouldSample) now else prev.lastHistoryPushMs,
                )
            }
        }

        SensorsUiState(
            telemetry = rawTelemetry.copy(
                elevationMeters = resolvedElevation,
                elevationSource = resolvedSource,
            ),
            history = calibration.history,
            qnhPressureHpa = prefs.seaLevelPressureHpa,
            useMetricUnits = prefs.useMetricUnits,
            autoSaveEnabled = prefs.autoSaveSensorLogs,
            pitchTareOffset = calibration.pitchTare,
            rollTareOffset = calibration.rollTare,
            peakEmfUt = currentPeak,
            useTrueNorth = prefs.useTrueNorth,
            declinationDegrees = calibration.declinationDegrees,
            showQnhDialog = calibration.showQnhDialog,
            lastSnapshotFeedback = calibration.snapshotFeedback,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = SensorsUiState(),
    )

    init {
        viewModelScope.launch {
            @OptIn(ExperimentalCoroutinesApi::class)
            val locationUpdates = preferences.preferencesFlow
                .map { it.gpsOnlyMode }
                .distinctUntilChanged()
                .flatMapLatest { gpsOnly -> locationSource.observeLocation(gpsOnly) }

            locationUpdates.collect { (_, fix) ->
                if (fix != null) {
                    val alt = fix.altitudeMeters?.toFloat()
                    val decl = MagneticDeclinationHelper.computeDeclinationDegrees(
                        latitude = fix.latitude,
                        longitude = fix.longitude,
                        altitudeMeters = fix.altitudeMeters,
                        timeMillis = fix.timestampMillis,
                    )
                    localState.update {
                        it.copy(
                            gnssAltitudeFallback = alt ?: it.gnssAltitudeFallback,
                            declinationDegrees = decl ?: it.declinationDegrees,
                        )
                    }
                }
            }
        }

        // Run periodic snapshot persistence only while Auto-save Sensor Logs is enabled.
        viewModelScope.launch {
            preferences.preferencesFlow
                .map { it.autoSaveSensorLogs }
                .distinctUntilChanged()
                .collectLatest { enabled ->
                    if (!enabled) return@collectLatest
                    while (true) {
                        delay(AUTO_SAVE_INTERVAL_MS)
                        persistSnapshot(uiState.value, showFeedback = false)
                    }
                }
        }
    }

    /** Opens or dismisses the QNH sea-level pressure calibration dialog. */
    fun setQnhDialogVisible(visible: Boolean) {
        localState.update { it.copy(showQnhDialog = visible) }
    }

    /** Persists a validated QNH pressure reference in hPa (clamped to 870..1085). */
    fun updateQnhPressure(hpa: Float) {
        if (!hpa.isFinite()) return
        val clamped = hpa.coerceIn(OffStackPreferences.MIN_QNH_HPA, OffStackPreferences.MAX_QNH_HPA)
        viewModelScope.launch {
            preferences.setSeaLevelPressureHpa(clamped)
            localState.update {
                it.copy(
                    showQnhDialog = false,
                    snapshotFeedback = "Altimeter QNH set to ${String.format(java.util.Locale.US, "%.2f", clamped)} hPa",
                )
            }
        }
    }

    /** Persists user preference to display True North (declination-corrected) vs Magnetic North. */
    fun toggleTrueNorth() {
        val next = !uiState.value.useTrueNorth
        viewModelScope.launch {
            preferences.setUseTrueNorth(next)
        }
    }

    /** Zeroes the Vehicle Level gauge to the device's current physical orientation. */
    fun toggleTareCalibration() {
        val current = uiState.value
        localState.update { state ->
            if (state.pitchTare != 0f || state.rollTare != 0f) {
                state.copy(pitchTare = 0f, rollTare = 0f)
            } else {
                state.copy(
                    pitchTare = current.telemetry.pitchDegrees,
                    rollTare = current.telemetry.rollDegrees,
                )
            }
        }
    }

    /** Writes an immediate telemetry snapshot to the local Room logbook. */
    fun saveManualSnapshot() {
        viewModelScope.launch {
            persistSnapshot(uiState.value, showFeedback = true)
        }
    }

    fun consumeFeedback() {
        localState.update { it.copy(snapshotFeedback = null) }
    }

    private suspend fun persistSnapshot(state: SensorsUiState, showFeedback: Boolean) {
        val t = state.telemetry
        val entry = SensorLogEntry(
            timestampMillis = System.currentTimeMillis(),
            elevationMeters = t.elevationMeters,
            pressureHpa = t.pressureHpa,
            temperatureCelsius = t.temperatureCelsius,
            magneticFieldUt = t.magneticFieldUt,
            illuminanceLux = t.illuminanceLux,
            pitchDegrees = state.calibratedPitch,
            rollDegrees = state.calibratedRoll,
        )

        val result = repository.saveSensorLog(entry)
        if (showFeedback) {
            val message = when (result) {
                is AppResult.Success -> "Snapshot logged locally"
                is AppResult.Error -> result.message
            }
            localState.update { it.copy(snapshotFeedback = message) }
        }
    }

    companion object {
        private const val AUTO_SAVE_INTERVAL_MS = 15_000L
        private const val HISTORY_SAMPLE_INTERVAL_MS = 1_000L
        const val MAX_HISTORY_SAMPLES = 24

        internal fun appendSample(existing: List<Float>, next: Float?): List<Float> {
            if (next == null || !next.isFinite()) return existing
            return (existing + next).takeLast(MAX_HISTORY_SAMPLES)
        }
    }
}
