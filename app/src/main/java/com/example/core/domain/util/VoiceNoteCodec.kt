package com.example.core.domain.util

import com.example.core.common.AppResult
import java.util.Base64

/** Decoded incoming voice-note payload ready to be written to local WAV storage. */
data class DecodedVoiceWire(
    val title: String,
    val durationMillis: Long,
    val wavBytes: ByteArray,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is DecodedVoiceWire) return false
        return title == other.title &&
            durationMillis == other.durationMillis &&
            wavBytes.contentEquals(other.wavBytes)
    }

    override fun hashCode(): Int {
        var result = title.hashCode()
        result = 31 * result + durationMillis.hashCode()
        result = 31 * result + wavBytes.contentHashCode()
        return result
    }
}

/** Compact local reference stored inside Room `dispatch_messages.body`. */
data class VoiceNoteRef(
    val title: String,
    val durationMillis: Long,
    val filePath: String,
)

/**
 * Pure Kotlin codec for bounded Base64-encoded WAV voice notes sent over
 * Wi-Fi Direct TCP sockets alongside compact disk-backed Room references.
 *
 * - Wire payload (inside `VOICE|msgId|sender|<payload>`):
 *   `VOICE:<durationMs>,<sanitizedTitle>,<base64WavBytes>`
 * - Room reference (stored in `dispatch_messages.body`):
 *   `VOICEREF:<durationMs>,<filePath>,<sanitizedTitle>`
 */
object VoiceNoteCodec {

    const val WIRE_PREFIX = "VOICE:"
    const val REF_PREFIX = "VOICEREF:"
    const val MAX_VOICE_BYTES = 512 * 1024 // 512 KB (~11.6s @ 22.05kHz 16-bit mono PCM)
    const val MAX_TITLE_CHARS = 48
    const val MAX_WIRE_PAYLOAD_CHARS = 700_000

    fun isVoiceWireBody(body: String): Boolean = body.startsWith(WIRE_PREFIX)

    fun isVoiceRefBody(body: String): Boolean = body.startsWith(REF_PREFIX)

    /** Encodes a WAV byte array into a bounded single-line P2P wire payload. */
    fun encodeWirePayload(
        title: String,
        durationMillis: Long,
        wavBytes: ByteArray,
    ): AppResult<String> {
        if (wavBytes.isEmpty()) {
            return AppResult.Error("Voice note file is empty.")
        }
        if (wavBytes.size > MAX_VOICE_BYTES) {
            return AppResult.Error("Clip exceeds 512 KB P2P voice-note limit.")
        }
        val cleanTitle = sanitizeField(title).ifEmpty { "Voice Note" }
        val safeDuration = durationMillis.coerceAtLeast(0L)
        val encoded = Base64.getEncoder().withoutPadding().encodeToString(wavBytes)
        val payload = "$WIRE_PREFIX$safeDuration,$cleanTitle,$encoded"
        if (payload.length > MAX_WIRE_PAYLOAD_CHARS) {
            return AppResult.Error("Encoded voice note exceeds socket frame limit.")
        }
        return AppResult.Success(payload)
    }

    /** Decodes a bounded `VOICE:` wire payload or returns `null` when invalid/oversized. */
    fun decodeWirePayload(body: String): DecodedVoiceWire? {
        if (!body.startsWith(WIRE_PREFIX) || body.length > MAX_WIRE_PAYLOAD_CHARS) return null
        val content = body.removePrefix(WIRE_PREFIX)
        val parts = content.split(",", limit = 3)
        if (parts.size != 3) return null

        val duration = parts[0].trim().toLongOrNull()?.coerceAtLeast(0L) ?: return null
        val title = sanitizeField(parts[1]).ifEmpty { "Voice Note" }
        val base64 = parts[2].trim()
        if (base64.isEmpty()) return null

        val decoded = runCatching { Base64.getDecoder().decode(base64) }.getOrNull() ?: return null
        if (decoded.isEmpty() || decoded.size > MAX_VOICE_BYTES) return null

        return DecodedVoiceWire(
            title = title,
            durationMillis = duration,
            wavBytes = decoded,
        )
    }

    /** Formats a compact disk-backed reference string for Room storage. */
    fun encodeLocalRef(
        title: String,
        durationMillis: Long,
        filePath: String,
    ): String {
        val cleanTitle = sanitizeField(title).ifEmpty { "Voice Note" }
        val cleanPath = filePath.replace("\n", "").replace("\r", "").replace(",", "%2C")
        val safeDuration = durationMillis.coerceAtLeast(0L)
        return "$REF_PREFIX$safeDuration,$cleanPath,$cleanTitle"
    }

    /** Parses a compact `VOICEREF:` Room reference back into structured metadata. */
    fun decodeLocalRef(body: String): VoiceNoteRef? {
        if (!body.startsWith(REF_PREFIX)) return null
        val content = body.removePrefix(REF_PREFIX)
        val parts = content.split(",", limit = 3)
        if (parts.size < 2) return null

        val duration = parts[0].trim().toLongOrNull()?.coerceAtLeast(0L) ?: return null
        val path = parts[1].replace("%2C", ",").trim()
        if (path.isEmpty()) return null
        val title = parts.getOrNull(2)?.let(::sanitizeField)?.ifEmpty { "Voice Note" } ?: "Voice Note"

        return VoiceNoteRef(
            title = title,
            durationMillis = duration,
            filePath = path,
        )
    }

    private fun sanitizeField(input: String): String {
        return input
            .replace(",", " ")
            .replace("|", " ")
            .replace("\r", " ")
            .replace("\n", " ")
            .trim()
            .take(MAX_TITLE_CHARS)
    }
}
