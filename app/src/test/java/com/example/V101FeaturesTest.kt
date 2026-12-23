package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.test.core.app.ApplicationProvider
import com.example.core.common.TelemetryFormatters
import com.example.core.common.TestTags
import com.example.core.data.preferences.OffStackPreferences
import com.example.core.domain.model.AppPreferences
import com.example.core.domain.model.CoordinateFormat
import com.example.core.domain.model.DispatchMessage
import com.example.core.domain.model.FieldWaypoint
import com.example.core.domain.model.RadioType
import com.example.core.domain.model.RfBand
import com.example.core.domain.model.RfSignal
import com.example.core.domain.model.SensorLogEntry
import com.example.core.domain.model.WaypointCategory
import com.example.core.domain.util.CoordinateConverter
import com.example.core.domain.util.FieldExportCodec
import com.example.core.domain.util.MgrsUtmConverter
import com.example.ui.comms.CommsUiState
import com.example.ui.comms.MeshDispatchPanel
import com.example.ui.comms.RfScannerPanel
import com.example.ui.map.WaypointsSheetContent
import com.example.ui.settings.SettingsBottomSheet
import com.example.ui.settings.SettingsUiState
import com.example.ui.theme.OffStackTheme
import com.example.ui.tools.LogbookToolDialog
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class V101FeaturesTest {

    @get:Rule
    val composeRule = createComposeRule()

    private class FakePreferencesDataStore : DataStore<Preferences> {
        private val mutex = Mutex()
        private val state = MutableStateFlow<Preferences>(emptyPreferences())
        override val data: Flow<Preferences> = state
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
            mutex.withLock {
                val updated = transform(state.value)
                state.value = updated
                updated
            }
    }

    @Test
    fun mgrsAndUtmRoundTripAcrossHemispheresAndZoneExceptions() {
        val cases = listOf(
            Triple(14.5176, 121.0509, 51 to 'P'),    // Manila
            Triple(37.7749, -122.4194, 10 to 'S'),   // San Francisco
            Triple(-33.8688, 151.2093, 56 to 'H'),   // Sydney (southern hemisphere)
            Triple(60.3913, 5.3221, 32 to 'V'),      // Norway exception (32V)
            Triple(78.2232, 15.6267, 33 to 'X'),     // Svalbard exception (33X)
            Triple(78.0, 25.0, 35 to 'X'),           // Svalbard exception (35X)
            Triple(0.0, 0.0, 31 to 'N'),             // Equator / Prime Meridian
        )

        for ((lat, lon, expectedZoneBand) in cases) {
            val utm = MgrsUtmConverter.latLonToUtm(lat, lon)
            assertNotNull("Expected UTM for ($lat, $lon)", utm)
            utm!!
            assertEquals("Zone mismatch for ($lat, $lon)", expectedZoneBand.first, utm.zone)
            assertEquals("Band mismatch for ($lat, $lon)", expectedZoneBand.second, utm.band)

            val utmBack = MgrsUtmConverter.utmToLatLon(utm)
            assertNotNull(utmBack)
            assertEquals(lat, utmBack!!.first, 0.0001)
            assertEquals(lon, utmBack.second, 0.0001)

            val mgrs = MgrsUtmConverter.latLonToMgrs(lat, lon, precision = 5)
            assertNotNull("Expected MGRS for ($lat, $lon)", mgrs)
            val mgrsBack = MgrsUtmConverter.mgrsToLatLon(mgrs!!)
            assertNotNull("Failed to parse MGRS $mgrs", mgrsBack)
            assertEquals("Lat mismatch for $mgrs", lat, mgrsBack!!.first, 0.0005)
            assertEquals("Lon mismatch for $mgrs", lon, mgrsBack.second, 0.0005)

            // Compact form without spaces should parse identically.
            val compactBack = MgrsUtmConverter.mgrsToLatLon(mgrs.replace(" ", ""))
            assertNotNull("Failed to parse compact MGRS for $mgrs", compactBack)
            assertEquals(mgrsBack.first, compactBack!!.first, 1e-6)
            assertEquals(mgrsBack.second, compactBack.second, 1e-6)

            // CoordinateConverter.parseCoordinatePair should accept both UTM and MGRS.
            val parsedUtm = CoordinateConverter.parseCoordinatePair(utm.format())
            assertNotNull(parsedUtm)
            assertEquals(lat, parsedUtm!!.first, 0.001)
            assertEquals(lon, parsedUtm.second, 0.001)

            val parsedMgrs = CoordinateConverter.parseCoordinatePair(mgrs)
            assertNotNull(parsedMgrs)
            assertEquals(lat, parsedMgrs!!.first, 0.001)
            assertEquals(lon, parsedMgrs.second, 0.001)
        }
    }

    @Test
    fun mgrsUtmRejectsPolarAndMalformedCoordinates() {
        assertNull(MgrsUtmConverter.latLonToUtm(85.0, 10.0))
        assertNull(MgrsUtmConverter.latLonToUtm(-81.0, 10.0))
        assertNull(MgrsUtmConverter.latLonToUtm(Double.NaN, 10.0))
        assertNull(MgrsUtmConverter.latLonToMgrs(86.0, 0.0))
        assertNull(MgrsUtmConverter.mgrsToLatLon("99Z AA 12345 67890"))
        assertNull(MgrsUtmConverter.mgrsToLatLon("18TWL123"))
        assertNull(MgrsUtmConverter.parseUtm("not a coordinate"))
        assertNull(CoordinateConverter.parseCoordinatePair("not a coordinate"))
    }

    @Test
    fun gpsOnlyModeDefaultsFalseAndPersists() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = OffStackPreferences(context, dataStoreOverride = FakePreferencesDataStore())

        assertFalse(prefs.preferencesFlow.first().gpsOnlyMode)

        prefs.setGpsOnlyMode(true)
        assertTrue(prefs.preferencesFlow.first().gpsOnlyMode)

        prefs.setGpsOnlyMode(false)
        assertFalse(prefs.preferencesFlow.first().gpsOnlyMode)
    }

    @Test
    fun settingsBottomSheetRendersGpsOnlyToggleAndVersionCard() {
        var toggledValue: Boolean? = null

        composeRule.setContent {
            OffStackTheme {
                SettingsBottomSheet(
                    uiState = SettingsUiState(preferences = AppPreferences(gpsOnlyMode = false)),
                    onRefreshDiagnostics = {},
                    onSelectContrast = {},
                    onToggleGpsOnly = { toggledValue = it },
                    onClearLogs = {},
                    onSetHardwareDialogVisible = {},
                    onDismiss = {},
                )
            }
        }

        composeRule.onNodeWithTag(TestTags.SETTINGS_GPS_ONLY_SWITCH)
            .performScrollTo()
            .assertIsDisplayed()
            .assertIsOff()
            .performClick()
        assertEquals(true, toggledValue)

        composeRule.onNodeWithTag(TestTags.SETTINGS_ABOUT_CARD)
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithText("Version ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})", substring = true)
            .assertIsDisplayed()
    }

    @Test
    fun coordinateFormatCyclesPersistsAndFormatsWithPolarFallback() = runBlocking {
        assertEquals(CoordinateFormat.DMS, CoordinateFormat.DD.next())
        assertEquals(CoordinateFormat.UTM, CoordinateFormat.DMS.next())
        assertEquals(CoordinateFormat.MGRS, CoordinateFormat.UTM.next())
        assertEquals(CoordinateFormat.DD, CoordinateFormat.MGRS.next())

        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = OffStackPreferences(context, dataStoreOverride = FakePreferencesDataStore())
        assertEquals(CoordinateFormat.DD, prefs.preferencesFlow.first().coordinateFormat)
        prefs.setCoordinateFormat(CoordinateFormat.MGRS)
        assertEquals(CoordinateFormat.MGRS, prefs.preferencesFlow.first().coordinateFormat)

        val mgrs = TelemetryFormatters.formatCoordinates(14.5176, 121.0509, CoordinateFormat.MGRS)
        assertTrue(mgrs.startsWith("51P"))
        val polarFallback = TelemetryFormatters.formatCoordinates(86.0, 10.0, CoordinateFormat.MGRS)
        assertTrue(polarFallback.contains("86.00000° N"))
    }

    @Test
    fun dispatchMessagesToTextFormatsReadableLogAndMasksVoiceRef() {
        val log = FieldExportCodec.dispatchMessagesToText(
            listOf(
                DispatchMessage(1, "Alpha", "Check in", 1_700_000_000_000L, true, "TCP", "m1", "DELIVERED"),
                DispatchMessage(2, "Bravo", "VOICEREF:clip.wav|512", 1_700_000_005_000L, false, "TCP", "m2", "LOCAL"),
            ),
        )
        assertTrue(log.contains("OffStack Dispatch Log (2 message(s))"))
        assertTrue(log.contains("Alpha: Check in"))
        assertTrue(log.contains("Bravo: [Voice Note]"))
        assertFalse(log.contains("VOICEREF:"))
    }

    @Test
    fun waypointsSheetFiltersBySearchAndCopiesInActiveFormat() {
        var copied: String? = null
        val waypoints = listOf(
            FieldWaypoint(
                id = 1L,
                label = "Base Camp",
                note = "Water tank",
                latitude = 14.5176,
                longitude = 121.0509,
                altitudeMeters = null,
                createdAtMillis = 1_700_000_000_000L,
                category = WaypointCategory.CAMP,
            ),
            FieldWaypoint(
                id = 2L,
                label = "Ridge Lookout",
                note = "Signal line",
                latitude = 14.5276,
                longitude = 121.0609,
                altitudeMeters = null,
                createdAtMillis = 1_700_000_005_000L,
                category = WaypointCategory.GENERAL,
            ),
        )

        composeRule.setContent {
            OffStackTheme {
                WaypointsSheetContent(
                    waypoints = waypoints,
                    targetWaypointId = null,
                    trackPointCount = 0,
                    currentLat = null,
                    currentLon = null,
                    coordinateFormat = CoordinateFormat.MGRS,
                    onCopyCoords = { copied = it },
                    onSelectTarget = {},
                    onDelete = {},
                    onClearTrack = {},
                    onImportGpx = {},
                    onExportGpx = {},
                )
            }
        }

        composeRule.onNodeWithTag(TestTags.MAP_WAYPOINT_SEARCH_INPUT).performTextInput("ridge")
        composeRule.onNodeWithText("Ridge Lookout").assertIsDisplayed()
        composeRule.onNodeWithTag(TestTags.MAP_WAYPOINT_COPY_PREFIX + "2").performClick()
        assertNotNull(copied)
        assertTrue(copied!!.startsWith("51P"))
    }

    @Test
    fun commsSearchFiltersMessagesByBodyAndSender() {
        val messages = listOf(
            DispatchMessage(1, "Alpha", "Supply drop confirmed", 1_700_000_000_000L, true),
            DispatchMessage(2, "Bravo", "Weather clearing north", 1_700_000_005_000L, false),
        )

        composeRule.setContent {
            OffStackTheme {
                MeshDispatchPanel(
                    uiState = CommsUiState(messages = messages),
                    hasGnssFix = false,
                    onDraftChange = {},
                    onSendMessage = {},
                    onSendGpsPin = {},
                    onRetryMessage = {},
                    onOpenPinOnMap = { _, _, _ -> },
                    onClearMessages = {},
                    onConnectPeer = {},
                    onDisconnectPeer = {},
                    onOpenIdentity = {},
                    onToggleDiscovery = {},
                )
            }
        }

        composeRule.onNodeWithTag(TestTags.COMMS_SEARCH_TOGGLE).performClick()
        composeRule.onNodeWithTag(TestTags.COMMS_SEARCH_INPUT).performTextInput("bravo")
        composeRule.onNodeWithText("Weather clearing north").assertIsDisplayed()
    }

    @Test
    fun rfBandInferenceAndCsvExportEscapeFormulas() {
        val sig24 = RfSignal("aa:bb:1", "=EvilNet", RadioType.WIFI, "Ch 6", -55, 80, true, frequencyMhz = 2437)
        val sig5 = RfSignal("aa:bb:2", "Base5G", RadioType.WIFI, "Ch 36", -68, 52, true, frequencyMhz = 5180)
        val inferred = RfSignal("aa:bb:3", "Legacy", RadioType.WIFI, "Ch 149", -75, 35, false)

        assertEquals(RfBand.GHZ_2_4, sig24.band)
        assertEquals(RfBand.GHZ_5, sig5.band)
        assertEquals(RfBand.GHZ_5, inferred.band)

        val csv = FieldExportCodec.rfSignalsToCsv(listOf(sig24, sig5))
        assertTrue(csv.startsWith("id,ssid,radio_type,band,channel,frequency_mhz,rssi_dbm,strength_percent,secured"))
        assertTrue(csv.contains("'=EvilNet"))
        assertTrue(csv.contains("2.4 GHz"))
        assertTrue(csv.contains("5 GHz"))
    }

    @Test
    fun rfScannerPanelFiltersByBandAndSearchAndTriggersCsvExport() {
        var exported: List<RfSignal>? = null
        val signals = listOf(
            RfSignal("b1", "Camp24", RadioType.WIFI, "Ch 1", -50, 90, true, frequencyMhz = 2412),
            RfSignal("b2", "Relay5G", RadioType.WIFI, "Ch 36", -65, 60, true, frequencyMhz = 5180),
        )

        composeRule.setContent {
            OffStackTheme {
                RfScannerPanel(
                    uiState = CommsUiState(hasRfPermission = true, isWifiEnabled = true, rfSignals = signals),
                    onRequestPermission = {},
                    onScan = {},
                    onExportCsv = { exported = it },
                )
            }
        }

        composeRule.onNodeWithTag(TestTags.COMMS_RF_BAND_PREFIX + "ghz_5").performClick()
        composeRule.onNodeWithText("Relay5G").assertIsDisplayed()
        composeRule.onNodeWithText("Camp24").assertDoesNotExist()

        composeRule.onNodeWithTag(TestTags.COMMS_RF_EXPORT_CSV_BUTTON).performClick()
        assertEquals(listOf("b2"), exported?.map { it.id })

        composeRule.onNodeWithTag(TestTags.COMMS_RF_SEARCH_INPUT).performTextInput("missing")
        composeRule.onNodeWithText("No RF signals match your filter.").assertIsDisplayed()
    }

    @Test
    fun sensorLogSummaryAndTextExportWorkCorrectly() {
        val logs = listOf(
            SensorLogEntry(1L, 1_700_000_000_000L, 100f, 1001f, 20f, 40f, 300f, 1f, -2f),
            SensorLogEntry(2L, 1_700_000_060_000L, 200f, 990f, 24f, 60f, null, 2f, 1f),
        )
        val summary = FieldExportCodec.computeSensorLogSummary(logs)
        assertEquals(2, summary.count)
        assertEquals(150f, summary.elevationMeters!!.avg, 0.01f)
        assertEquals(20f, summary.temperatureCelsius!!.min, 0.01f)
        assertEquals(24f, summary.temperatureCelsius.max, 0.01f)
        assertEquals(60f, summary.emfUt!!.max, 0.01f)
        assertEquals(300f, summary.illuminanceLux!!.min, 0.01f)

        val txt = FieldExportCodec.sensorLogsToText(logs, metricUnits = true)
        assertTrue(txt.contains("OffStack Sensor Logbook (2 entry/entries)"))
        assertTrue(txt.contains("Elevation: min 100.0 m | avg 150.0 m | max 200.0 m"))
        assertTrue(txt.contains("Temp:"))
    }

    @Test
    fun logbookDialogShowsStatsFiltersAndDeletesSingleEntry() {
        var deletedId: Long? = null
        var txtClicked = false
        val logs = listOf(
            SensorLogEntry(10L, 1_700_000_000_000L, 120f, 1000f, 22f, 45f, 250f, 0f, 0f),
            SensorLogEntry(20L, 1_700_000_060_000L, null, null, 18f, 55f, null, 1f, 2f),
        )

        composeRule.setContent {
            OffStackTheme {
                LogbookToolDialog(
                    logs = logs,
                    metricUnits = true,
                    onExportCsv = {},
                    onExportText = { txtClicked = true },
                    onDeleteEntry = { deletedId = it },
                    onClearAll = {},
                    onDismiss = {},
                )
            }
        }

        composeRule.onNodeWithTag(TestTags.LOGBOOK_STATS_CARD).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Summary (2 entries)").assertIsDisplayed()

        composeRule.onNodeWithTag(TestTags.LOGBOOK_FILTER_PREFIX + "elev").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Summary (1 entry)").performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithTag(TestTags.LOGBOOK_DELETE_PREFIX + "10").performScrollTo().performClick()
        assertEquals(10L, deletedId)

        composeRule.onNodeWithTag(TestTags.LOGBOOK_EXPORT_TXT_BUTTON).performScrollTo().performClick()
        assertTrue(txtClicked)
    }
}
