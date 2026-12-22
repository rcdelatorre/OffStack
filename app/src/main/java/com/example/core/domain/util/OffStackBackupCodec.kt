package com.example.core.domain.util

import com.example.core.common.AppResult
import com.example.core.domain.model.AudioRecording
import com.example.core.domain.model.ChecklistCategory
import com.example.core.domain.model.ChecklistItem
import com.example.core.domain.model.DeliveryStatus
import com.example.core.domain.model.DispatchMessage
import com.example.core.domain.model.FieldWaypoint
import com.example.core.domain.model.SensorLogEntry
import com.example.core.domain.model.TrackPoint
import com.example.core.domain.model.WaypointCategory
import org.json.JSONArray
import org.json.JSONObject

/** Complete snapshot of OffStack's device-local database for portable backup/restore. */
data class OffStackBackupSnapshot(
    val formatVersion: Int = CURRENT_VERSION,
    val exportedAtMillis: Long = System.currentTimeMillis(),
    val sensorLogs: List<SensorLogEntry> = emptyList(),
    val messages: List<DispatchMessage> = emptyList(),
    val waypoints: List<FieldWaypoint> = emptyList(),
    val recordings: List<AudioRecording> = emptyList(),
    val trackPoints: List<TrackPoint> = emptyList(),
    val checklistItems: List<ChecklistItem> = emptyList(),
) {
    val totalRecords: Int
        get() = sensorLogs.size + messages.size + waypoints.size + recordings.size +
            trackPoints.size + checklistItems.size

    companion object {
        const val CURRENT_VERSION = 1
    }
}

/**
 * Pure JSON serializer/deserializer for full OffStack database backups with
 * optional AES-256-GCM encryption via [P2pCryptoEngine]. Uses Android's built-in
 * `org.json` API so zero third-party dependencies are required.
 */
object OffStackBackupCodec {

    const val MAX_BACKUP_BYTES = 20 * 1024 * 1024 // 20 MB cap

    fun isEncryptedBackup(rawContent: String): Boolean {
        return P2pCryptoEngine.isEncryptedFrame(rawContent.trim())
    }

    /** Encodes [snapshot] as UTF-8 JSON, encrypting with AES-256-GCM when [passphrase] is non-blank. */
    fun encode(snapshot: OffStackBackupSnapshot, passphrase: String = ""): String {
        val root = JSONObject().apply {
            put("app", "OffStack")
            put("formatVersion", snapshot.formatVersion)
            put("exportedAtMillis", snapshot.exportedAtMillis)
            put("sensorLogs", encodeSensorLogs(snapshot.sensorLogs))
            put("messages", encodeMessages(snapshot.messages))
            put("waypoints", encodeWaypoints(snapshot.waypoints))
            put("recordings", encodeRecordings(snapshot.recordings))
            put("trackPoints", encodeTrackPoints(snapshot.trackPoints))
            put("checklistItems", encodeChecklistItems(snapshot.checklistItems))
        }

        val json = root.toString(2)
        val cleanKey = passphrase.trim()
        return if (cleanKey.isNotEmpty()) {
            P2pCryptoEngine.encrypt(json, cleanKey)
        } else {
            json
        }
    }

    /** Decodes either a plaintext JSON backup or an `ENC1:` AES-256-GCM backup archive. */
    fun decode(rawContent: String, passphrase: String = ""): AppResult<OffStackBackupSnapshot> {
        val trimmed = rawContent.trim()
        if (trimmed.isEmpty()) {
            return AppResult.Error("Backup file is empty.")
        }
        if (trimmed.length > MAX_BACKUP_BYTES) {
            return AppResult.Error("Backup file exceeds the 20 MB safety limit.")
        }

        val jsonText = if (P2pCryptoEngine.isEncryptedFrame(trimmed)) {
            val cleanKey = passphrase.trim()
            if (cleanKey.isEmpty()) {
                return AppResult.Error("This backup is encrypted. Enter the backup passphrase to restore.")
            }
            P2pCryptoEngine.decrypt(trimmed, cleanKey)
                ?: return AppResult.Error("Incorrect passphrase or corrupted encrypted backup.")
        } else {
            trimmed
        }

        return try {
            val root = JSONObject(jsonText)
            val version = root.optInt("formatVersion", 1)
            if (version <= 0 || version > 10) {
                return AppResult.Error("Unsupported backup format version ($version).")
            }

            val snapshot = OffStackBackupSnapshot(
                formatVersion = version,
                exportedAtMillis = root.optLong("exportedAtMillis", System.currentTimeMillis()),
                sensorLogs = decodeSensorLogs(root.optJSONArray("sensorLogs")),
                messages = decodeMessages(root.optJSONArray("messages")),
                waypoints = decodeWaypoints(root.optJSONArray("waypoints")),
                recordings = decodeRecordings(root.optJSONArray("recordings")),
                trackPoints = decodeTrackPoints(root.optJSONArray("trackPoints")),
                checklistItems = decodeChecklistItems(root.optJSONArray("checklistItems")),
            )
            AppResult.Success(snapshot)
        } catch (throwable: Throwable) {
            AppResult.Error("Invalid backup JSON: ${throwable.localizedMessage ?: "parse failed"}", throwable)
        }
    }

