package com.example.core.hardware

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Environment
import androidx.core.content.ContextCompat
import com.example.core.common.AppResult
import com.example.core.domain.model.AudioRecording
import com.example.core.domain.model.SpectrumFrame
import com.example.core.domain.util.SignalProcessing
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

/**
 * Handles real-time microphone PCM capture, FFT spectrum streaming, uncompressed
 * WAV file writing, and local clip playback using Android's standard audio APIs.
 */
class AudioCaptureEngine(private val context: Context) {

    private var mediaPlayer: MediaPlayer? = null

    @Volatile
    private var recordingOutputFile: File? = null

    @Volatile
    private var recordingDataBytes: Long = 0L

    @Volatile
    private var recordingStream: RandomAccessFile? = null

    private val clipSequence = AtomicInteger(0)

    /** Returns true when `RECORD_AUDIO` runtime permission has been granted. */
    fun hasRecordPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
    }

    /** Returns the app-specific directory holding local WAV recordings. */
    fun getRecordingsDirectory(): File {
        val baseDir = context.getExternalFilesDir(Environment.DIRECTORY_MUSIC) ?: context.filesDir
        return File(baseDir, "offstack_audio").apply { mkdirs() }
    }

    /**
     * Captures live 16-bit mono PCM audio and emits FFT-derived [SpectrumFrame]
     * snapshots. When [isRecording] returns true, scaled samples are appended to
     * the currently open WAV file.
     */
    @SuppressLint("MissingPermission")
    fun captureSpectrum(
        gainProvider: () -> Float,
        onRecordingTick: (Long) -> Unit,
        isRecordingProvider: () -> Boolean,
    ): Flow<SpectrumFrame> = flow {
        if (!hasRecordPermission()) return@flow

        val minBuffer = AudioRecord.getMinBufferSize(
            SAMPLE_RATE_HZ,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        if (minBuffer <= 0) return@flow

        val bufferSizeBytes = (minBuffer * 2).coerceAtLeast(READ_SAMPLES * 2)
        val recorder = AudioRecord(
            MediaRecorder.AudioSource.MIC,
            SAMPLE_RATE_HZ,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            bufferSizeBytes,
        )

        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            return@flow
        }

        val sampleBuffer = ShortArray(READ_SAMPLES)
        val pcmByteBuffer = ByteBuffer.allocate(READ_SAMPLES * 2).order(ByteOrder.LITTLE_ENDIAN)
        var recordingStartMillis = 0L
        var lastTickMillis = 0L

        try {
            recorder.startRecording()

            while (currentCoroutineContext().isActive) {
                val readCount = recorder.read(sampleBuffer, 0, sampleBuffer.size)
                if (readCount <= 0) continue

                val slice = if (readCount == sampleBuffer.size) {
                    sampleBuffer
                } else {
                    sampleBuffer.copyOf(readCount)
                }

                val gain = gainProvider().coerceIn(0.2f, 2.5f)
                val frame = SignalProcessing.analyzeAudioFrame(
                    samples = slice,
                    sampleRateHz = SAMPLE_RATE_HZ,
                    gainMultiplier = gain,
                )
                emit(frame)

                if (isRecordingProvider()) {
                    val now = System.currentTimeMillis()
                    if (recordingStartMillis == 0L) {
                        recordingStartMillis = now
                        lastTickMillis = 0L
                    }
                    appendPcmToActiveWav(slice, gain, pcmByteBuffer)
                    if (now - lastTickMillis >= RECORDING_TICK_INTERVAL_MS) {
                        lastTickMillis = now
                        onRecordingTick(now - recordingStartMillis)
                    }
                } else {
                    recordingStartMillis = 0L
                    lastTickMillis = 0L
                }
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Throwable) {
            // Stop gracefully if microphone is reclaimed by another process.
        } finally {
            runCatching { recorder.stop() }
            runCatching { recorder.release() }
        }
    }.flowOn(Dispatchers.IO)

    /**
     * Generates a collision-free WAV filename using millisecond precision plus
     * an atomic sequence suffix so rapid back-to-back clips never overwrite.
     */
    internal fun nextRecordingFileName(nowMillis: Long = System.currentTimeMillis()): String {
        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date(nowMillis))
        val seq = clipSequence.incrementAndGet() and 0xFFFF
        return "clip_${timestamp}_${seq}.wav"
    }

    /** Opens a fresh uncompressed WAV container ready to receive PCM frames. */
    fun startWavRecording(): AppResult<File> {
        cleanupIncompleteRecording()
        var candidateFile: File? = null
        var candidateStream: RandomAccessFile? = null

        return try {
            val file = File(getRecordingsDirectory(), nextRecordingFileName())
            candidateFile = file
            val raf = RandomAccessFile(file, "rw")
            candidateStream = raf
            // Reserve 44-byte RIFF/WAVE header until recording stops and length is known.
            raf.write(ByteArray(WAV_HEADER_BYTES))

            recordingOutputFile = file
            recordingDataBytes = 0L
            recordingStream = raf
            AppResult.Success(file)
        } catch (throwable: Throwable) {
            runCatching { candidateStream?.close() }
            runCatching { candidateFile?.delete() }
            AppResult.Error(throwable.localizedMessage ?: "Failed to create WAV file", throwable)
        }
    }

    /** Closes any dangling recording handle and deletes its partial file on disk. */
    fun cleanupIncompleteRecording() {
        val staleFile = recordingOutputFile
        val staleStream = recordingStream
        recordingOutputFile = null
        recordingStream = null
        recordingDataBytes = 0L

        runCatching { staleStream?.close() }
        if (staleFile != null && staleFile.exists()) {
            runCatching { staleFile.delete() }
        }
    }

    /** Finalizes the RIFF/WAVE header and returns indexed metadata for Room. */
    fun stopWavRecording(durationMillis: Long): AppResult<AudioRecording> {
        val file = recordingOutputFile
        val raf = recordingStream
        val dataLength = recordingDataBytes

        recordingOutputFile = null
        recordingStream = null
        recordingDataBytes = 0L

        if (file == null || raf == null) {
            return AppResult.Error("No active recording to save")
        }

        return try {
            if (dataLength <= 0L) {
                runCatching { raf.close() }
                runCatching { file.delete() }
                return AppResult.Error("Recording captured no audio samples.")
            }

            raf.seek(0)
            raf.write(buildWavHeader(dataLength))
            raf.close()

            val title = "Field Clip • ${SimpleDateFormat("MMM d HH:mm", Locale.US).format(Date())}"
            AppResult.Success(
                AudioRecording(
                    title = title,
                    filePath = file.absolutePath,
                    durationMillis = durationMillis.coerceAtLeast(500L),
                    sizeBytes = file.length(),
                    createdAtMillis = System.currentTimeMillis(),
                ),
            )
        } catch (throwable: Throwable) {
            runCatching { raf.close() }
            runCatching { file.delete() }
            AppResult.Error(throwable.localizedMessage ?: "Failed to finalize WAV header", throwable)
        }
    }

    /** Plays a local WAV clip and invokes [onFinished] when playback completes. */
    fun playClip(filePath: String, onFinished: () -> Unit): AppResult<Unit> {
        stopPlayback()
        return try {
            val player = MediaPlayer().apply {
                setDataSource(filePath)
                setOnCompletionListener {
                    stopPlayback()
                    onFinished()
                }
                prepare()
                start()
            }
            mediaPlayer = player
            AppResult.Success(Unit)
        } catch (throwable: Throwable) {
            AppResult.Error(throwable.localizedMessage ?: "Unable to play recording", throwable)
        }
    }

    /** Stops and releases any active playback session. */
    fun stopPlayback() {
        mediaPlayer?.let { player ->
            runCatching {
                if (player.isPlaying) player.stop()
                player.release()
            }
        }
        mediaPlayer = null
    }

    private fun appendPcmToActiveWav(
        samples: ShortArray,
        gain: Float,
        reusableBuffer: ByteBuffer,
    ) {
        val raf = recordingStream ?: return
        val byteCount = samples.size * 2
        val byteBuffer = if (reusableBuffer.capacity() >= byteCount) {
            reusableBuffer.clear()
            reusableBuffer
        } else {
            ByteBuffer.allocate(byteCount).order(ByteOrder.LITTLE_ENDIAN)
        }

        for (sample in samples) {
            val scaled = (sample * gain).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            byteBuffer.putShort(scaled.toShort())
        }

        val bytes = byteBuffer.array()
        runCatching {
            raf.write(bytes, 0, byteCount)
            recordingDataBytes += byteCount
        }
    }

    /** Constructs a canonical 44-byte little-endian PCM RIFF/WAVE header. */
    private fun buildWavHeader(pcmDataLength: Long): ByteArray {
        val totalDataLen = pcmDataLength + 36L
        val byteRate = SAMPLE_RATE_HZ * CHANNELS * (BITS_PER_SAMPLE / 8)

        return ByteBuffer.allocate(WAV_HEADER_BYTES).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(totalDataLen.toInt())
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16) // PCM subchunk size
            putShort(1) // PCM linear format
            putShort(CHANNELS.toShort())
            putInt(SAMPLE_RATE_HZ)
            putInt(byteRate)
            putShort((CHANNELS * BITS_PER_SAMPLE / 8).toShort())
            putShort(BITS_PER_SAMPLE.toShort())
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(pcmDataLength.toInt())
        }.array()
    }

    companion object {
        private const val SAMPLE_RATE_HZ = 22_050
        private const val CHANNELS = 1
        private const val BITS_PER_SAMPLE = 16
        private const val READ_SAMPLES = 1024
        private const val WAV_HEADER_BYTES = 44
        private const val RECORDING_TICK_INTERVAL_MS = 250L
    }
}
