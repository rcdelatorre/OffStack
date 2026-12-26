package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.core.common.AppResult
import com.example.core.common.DefaultDispatchersProvider
import com.example.core.common.TestTags
import com.example.core.data.local.OffStackDatabase
import com.example.core.data.preferences.OffStackPreferences
import com.example.core.data.repository.FieldDataRepository
import com.example.core.domain.model.CommsTab
import com.example.core.domain.model.DeliveryStatus
import com.example.core.domain.model.DispatchMessage
import com.example.core.domain.model.FieldWaypoint
import com.example.core.domain.model.GnssFix
import com.example.core.domain.model.GpxRoutePoint
import com.example.core.domain.model.TrackPoint
import com.example.core.domain.model.WaypointCategory
import com.example.core.domain.util.ChatPinCodec
import com.example.core.domain.util.GpxRouteParser
import com.example.core.domain.util.OffStackBackupCodec
import com.example.core.domain.util.OffStackBackupSnapshot
import com.example.core.domain.util.TrackStatsCalculator
import com.example.core.hardware.AudioCaptureEngine
import com.example.core.hardware.RfScannerSource
import com.example.ui.audio.AudioUiState
import com.example.ui.audio.AudioViewModel
import com.example.ui.audio.DbTriggerCard
import com.example.ui.comms.CommsScreen
import com.example.ui.comms.CommsUiState
import com.example.ui.comms.CommsViewModel
import com.example.ui.map.TripStatsDialog
import com.example.ui.map.WaypointsSheetContent
import com.example.ui.theme.OffStackTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.Executor

