package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.common.AppResult
import com.example.core.common.DefaultDispatchersProvider
import com.example.core.data.local.OffStackDatabase
import com.example.core.data.preferences.OffStackPreferences
import com.example.core.data.repository.FieldDataRepository
import com.example.core.domain.model.AudioRecording
import com.example.core.domain.model.DispatchMessage
import com.example.core.domain.model.FieldWaypoint
import com.example.core.domain.model.SensorLogEntry
import com.example.core.domain.model.ThemeContrastMode
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * Integration tests against a real in-memory Room database and Jetpack
 * DataStore running under Robolectric (API 36).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FieldDataRepositoryTest {

    private lateinit var context: Context
    private lateinit var database: OffStackDatabase
    private lateinit var repository: FieldDataRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, OffStackDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = FieldDataRepository(database, DefaultDispatchersProvider())
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `sensor logs preserve nullable fields, sort newest first, and enforce 200-row cap`() = runBlocking {
        // Insert 205 rows including explicit nulls to ensure no zero-coercion or unbounded growth.
        for (i in 1..205) {
            val isNullRow = i == 205
            repository.saveSensorLog(
                SensorLogEntry(
                    timestampMillis = i * 1000L,
                    elevationMeters = if (isNullRow) null else i.toFloat(),
                    pressureHpa = if (isNullRow) null else 1013.25f,
                    temperatureCelsius = if (isNullRow) null else 25f,
                    magneticFieldUt = if (isNullRow) null else 45f,
                    illuminanceLux = if (isNullRow) null else 500f,
                    pitchDegrees = 1.5f,
                    rollDegrees = -2.5f,
                ),
            )
        }

        val logs = repository.observeSensorLogs().first()
        val totalCount = repository.observeSensorLogCount().first()

        assertEquals(205, totalCount)
        assertEquals(200, logs.size)

        val newest = logs.first()
        assertEquals(205_000L, newest.timestampMillis)
        assertNull(newest.elevationMeters)
        assertNull(newest.pressureHpa)
        assertNull(newest.temperatureCelsius)
        assertNull(newest.magneticFieldUt)
        assertNull(newest.illuminanceLux)

        // Verify clearing resets both list and count.
        assertTrue(repository.clearSensorLogs() is AppResult.Success)
        assertEquals(0, repository.observeSensorLogCount().first())
        assertTrue(repository.observeSensorLogs().first().isEmpty())
    }

    @Test
    fun `dispatch messages are ordered chronologically oldest-first and clear cleanly`() = runBlocking {
        repository.saveMessage(DispatchMessage(sender = "A", body = "Second", timestampMillis = 2000L, isSelf = true))
        repository.saveMessage(DispatchMessage(sender = "B", body = "First", timestampMillis = 1000L, isSelf = false))
        repository.saveMessage(DispatchMessage(sender = "A", body = "Third", timestampMillis = 3000L, isSelf = true))

        val messages = repository.observeMessages().first()
        assertEquals(listOf("First", "Second", "Third"), messages.map { it.body })

        repository.clearMessages()
        assertTrue(repository.observeMessages().first().isEmpty())
    }

    @Test
    fun `waypoints persist coordinates, sort newest first, and delete by id`() = runBlocking {
        val id1 = (repository.saveWaypoint(
            FieldWaypoint(
                label = "Base",
                note = "Start",
                latitude = 14.5,
                longitude = 121.0,
                altitudeMeters = 20.0,
                createdAtMillis = 1000L,
            ),
        ) as AppResult.Success).data

        repository.saveWaypoint(
            FieldWaypoint(
                label = "Ridge",
                note = "",
                latitude = 14.6,
                longitude = 121.1,
                altitudeMeters = null,
                createdAtMillis = 2000L,
            ),
        )

        val initial = repository.observeWaypoints().first()
        assertEquals(listOf("Ridge", "Base"), initial.map { it.label })
        assertNull(initial.first().altitudeMeters)

        repository.deleteWaypoint(id1)
        val remaining = repository.observeWaypoints().first()
        assertEquals(1, remaining.size)
        assertEquals("Ridge", remaining.single().label)
    }

    @Test
    fun `deleteRecording removes both backing file and Room row safely even if file is missing`() = runBlocking {
        val tempFile = File.createTempFile("offstack_test_", ".wav", context.cacheDir).apply {
            writeBytes(ByteArray(128))
        }
        assertTrue(tempFile.exists())

        val id1 = (repository.saveRecording(
            AudioRecording(
                title = "Clip 1",
                filePath = tempFile.absolutePath,
                durationMillis = 1500L,
                sizeBytes = 128L,
                createdAtMillis = 1000L,
            ),
        ) as AppResult.Success).data

        val id2 = (repository.saveRecording(
            AudioRecording(
                title = "Already deleted on disk",
                filePath = File(context.cacheDir, "does_not_exist.wav").absolutePath,
                durationMillis = 500L,
                sizeBytes = 0L,
                createdAtMillis = 2000L,
            ),
        ) as AppResult.Success).data

        val stored = repository.observeRecordings().first()
        assertEquals(2, stored.size)

        repository.deleteRecording(stored.first { it.id == id1 })
        assertFalse(tempFile.exists())

        // Deleting a record whose underlying file is already gone must still succeed cleanly.
        val missingResult = repository.deleteRecording(stored.first { it.id == id2 })
        assertTrue(missingResult is AppResult.Success)
        assertEquals(0, repository.observeRecordingCount().first())
    }

    @Test
    fun `OffStackPreferences persists toggles and clamps mic gain bounds`() = runBlocking {
        val prefs = OffStackPreferences(context)

        prefs.setThemeContrast(ThemeContrastMode.AMOLED)
        prefs.setAutoSaveSensorLogs(true)
        prefs.setKeepScreenAwake(false)
        prefs.setUseMetricUnits(false)
        prefs.setMicGainPercent(999)

        val highState = prefs.preferencesFlow.first()
        assertEquals(ThemeContrastMode.AMOLED, highState.themeContrast)
        assertTrue(highState.autoSaveSensorLogs)
        assertFalse(highState.keepScreenAwake)
        assertFalse(highState.useMetricUnits)
        assertEquals(100, highState.micGainPercent)

        prefs.setMicGainPercent(-50)
        assertEquals(10, prefs.preferencesFlow.first().micGainPercent)
    }
}