    private fun encodeSensorLogs(items: List<SensorLogEntry>): JSONArray = JSONArray().apply {
        items.forEach { e ->
            put(JSONObject().apply {
                put("timestampMillis", e.timestampMillis)
                putNullableDouble("elevationMeters", e.elevationMeters?.toDouble())
                putNullableDouble("pressureHpa", e.pressureHpa?.toDouble())
                putNullableDouble("temperatureCelsius", e.temperatureCelsius?.toDouble())
                putNullableDouble("magneticFieldUt", e.magneticFieldUt?.toDouble())
                putNullableDouble("illuminanceLux", e.illuminanceLux?.toDouble())
                put("pitchDegrees", e.pitchDegrees.toDouble())
                put("rollDegrees", e.rollDegrees.toDouble())
            })
        }
    }

    private fun decodeSensorLogs(arr: JSONArray?): List<SensorLogEntry> {
        if (arr == null) return emptyList()
        return buildList(arr.length()) {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                add(
                    SensorLogEntry(
                        timestampMillis = obj.optLong("timestampMillis", 0L),
                        elevationMeters = obj.optNullableFloat("elevationMeters"),
                        pressureHpa = obj.optNullableFloat("pressureHpa"),
                        temperatureCelsius = obj.optNullableFloat("temperatureCelsius"),
                        magneticFieldUt = obj.optNullableFloat("magneticFieldUt"),
                        illuminanceLux = obj.optNullableFloat("illuminanceLux"),
                        pitchDegrees = obj.optDouble("pitchDegrees", 0.0).toFloat(),
                        rollDegrees = obj.optDouble("rollDegrees", 0.0).toFloat(),
                    ),
                )
            }
        }
    }

    private fun encodeMessages(items: List<DispatchMessage>): JSONArray = JSONArray().apply {
        items.forEach { m ->
            put(JSONObject().apply {
                put("sender", m.sender)
                put("body", m.body)
                put("timestampMillis", m.timestampMillis)
                put("isSelf", m.isSelf)
                put("transport", m.transport)
                put("msgId", m.msgId)
                put("deliveryStatus", m.deliveryStatus)
            })
        }
    }

    private fun decodeMessages(arr: JSONArray?): List<DispatchMessage> {
        if (arr == null) return emptyList()
        return buildList(arr.length()) {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val body = obj.optString("body").takeIf { it.isNotBlank() } ?: continue
                add(
                    DispatchMessage(
                        sender = obj.optString("sender", "Peer").ifBlank { "Peer" },
                        body = body,
                        timestampMillis = obj.optLong("timestampMillis", System.currentTimeMillis()),
                        isSelf = obj.optBoolean("isSelf", false),
                        transport = obj.optString("transport", "Restored Backup"),
                        msgId = obj.optString("msgId", ""),
                        deliveryStatus = obj.optString("deliveryStatus", DeliveryStatus.LOCAL),
                    ),
                )
            }
        }
    }

    private fun encodeWaypoints(items: List<FieldWaypoint>): JSONArray = JSONArray().apply {
        items.forEach { w ->
            put(JSONObject().apply {
                put("label", w.label)
                put("note", w.note)
                put("latitude", w.latitude)
                put("longitude", w.longitude)
                putNullableDouble("altitudeMeters", w.altitudeMeters)
                put("createdAtMillis", w.createdAtMillis)
                put("category", w.category.name)
            })
        }
    }

    private fun decodeWaypoints(arr: JSONArray?): List<FieldWaypoint> {
        if (arr == null) return emptyList()
        return buildList(arr.length()) {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val lat = obj.optDouble("latitude", Double.NaN)
                val lon = obj.optDouble("longitude", Double.NaN)
                if (!lat.isFinite() || !lon.isFinite() || lat !in -90.0..90.0 || lon !in -180.0..180.0) continue
                add(
                    FieldWaypoint(
                        label = obj.optString("label", "Pin").ifBlank { "Pin" },
                        note = obj.optString("note", ""),
                        latitude = lat,
                        longitude = lon,
                        altitudeMeters = obj.optNullableDouble("altitudeMeters"),
                        createdAtMillis = obj.optLong("createdAtMillis", System.currentTimeMillis()),
                        category = WaypointCategory.fromStorage(obj.optString("category", "")),
                    ),
                )
            }
        }
    }

    private fun encodeRecordings(items: List<AudioRecording>): JSONArray = JSONArray().apply {
        items.forEach { r ->
            put(JSONObject().apply {
                put("title", r.title)
                put("filePath", r.filePath)
                put("durationMillis", r.durationMillis)
                put("sizeBytes", r.sizeBytes)
                put("createdAtMillis", r.createdAtMillis)
            })
        }
    }

    private fun decodeRecordings(arr: JSONArray?): List<AudioRecording> {
        if (arr == null) return emptyList()
        return buildList(arr.length()) {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val path = obj.optString("filePath").takeIf { it.isNotBlank() } ?: continue
                add(
                    AudioRecording(
                        title = obj.optString("title", "Field Clip"),
                        filePath = path,
                        durationMillis = obj.optLong("durationMillis", 0L).coerceAtLeast(0L),
                        sizeBytes = obj.optLong("sizeBytes", 0L).coerceAtLeast(0L),
                        createdAtMillis = obj.optLong("createdAtMillis", System.currentTimeMillis()),
                    ),
                )
            }
        }
    }

    private fun encodeTrackPoints(items: List<TrackPoint>): JSONArray = JSONArray().apply {
        items.forEach { t ->
            put(JSONObject().apply {
                put("latitude", t.latitude)
                put("longitude", t.longitude)
                putNullableDouble("altitudeMeters", t.altitudeMeters)
                put("accuracyMeters", t.accuracyMeters.toDouble())
                put("timestampMillis", t.timestampMillis)
            })
        }
    }

    private fun decodeTrackPoints(arr: JSONArray?): List<TrackPoint> {
        if (arr == null) return emptyList()
        return buildList(arr.length()) {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val lat = obj.optDouble("latitude", Double.NaN)
                val lon = obj.optDouble("longitude", Double.NaN)
                if (!lat.isFinite() || !lon.isFinite() || lat !in -90.0..90.0 || lon !in -180.0..180.0) continue
                add(
                    TrackPoint(
                        latitude = lat,
                        longitude = lon,
                        altitudeMeters = obj.optNullableDouble("altitudeMeters"),
                        accuracyMeters = obj.optDouble("accuracyMeters", 0.0).toFloat(),
                        timestampMillis = obj.optLong("timestampMillis", 0L),
                    ),
                )
            }
        }
    }

    private fun encodeChecklistItems(items: List<ChecklistItem>): JSONArray = JSONArray().apply {
        items.forEach { item ->
            put(JSONObject().apply {
                put("title", item.title)
                put("category", item.category.name)
                put("isChecked", item.isChecked)
                put("createdAtMillis", item.createdAtMillis)
            })
        }
    }

    private fun decodeChecklistItems(arr: JSONArray?): List<ChecklistItem> {
        if (arr == null) return emptyList()
        return buildList(arr.length()) {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val title = obj.optString("title").trim().takeIf { it.isNotEmpty() } ?: continue
                add(
                    ChecklistItem(
                        title = title.take(80),
                        category = ChecklistCategory.fromStorage(obj.optString("category", "")),
                        isChecked = obj.optBoolean("isChecked", false),
                        createdAtMillis = obj.optLong("createdAtMillis", System.currentTimeMillis()),
                    ),
                )
            }
        }
    }

    private fun JSONObject.putNullableDouble(key: String, value: Double?) {
        if (value != null && value.isFinite()) {
            put(key, value)
        } else {
            put(key, JSONObject.NULL)
        }
    }

    private fun JSONObject.optNullableDouble(key: String): Double? {
        if (!has(key) || isNull(key)) return null
        return optDouble(key, Double.NaN).takeIf { it.isFinite() }
    }

    private fun JSONObject.optNullableFloat(key: String): Float? {
        return optNullableDouble(key)?.toFloat()
    }
}
