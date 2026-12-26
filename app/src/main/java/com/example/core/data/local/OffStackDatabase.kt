package com.example.core.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Device-local SQLite database backing OffStack's zero-network telemetry logs,
 * waypoints, dispatch history, WAV recording index, and GPS track breadcrumbs.
 *
 * Schema exports are committed under `app/schemas/` and upgraded exclusively
 * through explicit [Migration] objects so field records are never dropped.
 */
@Database(
    entities = [
        SensorLogEntity::class,
        DispatchMessageEntity::class,
        FieldWaypointEntity::class,
        AudioRecordingEntity::class,
        TrackPointEntity::class,
        ChecklistItemEntity::class,
        SavedTripEntity::class,
    ],
    version = 6,
    exportSchema = true,
)
abstract class OffStackDatabase : RoomDatabase() {

    abstract fun sensorLogDao(): SensorLogDao
    abstract fun dispatchMessageDao(): DispatchMessageDao
    abstract fun fieldWaypointDao(): FieldWaypointDao
    abstract fun audioRecordingDao(): AudioRecordingDao
    abstract fun trackPointDao(): TrackPointDao
    abstract fun checklistItemDao(): ChecklistItemDao
    abstract fun savedTripDao(): SavedTripDao

    companion object {
        const val DATABASE_NAME = "offstack_field.db"

        /** Adds the `track_points` table for foreground GNSS breadcrumb recording. */
        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `track_points` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `latitude` REAL NOT NULL,
                        `longitude` REAL NOT NULL,
                        `altitudeMeters` REAL,
                        `accuracyMeters` REAL NOT NULL,
                        `timestampMillis` INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
            }
        }

        /** Adds `msgId` and `deliveryStatus` columns for P2P message delivery ACKs. */
        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `dispatch_messages` ADD COLUMN `msgId` TEXT NOT NULL DEFAULT ''",
                )
                db.execSQL(
                    "ALTER TABLE `dispatch_messages` ADD COLUMN `deliveryStatus` TEXT NOT NULL DEFAULT 'LOCAL'",
                )
            }
        }

        /** Adds `category` column on `field_waypoints` for color-coded pin categories. */
        val MIGRATION_3_4: Migration = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `field_waypoints` ADD COLUMN `category` TEXT NOT NULL DEFAULT 'GENERAL'",
                )
            }
        }

        /** Adds `checklist_items` table for persistent offline gear & safety checklists. */
        val MIGRATION_4_5: Migration = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `checklist_items` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `title` TEXT NOT NULL,
                        `category` TEXT NOT NULL DEFAULT 'ESSENTIALS',
                        `isChecked` INTEGER NOT NULL DEFAULT 0,
                        `createdAtMillis` INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
            }
        }

        /** Adds `saved_trips` table for archived named tracks independent of live breadcrumbs. */
        val MIGRATION_5_6: Migration = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `saved_trips` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `name` TEXT NOT NULL,
                        `note` TEXT NOT NULL,
                        `createdAtMillis` INTEGER NOT NULL,
                        `pointCount` INTEGER NOT NULL,
                        `totalDistanceMeters` REAL NOT NULL,
                        `elapsedMillis` INTEGER NOT NULL,
                        `elevationGainMeters` REAL NOT NULL,
                        `pointsJson` TEXT NOT NULL
                    )
                    """.trimIndent(),
                )
            }
        }

        fun create(context: Context): OffStackDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                OffStackDatabase::class.java,
                DATABASE_NAME,
            )
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)
                .build()
        }
    }
}
