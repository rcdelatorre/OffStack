package com.example

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.common.AppResult
import com.example.core.common.DefaultDispatchersProvider
import com.example.core.common.TestTags
import com.example.core.data.local.OffStackDatabase
import com.example.core.data.repository.FieldDataRepository
import com.example.core.domain.model.AudioRecording
import com.example.core.domain.model.CoordinateFormat
import com.example.core.domain.model.GnssFix
import com.example.core.domain.model.SavedTrip
import com.example.core.domain.model.TrackPoint
import com.example.core.domain.util.MapScaleCalculator
import com.example.core.domain.util.SavedTripCodec
import com.example.core.domain.util.SolarDayState
import com.example.core.domain.util.SolarEphemerisCalculator
import com.example.ui.audio.AudioClipSortOrder
import com.example.ui.audio.AudioScreen
import com.example.ui.audio.AudioUiState
import com.example.ui.audio.computeAudioClipSummary
import com.example.ui.audio.filterAndSortAudioClips
import com.example.ui.map.MapCenterCoordPill
import com.example.ui.map.MapScaleBar
import com.example.ui.map.SavedTripsDialog
import com.example.ui.sensors.SolarEphemerisCard
import com.example.ui.theme.OffStackTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Calendar
import java.util.TimeZone

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class V102FeaturesTest {

    @get:Rule
    val composeRule = createComposeRule()

    // ------------------------------------------------------------------
    // 1. Room v5 -> v6 Migration & Saved Trips CRUD
    // ------------------------------------------------------------------

    @Test
    fun migration5To6PreservesExistingTablesAndSupportsSavedTripsCrud() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "migration_v5_v6_test.db"
        context.deleteDatabase(dbName)

        // Seed a realistic Room v5 schema directly with SQLiteOpenHelper.
        val helper = object : SQLiteOpenHelper(context, dbName, null, 5) {
            override fun onCreate(db: SQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `sensor_logs` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `timestampMillis` INTEGER NOT NULL, `elevationMeters` REAL, `pressureHpa` REAL, `temperatureCelsius` REAL, `magneticFieldUt` REAL, `illuminanceLux` REAL, `pitchDegrees` REAL NOT NULL, `rollDegrees` REAL NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `dispatch_messages` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `sender` TEXT NOT NULL, `body` TEXT NOT NULL, `timestampMillis` INTEGER NOT NULL, `isSelf` INTEGER NOT NULL, `transport` TEXT NOT NULL, `msgId` TEXT NOT NULL, `deliveryStatus` TEXT NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `field_waypoints` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `label` TEXT NOT NULL, `note` TEXT NOT NULL, `latitude` REAL NOT NULL, `longitude` REAL NOT NULL, `altitudeMeters` REAL, `createdAtMillis` INTEGER NOT NULL, `category` TEXT NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `audio_recordings` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `filePath` TEXT NOT NULL, `durationMillis` INTEGER NOT NULL, `sizeBytes` INTEGER NOT NULL, `createdAtMillis` INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `track_points` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `latitude` REAL NOT NULL, `longitude` REAL NOT NULL, `altitudeMeters` REAL, `accuracyMeters` REAL NOT NULL, `timestampMillis` INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `checklist_items` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `category` TEXT NOT NULL, `isChecked` INTEGER NOT NULL, `createdAtMillis` INTEGER NOT NULL)")

                db.insert(
                    "field_waypoints",
                    null,
                    ContentValues().apply {
                        put("label", "Base Camp")
                        put("note", "Preserved")
                        put("latitude", 14.55)
                        put("longitude", 121.05)
                        put("altitudeMeters", 120.0)
                        put("createdAtMillis", 1000L)
                        put("category", "CAMP")
                    },
                )
                db.insert(
                    "track_points",
                    null,
                    ContentValues().apply {
                        put("latitude", 14.55)
                        put("longitude", 121.05)
                        put("altitudeMeters", 120.0)
                        put("accuracyMeters", 5.0)
                        put("timestampMillis", 2000L)
                    },
                )
                db.insert(
                    "checklist_items",
                    null,
                    ContentValues().apply {
                        put("title", "Headlamp")
                        put("category", "LIGHTING")
                        put("isChecked", 1)
                        put("createdAtMillis", 3000L)
                    },
                )
            }

            override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }
        helper.writableDatabase.close()

        val migrated = Room.databaseBuilder(context, OffStackDatabase::class.java, dbName)
            .addMigrations(OffStackDatabase.MIGRATION_5_6)
            .allowMainThreadQueries()
            .build()
        try {
            val repo = FieldDataRepository(migrated, DefaultDispatchersProvider())
            assertEquals("Base Camp", repo.observeWaypoints().first().single().label)
            assertEquals(1, repo.observeTrackPoints().first().size)
            assertEquals("Headlamp", repo.observeChecklistItems().first().single().title)
            assertTrue(repo.observeSavedTrips().first().isEmpty())

            val samplePoints = listOf(
                TrackPoint(latitude = 14.55, longitude = 121.05, altitudeMeters = 100.0, accuracyMeters = 4f, timestampMillis = 1000L),
                TrackPoint(latitude = 14.56, longitude = 121.06, altitudeMeters = 150.0, accuracyMeters = 5f, timestampMillis = 61_000L),
            )
            val savedId = (
                repo.saveTrip(
                    SavedTrip(
                        name = "Ridge Loop",
                        note = "Morning recon",
                        createdAtMillis = 61_000L,
                        pointCount = 2,
                        totalDistanceMeters = 1540.0,
                        elapsedMillis = 60_000L,
                        elevationGainMeters = 50.0,
                        pointsJson = SavedTripCodec.encodePoints(samplePoints),
                    ),
                ) as AppResult.Success
                ).data
            assertTrue(savedId > 0L)

            val trips = repo.observeSavedTrips().first()
            assertEquals(1, trips.size)
            assertEquals("Ridge Loop", trips.single().name)
            // Live track_points stays untouched when archiving a trip copy.
            assertEquals(1, repo.observeTrackPoints().first().size)

            assertTrue(repo.renameTrip(savedId, "Summit Loop", "Updated note") is AppResult.Success)
            val renamed = repo.observeSavedTrips().first().single()
            assertEquals("Summit Loop", renamed.name)
            assertEquals("Updated note", renamed.note)

            assertTrue(repo.deleteTrip(savedId) is AppResult.Success)
            assertTrue(repo.observeSavedTrips().first().isEmpty())
        } finally {
            migrated.close()
            context.deleteDatabase(dbName)
        }
    }

    // ------------------------------------------------------------------
    // 2. SavedTripCodec
    // ------------------------------------------------------------------

    @Test
    fun savedTripCodecRoundTripsAndSkipsInvalidEntries() {
        val points = listOf(
            TrackPoint(latitude = 37.7749, longitude = -122.4194, altitudeMeters = 15.5, accuracyMeters = 3.2f, timestampMillis = 10_000L),
            TrackPoint(latitude = 37.7800, longitude = -122.4100, altitudeMeters = null, accuracyMeters = 6.0f, timestampMillis = 20_000L),
            TrackPoint(latitude = 999.0, longitude = 0.0, altitudeMeters = 0.0, accuracyMeters = 1.0f, timestampMillis = 30_000L),
            TrackPoint(latitude = Double.NaN, longitude = 12.0, altitudeMeters = 0.0, accuracyMeters = 1.0f, timestampMillis = 40_000L),
        )
        val json = SavedTripCodec.encodePoints(points)
        val decoded = SavedTripCodec.decodePoints(json)
        assertEquals(2, decoded.size)
        assertEquals(37.7749, decoded[0].latitude, 1e-6)
        assertEquals(-122.4194, decoded[0].longitude, 1e-6)
        assertEquals(15.5, decoded[0].altitudeMeters!!, 1e-4)
        assertNull(decoded[1].altitudeMeters)
        assertTrue(SavedTripCodec.decodePoints("{broken").isEmpty())
        assertTrue(SavedTripCodec.decodePoints("").isEmpty())
        assertEquals("ridge_loop_2026", SavedTripCodec.sanitizeFileStem("  Ridge Loop! 2026  "))
        assertEquals("offstack_trip", SavedTripCodec.sanitizeFileStem("!!!"))
    }

    // ------------------------------------------------------------------
    // 3. SolarEphemerisCalculator
    // ------------------------------------------------------------------

    @Test
    fun solarEphemerisHandlesEquinoxTropicsAndPolarExtremes() {
        val utc = TimeZone.getTimeZone("UTC")
        fun utcMillis(year: Int, monthZeroBased: Int, day: Int): Long =
            Calendar.getInstance(utc).apply {
                set(year, monthZeroBased, day, 12, 0, 0)
                set(Calendar.MILLISECOND, 0)
            }.timeInMillis

        // Equator on vernal equinox: ~06:00 sunrise, ~18:00 sunset, ~12h daylight.
        val eq = SolarEphemerisCalculator.calculate(0.0, 0.0, utcMillis(2026, Calendar.MARCH, 20), utc)
        assertNotNull(eq)
        eq!!
        assertEquals(SolarDayState.NORMAL, eq.dayState)
        assertTrue("Expected ~06:00 sunrise, got ${eq.sunriseMinutes}", eq.sunriseMinutes in 340..390)
        assertTrue("Expected ~18:00 sunset, got ${eq.sunsetMinutes}", eq.sunsetMinutes in 1070..1120)
        assertTrue("Expected ~12h daylight, got ${eq.daylightMinutes}", eq.daylightMinutes in 710..740)
        assertNotNull(eq.civilDawnMinutes)
        assertNotNull(eq.civilDuskMinutes)

        // Svalbard summer solstice: Polar day (midnight sun).
        val polarDay = SolarEphemerisCalculator.calculate(78.22, 15.63, utcMillis(2026, Calendar.JUNE, 21), utc)
        assertEquals(SolarDayState.POLAR_DAY, polarDay!!.dayState)
        assertEquals(1440, polarDay.daylightMinutes)
        assertNull(polarDay.sunriseMinutes)

        // Svalbard winter solstice: Polar night.
        val polarNight = SolarEphemerisCalculator.calculate(78.22, 15.63, utcMillis(2026, Calendar.DECEMBER, 21), utc)
        assertEquals(SolarDayState.POLAR_NIGHT, polarNight!!.dayState)
        assertEquals(0, polarNight.daylightMinutes)
        assertNull(polarNight.sunsetMinutes)

        // Invalid input returns null safely.
        assertNull(SolarEphemerisCalculator.calculate(Double.NaN, 121.0, utcMillis(2026, Calendar.JUNE, 1), utc))
        assertEquals("06:05", SolarEphemerisCalculator.formatClockMinutes(365))
        assertEquals("--:--", SolarEphemerisCalculator.formatClockMinutes(null))
        assertEquals("12h 08m", SolarEphemerisCalculator.formatDaylightDuration(728))
    }

    // ------------------------------------------------------------------
    // 4. MapScaleCalculator
    // ------------------------------------------------------------------

    @Test
    fun mapScaleCalculatorAppliesCosineLatitudeAndSelectsCleanSteps() {
        val mppEquator = MapScaleCalculator.metersPerPixel(0.0, 10.0)
        val mpp60Deg = MapScaleCalculator.metersPerPixel(60.0, 10.0)
        assertEquals(0.5, mpp60Deg / mppEquator, 0.01)

        val metric = MapScaleCalculator.computeScaleBar(
            latitudeDeg = 14.5,
            zoomLevel = 15.0,
            useMetricUnits = true,
            maxWidthPx = 220f,
        )
        assertTrue(metric.widthPx <= 220f)
        assertTrue(metric.label.endsWith("m") || metric.label.endsWith("km"))

        val imperial = MapScaleCalculator.computeScaleBar(
            latitudeDeg = 37.77,
            zoomLevel = 11.0,
            useMetricUnits = false,
            maxWidthPx = 220f,
        )
        assertTrue(imperial.widthPx <= 220f)
        assertTrue(imperial.label.endsWith("ft") || imperial.label.endsWith("mi"))
    }

    // ------------------------------------------------------------------
    // 5. Audio clip search, sort & summary helpers
    // ------------------------------------------------------------------

    @Test
    fun audioClipSummaryAndSortPipelineWorkAccurately() {
        val clips = listOf(
            AudioRecording(id = 1L, title = "Wind Gust", filePath = "/a", durationMillis = 12_000L, sizeBytes = 4096L, createdAtMillis = 1000L),
            AudioRecording(id = 2L, title = "Alpha Check", filePath = "/b", durationMillis = 4_000L, sizeBytes = 20_000L, createdAtMillis = 3000L),
            AudioRecording(id = 3L, title = "Ridge Tone", filePath = "/c", durationMillis = 25_000L, sizeBytes = 8192L, createdAtMillis = 2000L),
        )
        val summary = computeAudioClipSummary(clips)
        assertEquals(3, summary.count)
        assertEquals(41_000L, summary.totalDurationMillis)
        assertEquals(32_288L, summary.totalSizeBytes)

        assertEquals(listOf(2L, 3L, 1L), filterAndSortAudioClips(clips, "", AudioClipSortOrder.NEWEST).map { it.id })
        assertEquals(listOf(3L, 1L, 2L), filterAndSortAudioClips(clips, "", AudioClipSortOrder.LONGEST).map { it.id })
        assertEquals(listOf(2L, 3L, 1L), filterAndSortAudioClips(clips, "", AudioClipSortOrder.LARGEST).map { it.id })
        assertEquals(listOf(2L, 3L, 1L), filterAndSortAudioClips(clips, "", AudioClipSortOrder.NAME).map { it.id })
        assertEquals(listOf(3L), filterAndSortAudioClips(clips, "ridge", AudioClipSortOrder.NEWEST).map { it.id })
        assertTrue(filterAndSortAudioClips(clips, "nonexistent", AudioClipSortOrder.NEWEST).isEmpty())
    }

    // ------------------------------------------------------------------
    // 6. Compose UI verification
    // ------------------------------------------------------------------

    @Test
    fun savedTripsDialogArchivesAndDispatchesActions() {
        var archivedPair: Pair<String, String>? = null
        var overlayClickedId: Long? = null
        var exportClickedId: Long? = null
        var deletedId: Long? = null

        val trip = SavedTrip(
            id = 7L,
            name = "Summit Trail",
            note = "Steep north ridge",
            createdAtMillis = 1_700_000_000_000L,
            pointCount = 12,
            totalDistanceMeters = 2400.0,
            elapsedMillis = 1_800_000L,
            elevationGainMeters = 320.0,
            pointsJson = "[]",
        )

        composeRule.setContent {
            OffStackTheme {
                SavedTripsDialog(
                    liveTrackPointCount = 5,
                    savedTrips = listOf(trip),
                    activeOverlayTripId = null,
                    useMetricUnits = true,
                    onArchiveCurrentTrack = { name, note -> archivedPair = name to note },
                    onToggleOverlay = { overlayClickedId = it.id },
                    onExportTripGpx = { exportClickedId = it.id },
                    onRenameTrip = { _, _, _ -> },
                    onDeleteTrip = { deletedId = it },
                    onDismiss = {},
                )
            }
        }

        composeRule.onNodeWithTag(TestTags.MAP_TRIP_SAVE_BUTTON).assertIsEnabled()
        composeRule.onNodeWithTag(TestTags.MAP_TRIP_NAME_INPUT).performTextInput("Camp Loop")
        composeRule.onNodeWithTag(TestTags.MAP_TRIP_NOTE_INPUT).performTextInput("Clear sky")
        composeRule.onNodeWithTag(TestTags.MAP_TRIP_SAVE_BUTTON).performScrollTo().performClick()
        assertEquals("Camp Loop" to "Clear sky", archivedPair)

        composeRule.onNodeWithText("Summit Trail").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag(TestTags.MAP_TRIP_OVERLAY_PREFIX + "7").performScrollTo().performClick()
        assertEquals(7L, overlayClickedId)
        composeRule.onNodeWithTag(TestTags.MAP_TRIP_EXPORT_PREFIX + "7").performScrollTo().performClick()
        assertEquals(7L, exportClickedId)
        composeRule.onNodeWithTag(TestTags.MAP_TRIP_DELETE_PREFIX + "7").performScrollTo().performClick()
        assertEquals(7L, deletedId)
    }

    @Test
    fun savedTripsDialogDisablesSaveWhenLiveTrackHasFewerThanTwoPoints() {
        composeRule.setContent {
            OffStackTheme {
                SavedTripsDialog(
                    liveTrackPointCount = 1,
                    savedTrips = emptyList(),
                    activeOverlayTripId = null,
                    useMetricUnits = true,
                    onArchiveCurrentTrack = { _, _ -> },
                    onToggleOverlay = {},
                    onExportTripGpx = {},
                    onRenameTrip = { _, _, _ -> },
                    onDeleteTrip = {},
                    onDismiss = {},
                )
            }
        }
        composeRule.onNodeWithTag(TestTags.MAP_TRIP_SAVE_BUTTON).assertIsNotEnabled()
    }

    @Test
    fun solarEphemerisCardShowsWaitingWithoutFixAndTimesWithFix() {
        var fix: GnssFix? = null
        val utc = TimeZone.getTimeZone("UTC")
        composeRule.setContent {
            OffStackTheme {
                SolarEphemerisCard(currentFix = fix, timeZone = utc)
            }
        }
        composeRule.onNodeWithTag(TestTags.SENSOR_SOLAR_CARD).assertIsDisplayed()
        composeRule.onNodeWithText("Waiting for GNSS fix to compute local sunrise, sunset, and twilight times.").assertIsDisplayed()
    }

    @Test
    fun solarEphemerisCardRendersSolarScheduleForValidFix() {
        val utc = TimeZone.getTimeZone("UTC")
        val marchEquinox = Calendar.getInstance(utc).apply {
            set(2026, Calendar.MARCH, 20, 12, 0, 0)
        }.timeInMillis
        val fix = GnssFix(
            latitude = 0.0,
            longitude = 0.0,
            altitudeMeters = 10.0,
            accuracyMeters = 4f,
            bearingDegrees = null,
            speedMetersPerSecond = null,
            provider = "gps",
            timestampMillis = marchEquinox,
        )
        composeRule.setContent {
            OffStackTheme {
                SolarEphemerisCard(currentFix = fix, timeZone = utc)
            }
        }
        composeRule.onNodeWithText("Sunrise").assertIsDisplayed()
        composeRule.onNodeWithText("Sunset").assertIsDisplayed()
        composeRule.onNodeWithText("Civil Dawn").assertIsDisplayed()
        composeRule.onNodeWithText("Solar Noon").assertIsDisplayed()
    }

    @Test
    fun mapScaleBarAndCenterCoordPillDisplayAndCopy() {
        var copied: String? = null
        composeRule.setContent {
            OffStackTheme {
                MapScaleBar(cameraCenterLat = 14.55, zoomLevel = 15.0, useMetricUnits = true)
                MapCenterCoordPill(
                    cameraCenterLat = 14.55,
                    cameraCenterLon = 121.05,
                    coordinateFormat = CoordinateFormat.DD,
                    onCopyCoords = { copied = it },
                )
            }
        }
        composeRule.onNodeWithTag(TestTags.MAP_SCALE_BAR).assertIsDisplayed()
        composeRule.onNodeWithTag(TestTags.MAP_CENTER_COORD_PILL).performClick()
        assertNotNull(copied)
        assertTrue(copied!!.contains("14.55000"))
    }

    @Test
    fun audioScreenShowsSummaryHeaderSearchAndSort() {
        val clips = listOf(
            AudioRecording(id = 1L, title = "Alpha Signal", filePath = "/a", durationMillis = 10_000L, sizeBytes = 4096L, createdAtMillis = 1000L),
            AudioRecording(id = 2L, title = "Bravo Noise", filePath = "/b", durationMillis = 20_000L, sizeBytes = 8192L, createdAtMillis = 2000L),
        )
        composeRule.setContent {
            OffStackTheme {
                AudioScreen(
                    uiState = AudioUiState(hasMicPermission = false, savedClips = clips),
                    onStartMonitoring = {},
                    onStopMonitoring = {},
                    onMicGainChange = {},
                    onToggleRecord = {},
                    onTogglePlayClip = {},
                    onRenameClip = { _, _ -> },
                    onDeleteClip = {},
                    onShowMessage = {},
                    onConsumeFeedback = {},
                )
            }
        }

        composeRule.onNodeWithTag(TestTags.AUDIO_SUMMARY_CARD).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("2 clips").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag(TestTags.AUDIO_SEARCH_INPUT).performScrollTo().performTextInput("bravo")
        composeRule.onNodeWithText("Bravo Noise").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Alpha Signal").assertDoesNotExist()
    }
}
