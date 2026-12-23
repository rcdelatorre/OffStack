package com.example.ui.tools

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.common.AppResult
import com.example.core.data.preferences.OffStackPreferences
import com.example.core.data.repository.FieldDataRepository
import com.example.core.domain.model.AppPreferences
import com.example.core.domain.model.ChecklistCategory
import com.example.core.domain.model.ChecklistItem
import com.example.core.domain.model.NetworkDiagnosticsReport
import com.example.core.domain.model.SensorLogEntry
import com.example.core.domain.util.FieldExportCodec
import com.example.core.domain.util.MorseCodec
import com.example.core.domain.util.OffStackBackupCodec
import com.example.core.hardware.NetworkDiagnosticsSource
import com.example.core.hardware.ToneGeneratorEngine
import com.example.core.hardware.TorchController
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Active modal utility opened from the Tools hub. */
enum class ActiveToolDialog {
    NONE,
    MORSE,
    CONVERTER,
    LOGBOOK,
    NETWORK_DIAG,
    BACKUP_RESTORE,
    SOS_BEACON,
    CHECKLIST,
}

/** Immutable UI state for the Tools hub and its interactive utility dialogs. */
data class ToolsUiState(
    val preferences: AppPreferences = AppPreferences(),
    val activeDialog: ActiveToolDialog = ActiveToolDialog.NONE,
    val sensorLogs: List<SensorLogEntry> = emptyList(),
    val checklistItems: List<ChecklistItem> = emptyList(),
    val isTorchAvailable: Boolean = false,
    val isTransmittingMorse: Boolean = false,
    val morseActivePulse: Boolean = false,
    val isSosBeaconActive: Boolean = false,
    val networkReport: NetworkDiagnosticsReport? = null,
    val isCheckingNetwork: Boolean = false,
)

/**
 * Coordinates field preference switches, LED/audio Morse transmission, the
 * Room sensor logbook, and local network interface diagnostics.
 */
