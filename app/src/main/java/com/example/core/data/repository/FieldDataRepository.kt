package com.example.core.data.repository

import androidx.room.withTransaction
import com.example.core.common.AppResult
import com.example.core.common.DispatchersProvider
import com.example.core.data.local.OffStackDatabase
import com.example.core.data.local.toDomain
import com.example.core.data.local.toEntity
import com.example.core.domain.model.AudioRecording
import com.example.core.domain.model.ChecklistItem
import com.example.core.domain.model.DispatchMessage
import com.example.core.domain.model.FieldWaypoint
import com.example.core.domain.model.SavedTrip
import com.example.core.domain.model.SensorLogEntry
import com.example.core.domain.model.TrackPoint
import com.example.core.domain.util.OffStackBackupSnapshot
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Single source of truth for OffStack's device-local records persisted in Room.
 * Exposes reactive [Flow] streams for read operations and typed [AppResult]
 * outcomes for mutating writes and deletions.
 */
class FieldDataRepository(
    private val database: OffStackDatabase,
    private val dispatchers: DispatchersProvider,
) {

    fun observeSensorLogs(): Flow<List<SensorLogEntry>> {
        return database.sensorLogDao().observeLogs().map { rows ->
            rows.map { it.toDomain() }
        }
    }

    fun observeSensorLogCount(): Flow<Int> = database.sensorLogDao().observeCount()

    fun observeMessages(): Flow<List<DispatchMessage>> {
        return database.dispatchMessageDao().observeMessages().map { rows ->
            rows.map { it.toDomain() }
        }
    }

    fun observeWaypoints(): Flow<List<FieldWaypoint>> {
        return database.fieldWaypointDao().observeWaypoints().map { rows ->
            rows.map { it.toDomain() }
        }
    }

    fun observeRecordings(): Flow<List<AudioRecording>> {
        return database.audioRecordingDao().observeRecordings().map { rows ->
            rows.map { it.toDomain() }
        }
    }

    fun observeRecordingCount(): Flow<Int> = database.audioRecordingDao().observeCount()

    fun observeTrackPoints(): Flow<List<TrackPoint>> {
        return database.trackPointDao().observeTrackPoints().map { rows ->
            rows.map { it.toDomain() }
        }
    }

    fun observeChecklistItems(): Flow<List<ChecklistItem>> {
        return database.checklistItemDao().observeItems().map { rows ->
            rows.map { it.toDomain() }
        }
    }

    fun observeSavedTrips(): Flow<List<SavedTrip>> {
        return database.savedTripDao().observeTrips().map { rows ->
            rows.map { it.toDomain() }
        }
    }

    suspend fun saveSensorLog(entry: SensorLogEntry): AppResult<Long> = runIoCatching("Unable to save sensor log") {
        database.sensorLogDao().insert(entry.toEntity())
    }

    suspend fun deleteSensorLog(id: Long): AppResult<Unit> = runIoCatching("Unable to delete sensor log") {
        database.sensorLogDao().deleteById(id)
    }

    suspend fun clearSensorLogs(): AppResult<Unit> = runIoCatching("Unable to clear sensor logs") {
        database.sensorLogDao().clearAll()
    }

    suspend fun saveMessage(message: DispatchMessage): AppResult<Long> = runIoCatching("Unable to save dispatch message") {
        database.dispatchMessageDao().insert(message.toEntity())
    }

    suspend fun clearMessages(): AppResult<Unit> = runIoCatching("Unable to clear dispatch log") {
        database.dispatchMessageDao().clearAll()
    }

    suspend fun saveWaypoint(waypoint: FieldWaypoint): AppResult<Long> = runIoCatching("Unable to save waypoint") {
        database.fieldWaypointDao().insert(waypoint.toEntity())
    }

    suspend fun deleteWaypoint(id: Long): AppResult<Unit> = runIoCatching("Unable to delete waypoint") {
        database.fieldWaypointDao().deleteById(id)
    }

    suspend fun saveRecording(recording: AudioRecording): AppResult<Long> = runIoCatching("Unable to index audio clip") {
        database.audioRecordingDao().insert(recording.toEntity())
    }

    suspend fun renameRecording(id: Long, newTitle: String): AppResult<Unit> = runIoCatching("Unable to rename audio clip") {
        val sanitized = newTitle.trim().take(80)
        require(sanitized.isNotEmpty()) { "Clip name cannot be empty." }
        database.audioRecordingDao().renameById(id, sanitized)
    }

    suspend fun deleteRecording(recording: AudioRecording): AppResult<Unit> = runIoCatching("Unable to delete audio clip") {
        val file = File(recording.filePath)
        if (file.exists()) {
            file.delete()
        }
        database.audioRecordingDao().deleteById(recording.id)
    }

    suspend fun saveTrackPoint(point: TrackPoint): AppResult<Long> = runIoCatching("Unable to save track point") {
        database.trackPointDao().insert(point.toEntity())
    }

    suspend fun clearTrackPoints(): AppResult<Unit> = runIoCatching("Unable to clear track log") {
        database.trackPointDao().clearAll()
    }

    suspend fun saveTrip(trip: SavedTrip): AppResult<Long> = runIoCatching("Unable to save trip") {
        val cleanName = trip.name.trim().take(60)
        require(cleanName.isNotEmpty()) { "Trip name cannot be empty." }
        database.savedTripDao().insert(trip.copy(name = cleanName, note = trip.note.trim().take(200)).toEntity())
    }

    suspend fun renameTrip(id: Long, newName: String, newNote: String): AppResult<Unit> =
        runIoCatching("Unable to rename saved trip") {
            val cleanName = newName.trim().take(60)
            require(cleanName.isNotEmpty()) { "Trip name cannot be empty." }
            database.savedTripDao().updateMetaById(id, cleanName, newNote.trim().take(200))
        }

    suspend fun deleteTrip(id: Long): AppResult<Unit> = runIoCatching("Unable to delete saved trip") {
        database.savedTripDao().deleteById(id)
    }

    suspend fun saveChecklistItem(item: ChecklistItem): AppResult<Long> = runIoCatching("Unable to save checklist item") {
        database.checklistItemDao().insert(item.toEntity())
    }

    suspend fun saveChecklistItems(items: List<ChecklistItem>): AppResult<Unit> = runIoCatching("Unable to save checklist items") {
        database.checklistItemDao().insertAll(items.map { it.toEntity() })
    }

    suspend fun toggleChecklistItem(id: Long, isChecked: Boolean): AppResult<Unit> =
        runIoCatching("Unable to update checklist item") {
            database.checklistItemDao().updateCheckedById(id, isChecked)
        }

    suspend fun deleteChecklistItem(id: Long): AppResult<Unit> = runIoCatching("Unable to delete checklist item") {
        database.checklistItemDao().deleteById(id)
    }

    suspend fun resetChecklistChecks(): AppResult<Unit> = runIoCatching("Unable to reset checklist") {
        database.checklistItemDao().resetAllChecks()
    }

    suspend fun clearChecklist(): AppResult<Unit> = runIoCatching("Unable to clear checklist") {
        database.checklistItemDao().clearAll()
    }

    suspend fun updateMessageStatusByMsgId(msgId: String, status: String): AppResult<Unit> =
        runIoCatching("Unable to update delivery status") {
            database.dispatchMessageDao().updateStatusByMsgId(msgId, status)
        }

    suspend fun updateMessageStatusById(
        id: Long,
        status: String,
        transport: String,
    ): AppResult<Unit> = runIoCatching("Unable to update message status") {
        database.dispatchMessageDao().updateStatusById(id, status, transport)
    }

    /** Captures a consistent snapshot of all local database tables for JSON backup export. */
    suspend fun exportBackupSnapshot(): AppResult<OffStackBackupSnapshot> =
        runIoCatching("Unable to build backup snapshot") {
            database.withTransaction {
                OffStackBackupSnapshot(
                    exportedAtMillis = System.currentTimeMillis(),
                    sensorLogs = database.sensorLogDao().getAll().map { it.toDomain() },
                    messages = database.dispatchMessageDao().getAll().map { it.toDomain() },
                    waypoints = database.fieldWaypointDao().getAll().map { it.toDomain() },
                    recordings = database.audioRecordingDao().getAll().map { it.toDomain() },
                    trackPoints = database.trackPointDao().getAll().map { it.toDomain() },
                    checklistItems = database.checklistItemDao().getAll().map { it.toDomain() },
                )
            }
        }

    /** Restores a backup snapshot inside a single atomic Room transaction. */
    suspend fun restoreBackupSnapshot(
        snapshot: OffStackBackupSnapshot,
        replaceExisting: Boolean,
    ): AppResult<Int> = runIoCatching("Unable to restore backup") {
        database.withTransaction {
            if (replaceExisting) {
                database.sensorLogDao().clearAll()
                database.dispatchMessageDao().clearAll()
                database.fieldWaypointDao().clearAll()
                database.audioRecordingDao().clearAll()
                database.trackPointDao().clearAll()
                database.checklistItemDao().clearAll()
            }

            if (snapshot.sensorLogs.isNotEmpty()) {
                database.sensorLogDao().insertAll(snapshot.sensorLogs.map { it.copy(id = 0L).toEntity() })
            }
            if (snapshot.messages.isNotEmpty()) {
                database.dispatchMessageDao().insertAll(snapshot.messages.map { it.copy(id = 0L).toEntity() })
            }
            if (snapshot.waypoints.isNotEmpty()) {
                database.fieldWaypointDao().insertAll(snapshot.waypoints.map { it.copy(id = 0L).toEntity() })
            }
            if (snapshot.recordings.isNotEmpty()) {
                database.audioRecordingDao().insertAll(snapshot.recordings.map { it.copy(id = 0L).toEntity() })
            }
            if (snapshot.trackPoints.isNotEmpty()) {
                database.trackPointDao().insertAll(snapshot.trackPoints.map { it.copy(id = 0L).toEntity() })
            }
            if (snapshot.checklistItems.isNotEmpty()) {
                database.checklistItemDao().insertAll(snapshot.checklistItems.map { it.copy(id = 0L).toEntity() })
            }
            snapshot.totalRecords
        }
    }

    private suspend fun <T> runIoCatching(
        fallbackMessage: String,
        block: suspend () -> T,
    ): AppResult<T> = withContext(dispatchers.io) {
        try {
            AppResult.Success(block())
        } catch (throwable: Throwable) {
            AppResult.Error(throwable.localizedMessage ?: fallbackMessage, throwable)
        }
    }
}
