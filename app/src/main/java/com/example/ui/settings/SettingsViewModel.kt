package com.example.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.data.preferences.OffStackPreferences
import com.example.core.data.repository.FieldDataRepository
import com.example.core.domain.model.AppPreferences
import com.example.core.domain.model.CoordinateFormat
import com.example.core.domain.model.HardwareSensorInfo
import com.example.core.domain.model.StorageSummary
import com.example.core.domain.model.ThemeContrastMode
import com.example.core.hardware.SensorTelemetrySource
import com.example.core.hardware.StorageInspector
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Immutable UI state for the App Preferences bottom sheet. */
data class SettingsUiState(
    val preferences: AppPreferences = AppPreferences(),
    val storageSummary: StorageSummary = StorageSummary(0L, 0L, 0L, 0L, 0, 0),
    val hardwareInventory: List<HardwareSensorInfo> = emptyList(),
    val showHardwareDialog: Boolean = false,
)

/**
 * Manages theme contrast selection, real local storage audits, and onboard
 * hardware sensor inventory inspection.
 */
class SettingsViewModel(
    private val preferences: OffStackPreferences,
    private val repository: FieldDataRepository,
    private val storageInspector: StorageInspector,
    private val sensorSource: SensorTelemetrySource,
) : ViewModel() {

    private val localState = MutableStateFlow(LocalSettingsState())

    private data class LocalSettingsState(
        val storageSummary: StorageSummary = StorageSummary(0L, 0L, 0L, 0L, 0, 0),
        val hardwareInventory: List<HardwareSensorInfo> = emptyList(),
        val showHardwareDialog: Boolean = false,
    )

    val uiState: StateFlow<SettingsUiState> = combine(
        preferences.preferencesFlow,
        repository.observeRecordingCount(),
        repository.observeSensorLogCount(),
        localState,
    ) { prefs, recordingCount, logCount, local ->
        SettingsUiState(
            preferences = prefs,
            storageSummary = local.storageSummary.copy(
                recordingCount = recordingCount,
                logCount = logCount,
            ),
            hardwareInventory = local.hardwareInventory,
            showHardwareDialog = local.showHardwareDialog,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = SettingsUiState(),
    )

    fun refreshDiagnostics() {
        viewModelScope.launch {
            val current = uiState.value.storageSummary
            val summary = storageInspector.computeStorageSummary(
                recordingCount = current.recordingCount,
                logCount = current.logCount,
            )
            val inventory = sensorSource.getHardwareInventory()
            localState.update {
                it.copy(storageSummary = summary, hardwareInventory = inventory)
            }
        }
    }

    fun setThemeContrast(mode: ThemeContrastMode) {
        viewModelScope.launch { preferences.setThemeContrast(mode) }
    }

    fun setGpsOnlyMode(enabled: Boolean) {
        viewModelScope.launch { preferences.setGpsOnlyMode(enabled) }
    }

    fun setCoordinateFormat(format: CoordinateFormat) {
        viewModelScope.launch { preferences.setCoordinateFormat(format) }
    }

    fun clearLogs() {
        viewModelScope.launch {
            repository.clearSensorLogs()
            refreshDiagnostics()
        }
    }

    fun setHardwareDialogVisible(visible: Boolean) {
        if (visible && localState.value.hardwareInventory.isEmpty()) {
            refreshDiagnostics()
        }
        localState.update { it.copy(showHardwareDialog = visible) }
    }
}