/**
 * Unit and Robolectric tests covering elevation profile charts & GPX elevation
 * parsing, waypoint categories/editing & Room MIGRATION_3_4, P2P SOS GPS alert
 * broadcasts, and the Audio dB threshold auto-record trigger.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp-mdpi")
class Milestone4FeaturesTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var context: Context

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        context = ApplicationProvider.getApplicationContext()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `WaypointCategory parses safely and OffStackBackupCodec preserves categories`() {
        assertEquals(WaypointCategory.WATER, WaypointCategory.fromStorage("water"))
        assertEquals(WaypointCategory.HAZARD, WaypointCategory.fromStorage(" HAZARD "))
        assertEquals(WaypointCategory.GENERAL, WaypointCategory.fromStorage("unknown_cat"))
        assertEquals(WaypointCategory.GENERAL, WaypointCategory.fromStorage(null))

        val snapshot = OffStackBackupSnapshot(
            waypoints = listOf(
                FieldWaypoint(
                    label = "Spring",
                    note = "Filter before drinking",
                    latitude = 37.8,
                    longitude = -122.4,
                    altitudeMeters = 412.0,
                    createdAtMillis = 100L,
                    category = WaypointCategory.WATER,
                ),
            ),
        )
        val json = OffStackBackupCodec.encode(snapshot)
        val decoded = OffStackBackupCodec.decode(json)
        assertTrue(decoded is AppResult.Success)
        val restored = (decoded as AppResult.Success).data.waypoints.single()
        assertEquals(WaypointCategory.WATER, restored.category)
        assertEquals("Filter before drinking", restored.note)

        // Legacy JSON without `category` defaults cleanly to GENERAL.
        val legacyRoot = org.json.JSONObject(json)
        legacyRoot.getJSONArray("waypoints").getJSONObject(0).remove("category")
        val legacyDecoded = OffStackBackupCodec.decode(legacyRoot.toString())
        assertTrue(legacyDecoded is AppResult.Success)
        assertEquals(
            WaypointCategory.GENERAL,
            (legacyDecoded as AppResult.Success).data.waypoints.single().category,
        )
    }

    @Test
    fun `Room MIGRATION_3_4 adds category column while preserving existing waypoints`() = runTest {
        val dbFile = File.createTempFile("offstack_mig_3_4_", ".db", context.cacheDir)
        try {
            val v3Helper = FrameworkSQLiteOpenHelperFactory().create(
                SupportSQLiteOpenHelper.Configuration.builder(context)
                    .name(dbFile.absolutePath)
                    .callback(object : SupportSQLiteOpenHelper.Callback(3) {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            db.execSQL(
                                """
                                CREATE TABLE IF NOT EXISTS `sensor_logs` (
                                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                                    `timestampMillis` INTEGER NOT NULL,
                                    `elevationMeters` REAL,
                                    `pressureHpa` REAL,
                                    `temperatureCelsius` REAL,
                                    `magneticFieldUt` REAL,
                                    `illuminanceLux` REAL,
                                    `pitchDegrees` REAL NOT NULL,
                                    `rollDegrees` REAL NOT NULL
                                )
                                """.trimIndent(),
                            )
                            db.execSQL(
                                """
                                CREATE TABLE IF NOT EXISTS `dispatch_messages` (
                                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                                    `sender` TEXT NOT NULL,
                                    `body` TEXT NOT NULL,
                                    `timestampMillis` INTEGER NOT NULL,
                                    `isSelf` INTEGER NOT NULL,
                                    `transport` TEXT NOT NULL,
                                    `msgId` TEXT NOT NULL DEFAULT '',
                                    `deliveryStatus` TEXT NOT NULL DEFAULT 'LOCAL'
                                )
                                """.trimIndent(),
                            )
                            db.execSQL(
                                """
                                CREATE TABLE IF NOT EXISTS `field_waypoints` (
                                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                                    `label` TEXT NOT NULL,
                                    `note` TEXT NOT NULL,
                                    `latitude` REAL NOT NULL,
                                    `longitude` REAL NOT NULL,
                                    `altitudeMeters` REAL,
                                    `createdAtMillis` INTEGER NOT NULL
                                )
                                """.trimIndent(),
                            )
                            db.execSQL(
                                """
                                CREATE TABLE IF NOT EXISTS `audio_recordings` (
                                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                                    `title` TEXT NOT NULL,
                                    `filePath` TEXT NOT NULL,
                                    `durationMillis` INTEGER NOT NULL,
                                    `sizeBytes` INTEGER NOT NULL,
                                    `createdAtMillis` INTEGER NOT NULL
                                )
                                """.trimIndent(),
                            )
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
                            db.execSQL(
                                "INSERT INTO `field_waypoints` (`label`,`note`,`latitude`,`longitude`,`altitudeMeters`,`createdAtMillis`) VALUES ('Legacy Camp','Flat shelf',37.5,-122.1,250.0,1234)",
                            )
                        }

                        override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                    })
                    .build(),
            )
            v3Helper.writableDatabase.close()
            v3Helper.close()

            val syncExecutor = Executor { it.run() }
            val migrated = Room.databaseBuilder(context, OffStackDatabase::class.java, dbFile.absolutePath)
                .allowMainThreadQueries()
                .setQueryExecutor(syncExecutor)
                .setTransactionExecutor(syncExecutor)
                .addMigrations(
                    OffStackDatabase.MIGRATION_1_2,
                    OffStackDatabase.MIGRATION_2_3,
                    OffStackDatabase.MIGRATION_3_4,
                    OffStackDatabase.MIGRATION_4_5,
                    OffStackDatabase.MIGRATION_5_6,
                )
                .build()

            try {
                val repo = FieldDataRepository(migrated, DefaultDispatchersProvider())
                val rows = repo.observeWaypoints().first()
                assertEquals(1, rows.size)
                assertEquals("Legacy Camp", rows.single().label)
                assertEquals(WaypointCategory.GENERAL, rows.single().category)
            } finally {
                migrated.close()
            }
        } finally {
            dbFile.delete()
        }
    }

    @Test
    fun `GpxRouteParser extracts trkpt elevation and TrackStatsCalculator builds profiles`() {
        val gpx = """
            <gpx version="1.1">
              <trk><trkseg>
                <trkpt lat="37.7700" lon="-122.4100"><ele>100.0</ele></trkpt>
                <trkpt lat="37.7710" lon="-122.4100"><ele>125.0</ele></trkpt>
                <trkpt lat="37.7720" lon="-122.4100"><ele>115.0</ele></trkpt>
              </trkseg></trk>
            </gpx>
        """.trimIndent()

        val parsed = GpxRouteParser.parse(gpx)
        assertTrue(parsed is AppResult.Success)
        val routePoints = (parsed as AppResult.Success).data.routePoints
        assertEquals(3, routePoints.size)
        assertEquals(125.0, routePoints[1].elevationMeters ?: 0.0, 0.01)

        val routeProfile = TrackStatsCalculator.computeRouteElevationProfile(routePoints)
        assertTrue(routeProfile.hasChartData)
        assertEquals(100.0, routeProfile.minElevationMeters, 0.01)
        assertEquals(125.0, routeProfile.maxElevationMeters, 0.01)
        assertEquals(25.0, routeProfile.gainMeters, 0.01)
        assertEquals(10.0, routeProfile.lossMeters, 0.01)
        assertTrue(routeProfile.totalDistanceMeters > 200.0)

        val trackProfile = TrackStatsCalculator.computeTrackElevationProfile(
            listOf(
                TrackPoint(1, 37.7700, -122.4100, 50.0, 4f, 1000L),
                TrackPoint(2, 37.7710, -122.4100, 70.0, 4f, 2000L),
            ),
        )
        assertTrue(trackProfile.hasChartData)
        assertEquals(20.0, trackProfile.gainMeters, 0.01)
        assertFalse(TrackStatsCalculator.computeRouteElevationProfile(listOf(GpxRoutePoint(0.0, 0.0))).hasChartData)
    }

    @Test
    fun `ChatPinCodec round-trips SOSPIN alerts and rejects malformed input`() {
        val encoded = ChatPinCodec.encode(
            latitude = 37.7749,
            longitude = -122.4194,
            altitudeMeters = 88.4,
            label = "SOS|Unit,Alpha",
            isSos = true,
        )
        assertTrue(encoded.startsWith(ChatPinCodec.SOS_PREFIX))
        assertTrue(ChatPinCodec.isPinBody(encoded))
        assertTrue(ChatPinCodec.isSosPinBody(encoded))

        val decoded = ChatPinCodec.decode(encoded)
        assertNotNull(decoded)
        assertTrue(decoded?.isSos == true)
        assertEquals("SOS Unit Alpha", decoded?.label)
        assertEquals(37.7749, decoded?.latitude ?: 0.0, 1e-5)

        val regular = ChatPinCodec.encode(10.0, 20.0, null, "Camp")
        assertFalse(ChatPinCodec.isSosPinBody(regular))
        assertFalse(ChatPinCodec.decode(regular)?.isSos ?: true)
        assertNull(ChatPinCodec.decode("SOSPIN:not,numbers"))
    }

    @Test
    fun `CommsViewModel sendSosAlert requires fix and broadcasts SOSPIN message when locked`() = runTest {
        val syncExecutor = Executor { it.run() }
        val db = Room.inMemoryDatabaseBuilder(context, OffStackDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor(syncExecutor)
            .setTransactionExecutor(syncExecutor)
            .build()
        val repo = FieldDataRepository(db, DefaultDispatchersProvider())
        val vmStore = ViewModelStore()
        val owner = object : ViewModelStoreOwner {
            override val viewModelStore: ViewModelStore = vmStore
        }
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>, extras: CreationExtras): T {
                return CommsViewModel(repo, RfScannerSource(context)) as T
            }
        }
        val vm = ViewModelProvider(owner, factory)[CommsViewModel::class.java]
        val collector = launch { vm.uiState.collect {} }

        try {
            vm.sendSosAlert(null)
            val notice = vm.uiState.first { it.statusNotice != null }.statusNotice
            assertTrue(notice?.contains("GNSS fix") == true)

            val fix = GnssFix(
                latitude = 37.8001,
                longitude = -122.4002,
                altitudeMeters = 120.0,
                accuracyMeters = 4f,
                bearingDegrees = 90f,
                speedMetersPerSecond = 0f,
                provider = "gps",
                timestampMillis = 1_700_000_000_000L,
            )
            vm.sendSosAlert(fix)
            val saved = withContext(Dispatchers.Default) {
                withTimeout(3_000L) {
                    repo.observeMessages().first { msgs -> msgs.any { ChatPinCodec.isSosPinBody(it.body) } }
                }
            }
            assertTrue(ChatPinCodec.decode(saved.last().body)?.isSos == true)
        } finally {
            collector.cancel()
            vmStore.clear()
            db.close()
        }
    }

    @Test
    fun `AudioViewModel clamps dB trigger settings and toggles armed state cleanly`() = runTest {
        val syncExecutor = Executor { it.run() }
        val db = Room.inMemoryDatabaseBuilder(context, OffStackDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor(syncExecutor)
            .setTransactionExecutor(syncExecutor)
            .build()
        val repo = FieldDataRepository(db, DefaultDispatchersProvider())
        val vmStore = ViewModelStore()
        val owner = object : ViewModelStoreOwner {
            override val viewModelStore: ViewModelStore = vmStore
        }
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>, extras: CreationExtras): T {
                return AudioViewModel(
                    audioEngine = AudioCaptureEngine(context),
                    preferences = OffStackPreferences(context),
                    repository = repo,
                ) as T
            }
        }
        val vm = ViewModelProvider(owner, factory)[AudioViewModel::class.java]
        val collector = launch { vm.uiState.collect {} }

        try {
            vm.setTriggerEnabled(true)
            vm.updateTriggerThresholdDbFs(-99f)
            vm.updateTriggerHoldMillis(50_000L)
            val armed = vm.uiState.first { it.triggerEnabled && it.triggerThresholdDbFs == AudioUiState.MIN_TRIGGER_THRESHOLD_DBFS }
            assertTrue(armed.triggerEnabled)
            assertEquals(AudioUiState.MIN_TRIGGER_THRESHOLD_DBFS, armed.triggerThresholdDbFs, 0.01f)
            assertEquals(15_000L, armed.triggerHoldMillis)

            // Below threshold should not start recording or throw.
            vm.evaluateAutoTrigger(-80f, 1_000L)
            assertFalse(vm.uiState.value.isRecording)

            vm.setTriggerEnabled(false)
            val disarmed = vm.uiState.first { !it.triggerEnabled }
            assertFalse(disarmed.triggerEnabled)
        } finally {
            collector.cancel()
            vmStore.clear()
            db.close()
        }
    }

    @Test
    fun `TripStatsDialog renders elevation profile chart and switches between track and GPX route`() {
        val trackProfile = TrackStatsCalculator.computeTrackElevationProfile(
            listOf(
                TrackPoint(1, 37.770, -122.410, 100.0, 4f, 0L),
                TrackPoint(2, 37.772, -122.410, 140.0, 4f, 10_000L),
            ),
        )
        val routeProfile = TrackStatsCalculator.computeRouteElevationProfile(
            listOf(
                GpxRoutePoint(37.770, -122.410, 0, 200.0),
                GpxRoutePoint(37.773, -122.410, 0, 260.0),
            ),
        )

        composeRule.setContent {
            OffStackTheme {
                TripStatsDialog(
                    stats = TrackStatsCalculator.compute(
                        listOf(
                            TrackPoint(1, 37.770, -122.410, 100.0, 4f, 0L),
                            TrackPoint(2, 37.772, -122.410, 140.0, 4f, 10_000L),
                        ),
                    ),
                    useMetricUnits = true,
                    onClearTrack = {},
                    onDismiss = {},
                    trackProfile = trackProfile,
                    routeProfile = routeProfile,
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Elevation Profile").assertIsDisplayed()
        composeRule.onNodeWithTag(TestTags.MAP_ELEV_TAB_ROUTE).assertIsDisplayed().performClick()
        composeRule.onNodeWithTag(TestTags.MAP_ELEV_TAB_TRACK).assertIsDisplayed().performClick()
    }

    @Test
    @Config(sdk = [36], qualifiers = "w320dp-h470dp-mdpi")
    fun `WaypointsSheetContent filters by category and edits waypoint note and category`() {
        val camp = FieldWaypoint(1L, "Base Camp", "Windbreak", 37.77, -122.41, 100.0, 10L, WaypointCategory.CAMP)
        val water = FieldWaypoint(2L, "Creek", "Fast flow", 37.78, -122.42, 85.0, 20L, WaypointCategory.WATER)
        var editedTriple: Triple<String, String, WaypointCategory>? = null

        composeRule.setContent {
            OffStackTheme {
                WaypointsSheetContent(
                    waypoints = listOf(camp, water),
                    targetWaypointId = null,
                    trackPointCount = 0,
                    currentLat = null,
                    currentLon = null,
                    onSelectTarget = {},
                    onEdit = { _, label, note, cat -> editedTriple = Triple(label, note, cat) },
                    onDelete = {},
                    onClearTrack = {},
                    onImportGpx = {},
                    onExportGpx = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(TestTags.MAP_WAYPOINT_FILTER_PREFIX + "water").performScrollTo().performClick()
        composeRule.onNodeWithText("Creek").assertIsDisplayed()
        composeRule.onNodeWithText("Base Camp").assertDoesNotExist()

        composeRule.onNodeWithTag(TestTags.MAP_WAYPOINT_EDIT_PREFIX + "2").performClick()
        composeRule.onNodeWithTag(TestTags.MAP_WAYPOINT_LABEL_INPUT).performTextClearance()
        composeRule.onNodeWithTag(TestTags.MAP_WAYPOINT_LABEL_INPUT).performTextInput("North Creek")
        composeRule.onNodeWithTag(TestTags.MAP_WAYPOINT_CATEGORY_PREFIX + "hazard").performScrollTo().performClick()
        composeRule.onNodeWithTag(TestTags.MAP_WAYPOINT_SAVE_BUTTON).performClick()

        assertEquals(Triple("North Creek", "Fast flow", WaypointCategory.HAZARD), editedTriple)
    }

    @Test
    fun `CommsScreen displays SOS alert bubble and confirms SOS GPS broadcast`() {
        var sosBroadcasted = false
        val sosBody = ChatPinCodec.encode(37.7749, -122.4194, 50.0, "SOS • Ridge", isSos = true)

        composeRule.setContent {
            OffStackTheme {
                CommsScreen(
                    uiState = CommsUiState(
                        activeTab = CommsTab.MESH,
                        messages = listOf(
                            DispatchMessage(
                                id = 1L,
                                sender = "Peer",
                                body = sosBody,
                                timestampMillis = 1_700_000_000_000L,
                                isSelf = false,
                                transport = "Wi-Fi Direct TCP",
                                deliveryStatus = DeliveryStatus.LOCAL,
                            ),
                        ),
                    ),
                    onSelectTab = {},
                    onDraftChange = {},
                    onSendMessage = {},
                    onSendSosAlert = { sosBroadcasted = true },
                    hasGnssFix = true,
                    onClearMessages = {},
                    onToggleDiscovery = {},
                    onConnectPeer = {},
                    onDisconnectPeer = {},
                    onSetIdentityDialogVisible = {},
                    onSaveIdentity = { _, _ -> },
                    onScanRf = {},
                    onShowMessage = {},
                    onConsumeNotice = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("SOS ALERT").assertIsDisplayed()
        composeRule.onNodeWithTag(TestTags.COMMS_SOS_ALERT_BUTTON).performClick()
        composeRule.onNodeWithText("Broadcast SOS").performClick()
        assertTrue(sosBroadcasted)
    }

    @Test
    fun `DbTriggerCard reflects armed and triggered badges and toggles trigger switch`() {
        var enabled = false

        composeRule.setContent {
            OffStackTheme {
                DbTriggerCard(
                    currentRmsDbFs = -18f,
                    triggerEnabled = true,
                    isTriggeredRecording = true,
                    thresholdDbFs = -24f,
                    holdMillis = 3_000L,
                    onToggleTrigger = { enabled = it },
                    onThresholdChange = {},
                    onHoldChange = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("TRIGGERED").assertIsDisplayed()
        composeRule.onNodeWithTag(TestTags.AUDIO_TRIGGER_SWITCH).performClick()
        assertFalse(enabled)
    }
}
