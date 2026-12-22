package com.example.core.domain.model

/**
 * Acoustic classification derived deterministically from real FFT energy and
 * RMS amplitude rather than simulated ML transcription text.
 */
enum class AcousticBandClass(val label: String) {
    SILENT("Noise floor / Silent"),
    AMBIENT("Low ambient environment"),
    VOICE_BAND("Mid-band voice energy"),
    HIGH_ENERGY("High acoustic energy"),
}

/** Live spectrogram frame produced by the real-time FFT pipeline. */
data class SpectrumFrame(
    val bands: List<Float>,
    val rmsDbFs: Float,
    val peakFrequencyHz: Float,
    val classification: AcousticBandClass,
)

/** Metadata for a recorded uncompressed WAV clip stored on local disk. */
data class AudioRecording(
    val id: Long = 0L,
    val title: String,
    val filePath: String,
    val durationMillis: Long,
    val sizeBytes: Long,
    val createdAtMillis: Long,
)
