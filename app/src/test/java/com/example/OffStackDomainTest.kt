package com.example

import com.example.core.common.AppResult
import com.example.core.common.TelemetryFormatters
import com.example.core.common.map
import com.example.core.domain.model.AcousticBandClass
import com.example.core.domain.util.CoordinateConverter
import com.example.core.domain.util.MorseCodec
import com.example.core.domain.util.SignalProcessing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/**
 * Exhaustive pure-JVM unit tests covering OffStack's domain DSP math,
 * Morse codec, geodesic math, formatters, and [AppResult] semantics.
 */
class OffStackDomainTest {

    // -------------------------------------------------------------------------
    // AppResult
    // -------------------------------------------------------------------------

    @Test
    fun `AppResult map transforms success payload`() {
        val result: AppResult<Int> = AppResult.Success(21)
        val mapped = result.map { it * 2 }

        assertEquals(AppResult.Success(42), mapped)
    }

    @Test
    fun `AppResult map preserves error without executing transform`() {
        var transformInvoked = false
        val error: AppResult<Int> = AppResult.Error("IO failure")

        val mapped = error.map {
            transformInvoked = true
            it * 2
        }

        assertFalse(transformInvoked)
        assertTrue(mapped is AppResult.Error)
        assertEquals("IO failure", (mapped as AppResult.Error).message)
    }

    // -------------------------------------------------------------------------
    // SignalProcessing — FFT & Filters
    // -------------------------------------------------------------------------

    @Test
    fun `FFT handles empty buffer safely`() {
        val frame = SignalProcessing.analyzeAudioFrame(ShortArray(0), 22_050, gainMultiplier = 1f)

        assertEquals(36, frame.bands.size)
        assertTrue(frame.bands.all { it == 0f })
        assertEquals(-90f, frame.rmsDbFs, 0.01f)
        assertEquals(0f, frame.peakFrequencyHz, 0.01f)
        assertEquals(AcousticBandClass.SILENT, frame.classification)
    }

    @Test
    fun `FFT handles single-sample buffer without NaN division by zero`() {
        val single = shortArrayOf(12_000)
        val frame = SignalProcessing.analyzeAudioFrame(single, 22_050, gainMultiplier = 1f)

        assertTrue("rmsDbFs must be finite, was ${frame.rmsDbFs}", frame.rmsDbFs.isFinite())
        assertTrue("peakFrequencyHz must be finite, was ${frame.peakFrequencyHz}", frame.peakFrequencyHz.isFinite())
        assertTrue("All spectrum bands must be finite", frame.bands.all { it.isFinite() && it in 0f..1f })
    }

    @Test
    fun `FFT handles non-power-of-two buffer and Short MIN_VALUE without overflow`() {
        val samples = ShortArray(777) { index ->
            if (index % 2 == 0) Short.MIN_VALUE else Short.MAX_VALUE
        }
        val frame = SignalProcessing.analyzeAudioFrame(samples, 44_100, gainMultiplier = 2f)

        assertTrue(frame.rmsDbFs.isFinite())
        assertTrue(frame.rmsDbFs <= 0f)
        assertTrue(frame.bands.all { it.isFinite() && it in 0f..1f })
    }

    @Test
    fun `FFT handles zero or negative sample rate gracefully`() {
        val wave = ShortArray(256) { 1000 }
        val frame = SignalProcessing.analyzeAudioFrame(wave, sampleRateHz = 0, gainMultiplier = 1f)

        assertTrue(frame.peakFrequencyHz.isFinite())
        assertTrue(frame.peakFrequencyHz >= 0f)
    }

    @Test
    fun `FFT identifies silent buffer accurately`() {
        val silent = ShortArray(1024)
        val frame = SignalProcessing.analyzeAudioFrame(silent, 22_050, gainMultiplier = 1f)

        assertEquals(AcousticBandClass.SILENT, frame.classification)
        assertEquals(0f, frame.peakFrequencyHz, 0.01f)
    }

    @Test
    fun `FFT detects dominant 1000 Hz sine wave peak and classifies amplitude bands`() {
        val sampleRate = 22_050
        val targetFreq = 1000.0

        val voiceLevelWave = ShortArray(1024) { i ->
            (sin(2.0 * PI * targetFreq * i / sampleRate) * 3_000).toInt().toShort()
        }
        val voiceFrame = SignalProcessing.analyzeAudioFrame(voiceLevelWave, sampleRate, gainMultiplier = 1f)
        assertEquals(AcousticBandClass.VOICE_BAND, voiceFrame.classification)
        assertTrue(
            "Expected peak near 1000 Hz but got ${voiceFrame.peakFrequencyHz}",
            voiceFrame.peakFrequencyHz in 950f..1050f,
        )

        val loudWave = ShortArray(1024) { i ->
            (sin(2.0 * PI * targetFreq * i / sampleRate) * 18_000).toInt().toShort()
        }
        val loudFrame = SignalProcessing.analyzeAudioFrame(loudWave, sampleRate, gainMultiplier = 1f)
        assertEquals(AcousticBandClass.HIGH_ENERGY, loudFrame.classification)

        val lowBassWave = ShortArray(1024) { i ->
            (sin(2.0 * PI * 90.0 * i / sampleRate) * 2_000).toInt().toShort()
        }
        val bassFrame = SignalProcessing.analyzeAudioFrame(lowBassWave, sampleRate, gainMultiplier = 1f)
        assertEquals(AcousticBandClass.AMBIENT, bassFrame.classification)
    }

