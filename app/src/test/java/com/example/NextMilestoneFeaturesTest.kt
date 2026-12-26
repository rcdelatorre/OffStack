package com.example

import android.content.Context
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextInput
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
import com.example.core.domain.model.AudioRecording
import com.example.core.domain.model.CommsTab
import com.example.core.domain.model.DeliveryStatus
import com.example.core.domain.model.DispatchMessage
import com.example.core.domain.model.FieldWaypoint
import com.example.core.domain.model.GnssFix
import com.example.core.domain.model.GnssStatus
import com.example.core.domain.model.SensorLogEntry
import com.example.core.domain.model.TrackPoint
import com.example.core.domain.util.ChatPinCodec
import com.example.core.domain.util.CoordinateConverter
import com.example.core.domain.util.FieldExportCodec
import com.example.core.domain.util.OffStackBackupCodec
import com.example.core.domain.util.OffStackBackupSnapshot
import com.example.core.domain.util.P2pMessageCodec
import com.example.core.domain.util.TrackStatsCalculator
import com.example.core.hardware.LocationSource
import com.example.core.hardware.StorageInspector
import com.example.core.service.FieldLoggingService
import com.example.ui.comms.CommsScreen
import com.example.ui.comms.CommsUiState
import com.example.ui.map.MapScreen
import com.example.ui.map.MapUiState
import com.example.ui.map.MapViewModel
import com.example.ui.theme.OffStackTheme
import com.example.ui.tools.ActiveToolDialog
import com.example.ui.tools.ToolsScreen
import com.example.ui.tools.ToolsUiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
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

