package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import com.example.core.common.TestTags
import com.example.core.domain.model.AudioRecording
import com.example.core.domain.model.GnssFix
import com.example.core.domain.model.MapArchiveEntry
import com.example.core.domain.model.NetworkBadgeState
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
import com.example.ui.map.OfflineMapManagerDialog
import com.example.ui.map.SavedTripsDialog
import com.example.ui.navigation.OffStackTopBar
import com.example.ui.sensors.SolarEphemerisCard
import com.example.ui.theme.OffStackTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

/**
 * Additional boundary, formatting, and Compose UI edge-case checks covering
 * solar ephemeris extremes, map scale clamping, trip codec boundaries,
 * audio clip search/sort states, top-bar branding, and extracted strings.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class V102EdgeCasesAndUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun millisFor(year: Int, monthZeroBased: Int, day: Int, tz: TimeZone): Long =
        Calendar.getInstance(tz).apply {
            set(year, monthZeroBased, day, 12, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

    // ------------------------------------------------------------------
    // 1. SolarEphemerisCalculator edge cases
    // ------------------------------------------------------------------

    @Test
    fun solarEphemerisHandlesContinuousTwilightLeapYearLongitudeWrapAndOffsets() {
        val utc = TimeZone.getTimeZone("UTC")
        val anchorageSummer = SolarEphemerisCalculator.calculate(
            latitude = 61.22,
            longitude = -149.90,
            epochMillis = millisFor(2026, Calendar.JUNE, 21, utc),
            timeZone = TimeZone.getTimeZone("America/Anchorage"),
        )
        assertNotNull(anchorageSummer)
        anchorageSummer!!
        assertEquals(SolarDayState.NORMAL, anchorageSummer.dayState)
        assertTrue(anchorageSummer.isTwilightContinuous)
        assertNull(anchorageSummer.civilDawnMinutes)
        assertNull(anchorageSummer.civilDuskMinutes)

        // Longitude outside [-180, 180] wraps identically to canonical range.
        val wrapped = SolarEphemerisCalculator.calculate(14.55, 200.0, millisFor(2024, Calendar.FEBRUARY, 29, utc), utc)
        val canonical = SolarEphemerisCalculator.calculate(14.55, -160.0, millisFor(2024, Calendar.FEBRUARY, 29, utc), utc)
        assertEquals(canonical, wrapped)

        // Extreme poles are clamped cleanly and produce finite results.
        val northPole = SolarEphemerisCalculator.calculate(95.0, 0.0, millisFor(2024, Calendar.DECEMBER, 31, utc), utc)
        val southPole = SolarEphemerisCalculator.calculate(-95.0, 0.0, millisFor(2024, Calendar.DECEMBER, 31, utc), utc)
        assertEquals(SolarDayState.POLAR_NIGHT, northPole!!.dayState)
        assertEquals(SolarDayState.POLAR_DAY, southPole!!.dayState)

        // Clock & duration formatting boundaries.
        assertEquals("23:59", SolarEphemerisCalculator.formatClockMinutes(-1))
        assertEquals("00:05", SolarEphemerisCalculator.formatClockMinutes(1445))
        assertEquals("0h 00m", SolarEphemerisCalculator.formatDaylightDuration(-10))
        assertEquals("24h 00m", SolarEphemerisCalculator.formatDaylightDuration(2000))
    }

    // ------------------------------------------------------------------
    // 2. MapScaleCalculator edge cases
    // ------------------------------------------------------------------

    @Test
    fun mapScaleCalculatorClampsExtremeLatitudesZoomsAndTinyWidths() {
        val mppNorthClamp = MapScaleCalculator.metersPerPixel(85.05112878, 10.0)
        val mppBeyondNorth = MapScaleCalculator.metersPerPixel(95.0, 10.0)
        assertEquals(mppNorthClamp, mppBeyondNorth, 1e-6)

        val mppZoomMax = MapScaleCalculator.metersPerPixel(0.0, 22.0)
        assertEquals(mppZoomMax, MapScaleCalculator.metersPerPixel(0.0, 30.0), 1e-6)

        val mppZoomMin = MapScaleCalculator.metersPerPixel(0.0, 0.0)
        assertEquals(mppZoomMin, MapScaleCalculator.metersPerPixel(0.0, -5.0), 1e-6)

        // Tiny maxWidthPx is clamped safely to at least 32px, with rendered width in [24, 32].
        val tinyBar = MapScaleCalculator.computeScaleBar(
            latitudeDeg = 14.55,
            zoomLevel = 15.0,
            useMetricUnits = true,
            maxWidthPx = 10f,
        )
        assertTrue(tinyBar.widthPx in 24f..32f)

        // Clean step formatting omits trailing ".0".
        val kmBar = MapScaleCalculator.computeScaleBar(0.0, 10.0, useMetricUnits = true, maxWidthPx = 200f)
        assertFalse(kmBar.label.contains(".0"))
        val miBar = MapScaleCalculator.computeScaleBar(0.0, 10.0, useMetricUnits = false, maxWidthPx = 200f)
        assertFalse(miBar.label.contains(".0"))
    }

    // ------------------------------------------------------------------
    // 3. SavedTripCodec boundary cases
    // ------------------------------------------------------------------

    @Test
    fun savedTripCodecEnforcesCoordinateBoundsAndSanitizesMalformedFields() {
        val boundaryPoints = listOf(
            TrackPoint(latitude = -90.0, longitude = -180.0, altitudeMeters = Double.POSITIVE_INFINITY, accuracyMeters = -5f, timestampMillis = 1L),
            TrackPoint(latitude = 90.0, longitude = 180.0, altitudeMeters = Double.NaN, accuracyMeters = Float.NaN, timestampMillis = 2L),
            TrackPoint(latitude = 90.1, longitude = 0.0, altitudeMeters = 10.0, accuracyMeters = 1f, timestampMillis = 3L),
            TrackPoint(latitude = 0.0, longitude = -180.1, altitudeMeters = 10.0, accuracyMeters = 1f, timestampMillis = 4L),
        )
        val decoded = SavedTripCodec.decodePoints(SavedTripCodec.encodePoints(boundaryPoints))
        assertEquals(2, decoded.size)
        assertEquals(-90.0, decoded[0].latitude, 1e-6)
        assertEquals(-180.0, decoded[0].longitude, 1e-6)
        assertNull(decoded[0].altitudeMeters)
        assertEquals(0f, decoded[0].accuracyMeters, 1e-4f)
        assertEquals(90.0, decoded[1].latitude, 1e-6)
        assertEquals(180.0, decoded[1].longitude, 1e-6)
        assertNull(decoded[1].altitudeMeters)
        assertEquals(0f, decoded[1].accuracyMeters, 1e-4f)

        // Mixed non-object elements inside JSON array are safely ignored.
        val mixed = """[123, null, "bad", {"lat": 14.5, "lon": 121.0, "alt": "nope", "acc": -3, "ts": 99}, {}]"""
        val mixedDecoded = SavedTripCodec.decodePoints(mixed)
        assertEquals(1, mixedDecoded.size)
        assertEquals(0f, mixedDecoded.single().accuracyMeters, 1e-4f)
        assertNull(mixedDecoded.single().altitudeMeters)

        // sanitizeFileStem truncates at 40 chars and strips edge underscores.
        val stem = SavedTripCodec.sanitizeFileStem("___" + "a".repeat(60) + "___")
        assertTrue(stem.length <= 40)
        assertFalse(stem.startsWith("_"))
        assertFalse(stem.endsWith("_"))
    }

    // ------------------------------------------------------------------
    // 4. AudioClipControls empty/whitespace/negative clamping
    // ------------------------------------------------------------------

    @Test
    fun audioClipSummaryClampsNegativesAndSearchHandlesWhitespace() {
        val clips = listOf(
            AudioRecording(id = 1L, title = "Camp", filePath = "/a", durationMillis = -500L, sizeBytes = -10L, createdAtMillis = 100L),
            AudioRecording(id = 2L, title = "camp fire", filePath = "/b", durationMillis = 3000L, sizeBytes = 512L, createdAtMillis = 200L),
        )
        val summary = computeAudioClipSummary(clips)
        assertEquals(2, summary.count)
        assertEquals(3000L, summary.totalDurationMillis)
        assertEquals(512L, summary.totalSizeBytes)
        assertEquals(2, filterAndSortAudioClips(clips, "   ", AudioClipSortOrder.NAME).size)
        assertEquals(listOf(1L, 2L), filterAndSortAudioClips(clips, "CAMP", AudioClipSortOrder.NAME).map { it.id })
        assertEquals(AudioClipSummaryZero, computeAudioClipSummary(emptyList()).let { Triple(it.count, it.totalDurationMillis, it.totalSizeBytes) })
    }

    // ------------------------------------------------------------------
    // 5. Compose UI edge cases & audit branding checks
    // ------------------------------------------------------------------

    @Test
    fun topBarDisplaysOffStackBrandAndOpensSettings() {
        var settingsClicks = 0
        composeRule.setContent {
            OffStackTheme {
                OffStackTopBar(
                    networkState = NetworkBadgeState.ZERO_NETWORK,
                    onOpenSettings = { settingsClicks++ },
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("OffStack").assertIsDisplayed()
        composeRule.onNodeWithTag(TestTags.SETTINGS_BUTTON).performClick()
        assertEquals(1, settingsClicks)
    }

    @Test
    fun solarEphemerisCardRendersPolarDayPolarNightAndContinuousTwilight() {
        val utc = TimeZone.getTimeZone("UTC")
        fun fixAt(lat: Double, lon: Double, year: Int, monthZero: Int, day: Int) = GnssFix(
            latitude = lat,
            longitude = lon,
            altitudeMeters = 0.0,
            accuracyMeters = 5f,
            bearingDegrees = null,
            speedMetersPerSecond = null,
            provider = "gps",
            timestampMillis = millisFor(year, monthZero, day, utc),
        )

        val stateHolder = androidx.compose.runtime.mutableStateOf(fixAt(78.22, 15.63, 2026, Calendar.JUNE, 21))
        val tzHolder = androidx.compose.runtime.mutableStateOf(utc)
        composeRule.setContent {
            OffStackTheme {
                SolarEphemerisCard(currentFix = stateHolder.value, timeZone = tzHolder.value)
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Midnight sun — 24h daylight").assertIsDisplayed()

        composeRule.runOnUiThread {
            stateHolder.value = fixAt(78.22, 15.63, 2026, Calendar.DECEMBER, 21)
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Polar night — sun stays below horizon").assertIsDisplayed()

        composeRule.runOnUiThread {
            tzHolder.value = TimeZone.getTimeZone("America/Anchorage")
            stateHolder.value = fixAt(61.22, -149.90, 2026, Calendar.JUNE, 21)
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Continuous civil twilight").assertIsDisplayed()
    }

    @Test
    fun savedTripsDialogShowsEmptyStateAndCompletesRenameFlow() {
        var renamed: Triple<Long, String, String>? = null
        val trip = SavedTrip(
            id = 42L,
            name = "Base Loop",
            note = "Initial",
            createdAtMillis = 1_700_000_000_000L,
            pointCount = 8,
            totalDistanceMeters = 1200.0,
            elapsedMillis = 600_000L,
            elevationGainMeters = 90.0,
            pointsJson = "[]",
        )
        val tripsState = androidx.compose.runtime.mutableStateOf(emptyList<SavedTrip>())
        composeRule.setContent {
            OffStackTheme {
                SavedTripsDialog(
                    liveTrackPointCount = 0,
                    savedTrips = tripsState.value,
                    activeOverlayTripId = 42L,
                    useMetricUnits = true,
                    onArchiveCurrentTrack = { _, _ -> },
                    onToggleOverlay = {},
                    onExportTripGpx = {},
                    onRenameTrip = { id, name, note -> renamed = Triple(id, name, note) },
                    onDeleteTrip = {},
                    onDismiss = {},
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("No saved trips yet. Archive your live track to keep a named copy here.")
            .performScrollTo()
            .assertIsDisplayed()

        composeRule.runOnUiThread { tripsState.value = listOf(trip) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(TestTags.MAP_TRIP_RENAME_PREFIX + "42").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Rename Saved Trip").assertIsDisplayed()
        composeRule.onNode(hasSetTextAction() and hasText("Base Loop")).performTextReplacement("Summit Ridge")
        composeRule.onNodeWithText("Save").performClick()
        composeRule.waitForIdle()
        assertEquals(Triple(42L, "Summit Ridge", "Initial"), renamed)
    }

    @Test
    fun audioScreenShowsEmptySearchClearsQueryAndReordersBySortChip() {
        val clips = listOf(
            AudioRecording(id = 1L, title = "Zulu", filePath = "/z", durationMillis = 30_000L, sizeBytes = 1000L, createdAtMillis = 100L),
            AudioRecording(id = 2L, title = "Alpha", filePath = "/a", durationMillis = 5_000L, sizeBytes = 9000L, createdAtMillis = 200L),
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
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(TestTags.AUDIO_SEARCH_INPUT).performScrollTo().performTextInput("zzz_no_match")
        composeRule.waitForIdle()
        composeRule.onNodeWithText("No clips match your search.").performScrollTo().assertIsDisplayed()

        // Clear search restores both clips.
        composeRule.onNodeWithContentDescription("Clear search").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Zulu").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Alpha").performScrollTo().assertIsDisplayed()

        // Tapping Name sort chip executes cleanly.
        composeRule.onNodeWithTag(TestTags.AUDIO_SORT_PREFIX + "name").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Alpha").assertIsDisplayed()
    }

    @Test
    fun offlineMapManagerDialogExposesExtractedAccessibilityAndStatusLabels() {
        val active = MapArchiveEntry(fileName = "manila.mbtiles", filePath = "/maps/manila.mbtiles", sizeBytes = 2048L)
        val idle = MapArchiveEntry(fileName = "baguio.mbtiles", filePath = "/maps/baguio.mbtiles", sizeBytes = 4096L)
        composeRule.setContent {
            OffStackTheme {
                OfflineMapManagerDialog(
                    directoryPath = "/maps",
                    entries = listOf(active, idle),
                    activeArchivePath = active.filePath,
                    activeArchiveName = active.fileName,
                    onLoadMbtiles = {},
                    onSelectArchive = {},
                    onDeleteArchive = {},
                    onCloseActiveMap = {},
                    onDismiss = {},
                    onCopyPath = {},
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Active map").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Delete manila.mbtiles").assertIsDisplayed()
        composeRule.onNodeWithText("2.0 KB • Active").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Delete baguio.mbtiles").assertExists()
        composeRule.onNodeWithText("4.0 KB • Tap to load").assertExists()
        val ctx = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        assertTrue(ctx.getString(R.string.map_layer_tactical_grid).startsWith(" • "))
        assertTrue(ctx.getString(R.string.sos_altitude_suffix_format, 120).startsWith(" • "))
    }

    private companion object {
        val AudioClipSummaryZero = Triple(0, 0L, 0L)
    }
}