    @Test
    fun `lowPassFilter clamps alpha bounds and converges toward incoming value`() {
        assertEquals(10f, SignalProcessing.lowPassFilter(previous = 0f, incoming = 10f, alpha = 5f), 0.001f)
        assertEquals(0.1f, SignalProcessing.lowPassFilter(previous = 0f, incoming = 10f, alpha = -2f), 0.001f)

        var smoothed = 0f
        repeat(40) {
            smoothed = SignalProcessing.lowPassFilter(smoothed, 90f, alpha = 0.25f)
        }
        assertEquals(90f, smoothed, 0.01f)
    }

    @Test
    fun `computeTiltFromAccelerometer handles flat, vertical, and zero gravity vectors`() {
        val (zeroPitch, zeroRoll) = SignalProcessing.computeTiltFromAccelerometer(0f, 0f, 0f)
        assertEquals(0f, zeroPitch, 0.001f)
        assertEquals(0f, zeroRoll, 0.001f)

        val (flatPitch, flatRoll) = SignalProcessing.computeTiltFromAccelerometer(0f, 0f, 9.81f)
        assertEquals(0f, flatPitch, 0.01f)
        assertEquals(0f, flatRoll, 0.01f)

        val (noseUpPitch, _) = SignalProcessing.computeTiltFromAccelerometer(-9.81f, 0f, 0f)
        assertEquals(90f, noseUpPitch, 0.1f)
    }

    @Test
    fun `computeVectorMagnitude returns exact 3D Euclidean norm`() {
        assertEquals(5f, SignalProcessing.computeVectorMagnitude(3f, 4f, 0f), 0.001f)
        assertEquals(0f, SignalProcessing.computeVectorMagnitude(0f, 0f, 0f), 0.001f)
    }

    // -------------------------------------------------------------------------
    // MorseCodec
    // -------------------------------------------------------------------------

    @Test
    fun `morse encodes SOS, digits, punctuation, and lowercase input`() {
        assertEquals("... --- ...", MorseCodec.encode("sos"))
        assertEquals(".---- ..--- ...--", MorseCodec.encode("123"))
        assertEquals(".-.-.- --..-- ..--..", MorseCodec.encode(".,?"))
    }

    @Test
    fun `morse ignores unsupported characters without producing empty word separators`() {
        assertEquals("", MorseCodec.encode(""))
        assertEquals("", MorseCodec.encode("   "))
        assertEquals("", MorseCodec.encode("!@#$%"))
        assertEquals(".- / -...", MorseCodec.encode("A  !@#  B"))
    }

    @Test
    fun `morse pulse sequence never emits consecutive off gaps or zero durations`() {
        val pulses = MorseCodec.toPulseSequence("E ! T", unitMillis = 100L)

        assertEquals(3, pulses.size)
        assertTrue(pulses[0].isSignalOn)
        assertEquals(100L, pulses[0].durationMillis)
        assertFalse(pulses[1].isSignalOn)
        assertEquals(700L, pulses[1].durationMillis)
        assertTrue(pulses[2].isSignalOn)
        assertEquals(300L, pulses[2].durationMillis)
    }

    @Test
    fun `morse pulse sequence returns empty list for unencodable input`() {
        assertTrue(MorseCodec.toPulseSequence("   ").isEmpty())
        assertTrue(MorseCodec.toPulseSequence("***").isEmpty())
    }

    // -------------------------------------------------------------------------
    // CoordinateConverter
    // -------------------------------------------------------------------------

    @Test
    fun `decimal to DMS formats all four hemispheres accurately`() {
        assertEquals("14° 31' 03.36\" N", CoordinateConverter.decimalToDms(14.5176, true))
        assertEquals("121° 03' 03.24\" E", CoordinateConverter.decimalToDms(121.0509, false))
        assertEquals("33° 52' 07.68\" S", CoordinateConverter.decimalToDms(-33.8688, true))
        assertEquals("74° 00' 21.60\" W", CoordinateConverter.decimalToDms(-74.0060, false))
    }

    @Test
    fun `decimal to DMS carries seconds rounding up to 60 into minutes and degrees`() {
        val carried = CoordinateConverter.decimalToDms(14.9999999, isLatitude = true)
        assertEquals("15° 00' 00.00\" N", carried)
    }

