package com.example.core.hardware

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.sin

/**
 * Synthesizes clean continuous-wave (CW) sine tones for Morse code audio
 * transmission completely offline without bundled sound files.
 */
class ToneGeneratorEngine {

    private var audioTrack: AudioTrack? = null

    /** Starts playing a steady 750 Hz CW tone until [stop] is invoked. */
    fun startTone(frequencyHz: Double = DEFAULT_FREQ_HZ) {
        if (audioTrack != null) return

        val sampleRate = 22_050
        val bufferSamples = sampleRate / 10 // 100 ms loop buffer
        val pcm = ShortArray(bufferSamples) { index ->
            val angle = 2.0 * PI * index * frequencyHz / sampleRate
            (sin(angle) * Short.MAX_VALUE * 0.45).toInt().toShort()
        }

        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
            )
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(pcm.size * 2)
            .build()

        track.write(pcm, 0, pcm.size)
        track.setLoopPoints(0, pcm.size, -1)
        runCatching { track.play() }
        audioTrack = track
    }

    /** Stops and releases the active CW tone track. */
    fun stop() {
        audioTrack?.let { track ->
            runCatching {
                track.stop()
                track.release()
            }
        }
        audioTrack = null
    }

    companion object {
        private const val DEFAULT_FREQ_HZ = 750.0
    }
}
