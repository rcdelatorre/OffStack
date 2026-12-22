package com.example.ui.audio

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.common.AppResult
import com.example.core.data.preferences.OffStackPreferences
import com.example.core.data.repository.FieldDataRepository
import com.example.core.domain.model.AcousticBandClass
import com.example.core.domain.model.AudioRecording
import com.example.core.domain.model.SpectrumFrame
import com.example.core.hardware.AudioCaptureEngine
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Immutable UI state for the real-time Audio FFT & WAV Recorder screen. */
data class AudioUiState(
    val hasMicPermission: Boolean = false,
    val spectrum: SpectrumFrame = SpectrumFrame(
        bands = List(36) { 0f },
        rmsDbFs = -90f,
        peakFrequencyHz = 0f,
        classification = AcousticBandClass.SILENT,
    ),
    val micGainPercent: Int = 65,
    val isRecording: Boolean = false,
    val recordingElapsedMillis: Long = 0L,
    val savedClips: List<AudioRecording> = emptyList(),
    val playingClipId: Long? = null,
    val triggerEnabled: Boolean = false,
    val triggerThresholdDbFs: Float = DEFAULT_TRIGGER_THRESHOLD_DBFS,
    val triggerHoldMillis: Long = DEFAULT_TRIGGER_HOLD_MILLIS,
    val isAutoTriggeredRecording: Boolean = false,
    val peakHoldBands: List<Float> = List(BAND_COUNT) { 0f },
    val peakHoldEnabled: Boolean = true,
    val feedbackMessage: String? = null,
) {
    companion object {
        const val BAND_COUNT = 36
        const val DEFAULT_TRIGGER_THRESHOLD_DBFS = -24f
        const val MIN_TRIGGER_THRESHOLD_DBFS = -60f
        const val MAX_TRIGGER_THRESHOLD_DBFS = -6f
        const val DEFAULT_TRIGGER_HOLD_MILLIS = 3_000L
        const val PEAK_HOLD_DECAY_PER_FRAME = 0.018f
    }
}

/**
 * Coordinates live microphone FFT capture via [AudioCaptureEngine], WAV disk
 * recording, configurable dB threshold auto-recording with quiet-hold stop,
 * Room clip indexing, playback control, and persisted mic gain.
 */