    @Test
    fun `haversine distance handles zero, known distance, and antipodal extremes`() {
        assertEquals(0.0, CoordinateConverter.distanceMeters(14.5, 121.0, 14.5, 121.0), 0.001)

        // ~1 degree of latitude is ~111.19 km
        val oneDegLat = CoordinateConverter.distanceMeters(0.0, 0.0, 1.0, 0.0)
        assertEquals(111_195.0, oneDegLat, 200.0)

        // Antipodal points should be ~pi * R ≈ 20,015 km
        val antipodal = CoordinateConverter.distanceMeters(0.0, 0.0, 0.0, 180.0)
        assertEquals(20_015_086.0, antipodal, 500.0)
    }

    @Test
    fun `localOffsetMeters wraps shortest east-west delta across the antimeridian`() {
        val (eastMeters, northMeters) = CoordinateConverter.localOffsetMeters(
            originLat = 0.0,
            originLon = 179.9,
            targetLat = 0.0,
            targetLon = -179.9,
        )

        // Should be ~+22.2 km east, NOT -39,985 km west!
        assertEquals(0.0, northMeters, 0.1)
        assertTrue("Expected short eastward delta (~22.2km), got $eastMeters m", eastMeters in 21_500.0..23_000.0)
    }

    @Test
    fun `engineering unit conversions round-trip accurately`() {
        assertEquals(1234.5, CoordinateConverter.feetToMeters(CoordinateConverter.metersToFeet(1234.5)), 0.001)
        assertEquals(-40.0, CoordinateConverter.celsiusToFahrenheit(-40.0), 0.001)
        assertEquals(25.0, CoordinateConverter.fahrenheitToCelsius(CoordinateConverter.celsiusToFahrenheit(25.0)), 0.001)
        assertEquals(1013.25, CoordinateConverter.inHgToHpa(CoordinateConverter.hpaToInHg(1013.25)), 0.001)
    }

    // -------------------------------------------------------------------------
    // TelemetryFormatters
    // -------------------------------------------------------------------------

    @Test
    fun `formatters guard null, NaN, and Infinity values`() {
        assertEquals("--", TelemetryFormatters.formatElevation(null, metric = true))
        assertEquals("--", TelemetryFormatters.formatElevation(Float.NaN, metric = true))
        assertEquals("--", TelemetryFormatters.formatElevation(Float.POSITIVE_INFINITY, metric = false))

        assertEquals("--", TelemetryFormatters.formatTemperature(null, metric = true))
        assertEquals("--", TelemetryFormatters.formatTemperature(Float.NEGATIVE_INFINITY, metric = true))

        assertEquals("--", TelemetryFormatters.formatEmf(null))
        assertEquals("--", TelemetryFormatters.formatEmf(Float.NaN))

        assertEquals("--", TelemetryFormatters.formatLux(null))
        assertEquals("--", TelemetryFormatters.formatLux(Float.POSITIVE_INFINITY))
    }

    @Test
    fun `formatters handle negative elevations, negative EMF, and imperial units`() {
        assertEquals("-430.5", TelemetryFormatters.formatElevation(-430.5f, metric = true))
        assertEquals("328.1", TelemetryFormatters.formatElevation(100f, metric = false))
        assertEquals("32.0°", TelemetryFormatters.formatTemperature(0f, metric = false))
        assertEquals("48", TelemetryFormatters.formatEmf(-48.2f))
        assertEquals("1.0k", TelemetryFormatters.formatLux(1000f))
        assertEquals("999", TelemetryFormatters.formatLux(999.2f))
    }

    @Test
    fun `formatDuration and formatBytes handle boundary and negative inputs`() {
        assertEquals("00:00:00", TelemetryFormatters.formatDuration(-5_000L))
        assertEquals("01:01:01", TelemetryFormatters.formatDuration(3_661_000L))
        assertEquals("100:00:00", TelemetryFormatters.formatDuration(360_000_000L))

        assertEquals("0 B", TelemetryFormatters.formatBytes(-100L))
        assertEquals("512 B", TelemetryFormatters.formatBytes(512L))
        assertEquals("1 KB", TelemetryFormatters.formatBytes(1024L))
        assertEquals("1.0 MB", TelemetryFormatters.formatBytes(1024L * 1024L))
        assertEquals("1.50 GB", TelemetryFormatters.formatBytes((1.5 * 1024 * 1024 * 1024).toLong()))
    }

    @Test
    fun `formatCoordPair handles equator, prime meridian, and negative hemispheres`() {
        assertEquals("0.00000° N, 0.00000° E", TelemetryFormatters.formatCoordPair(0.0, 0.0))
        assertEquals("12.34567° S, 77.12345° W", TelemetryFormatters.formatCoordPair(-12.34567, -77.12345))
        assertTrue(abs(CoordinateConverter.distanceMeters(0.0, 0.0, 0.0, 0.0)) < 1e-6)
    }
}