class ToolsViewModel(
    private val preferences: OffStackPreferences,
    private val repository: FieldDataRepository,
    private val torchController: TorchController,
    private val toneEngine: ToneGeneratorEngine,
    private val networkDiagnostics: NetworkDiagnosticsSource,
) : ViewModel() {

    private var morseJob: Job? = null
    private val localState = MutableStateFlow(
        LocalToolsState(isTorchAvailable = torchController.isAvailable),
    )

    private data class LocalToolsState(
        val activeDialog: ActiveToolDialog = ActiveToolDialog.NONE,
        val isTorchAvailable: Boolean = false,
        val isTransmittingMorse: Boolean = false,
        val morseActivePulse: Boolean = false,
        val isSosBeaconActive: Boolean = false,
        val networkReport: NetworkDiagnosticsReport? = null,
        val isCheckingNetwork: Boolean = false,
    )

    val uiState: StateFlow<ToolsUiState> = combine(
        preferences.preferencesFlow,
        repository.observeSensorLogs(),
        repository.observeChecklistItems(),
        localState,
    ) { prefs, logs, checklist, local ->
        ToolsUiState(
            preferences = prefs,
            activeDialog = local.activeDialog,
            sensorLogs = logs,
            checklistItems = checklist,
            isTorchAvailable = local.isTorchAvailable,
            isTransmittingMorse = local.isTransmittingMorse,
            morseActivePulse = local.morseActivePulse,
            isSosBeaconActive = local.isSosBeaconActive,
            networkReport = local.networkReport,
            isCheckingNetwork = local.isCheckingNetwork,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = ToolsUiState(),
    )

    fun setAutoSaveLogs(enabled: Boolean) {
        viewModelScope.launch { preferences.setAutoSaveSensorLogs(enabled) }
    }

    fun setKeepScreenAwake(enabled: Boolean) {
        viewModelScope.launch { preferences.setKeepScreenAwake(enabled) }
    }

    fun setMetricUnits(metric: Boolean) {
        viewModelScope.launch { preferences.setUseMetricUnits(metric) }
    }

    fun setUseTrueNorth(enabled: Boolean) {
        viewModelScope.launch { preferences.setUseTrueNorth(enabled) }
    }

    fun addChecklistItem(title: String, category: ChecklistCategory) {
        val clean = title.trim().take(80)
        if (clean.isEmpty()) return
        viewModelScope.launch {
            repository.saveChecklistItem(
                ChecklistItem(
                    title = clean,
                    category = category,
                    isChecked = false,
                    createdAtMillis = System.currentTimeMillis(),
                ),
            )
        }
    }

    fun toggleChecklistItem(item: ChecklistItem) {
        viewModelScope.launch {
            repository.toggleChecklistItem(item.id, !item.isChecked)
        }
    }

    fun deleteChecklistItem(id: Long) {
        viewModelScope.launch {
            repository.deleteChecklistItem(id)
        }
    }

    fun resetChecklistChecks() {
        viewModelScope.launch {
            repository.resetChecklistChecks()
        }
    }

    fun loadStarterChecklist() {
        val now = System.currentTimeMillis()
        val starters = listOf(
            ChecklistItem(title = "Headlamp + spare cells", category = ChecklistCategory.ESSENTIALS, createdAtMillis = now + 1),
            ChecklistItem(title = "Offline topo map verified", category = ChecklistCategory.NAVIGATION, createdAtMillis = now + 2),
            ChecklistItem(title = "Magnetic baseplate compass", category = ChecklistCategory.NAVIGATION, createdAtMillis = now + 3),
            ChecklistItem(title = "Water filter & 2L bottle", category = ChecklistCategory.WATER_FOOD, createdAtMillis = now + 4),
            ChecklistItem(title = "Emergency bivvy / space blanket", category = ChecklistCategory.SHELTER, createdAtMillis = now + 5),
            ChecklistItem(title = "First-aid & trauma kit", category = ChecklistCategory.MEDICAL, createdAtMillis = now + 6),
            ChecklistItem(title = "Whistle & signal mirror", category = ChecklistCategory.COMMS, createdAtMillis = now + 7),
            ChecklistItem(title = "Power bank + USB cable", category = ChecklistCategory.TOOLS, createdAtMillis = now + 8),
        )
        viewModelScope.launch {
            repository.saveChecklistItems(starters)
        }
    }

    fun openDialog(dialog: ActiveToolDialog) {
        localState.update { it.copy(activeDialog = dialog) }
        if (dialog == ActiveToolDialog.NETWORK_DIAG) {
            runNetworkCheck()
        }
    }

    fun closeDialog() {
        stopMorseTransmission()
        localState.update { it.copy(activeDialog = ActiveToolDialog.NONE) }
    }

    fun transmitMorse(text: String, useTorch: Boolean, useTone: Boolean) {
        stopMorseTransmission()
        val pulses = MorseCodec.toPulseSequence(text)
        if (pulses.isEmpty()) return

        localState.update { it.copy(isTransmittingMorse = true, morseActivePulse = false) }
        morseJob = viewModelScope.launch {
            try {
                for (pulse in pulses) {
                    localState.update { it.copy(morseActivePulse = pulse.isSignalOn) }
                    if (useTorch) torchController.setEnabled(pulse.isSignalOn)
                    if (useTone) {
                        if (pulse.isSignalOn) toneEngine.startTone() else toneEngine.stop()
                    }
                    delay(pulse.durationMillis)
                }
            } finally {
                torchController.setEnabled(false)
                toneEngine.stop()
                localState.update {
                    it.copy(isTransmittingMorse = false, morseActivePulse = false)
                }
            }
        }
    }

    /** Loops continuous Morse SOS pulses across optional torch and tone outputs until stopped. */
    fun startSosBeacon(useTorch: Boolean, useTone: Boolean) {
        stopMorseTransmission()
        val sosPulses = MorseCodec.toPulseSequence("SOS")
        if (sosPulses.isEmpty()) return

        localState.update {
            it.copy(isTransmittingMorse = true, isSosBeaconActive = true, morseActivePulse = false)
        }
        morseJob = viewModelScope.launch {
            try {
                while (true) {
                    for (pulse in sosPulses) {
                        localState.update { it.copy(morseActivePulse = pulse.isSignalOn) }
                        if (useTorch) torchController.setEnabled(pulse.isSignalOn)
                        if (useTone) {
                            if (pulse.isSignalOn) toneEngine.startTone() else toneEngine.stop()
                        }
                        delay(pulse.durationMillis)
                    }
                    localState.update { it.copy(morseActivePulse = false) }
                    torchController.setEnabled(false)
                    toneEngine.stop()
                    delay(1_200L)
                }
            } finally {
                torchController.setEnabled(false)
                toneEngine.stop()
                localState.update {
                    it.copy(isTransmittingMorse = false, isSosBeaconActive = false, morseActivePulse = false)
                }
            }
        }
    }

    fun stopMorseTransmission() {
        morseJob?.cancel()
        morseJob = null
        torchController.setEnabled(false)
        toneEngine.stop()
        localState.update {
            it.copy(isTransmittingMorse = false, isSosBeaconActive = false, morseActivePulse = false)
        }
    }

    fun deleteSensorLog(id: Long) {
        viewModelScope.launch {
            repository.deleteSensorLog(id)
        }
    }

    fun clearSensorLogs() {
        viewModelScope.launch {
            repository.clearSensorLogs()
        }
    }

    /** Serializes current sensor logbook snapshots into RFC 4180 CSV text. */
    fun buildSensorLogsCsv(): String {
        return FieldExportCodec.sensorLogsToCsv(uiState.value.sensorLogs)
    }

    /** Serializes current sensor logbook snapshots into a readable plain-text UTC log with summary stats. */
    fun buildSensorLogsText(): String {
        return FieldExportCodec.sensorLogsToText(
            logs = uiState.value.sensorLogs,
            metricUnits = uiState.value.preferences.useMetricUnits,
        )
    }

    /** Exports the entire local database as plaintext JSON or an AES-256-GCM encrypted archive. */
    suspend fun buildBackupJson(passphrase: String): AppResult<String> {
        return when (val snap = repository.exportBackupSnapshot()) {
            is AppResult.Success -> AppResult.Success(OffStackBackupCodec.encode(snap.data, passphrase))
            is AppResult.Error -> snap
        }
    }

    /** Decodes and atomically restores a JSON or encrypted backup snapshot into Room. */
    suspend fun restoreBackupJson(
        rawContent: String,
        passphrase: String,
        replaceExisting: Boolean,
    ): AppResult<Int> {
        return when (val decoded = OffStackBackupCodec.decode(rawContent, passphrase)) {
            is AppResult.Success -> repository.restoreBackupSnapshot(decoded.data, replaceExisting)
            is AppResult.Error -> decoded
        }
    }

    fun runNetworkCheck() {
        viewModelScope.launch {
            localState.update { it.copy(isCheckingNetwork = true) }
            val report = networkDiagnostics.runDiagnostics()
            localState.update {
                it.copy(networkReport = report, isCheckingNetwork = false)
            }
        }
    }

    override fun onCleared() {
        stopMorseTransmission()
        super.onCleared()
    }
}
