package com.example.core.domain.util

import com.example.core.domain.model.AcousticBandClass
import com.example.core.domain.model.SpectrumFrame
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt
import java.util.concurrent.ConcurrentHashMap

/**
 * Pure Kotlin digital signal processing primitives for sensor smoothing and
 * real-time audio spectral analysis. Zero Android dependencies keep these
 * functions fast, deterministic, and easy to unit-test on the JVM.
 */
object SignalProcessing {

    private class FftTables(val size: Int) {
        val hannWindow = DoubleArray(size) { i ->
            0.5 * (1.0 - cos((2.0 * PI * i) / (size - 1)))
        }
        val stageCos: DoubleArray
        val stageSin: DoubleArray

        init {
            var stageCount = 0
            var len = 2
            while (len <= size) {
                stageCount++
                len = len shl 1
            }
            stageCos = DoubleArray(stageCount)
            stageSin = DoubleArray(stageCount)
            var idx = 0
            len = 2
            while (len <= size) {
                val angle = -2.0 * PI / len
                stageCos[idx] = cos(angle)
                stageSin[idx] = sin(angle)
                idx++
                len = len shl 1
            }
        }
    }

    private class FftScratch {
        var real = DoubleArray(0)
        var imag = DoubleArray(0)
        var magnitudes = DoubleArray(0)

        fun ensureSize(fftSize: Int) {
            if (real.size != fftSize) {
                real = DoubleArray(fftSize)
                imag = DoubleArray(fftSize)
                magnitudes = DoubleArray(fftSize / 2)
            } else {
                imag.fill(0.0)
            }
        }
    }

    private val tablesCache = ConcurrentHashMap<Int, FftTables>()
    private val scratchLocal = ThreadLocal.withInitial { FftScratch() }

    private fun tablesFor(fftSize: Int): FftTables =
        tablesCache.getOrPut(fftSize) { FftTables(fftSize) }

    /**
     * Exponential low-pass filter that suppresses high-frequency IMU jitter
     * while remaining responsive to deliberate tilts.
     */
    fun lowPassFilter(previous: Float, incoming: Float, alpha: Float = 0.18f): Float {
        val clampedAlpha = alpha.coerceIn(0.01f, 1f)
        return previous + clampedAlpha * (incoming - previous)
    }

    /**
     * Computes Euclidean magnetic flux magnitude in microteslas from raw 3-axis
     * magnetometer values.
     */
    fun computeVectorMagnitude(x: Float, y: Float, z: Float): Float {
        return sqrt(x * x + y * y + z * z)
    }

    /**
     * Estimates pitch and roll (in degrees) from an accelerometer gravity vector
     * when a fused rotation-vector sensor is not available on the device.
     */
    fun computeTiltFromAccelerometer(ax: Float, ay: Float, az: Float): Pair<Float, Float> {
        val norm = computeVectorMagnitude(ax, ay, az)
        if (norm < 0.001f) return 0f to 0f

        val pitchRad = kotlin.math.atan2(-ax.toDouble(), sqrt((ay * ay + az * az).toDouble()))
        val rollRad = kotlin.math.atan2(ay.toDouble(), az.toDouble())

        val pitchDeg = Math.toDegrees(pitchRad).toFloat().coerceIn(-90f, 90f)
        val rollDeg = Math.toDegrees(rollRad).toFloat().coerceIn(-180f, 180f)
        return pitchDeg to rollDeg
    }

    /**
     * Computes a Hann-windowed Cooley-Tukey radix-2 FFT over a PCM sample buffer
     * and condenses the magnitude spectrum into [bandCount] normalized bars.
     */
    fun analyzeAudioFrame(
        samples: ShortArray,
        sampleRateHz: Int,
        gainMultiplier: Float,
        bandCount: Int = 36,
    ): SpectrumFrame {
        if (samples.isEmpty()) {
            return SpectrumFrame(
                bands = List(bandCount) { 0f },
                rmsDbFs = -90f,
                peakFrequencyHz = 0f,
                classification = AcousticBandClass.SILENT,
            )
        }

        // Compute RMS amplitude across the captured frame with digital gain applied.
        var sumSquares = 0.0
        for (sample in samples) {
            val normalized = ((sample / 32768.0) * gainMultiplier).coerceIn(-1.0, 1.0)
            sumSquares += normalized * normalized
        }

        val rms = sqrt(sumSquares / samples.size).coerceAtLeast(1e-5)
        val rmsDbFs = (20.0 * log10(rms)).toFloat().coerceIn(-90f, 0f)

        // Choose largest power-of-two window that fits inside the sample array.
        val fftSize = highestPowerOfTwo(samples.size).coerceAtMost(1024)
        if (fftSize < 2) {
            return SpectrumFrame(
                bands = List(bandCount) { 0f },
                rmsDbFs = rmsDbFs,
                peakFrequencyHz = 0f,
                classification = classifyAcousticEnergy(rmsDbFs, 0f),
            )
        }

        val tables = tablesFor(fftSize)
        val scratch = scratchLocal.get() ?: FftScratch()
        scratch.ensureSize(fftSize)
        val real = scratch.real
        val imag = scratch.imag
        val window = tables.hannWindow

        for (i in 0 until fftSize) {
            val scaled = ((samples[i] / 32768.0) * gainMultiplier).coerceIn(-1.0, 1.0)
            real[i] = scaled * window[i]
        }

        fftInPlace(real, imag, tables)

        val halfSize = fftSize / 2
        val magnitudes = scratch.magnitudes
        var peakBin = 1
        var peakMag = 0.0

        for (bin in 1 until halfSize) {
            val mag = sqrt(real[bin] * real[bin] + imag[bin] * imag[bin]) / halfSize
            magnitudes[bin] = mag

            if (mag > peakMag) {
                peakMag = mag
                peakBin = bin
            }
        }

        val safeSampleRate = sampleRateHz.coerceAtLeast(0)
        val peakFreqHz = if (safeSampleRate == 0 || halfSize <= 1) {
            0f
        } else {
            (peakBin.toFloat() * safeSampleRate) / fftSize
        }
        val bands = condenseLogBands(magnitudes, bandCount)
        val classification = classifyAcousticEnergy(rmsDbFs, peakFreqHz)

        return SpectrumFrame(
            bands = bands,
            rmsDbFs = rmsDbFs,
            peakFrequencyHz = if (rmsDbFs <= -60f) 0f else peakFreqHz,
            classification = classification,
        )
    }

