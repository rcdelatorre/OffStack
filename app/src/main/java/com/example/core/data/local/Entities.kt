package com.example.core.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.example.core.domain.model.AudioRecording
import com.example.core.domain.model.ChecklistCategory
import com.example.core.domain.model.ChecklistItem
import com.example.core.domain.model.DeliveryStatus
import com.example.core.domain.model.DispatchMessage
import com.example.core.domain.model.FieldWaypoint
import com.example.core.domain.model.SavedTrip
import com.example.core.domain.model.SensorLogEntry
import com.example.core.domain.model.TrackPoint
import com.example.core.domain.model.WaypointCategory

/** Room entity storing a single sensor telemetry snapshot. */
@Entity(tableName = "sensor_logs")
data class SensorLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val timestampMillis: Long,
    val elevationMeters: Float?,
    val pressureHpa: Float?,
    val temperatureCelsius: Float?,
    val magneticFieldUt: Float?,
    val illuminanceLux: Float?,
    val pitchDegrees: Float,
    val rollDegrees: Float,
)

/** Room entity storing local field dispatch notes and Wi-Fi Direct messages. */
@Entity(tableName = "dispatch_messages")
data class DispatchMessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val sender: String,
    val body: String,
    val timestampMillis: Long,
    val isSelf: Boolean,
    val transport: String,
    val msgId: String = "",
    val deliveryStatus: String = DeliveryStatus.LOCAL,
)

/** Room entity storing offline GPS waypoints. */
@Entity(tableName = "field_waypoints")
data class FieldWaypointEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val label: String,
    val note: String,
    val latitude: Double,
    val longitude: Double,
    val altitudeMeters: Double?,
    val createdAtMillis: Long,
    val category: String = WaypointCategory.GENERAL.name,
)

/** Room entity indexing uncompressed WAV recordings stored on disk. */
@Entity(tableName = "audio_recordings")
data class AudioRecordingEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val title: String,
    val filePath: String,
    val durationMillis: Long,
    val sizeBytes: Long,
    val createdAtMillis: Long,
)

/** Room entity storing GNSS breadcrumbs recorded during background field tracking. */
@Entity(tableName = "track_points")
data class TrackPointEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val latitude: Double,
    val longitude: Double,
    val altitudeMeters: Double?,
    val accuracyMeters: Float,
    val timestampMillis: Long,
)

/** Room entity storing offline field checklist and gear-kit entries. */
@Entity(tableName = "checklist_items")
data class ChecklistItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val title: String,
    val category: String = ChecklistCategory.ESSENTIALS.name,
    val isChecked: Boolean = false,
    val createdAtMillis: Long,
)

/** Room entity storing archived named GPS trips independently of live `track_points`. */
@Entity(tableName = "saved_trips")
data class SavedTripEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val note: String = "",
    val createdAtMillis: Long,
    val pointCount: Int,
    val totalDistanceMeters: Double,
    val elapsedMillis: Long,
    val elevationGainMeters: Double,
    val pointsJson: String,
)

// Explicit mappers keep Room entities completely decoupled from UI & domain layers.

fun SensorLogEntity.toDomain(): SensorLogEntry = SensorLogEntry(
    id = id,
    timestampMillis = timestampMillis,
    elevationMeters = elevationMeters,
    pressureHpa = pressureHpa,
    temperatureCelsius = temperatureCelsius,
    magneticFieldUt = magneticFieldUt,
    illuminanceLux = illuminanceLux,
    pitchDegrees = pitchDegrees,
    rollDegrees = rollDegrees,
)

fun SensorLogEntry.toEntity(): SensorLogEntity = SensorLogEntity(
    id = id,
    timestampMillis = timestampMillis,
    elevationMeters = elevationMeters,
    pressureHpa = pressureHpa,
    temperatureCelsius = temperatureCelsius,
    magneticFieldUt = magneticFieldUt,
    illuminanceLux = illuminanceLux,
    pitchDegrees = pitchDegrees,
    rollDegrees = rollDegrees,
)

fun DispatchMessageEntity.toDomain(): DispatchMessage = DispatchMessage(
    id = id,
    sender = sender,
    body = body,
    timestampMillis = timestampMillis,
    isSelf = isSelf,
    transport = transport,
    msgId = msgId,
    deliveryStatus = deliveryStatus,
)

fun DispatchMessage.toEntity(): DispatchMessageEntity = DispatchMessageEntity(
    id = id,
    sender = sender,
    body = body,
    timestampMillis = timestampMillis,
    isSelf = isSelf,
    transport = transport,
    msgId = msgId,
    deliveryStatus = deliveryStatus,
)

fun FieldWaypointEntity.toDomain(): FieldWaypoint = FieldWaypoint(
    id = id,
    label = label,
    note = note,
    latitude = latitude,
    longitude = longitude,
    altitudeMeters = altitudeMeters,
    createdAtMillis = createdAtMillis,
    category = WaypointCategory.fromStorage(category),
)

fun FieldWaypoint.toEntity(): FieldWaypointEntity = FieldWaypointEntity(
    id = id,
    label = label,
    note = note,
    latitude = latitude,
    longitude = longitude,
    altitudeMeters = altitudeMeters,
    createdAtMillis = createdAtMillis,
    category = category.name,
)

fun AudioRecordingEntity.toDomain(): AudioRecording = AudioRecording(
    id = id,
    title = title,
    filePath = filePath,
    durationMillis = durationMillis,
    sizeBytes = sizeBytes,
    createdAtMillis = createdAtMillis,
)

fun AudioRecording.toEntity(): AudioRecordingEntity = AudioRecordingEntity(
    id = id,
    title = title,
    filePath = filePath,
    durationMillis = durationMillis,
    sizeBytes = sizeBytes,
    createdAtMillis = createdAtMillis,
)

fun TrackPointEntity.toDomain(): TrackPoint = TrackPoint(
    id = id,
    latitude = latitude,
    longitude = longitude,
    altitudeMeters = altitudeMeters,
    accuracyMeters = accuracyMeters,
    timestampMillis = timestampMillis,
)

fun TrackPoint.toEntity(): TrackPointEntity = TrackPointEntity(
    id = id,
    latitude = latitude,
    longitude = longitude,
    altitudeMeters = altitudeMeters,
    accuracyMeters = accuracyMeters,
    timestampMillis = timestampMillis,
)

fun ChecklistItemEntity.toDomain(): ChecklistItem = ChecklistItem(
    id = id,
    title = title,
    category = ChecklistCategory.fromStorage(category),
    isChecked = isChecked,
    createdAtMillis = createdAtMillis,
)

fun ChecklistItem.toEntity(): ChecklistItemEntity = ChecklistItemEntity(
    id = id,
    title = title,
    category = category.name,
    isChecked = isChecked,
    createdAtMillis = createdAtMillis,
)

fun SavedTripEntity.toDomain(): SavedTrip = SavedTrip(
    id = id,
    name = name,
    note = note,
    createdAtMillis = createdAtMillis,
    pointCount = pointCount,
    totalDistanceMeters = totalDistanceMeters,
    elapsedMillis = elapsedMillis,
    elevationGainMeters = elevationGainMeters,
    pointsJson = pointsJson,
)

fun SavedTrip.toEntity(): SavedTripEntity = SavedTripEntity(
    id = id,
    name = name,
    note = note,
    createdAtMillis = createdAtMillis,
    pointCount = pointCount,
    totalDistanceMeters = totalDistanceMeters,
    elapsedMillis = elapsedMillis,
    elevationGainMeters = elevationGainMeters,
    pointsJson = pointsJson,
)
