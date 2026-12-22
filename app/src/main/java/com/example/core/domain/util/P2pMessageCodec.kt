package com.example.core.domain.util

/**
 * Pure Kotlin wire protocol for newline-delimited UTF-8 chat frames sent over
 * Wi-Fi Direct TCP sockets. Strictly strips control characters, caps frame
 * length, and rejects malformed packets so socket peers cannot exhaust memory.
 */
object P2pMessageCodec {

    const val MAX_ID_CHARS = 32
    const val MAX_SENDER_CHARS = 48
    const val MAX_BODY_CHARS = 1_024
    private const val DELIMITER = "|"
    private const val TYPE_MSG = "MSG"
    private const val TYPE_ACK = "ACK"
    private const val TYPE_VOICE = "VOICE"

    data class DecodedFrame(
        val sender: String,
        val body: String,
        val msgId: String = "",
        val isAck: Boolean = false,
        val isVoice: Boolean = false,
    )

    /** Encodes a sender and body (and optional [msgId]) into a single newline-free frame. */
    fun encode(sender: String, body: String, msgId: String = ""): String {
        val cleanSender = sanitize(sender, MAX_SENDER_CHARS).ifEmpty { "Peer" }
        val cleanBody = sanitize(body, MAX_BODY_CHARS)
        val cleanId = sanitize(msgId, MAX_ID_CHARS)
        return if (cleanId.isNotEmpty()) {
            "$TYPE_MSG$DELIMITER$cleanId$DELIMITER$cleanSender$DELIMITER$cleanBody"
        } else {
            "$cleanSender$DELIMITER$cleanBody"
        }
    }

    /** Encodes a bounded voice-note wire frame containing a [VoiceNoteCodec] payload. */
    fun encodeVoice(sender: String, voicePayload: String, msgId: String = ""): String {
        val cleanSender = sanitize(sender, MAX_SENDER_CHARS).ifEmpty { "Peer" }
        val cleanId = sanitize(msgId, MAX_ID_CHARS)
        val cleanPayload = sanitize(voicePayload, VoiceNoteCodec.MAX_WIRE_PAYLOAD_CHARS)
        return "$TYPE_VOICE$DELIMITER$cleanId$DELIMITER$cleanSender$DELIMITER$cleanPayload"
    }

    /** Encodes a delivery receipt frame confirming receipt of [msgId]. */
    fun encodeAck(msgId: String, sender: String): String {
        val cleanId = sanitize(msgId, MAX_ID_CHARS)
        val cleanSender = sanitize(sender, MAX_SENDER_CHARS).ifEmpty { "Peer" }
        return "$TYPE_ACK$DELIMITER$cleanId$DELIMITER$cleanSender"
    }

    /** Decodes a single wire frame or returns `null` when malformed or empty. */
    fun decode(rawLine: String): DecodedFrame? {
        if (rawLine.isBlank()) return null

        if (rawLine.startsWith("$TYPE_VOICE$DELIMITER")) {
            val maxVoiceFrame = MAX_ID_CHARS + MAX_SENDER_CHARS + VoiceNoteCodec.MAX_WIRE_PAYLOAD_CHARS + 32
            if (rawLine.length > maxVoiceFrame) return null
            val parts = rawLine.split(DELIMITER, limit = 4)
            if (parts.size < 4) return null
            val msgId = sanitize(parts[1], MAX_ID_CHARS)
            val sender = sanitize(parts[2], MAX_SENDER_CHARS)
            val payload = sanitize(parts[3], VoiceNoteCodec.MAX_WIRE_PAYLOAD_CHARS)
            if (sender.isEmpty() || !VoiceNoteCodec.isVoiceWireBody(payload)) return null
            return DecodedFrame(sender = sender, body = payload, msgId = msgId, isVoice = true)
        }

        if (rawLine.length > (MAX_ID_CHARS + MAX_SENDER_CHARS + MAX_BODY_CHARS + 32)) {
            return null
        }

        if (rawLine.startsWith("$TYPE_ACK$DELIMITER")) {
            val parts = rawLine.split(DELIMITER, limit = 3)
            if (parts.size < 2) return null
            val msgId = sanitize(parts[1], MAX_ID_CHARS)
            val sender = sanitize(parts.getOrNull(2).orEmpty(), MAX_SENDER_CHARS).ifEmpty { "Peer" }
            if (msgId.isEmpty()) return null
            return DecodedFrame(sender = sender, body = "", msgId = msgId, isAck = true)
        }

        if (rawLine.startsWith("$TYPE_MSG$DELIMITER")) {
            val parts = rawLine.split(DELIMITER, limit = 4)
            if (parts.size < 4) return null
            val msgId = sanitize(parts[1], MAX_ID_CHARS)
            val sender = sanitize(parts[2], MAX_SENDER_CHARS)
            val body = sanitize(parts[3], MAX_BODY_CHARS)
            if (sender.isEmpty() || body.isEmpty()) return null
            return DecodedFrame(sender = sender, body = body, msgId = msgId, isAck = false)
        }

        val sepIndex = rawLine.indexOf(DELIMITER)
        if (sepIndex <= 0 || sepIndex >= rawLine.lastIndex) {
            return null
        }

        val sender = sanitize(rawLine.substring(0, sepIndex), MAX_SENDER_CHARS)
        val body = sanitize(rawLine.substring(sepIndex + 1), MAX_BODY_CHARS)

        if (sender.isEmpty() || body.isEmpty()) return null
        return DecodedFrame(sender = sender, body = body)
    }

    private fun sanitize(input: String, maxChars: Int): String {
        return input
            .replace("\r", " ")
            .replace("\n", " ")
            .replace(DELIMITER, " ")
            .trim()
            .take(maxChars)
    }
}