    /** Groups FFT bins into visually balanced pseudo-logarithmic bars in 0..1 range. */
    private fun condenseLogBands(magnitudes: DoubleArray, bandCount: Int): List<Float> {
        val usableBins = (magnitudes.size - 1).coerceAtLeast(1)
        val bands = ArrayList<Float>(bandCount)

        for (band in 0 until bandCount) {
            val startFrac = (band.toDouble() / bandCount)
            val endFrac = ((band + 1).toDouble() / bandCount)

            val startBin = (1 + (startFrac * startFrac * usableBins).toInt()).coerceIn(1, usableBins)
            val endBin = (1 + (endFrac * endFrac * usableBins).toInt()).coerceIn(startBin, usableBins)

            var maxInBand = 0.0
            for (bin in startBin..endBin) {
                if (magnitudes[bin] > maxInBand) {
                    maxInBand = magnitudes[bin]
                }
            }

            // Convert magnitude to perceptually readable normalized dB range.
            val db = 20.0 * log10(maxInBand.coerceAtLeast(1e-5))
            val normalized = ((db + 68.0) / 56.0).toFloat().coerceIn(0f, 1f)
            bands.add(normalized)
        }

        return bands
    }

    /** Classifies the acoustic scene based solely on signal energy and peak frequency. */
    private fun classifyAcousticEnergy(rmsDbFs: Float, peakFrequencyHz: Float): AcousticBandClass {
        return when {
            rmsDbFs < -52f -> AcousticBandClass.SILENT
            rmsDbFs > -16f -> AcousticBandClass.HIGH_ENERGY
            peakFrequencyHz in 180f..3400f && rmsDbFs >= -40f -> AcousticBandClass.VOICE_BAND
            else -> AcousticBandClass.AMBIENT
        }
    }

    /** Iterative radix-2 Cooley-Tukey FFT operating in place using cached twiddle factors. */
    private fun fftInPlace(real: DoubleArray, imag: DoubleArray, tables: FftTables) {
        val n = real.size
        var j = 0

        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit

            if (i < j) {
                val tmpReal = real[i]
                real[i] = real[j]
                real[j] = tmpReal

                val tmpImag = imag[i]
                imag[i] = imag[j]
                imag[j] = tmpImag
            }
        }

        var len = 2
        var stageIdx = 0
        while (len <= n) {
            val wLenReal = tables.stageCos[stageIdx]
            val wLenImag = tables.stageSin[stageIdx]
            val halfLen = len / 2

            var i = 0
            while (i < n) {
                var wReal = 1.0
                var wImag = 0.0

                for (k in 0 until halfLen) {
                    val uReal = real[i + k]
                    val uImag = imag[i + k]
                    val vReal = real[i + k + halfLen] * wReal - imag[i + k + halfLen] * wImag
                    val vImag = real[i + k + halfLen] * wImag + imag[i + k + halfLen] * wReal

                    real[i + k] = uReal + vReal
                    imag[i + k] = uImag + vImag
                    real[i + k + halfLen] = uReal - vReal
                    imag[i + k + halfLen] = uImag - vImag

                    val nextWReal = wReal * wLenReal - wImag * wLenImag
                    wImag = wReal * wLenImag + wImag * wLenReal
                    wReal = nextWReal
                }

                i += len
            }

            stageIdx++
            len = len shl 1
        }
    }

    private fun highestPowerOfTwo(value: Int): Int {
        var result = 1
        while (result shl 1 <= value) {
            result = result shl 1
        }
        return result
    }
}
