package com.example.core.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/** Data access object for recorded sensor telemetry snapshots. */
@Dao
interface SensorLogDao {

    @Query("SELECT * FROM sensor_logs ORDER BY timestampMillis DESC LIMIT 200")
    fun observeLogs(): Flow<List<SensorLogEntity>>

    @Query("SELECT * FROM sensor_logs ORDER BY timestampMillis DESC")
    suspend fun getAll(): List<SensorLogEntity>

    @Query("SELECT COUNT(*) FROM sensor_logs")
    fun observeCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entry: SensorLogEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(entries: List<SensorLogEntity>)

    @Query("DELETE FROM sensor_logs WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM sensor_logs")
    suspend fun clearAll()
}

/** Data access object for offline dispatch logs and Wi-Fi Direct messages. */
@Dao
interface DispatchMessageDao {

    @Query("SELECT * FROM dispatch_messages ORDER BY timestampMillis ASC")
    fun observeMessages(): Flow<List<DispatchMessageEntity>>

    @Query("SELECT * FROM dispatch_messages ORDER BY timestampMillis ASC")
    suspend fun getAll(): List<DispatchMessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(message: DispatchMessageEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(messages: List<DispatchMessageEntity>)

    @Query("UPDATE dispatch_messages SET deliveryStatus = :status WHERE msgId = :msgId AND msgId != ''")
    suspend fun updateStatusByMsgId(msgId: String, status: String)

    @Query("UPDATE dispatch_messages SET deliveryStatus = :status, transport = :transport WHERE id = :id")
    suspend fun updateStatusById(id: Long, status: String, transport: String)

    @Query("DELETE FROM dispatch_messages")
    suspend fun clearAll()
}

/** Data access object for offline saved field waypoints. */
@Dao
interface FieldWaypointDao {

    @Query("SELECT * FROM field_waypoints ORDER BY createdAtMillis DESC")
    fun observeWaypoints(): Flow<List<FieldWaypointEntity>>

    @Query("SELECT * FROM field_waypoints ORDER BY createdAtMillis DESC")
    suspend fun getAll(): List<FieldWaypointEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(waypoint: FieldWaypointEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(waypoints: List<FieldWaypointEntity>)

    @Query("DELETE FROM field_waypoints WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM field_waypoints")
    suspend fun clearAll()
}

/** Data access object for saved uncompressed WAV clip metadata. */
@Dao
interface AudioRecordingDao {

    @Query("SELECT * FROM audio_recordings ORDER BY createdAtMillis DESC")
    fun observeRecordings(): Flow<List<AudioRecordingEntity>>

    @Query("SELECT * FROM audio_recordings ORDER BY createdAtMillis DESC")
    suspend fun getAll(): List<AudioRecordingEntity>

    @Query("SELECT COUNT(*) FROM audio_recordings")
    fun observeCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(recording: AudioRecordingEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(recordings: List<AudioRecordingEntity>)

    @Query("UPDATE audio_recordings SET title = :newTitle WHERE id = :id")
    suspend fun renameById(id: Long, newTitle: String)

    @Query("DELETE FROM audio_recordings WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM audio_recordings")
    suspend fun clearAll()
}

/** Data access object for foreground-service recorded GNSS breadcrumb points. */
@Dao
interface TrackPointDao {

    @Query("SELECT * FROM track_points ORDER BY timestampMillis ASC")
    fun observeTrackPoints(): Flow<List<TrackPointEntity>>

    @Query("SELECT * FROM track_points ORDER BY timestampMillis ASC")
    suspend fun getAll(): List<TrackPointEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(point: TrackPointEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(points: List<TrackPointEntity>)

    @Query("DELETE FROM track_points")
    suspend fun clearAll()
}

/** Data access object for persistent offline field checklist & gear-kit items. */
@Dao
interface ChecklistItemDao {

    @Query("SELECT * FROM checklist_items ORDER BY isChecked ASC, createdAtMillis ASC")
    fun observeItems(): Flow<List<ChecklistItemEntity>>

    @Query("SELECT * FROM checklist_items ORDER BY createdAtMillis ASC")
    suspend fun getAll(): List<ChecklistItemEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: ChecklistItemEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<ChecklistItemEntity>)

    @Query("UPDATE checklist_items SET isChecked = :isChecked WHERE id = :id")
    suspend fun updateCheckedById(id: Long, isChecked: Boolean)

    @Query("UPDATE checklist_items SET isChecked = 0")
    suspend fun resetAllChecks()

    @Query("DELETE FROM checklist_items WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM checklist_items")
    suspend fun clearAll()
}

/** Data access object for archived named GPS trips. */
@Dao
interface SavedTripDao {

    @Query("SELECT * FROM saved_trips ORDER BY createdAtMillis DESC")
    fun observeTrips(): Flow<List<SavedTripEntity>>

    @Query("SELECT * FROM saved_trips ORDER BY createdAtMillis DESC")
    suspend fun getAll(): List<SavedTripEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(trip: SavedTripEntity): Long

    @Query("UPDATE saved_trips SET name = :newName, note = :newNote WHERE id = :id")
    suspend fun updateMetaById(id: Long, newName: String, newNote: String)

    @Query("DELETE FROM saved_trips WHERE id = :id")
    suspend fun deleteById(id: Long)
}