class AudioViewModel(
    private val audioEngine: AudioCaptureEngine,
    private val preferences: OffStackPreferences,
    private val repository: FieldDataRepository,
) : ViewModel() {

    private var captureJob: Job? = null
    private var lastAboveThresholdMs: Long = 0L
    private val localState = MutableStateFlow(
        LocalAudioState(hasMicPermission = audioEngine.hasRecordPermission()),
    )

    private data class LocalAudioState(
        val hasMicPermission: Boolean = false,
        val spectrum: SpectrumFrame = SpectrumFrame(
            bands = List(36) { 0f },
            rmsDbFs = -90f,
            peakFrequencyHz = 0f,
            classification = AcousticBandClass.SILENT,
        ),
        val isRecording: Boolean = false,
        val recordingElapsedMillis: Long = 0L,
        val playingClipId: Long? = null,
        val triggerEnabled: Boolean = false,
        val triggerThresholdDbFs: Float = AudioUiState.DEFAULT_TRIGGER_THRESHOLD_DBFS,
        val triggerHoldMillis: Long = AudioUiState.DEFAULT_TRIGGER_HOLD_MILLIS,
        val isAutoTriggeredRecording: Boolean = false,
        val peakHoldBands: List<Float> = List(AudioUiState.BAND_COUNT) { 0f },
        val peakHoldEnabled: Boolean = true,
        val feedbackMessage: String? = null,
    )

    val uiState: StateFlow<AudioUiState> = combine(
        preferences.preferencesFlow,
        repository.observeRecordings(),
        localState,
    ) { prefs, clips, local ->
        AudioUiState(
            hasMicPermission = local.hasMicPermission,
            spectrum = local.spectrum,
            micGainPercent = prefs.micGainPercent,
            isRecording = local.isRecording,
            recordingElapsedMillis = local.recordingElapsedMillis,
            savedClips = clips,
            playingClipId = local.playingClipId,
            triggerEnabled = local.triggerEnabled,
            triggerThresholdDbFs = local.triggerThresholdDbFs,
            triggerHoldMillis = local.triggerHoldMillis,
            isAutoTriggeredRecording = local.isAutoTriggeredRecording,
            peakHoldBands = local.peakHoldBands,
            peakHoldEnabled = local.peakHoldEnabled,
            feedbackMessage = local.feedbackMessage,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = AudioUiState(),
    )

    /** Begins live microphone monitoring when permission is already granted. */
    fun startMonitoringIfPermitted() {
        val granted = audioEngine.hasRecordPermission()
        localState.update { it.copy(hasMicPermission = granted) }

        if (!granted || captureJob?.isActive == true) return

        captureJob = viewModelScope.launch {
            audioEngine.captureSpectrum(
                gainProvider = { (uiState.value.micGainPercent / 50f).coerceIn(0.2f, 2.0f) },
                onRecordingTick = { elapsed ->
                    localState.update { it.copy(recordingElapsedMillis = elapsed) }
                },
                isRecordingProvider = { localState.value.isRecording },
            ).collect { frame ->
                localState.update { state ->
                    val nextPeaks = if (state.peakHoldEnabled) {
                        updatePeakHoldBands(state.peakHoldBands, frame.bands)
                    } else {
                        List(frame.bands.size) { 0f }
                    }
                    state.copy(spectrum = frame, peakHoldBands = nextPeaks)
                }
                evaluateAutoTrigger(frame.rmsDbFs, System.currentTimeMillis())
            }
        }
    }

    /** Releases microphone hardware when user leaves the Audio tab. */
    fun stopMonitoring() {
        if (localState.value.isRecording) {
            stopRecordingInternal(savedNotice = if (localState.value.isAutoTriggeredRecording) "Auto-recorded clip saved" else "WAV clip saved locally")
        }
        captureJob?.cancel()
        captureJob = null
        lastAboveThresholdMs = 0L
        audioEngine.stopPlayback()
        localState.update { it.copy(playingClipId = null, isAutoTriggeredRecording = false) }
    }

    fun updateMicGain(percent: Int) {
        viewModelScope.launch {
            preferences.setMicGainPercent(percent.coerceIn(10, 100))
        }
    }

    fun setTriggerEnabled(enabled: Boolean) {
        lastAboveThresholdMs = 0L
        localState.update { state ->
            state.copy(
                triggerEnabled = enabled,
                isAutoTriggeredRecording = if (enabled) state.isAutoTriggeredRecording else false,
            )
        }
    }

    fun setPeakHoldEnabled(enabled: Boolean) {
        localState.update { state ->
            state.copy(
                peakHoldEnabled = enabled,
                peakHoldBands = if (enabled) state.peakHoldBands else List(AudioUiState.BAND_COUNT) { 0f },
            )
        }
    }

    fun resetPeakHold() {
        localState.update { state ->
            state.copy(peakHoldBands = List(AudioUiState.BAND_COUNT) { 0f })
        }
    }

    fun updateTriggerThresholdDbFs(thresholdDbFs: Float) {
        val clamped = thresholdDbFs.coerceIn(
            AudioUiState.MIN_TRIGGER_THRESHOLD_DBFS,
            AudioUiState.MAX_TRIGGER_THRESHOLD_DBFS,
        )
        localState.update { it.copy(triggerThresholdDbFs = clamped) }
    }

    fun updateTriggerHoldMillis(holdMillis: Long) {
        val clamped = holdMillis.coerceIn(1_000L, 15_000L)
        localState.update { it.copy(triggerHoldMillis = clamped) }
    }

    /**
     * Evaluates a single live RMS dBFS sample against the armed auto-record
     * threshold and quiet-hold timeout. Exposed internally for deterministic unit tests.
     */
    internal fun evaluateAutoTrigger(rmsDbFs: Float, nowMillis: Long) {
        val snapshot = localState.value
        if (!snapshot.triggerEnabled || !rmsDbFs.isFinite()) return

        if (rmsDbFs >= snapshot.triggerThresholdDbFs) {
            lastAboveThresholdMs = nowMillis
            if (!snapshot.isRecording) {
                startRecordingInternal(autoTriggered = true)
            }
        } else if (
            snapshot.isRecording &&
            snapshot.isAutoTriggeredRecording &&
            lastAboveThresholdMs > 0L &&
            nowMillis - lastAboveThresholdMs >= snapshot.triggerHoldMillis
        ) {
            lastAboveThresholdMs = 0L
            stopRecordingInternal(savedNotice = "Auto-recorded clip saved")
        }
    }

    fun toggleRecording() {
        if (!audioEngine.hasRecordPermission()) {
            localState.update { it.copy(feedbackMessage = "Microphone permission is required.") }
            return
        }

        if (!localState.value.isRecording) {
            startMonitoringIfPermitted()
            startRecordingInternal(autoTriggered = false)
        } else {
            lastAboveThresholdMs = 0L
            stopRecordingInternal(savedNotice = "WAV clip saved locally")
        }
    }

    private fun startRecordingInternal(autoTriggered: Boolean) {
        when (val started = audioEngine.startWavRecording()) {
            is AppResult.Success -> {
                localState.update {
                    it.copy(
                        isRecording = true,
                        isAutoTriggeredRecording = autoTriggered,
                        recordingElapsedMillis = 0L,
                    )
                }
            }

            is AppResult.Error -> {
                localState.update {
                    it.copy(
                        isAutoTriggeredRecording = false,
                        feedbackMessage = started.message,
                    )
                }
            }
        }
    }

    private fun stopRecordingInternal(savedNotice: String) {
        val elapsed = localState.value.recordingElapsedMillis
        localState.update {
            it.copy(
                isRecording = false,
                isAutoTriggeredRecording = false,
                recordingElapsedMillis = 0L,
            )
        }

        when (val saved = audioEngine.stopWavRecording(elapsed)) {
            is AppResult.Success -> {
                viewModelScope.launch {
                    repository.saveRecording(saved.data)
                    localState.update { it.copy(feedbackMessage = savedNotice) }
                }
            }

            is AppResult.Error -> {
                localState.update { it.copy(feedbackMessage = saved.message) }
            }
        }
    }

    fun togglePlayClip(clip: AudioRecording) {
        if (localState.value.playingClipId == clip.id) {
            audioEngine.stopPlayback()
            localState.update { it.copy(playingClipId = null) }
            return
        }

        when (val result = audioEngine.playClip(clip.filePath) {
            localState.update { it.copy(playingClipId = null) }
        }) {
            is AppResult.Success -> localState.update { it.copy(playingClipId = clip.id) }
            is AppResult.Error -> localState.update { it.copy(feedbackMessage = result.message) }
        }
    }

    /**
     * Updates a saved WAV clip title in Room while keeping the underlying disk
     * file untouched. Rejects blank titles with a user-facing notice.
     */
    fun renameClip(clip: AudioRecording, newTitle: String) {
        val trimmed = newTitle.trim()
        if (trimmed.isEmpty()) {
            localState.update { it.copy(feedbackMessage = "Clip title cannot be empty") }
            return
        }

        viewModelScope.launch {
            when (val result = repository.renameRecording(clip.id, trimmed)) {
                is AppResult.Success -> {
                    localState.update { it.copy(feedbackMessage = "Renamed clip to '${trimmed.take(80)}'") }
                }

                is AppResult.Error -> {
                    localState.update { it.copy(feedbackMessage = result.message) }
                }
            }
        }
    }

    fun deleteClip(clip: AudioRecording) {
        if (localState.value.playingClipId == clip.id) {
            audioEngine.stopPlayback()
            localState.update { it.copy(playingClipId = null) }
        }
        viewModelScope.launch {
            repository.deleteRecording(clip)
        }
    }

    fun consumeFeedback() {
        localState.update { it.copy(feedbackMessage = null) }
    }

    override fun onCleared() {
        stopMonitoring()
        super.onCleared()
    }

    companion object {
        /**
         * Advances decaying per-band peak-hold markers by taking the max of
         * each current FFT band and the previous peak minus [decay].
         */
        internal fun updatePeakHoldBands(
            previous: List<Float>,
            current: List<Float>,
            decay: Float = AudioUiState.PEAK_HOLD_DECAY_PER_FRAME,
        ): List<Float> {
            val safeDecay = decay.coerceAtLeast(0f)
            return List(current.size) { index ->
                val live = current[index].coerceIn(0f, 1f)
                val decayedPrev = ((previous.getOrNull(index) ?: 0f) - safeDecay).coerceIn(0f, 1f)
                maxOf(live, decayedPrev)
            }
        }
    }
}
