package com.example.core.domain.util

import java.util.Locale

/** Decoded geographic pin shared inside a Wi-Fi Direct chat message. */
data class SharedGeoPin(
    val latitude: Double,
    val longitude: Double,
    val altitudeMeters: Double?,
    val label: String,
    val isSos: Boolean = false,
)

/**
 * Pure Kotlin codec encoding/decoding compact geographic pins and SOS distress
 * alerts sent over P2P chat.
 *
 * Formats:
 * - Standard pin: `PIN:<lat>,<lon>,<altOrEmpty>,<sanitizedLabel>`
 * - SOS alert: `SOSPIN:<lat>,<lon>,<altOrEmpty>,<sanitizedLabel>`
 */
object ChatPinCodec {

    const val PREFIX = "PIN:"
    const val SOS_PREFIX = "SOSPIN:"
    private const val MAX_LABEL_CHARS = 48

    fun isPinBody(body: String): Boolean = body.startsWith(PREFIX) || body.startsWith(SOS_PREFIX)

    fun isSosPinBody(body: String): Boolean = body.startsWith(SOS_PREFIX)

    fun encode(
        latitude: Double,
        longitude: Double,
        altitudeMeters: Double?,
        label: String = "Shared Pin",
        isSos: Boolean = false,
    ): String {
        val cleanLat = latitude.coerceIn(-90.0, 90.0)
        val cleanLon = longitude.coerceIn(-180.0, 180.0)
        val altPart = altitudeMeters?.takeIf { it.isFinite() }?.let {
            String.format(Locale.US, "%.1f", it)
        }.orEmpty()
        val defaultLabel = if (isSos) "SOS ALERT" else "Shared Pin"
        val cleanLabel = label
            .replace(",", " ")
            .replace("|", " ")
            .replace("\n", " ")
            .replace("\r", " ")
            .trim()
            .take(MAX_LABEL_CHARS)
            .ifEmpty { defaultLabel }

        val prefix = if (isSos) SOS_PREFIX else PREFIX
        return String.format(Locale.US, "%s%.6f,%.6f,%s,%s", prefix, cleanLat, cleanLon, altPart, cleanLabel)
    }

    fun decode(body: String): SharedGeoPin? {
        val isSos = body.startsWith(SOS_PREFIX)
        if (!isSos && !body.startsWith(PREFIX)) return null
        val payload = if (isSos) body.removePrefix(SOS_PREFIX) else body.removePrefix(PREFIX)
        val parts = payload.split(",", limit = 4)
        if (parts.size < 2) return null

        val lat = parts[0].trim().toDoubleOrNull()?.takeIf { it.isFinite() && it in -90.0..90.0 } ?: return null
        val lon = parts[1].trim().toDoubleOrNull()?.takeIf { it.isFinite() && it in -180.0..180.0 } ?: return null
        val alt = parts.getOrNull(2)?.trim()?.takeIf { it.isNotEmpty() }?.toDoubleOrNull()?.takeIf { it.isFinite() }
        val defaultLabel = if (isSos) "SOS ALERT" else "Shared Pin"
        val label = parts.getOrNull(3)?.trim()?.ifEmpty { defaultLabel } ?: defaultLabel

        return SharedGeoPin(
            latitude = lat,
            longitude = lon,
            altitudeMeters = alt,
            label = label.take(MAX_LABEL_CHARS),
            isSos = isSos,
        )
    }
}