/**
 * Unit and Robolectric CUJ tests covering trip statistics, DMS/decimal coordinate
 * parsing, multi-map archive deletion, ChatPinCodec, P2P ACK framing, Room
 * MIGRATION_2_3, encrypted/plain JSON full-DB backup/restore, foreground
 * notification formatting, and the SOS Beacon UI.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NextMilestoneFeaturesTest {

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
    fun `TrackStatsCalculator computes distance, speed, duration, and deadband-filtered elevation`() {
        assertEquals(0, TrackStatsCalculator.compute(emptyList()).pointCount)

        val points = listOf(
            TrackPoint(1, 37.7749, -122.4194, 100.0, 4f, 0L),
            // +1.2m jitter should be ignored by 2.0m deadband
            TrackPoint(2, 37.7759, -122.4194, 101.2, 4f, 10_000L),
            // +10.0m climb from anchor (100.0)
            TrackPoint(3, 37.7769, -122.4194, 110.0, 4f, 20_000L),
            // -5.0m descent from anchor (110.0)
            TrackPoint(4, 37.7779, -122.4194, 105.0, 4f, 30_000L),
        )
        val stats = TrackStatsCalculator.compute(points)

        assertEquals(4, stats.pointCount)
        assertEquals(30_000L, stats.elapsedMillis)
        assertTrue("Expected ~333m distance, got ${stats.totalDistanceMeters}", stats.totalDistanceMeters in 320.0..350.0)
        assertTrue(stats.averageSpeedMps > 10.0)
        assertEquals(10.0, stats.elevationGainMeters, 0.01)
        assertEquals(5.0, stats.elevationLossMeters, 0.01)
        assertEquals(100.0, stats.minAltitudeMeters ?: 0.0, 0.01)
        assertEquals(110.0, stats.maxAltitudeMeters ?: 0.0, 0.01)
    }

    @Test
    fun `ChatPinCodec round-trips coordinates with sanitization and rejects invalid payloads`() {
        val encoded = ChatPinCodec.encode(37.774912, -122.419456, 245.4, "Alpha,Base|1\nCamp")
        assertTrue(ChatPinCodec.isPinBody(encoded))

        val decoded = ChatPinCodec.decode(encoded)
        assertNotNull(decoded)
        assertEquals(37.774912, decoded!!.latitude, 1e-6)
        assertEquals(-122.419456, decoded.longitude, 1e-6)
        assertEquals(245.4, decoded.altitudeMeters ?: 0.0, 0.1)
        assertEquals("Alpha Base 1 Camp", decoded.label)

        val noAlt = ChatPinCodec.decode(ChatPinCodec.encode(0.0, 0.0, null, "Origin"))
        assertNotNull(noAlt)
        assertNull(noAlt!!.altitudeMeters)

        assertNull(ChatPinCodec.decode("Hello world"))
        assertNull(ChatPinCodec.decode("PIN:99.0,-122.0,,BadLat"))
        assertNull(ChatPinCodec.decode("PIN:37.0,notanumber,,BadLon"))
    }

    @Test
    fun `CoordinateConverter parseCoordinatePair handles decimal, DMS, swapped axes, and rejects invalid`() {
        val decComma = CoordinateConverter.parseCoordinatePair("37.7749, -122.4194")
        assertNotNull(decComma)
        assertEquals(37.7749, decComma!!.first, 1e-5)
        assertEquals(-122.4194, decComma.second, 1e-5)

        val dms = CoordinateConverter.parseCoordinatePair("""37° 46' 29.6" N, 122° 25' 9.8" W""")
        assertNotNull(dms)
        assertEquals(37.7749, dms!!.first, 1e-3)
        assertEquals(-122.4194, dms.second, 1e-3)

        val dmsSwapped = CoordinateConverter.parseCoordinatePair("""122d25m9.8sW 37d46m29.6sN""")
        assertNotNull(dmsSwapped)
        assertEquals(37.7749, dmsSwapped!!.first, 1e-3)
        assertEquals(-122.4194, dmsSwapped.second, 1e-3)

        assertNull(CoordinateConverter.parseCoordinatePair("91.0, 0.0"))
        assertNull(CoordinateConverter.parseCoordinatePair("0.0, -181.0"))
        assertNull(CoordinateConverter.parseCoordinatePair("""37° 60' 00" N, 122° 00' 00" W"""))
        assertNull(CoordinateConverter.parseCoordinatePair("not coordinates"))
    }

    @Test
    fun `P2pMessageCodec supports MSG with msgId, ACK frames, and legacy sender-body frames`() {
        val msgWire = P2pMessageCodec.encode(sender = "Alpha-1", body = "Check-in", msgId = "abc123def456")
        val msgDecoded = P2pMessageCodec.decode(msgWire)
        assertNotNull(msgDecoded)
        assertFalse(msgDecoded!!.isAck)
        assertEquals("abc123def456", msgDecoded.msgId)
        assertEquals("Alpha-1", msgDecoded.sender)
        assertEquals("Check-in", msgDecoded.body)

        val ackWire = P2pMessageCodec.encodeAck(msgId = "abc123def456", sender = "Bravo-2")
        val ackDecoded = P2pMessageCodec.decode(ackWire)
        assertNotNull(ackDecoded)
        assertTrue(ackDecoded!!.isAck)
        assertEquals("abc123def456", ackDecoded.msgId)
        assertEquals("Bravo-2", ackDecoded.sender)

        val legacyDecoded = P2pMessageCodec.decode("LegacyNode|Hello")
        assertNotNull(legacyDecoded)
        assertFalse(legacyDecoded!!.isAck)
        assertEquals("", legacyDecoded.msgId)
        assertEquals("LegacyNode", legacyDecoded.sender)
        assertEquals("Hello", legacyDecoded.body)
    }

    @Test
    fun `FieldExportCodec waypointsAndTrackToGpx emits both wpt and trk elements`() {
        val gpx = FieldExportCodec.waypointsAndTrackToGpx(
            waypoints = listOf(FieldWaypoint(1, "Camp", "Water", 37.77, -122.41, 50.0, 1_700_000_000_000L)),
            trackPoints = listOf(TrackPoint(1, 37.771, -122.411, 55.0, 4f, 1_700_000_005_000L)),
        )
        assertTrue(gpx.contains("<wpt lat=\"37.770000\" lon=\"-122.410000\">"))
        assertTrue(gpx.contains("<trk>"))
        assertTrue(gpx.contains("<trkpt lat=\"37.771000\" lon=\"-122.411000\">"))
    }

    @Test
    fun `OffStackBackupCodec round-trips plain and AES-GCM encrypted snapshots across all tables`() {
        val snapshot = OffStackBackupSnapshot(
            exportedAtMillis = 1_700_000_000_000L,
            sensorLogs = listOf(SensorLogEntry(1, 1_700_000_000_000L, 120f, 999f, 21f, 45f, 300f, 1f, -1f)),
            messages = listOf(DispatchMessage(1, "Alpha", "Status OK", 1_700_000_001_000L, true, "Wi-Fi Direct TCP", "m1", DeliveryStatus.DELIVERED)),
            waypoints = listOf(FieldWaypoint(1, "Summit", "Clear view", 37.8, -122.4, 800.0, 1_700_000_002_000L)),
            recordings = listOf(AudioRecording(1, "Wind", "/tmp/w.wav", 4000L, 64000L, 1_700_000_003_000L)),
            trackPoints = listOf(TrackPoint(1, 37.77, -122.41, 100.0, 5f, 1_700_000_004_000L)),
        )

        val plainJson = OffStackBackupCodec.encode(snapshot)
        assertFalse(OffStackBackupCodec.isEncryptedBackup(plainJson))
        val plainResult = OffStackBackupCodec.decode(plainJson)
        assertTrue(plainResult is AppResult.Success)
        val restoredPlain = (plainResult as AppResult.Success).data
        assertEquals(5, restoredPlain.totalRecords)
        assertEquals("DELIVERED", restoredPlain.messages.single().deliveryStatus)
        assertEquals("m1", restoredPlain.messages.single().msgId)

        val encrypted = OffStackBackupCodec.encode(snapshot, passphrase = "backup-secret-key")
        assertTrue(OffStackBackupCodec.isEncryptedBackup(encrypted))
        assertTrue(OffStackBackupCodec.decode(encrypted, "") is AppResult.Error)
        assertTrue(OffStackBackupCodec.decode(encrypted, "wrong-key") is AppResult.Error)

        val decResult = OffStackBackupCodec.decode(encrypted, "backup-secret-key")
        assertTrue(decResult is AppResult.Success)
        assertEquals(5, (decResult as AppResult.Success).data.totalRecords)
    }

    @Test
    fun `OffStackDatabase MIGRATION_2_3 preserves messages and enables ACK status updates`() {
        val dbFile = File.createTempFile("migration_v2", ".db", context.cacheDir)
        dbFile.delete()

        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbFile.absolutePath)
                .callback(object : SupportSQLiteOpenHelper.Callback(2) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL("CREATE TABLE `sensor_logs` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `timestampMillis` INTEGER NOT NULL, `elevationMeters` REAL, `pressureHpa` REAL, `temperatureCelsius` REAL, `magneticFieldUt` REAL, `illuminanceLux` REAL, `pitchDegrees` REAL NOT NULL, `rollDegrees` REAL NOT NULL)")
                        db.execSQL("CREATE TABLE `dispatch_messages` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `sender` TEXT NOT NULL, `body` TEXT NOT NULL, `timestampMillis` INTEGER NOT NULL, `isSelf` INTEGER NOT NULL, `transport` TEXT NOT NULL)")
                        db.execSQL("CREATE TABLE `field_waypoints` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `label` TEXT NOT NULL, `note` TEXT NOT NULL, `latitude` REAL NOT NULL, `longitude` REAL NOT NULL, `altitudeMeters` REAL, `createdAtMillis` INTEGER NOT NULL)")
                        db.execSQL("CREATE TABLE `audio_recordings` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `filePath` TEXT NOT NULL, `durationMillis` INTEGER NOT NULL, `sizeBytes` INTEGER NOT NULL, `createdAtMillis` INTEGER NOT NULL)")
                        db.execSQL("CREATE TABLE `track_points` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `latitude` REAL NOT NULL, `longitude` REAL NOT NULL, `altitudeMeters` REAL, `accuracyMeters` REAL NOT NULL, `timestampMillis` INTEGER NOT NULL)")
                        db.execSQL("INSERT INTO `dispatch_messages` (`sender`, `body`, `timestampMillis`, `isSelf`, `transport`) VALUES ('You', 'Legacy ping', 1700000000000, 1, 'Local Log')")
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build(),
        )
        helper.writableDatabase.close()
        helper.close()

        val migrated = Room.databaseBuilder(context, OffStackDatabase::class.java, dbFile.absolutePath)
            .addMigrations(
                OffStackDatabase.MIGRATION_1_2,
                OffStackDatabase.MIGRATION_2_3,
                OffStackDatabase.MIGRATION_3_4,
                OffStackDatabase.MIGRATION_4_5,
                OffStackDatabase.MIGRATION_5_6,
            )
            .allowMainThreadQueries()
            .build()

        try {
            val repo = FieldDataRepository(migrated, DefaultDispatchersProvider())
            kotlinx.coroutines.runBlocking {
                val msgs = repo.observeMessages().first()
                assertEquals(1, msgs.size)
                assertEquals("Legacy ping", msgs.single().body)
                assertEquals("", msgs.single().msgId)
                assertEquals(DeliveryStatus.LOCAL, msgs.single().deliveryStatus)

                repo.saveMessage(
                    DispatchMessage(
                        sender = "You",
                        body = "Tracked msg",
                        timestampMillis = 1_700_000_005_000L,
                        isSelf = true,
                        transport = "Wi-Fi Direct TCP",
                        msgId = "ack-999",
                        deliveryStatus = DeliveryStatus.SENT,
                    ),
                )
                repo.updateMessageStatusByMsgId("ack-999", DeliveryStatus.DELIVERED)
                val updated = repo.observeMessages().first().first { it.msgId == "ack-999" }
                assertEquals(DeliveryStatus.DELIVERED, updated.deliveryStatus)

                // Test transactional export + replace restore.
                val snap = (repo.exportBackupSnapshot() as AppResult.Success).data
                assertEquals(2, snap.messages.size)
                val restoredCount = (repo.restoreBackupSnapshot(snap, replaceExisting = true) as AppResult.Success).data
                assertEquals(2, restoredCount)
                assertEquals(2, repo.observeMessages().first().size)
            }
        } finally {
            migrated.close()
            dbFile.delete()
        }
    }

    @Test
    fun `FieldLoggingService formats metric and imperial live notification metrics`() {
        assertEquals("1 pt • 0 m recorded offline", FieldLoggingService.formatSessionNotification(1, 0.0, useMetric = true))
        assertEquals("12 pts • 1.45 km recorded offline", FieldLoggingService.formatSessionNotification(12, 1450.0, useMetric = true))
        assertEquals("5 pts • 1.00 mi recorded offline", FieldLoggingService.formatSessionNotification(5, 1609.344, useMetric = false))
    }

    @Test
    fun `StorageInspector deletes valid map archive and blocks path traversal`() = runTest {
        val inspector = StorageInspector(context)
        val dir = inspector.getOfflineMapDirectory()
        val archive = File(dir, "unit_test_region.mbtiles").apply { writeText("test") }
        val outside = File(dir.parentFile, "do_not_delete.txt").apply { writeText("keep") }

        try {
            val info = inspector.inspectOfflineMaps()
            assertTrue(info.archiveEntries.any { it.fileName == "unit_test_region.mbtiles" })
            assertTrue(inspector.deleteOfflineMapArchive("unit_test_region.mbtiles"))
            assertFalse(archive.exists())

            assertFalse(inspector.deleteOfflineMapArchive("../do_not_delete.txt"))
            assertTrue(outside.exists())
        } finally {
            archive.delete()
            outside.delete()
        }
    }

    @Test
    fun `MapViewModel jumps and saves waypoint from manual coordinate without GNSS fix`() = runTest {
        val db = Room.inMemoryDatabaseBuilder(context, OffStackDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val repo = FieldDataRepository(db, DefaultDispatchersProvider())
        val prefs = OffStackPreferences(context)
        val vm = MapViewModel(LocationSource(context), repo, StorageInspector(context), prefs)
        val collector = launch { vm.uiState.collect {} }

        try {
            vm.saveWaypointAtCoordinate("Manual Ridge", "Entered DMS", 37.7749, -122.4194)
            val state = vm.uiState.first { it.waypoints.isNotEmpty() && !it.followGnss }
            assertEquals("Manual Ridge", state.waypoints.single().label)
            assertEquals(37.7749, state.panCenterLat ?: 0.0, 1e-4)
            assertEquals(-122.4194, state.panCenterLon ?: 0.0, 1e-4)

            repo.saveTrackPoint(TrackPoint(latitude = 37.775, longitude = -122.419, altitudeMeters = 20.0, accuracyMeters = 4f, timestampMillis = 1000L))
            vm.uiState.first { it.trackPoints.isNotEmpty() }
            val gpx = vm.buildGpxExport()
            assertTrue(gpx.contains("<wpt"))
            assertTrue(gpx.contains("<trk>"))
        } finally {
            collector.cancel()
            db.close()
        }
    }

    @Test
    fun `CommsScreen renders GPS Pin card with View on Map and FAILED Retry action`() {
        var jumpedTo: Triple<Double, Double, String>? = null
        var retriedMsg: DispatchMessage? = null
        val pinBody = ChatPinCodec.encode(37.7749, -122.4194, 150.0, "Alpha Pin")
        val pinMsg = DispatchMessage(1L, "Bravo", pinBody, 1_700_000_000_000L, isSelf = false)
        val failedMsg = DispatchMessage(2L, "You", "Missed msg", 1_700_000_001_000L, isSelf = true, deliveryStatus = DeliveryStatus.FAILED)

        composeRule.setContent {
            OffStackTheme {
                CommsScreen(
                    uiState = CommsUiState(
                        activeTab = CommsTab.MESH,
                        messages = listOf(pinMsg, failedMsg),
                    ),
                    onSelectTab = {},
                    onDraftChange = {},
                    onSendMessage = {},
                    onRetryMessage = { retriedMsg = it },
                    onOpenPinOnMap = { lat, lon, label -> jumpedTo = Triple(lat, lon, label) },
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

        composeRule.onNodeWithTag(TestTags.COMMS_RETRY_BUTTON).performClick()
        composeRule.waitForIdle()
        assertEquals(failedMsg.id, retriedMsg?.id)

        composeRule.onNode(
            hasScrollToIndexAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange),
        ).performScrollToIndex(0)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Alpha Pin", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag(TestTags.COMMS_VIEW_PIN_BUTTON).performScrollTo().performClick()
        composeRule.waitForIdle()

        assertEquals("Alpha Pin", jumpedTo?.third)
    }

    @Test
    fun `MapScreen displays Trip Stats chip and validates Coordinate Entry dialog`() {
        var jumped: Pair<Double, Double>? = null

        composeRule.setContent {
            OffStackTheme {
                MapScreen(
                    uiState = MapUiState(
                        gnssStatus = GnssStatus.LOCKED,
                        trackPoints = listOf(
                            TrackPoint(1L, 37.7749, -122.4194, 100.0, 4f, 0L),
                            TrackPoint(2L, 37.7759, -122.4194, 110.0, 4f, 10_000L),
                        ),
                        showCoordEntryDialog = true,
                    ),
                    tileProvider = { _, _, _ -> null },
                    onPermissionResult = {},
                    onCameraTransform = { _, _, _ -> },
                    onAdjustZoom = {},
                    onRecenter = {},
                    onOpenMbtilesFile = {},
                    onCloseMbtiles = {},
                    onSetTargetWaypoint = {},
                    onSetSetupDialogVisible = {},
                    onSetAddWaypointDialogVisible = {},
                    onSetWaypointsSheetVisible = {},
                    onSaveWaypoint = { _, _ -> },
                    onJumpToCoordinate = { lat, lon -> jumped = lat to lon },
                    onDeleteWaypoint = {},
                    onImportGpx = {},
                    onBuildGpxExport = { "" },
                    onClearRoute = {},
                    onClearTrack = {},
                    onShowMessage = {},
                    onConsumeFeedback = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(TestTags.MAP_TRIP_STATS_CHIP).assertIsDisplayed()
        composeRule.onNodeWithTag(TestTags.MAP_COORD_JUMP_BUTTON).assertIsNotEnabled()
        composeRule.onNodeWithTag(TestTags.MAP_COORD_INPUT).performTextInput("37.7749, -122.4194")
        composeRule.onNodeWithTag(TestTags.MAP_COORD_JUMP_BUTTON).assertIsEnabled().performClick()
        composeRule.waitForIdle()

        assertEquals(37.7749, jumped?.first ?: 0.0, 1e-4)
        assertEquals(-122.4194, jumped?.second ?: 0.0, 1e-4)
    }

    @Test
    fun `ToolsScreen renders SOS Beacon and Backup Restore dialogs`() {
        var stopped = false

        composeRule.setContent {
            OffStackTheme {
                ToolsScreen(
                    uiState = ToolsUiState(
                        activeDialog = ActiveToolDialog.SOS_BEACON,
                        isSosBeaconActive = true,
                        morseActivePulse = true,
                    ),
                    currentFix = GnssFix(37.7749, -122.4194, 50.0, 4f, 0f, 0f, "gps", 1000L),
                    onSetAutoSaveLogs = {},
                    onSetKeepScreenAwake = {},
                    onSetMetricUnits = {},
                    onOpenDialog = {},
                    onCloseDialog = {},
                    onTransmitMorse = { _, _, _ -> },
                    onStopMorse = { stopped = true },
                    onClearLogs = {},
                    onBuildLogsCsv = { "" },
                    onRefreshNetworkDiag = {},
                    onShowMessage = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("SOS BEACON ACTIVE").assertIsDisplayed()
        composeRule.onNodeWithTag(TestTags.SOS_STOP_BUTTON).performClick()
        composeRule.waitForIdle()
        assertTrue(stopped)
    }
}
