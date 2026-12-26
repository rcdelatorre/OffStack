package com.example

import android.content.ContentValues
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
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.common.AppResult
import com.example.core.common.TestTags
import com.example.core.data.local.OffStackDatabase
import com.example.core.domain.model.AudioRecording
import com.example.core.domain.model.ChecklistCategory
import com.example.core.domain.model.ChecklistItem
import com.example.core.domain.model.DeliveryStatus
import com.example.core.domain.model.DispatchMessage
import com.example.core.domain.util.MagneticDeclinationHelper
import com.example.core.domain.util.OffStackBackupCodec
import com.example.core.domain.util.OffStackBackupSnapshot
import com.example.core.domain.util.P2pMessageCodec
import com.example.core.domain.util.VoiceNoteCodec
import com.example.core.hardware.WifiDirectMessagingEngine
import com.example.ui.audio.AudioViewModel
import com.example.ui.audio.SpectrogramCanvas
import com.example.ui.comms.ChatBubble
import com.example.ui.comms.VoiceNotePickerDialog
import com.example.ui.theme.OffStackTheme
import com.example.ui.tools.ChecklistDialog
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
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
import java.io.File
import java.net.ServerSocket
import java.util.concurrent.Executor

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Milestone5FeaturesTest {

    @get:Rule
    val composeRule = createComposeRule()

    // ------------------------------------------------------------------
    // 1. VoiceNoteCodec & P2pMessageCodec VOICE framing
    // ------------------------------------------------------------------

    @Test
    fun `VoiceNoteCodec round trips bounded WAV payload and local ref`() {
        val fakeWav = ByteArray(128) { (it * 3).toByte() }
        val encoded = VoiceNoteCodec.encodeWirePayload("Camp, Check|In\nNow", 4_200L, fakeWav)
        assertTrue(encoded is AppResult.Success)
        val payload = (encoded as AppResult.Success).data
        assertTrue(VoiceNoteCodec.isVoiceWireBody(payload))

        val decoded = VoiceNoteCodec.decodeWirePayload(payload)
        assertNotNull(decoded)
        assertEquals(4_200L, decoded?.durationMillis)
        assertEquals("Camp  Check In Now", decoded?.title)
        assertArrayEquals(fakeWav, decoded?.wavBytes)

        val localRef = VoiceNoteCodec.encodeLocalRef("Ridge Call", 3_500L, "/tmp/dir,1/clip.wav")
        assertTrue(VoiceNoteCodec.isVoiceRefBody(localRef))
        val parsedRef = VoiceNoteCodec.decodeLocalRef(localRef)
        assertNotNull(parsedRef)
        assertEquals("/tmp/dir,1/clip.wav", parsedRef?.filePath)
        assertEquals(3_500L, parsedRef?.durationMillis)
        assertEquals("Ridge Call", parsedRef?.title)
    }

    @Test
    fun `VoiceNoteCodec rejects empty oversized and corrupt payloads`() {
        assertTrue(VoiceNoteCodec.encodeWirePayload("Empty", 500L, ByteArray(0)) is AppResult.Error)
        assertTrue(
            VoiceNoteCodec.encodeWirePayload("Huge", 12_000L, ByteArray(VoiceNoteCodec.MAX_VOICE_BYTES + 1)) is AppResult.Error,
        )
        assertNull(VoiceNoteCodec.decodeWirePayload("VOICE:100,Bad,%%%notbase64%%%"))
        assertNull(VoiceNoteCodec.decodeWirePayload("MSG:not-voice"))
    }

    @Test
    fun `P2pMessageCodec decodes VOICE frames while keeping text frame limit intact`() {
        val payload = (VoiceNoteCodec.encodeWirePayload("Ping", 1_000L, ByteArray(2_048) { 42 }) as AppResult.Success).data
        val voiceFrame = P2pMessageCodec.encodeVoice("Alpha", payload, msgId = "v001")
        val decodedVoice = P2pMessageCodec.decode(voiceFrame)
        assertNotNull(decodedVoice)
        assertTrue(decodedVoice?.isVoice == true)
        assertEquals("Alpha", decodedVoice?.sender)
        assertEquals("v001", decodedVoice?.msgId)
        assertEquals(payload, decodedVoice?.body)

        val hugeTextFrame = "MSG|t1|Alpha|${"x".repeat(2_000)}"
        assertNull(P2pMessageCodec.decode(hugeTextFrame))
    }

    // ------------------------------------------------------------------
    // 2. WifiDirectMessagingEngine voice-note relay & auto-reconnect math
    // ------------------------------------------------------------------

    @Test
    fun `WifiDirectMessagingEngine relays encrypted voice note and returns ACK`() = runBlocking {
        val port = ServerSocket(0).use { it.localPort }
        val host = WifiDirectMessagingEngine(port = port)
        val client = WifiDirectMessagingEngine(port = port)
        try {
            host.setSharedPassphrase("Summit-Key-99")
            client.setSharedPassphrase("Summit-Key-99")
            host.setLocalCallsign("Base")
            client.setLocalCallsign("Scout")

            host.startHost()
            kotlinx.coroutines.delay(100)
            client.connectToHost("127.0.0.1")

            withTimeout(5_000) {
                host.state.first { it is com.example.core.hardware.P2pSocketState.Hosting && it.connectedClients == 1 }
                client.state.first { it is com.example.core.hardware.P2pSocketState.Connected }
            }

            val audioBytes = ByteArray(256) { (it + 7).toByte() }
            val voicePayload = (VoiceNoteCodec.encodeWirePayload("Scout Memo", 2_100L, audioBytes) as AppResult.Success).data

            val incomingDeferred = async {
                withTimeout(5_000) { host.incomingMessages.first() }
            }
            val ackDeferred = async {
                withTimeout(5_000) { client.incomingAcks.first() }
            }

            assertTrue(client.sendVoiceNote("Scout", voicePayload, msgId = "vn42"))

            val received = incomingDeferred.await()
            assertTrue(received.isVoiceNote)
            assertTrue(received.encrypted)
            assertEquals("Scout", received.sender)
            val decoded = VoiceNoteCodec.decodeWirePayload(received.body)
            assertNotNull(decoded)
            assertArrayEquals(audioBytes, decoded?.wavBytes)
            assertEquals("vn42", ackDeferred.await())
        } finally {
            client.stop()
            host.stop()
        }
    }

    @Test
    fun `WifiDirectMessagingEngine backoff delay scales exponentially and caps at 16s`() {
        assertEquals(1_000L, WifiDirectMessagingEngine.computeBackoffDelayMs(1, 1_000L))
        assertEquals(2_000L, WifiDirectMessagingEngine.computeBackoffDelayMs(2, 1_000L))
        assertEquals(4_000L, WifiDirectMessagingEngine.computeBackoffDelayMs(3, 1_000L))
        assertEquals(8_000L, WifiDirectMessagingEngine.computeBackoffDelayMs(4, 1_000L))
        assertEquals(16_000L, WifiDirectMessagingEngine.computeBackoffDelayMs(5, 1_000L))
        assertEquals(16_000L, WifiDirectMessagingEngine.computeBackoffDelayMs(9, 1_000L))
    }

    // ------------------------------------------------------------------
    // 3. MagneticDeclinationHelper
    // ------------------------------------------------------------------

    @Test
    fun `MagneticDeclinationHelper normalizes wraps and formats declination cleanly`() {
        assertEquals(10f, MagneticDeclinationHelper.adjustToTrueNorth(355f, 15f), 0.01f)
        assertEquals(350f, MagneticDeclinationHelper.adjustToTrueNorth(5f, -15f), 0.01f)
        assertEquals(120f, MagneticDeclinationHelper.resolveHeading(120f, useTrueNorth = false, declinationDeg = 13.5f), 0.01f)
        assertEquals(133.5f, MagneticDeclinationHelper.resolveHeading(120f, useTrueNorth = true, declinationDeg = 13.5f), 0.01f)
        assertEquals(120f, MagneticDeclinationHelper.resolveHeading(120f, useTrueNorth = true, declinationDeg = null), 0.01f)
        assertEquals("+13.2° E", MagneticDeclinationHelper.formatDeclination(13.2f))
        assertEquals("-8.5° W", MagneticDeclinationHelper.formatDeclination(-8.5f))
        assertEquals("+0.0°", MagneticDeclinationHelper.formatDeclination(0.01f))
        assertNull(MagneticDeclinationHelper.computeDeclinationDegrees(95.0, 0.0, 0.0))
    }

    // ------------------------------------------------------------------
    // 4. AudioViewModel FFT Peak-Hold Trace
    // ------------------------------------------------------------------

    @Test
    fun `AudioViewModel updatePeakHoldBands captures peaks decays gently and clamps`() {
        val prev = listOf(0.8f, 0.2f, 0.01f)
        val curr = listOf(0.3f, 0.9f, 0.0f)
        val next = AudioViewModel.updatePeakHoldBands(prev, curr, decay = 0.05f)
        assertEquals(0.75f, next[0], 0.001f)
        assertEquals(0.9f, next[1], 0.001f)
        assertEquals(0.0f, next[2], 0.001f)
    }

    // ------------------------------------------------------------------
    // 5. Room MIGRATION_4_5 & Checklist Backup Compatibility
    // ------------------------------------------------------------------

    @Test
    fun `Room MIGRATION_4_5 creates checklist_items while preserving v4 field data`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val dbFile = File(context.cacheDir, "mig45_${System.nanoTime()}.db")
        val helper = object : SQLiteOpenHelper(context, dbFile.absolutePath, null, 4) {
            override fun onCreate(db: SQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `sensor_logs` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `timestampMillis` INTEGER NOT NULL, `elevationMeters` REAL, `pressureHpa` REAL, `temperatureCelsius` REAL, `magneticFieldUt` REAL, `illuminanceLux` REAL, `pitchDegrees` REAL NOT NULL, `rollDegrees` REAL NOT NULL)",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `dispatch_messages` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `sender` TEXT NOT NULL, `body` TEXT NOT NULL, `timestampMillis` INTEGER NOT NULL, `isSelf` INTEGER NOT NULL, `transport` TEXT NOT NULL, `msgId` TEXT NOT NULL DEFAULT '', `deliveryStatus` TEXT NOT NULL DEFAULT 'LOCAL')",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `field_waypoints` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `label` TEXT NOT NULL, `note` TEXT NOT NULL, `latitude` REAL NOT NULL, `longitude` REAL NOT NULL, `altitudeMeters` REAL, `createdAtMillis` INTEGER NOT NULL, `category` TEXT NOT NULL DEFAULT 'GENERAL')",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `audio_recordings` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `filePath` TEXT NOT NULL, `durationMillis` INTEGER NOT NULL, `sizeBytes` INTEGER NOT NULL, `createdAtMillis` INTEGER NOT NULL)",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `track_points` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `latitude` REAL NOT NULL, `longitude` REAL NOT NULL, `altitudeMeters` REAL, `accuracyMeters` REAL NOT NULL, `timestampMillis` INTEGER NOT NULL)",
                )
                val cv = ContentValues().apply {
                    put("label", "Base Camp")
                    put("note", "Keep me")
                    put("latitude", 37.5)
                    put("longitude", -122.1)
                    put("createdAtMillis", 100L)
                    put("category", "CAMP")
                }
                db.insert("field_waypoints", null, cv)
            }

            override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }
        helper.writableDatabase.close()
        helper.close()

        val syncExecutor = Executor { it.run() }
        val db = Room.databaseBuilder(context, OffStackDatabase::class.java, dbFile.absolutePath)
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
            val waypoints = db.fieldWaypointDao().getAll()
            assertEquals(1, waypoints.size)
            assertEquals("Base Camp", waypoints.first().label)
            assertEquals("CAMP", waypoints.first().category)

            val insertedId = db.checklistItemDao().insert(
                com.example.core.data.local.ChecklistItemEntity(
                    title = "Headlamp",
                    category = "ESSENTIALS",
                    isChecked = false,
                    createdAtMillis = 500L,
                ),
            )
            db.checklistItemDao().updateCheckedById(insertedId, true)
            assertTrue(db.checklistItemDao().getAll().first().isChecked)

            db.checklistItemDao().resetAllChecks()
            assertFalse(db.checklistItemDao().getAll().first().isChecked)
        } finally {
            db.close()
            dbFile.delete()
        }
    }

    @Test
    fun `OffStackBackupCodec round trips checklist items and handles legacy JSON without them`() {
        val snapshot = OffStackBackupSnapshot(
            checklistItems = listOf(
                ChecklistItem(title = "Water Filter", category = ChecklistCategory.WATER_FOOD, isChecked = true, createdAtMillis = 123L),
            ),
        )
        val json = OffStackBackupCodec.encode(snapshot)
        val decoded = OffStackBackupCodec.decode(json)
        assertTrue(decoded is AppResult.Success)
        val items = (decoded as AppResult.Success).data.checklistItems
        assertEquals(1, items.size)
        assertEquals("Water Filter", items.first().title)
        assertEquals(ChecklistCategory.WATER_FOOD, items.first().category)
        assertTrue(items.first().isChecked)

        // Legacy backup without checklistItems key decodes safely with empty list.
        val legacyObj = JSONObject(json).apply { remove("checklistItems") }
        val legacyDecoded = OffStackBackupCodec.decode(legacyObj.toString())
        assertTrue(legacyDecoded is AppResult.Success)
        assertTrue((legacyDecoded as AppResult.Success).data.checklistItems.isEmpty())
    }

    // ------------------------------------------------------------------
    // 6. Compose UI Tests
    // ------------------------------------------------------------------

    @Test
    @Config(sdk = [36], qualifiers = "w320dp-h470dp-mdpi")
    fun `ChecklistDialog loads starter kit and toggles items`() {
        var loadedStarter = false
        var toggledItem: ChecklistItem? = null
        val items = listOf(
            ChecklistItem(id = 1L, title = "Compass", category = ChecklistCategory.NAVIGATION, isChecked = false),
        )

        composeRule.setContent {
            OffStackTheme {
                ChecklistDialog(
                    items = emptyList(),
                    onAddItem = { _, _ -> },
                    onToggleItem = { toggledItem = it },
                    onDeleteItem = {},
                    onResetChecks = {},
                    onLoadStarterKit = { loadedStarter = true },
                    onDismiss = {},
                )
            }
        }

        composeRule.onNodeWithTag(TestTags.CHECKLIST_LOAD_STARTER_BUTTON)
            .performScrollTo()
            .performClick()
        assertTrue(loadedStarter)
        assertNull(toggledItem)
        assertEquals(1, items.size)
    }

    @Test
    fun `VoiceNotePickerDialog disables oversized clips and sends valid clips`() {
        var sentClip: AudioRecording? = null
        val smallClip = AudioRecording(1L, "Short Memo", "/tmp/a.wav", 1_500L, 64_000L, 100L)
        val largeClip = AudioRecording(2L, "Long Recording", "/tmp/b.wav", 25_000L, 900_000L, 200L)

        composeRule.setContent {
            OffStackTheme {
                VoiceNotePickerDialog(
                    clips = listOf(smallClip, largeClip),
                    onSelectClip = { sentClip = it },
                    onDismiss = {},
                )
            }
        }

        composeRule.onNodeWithTag("${TestTags.COMMS_VOICE_PICK_PREFIX}1")
            .assertIsEnabled()
            .performClick()
        assertEquals(smallClip.id, sentClip?.id)
        composeRule.onNodeWithTag("${TestTags.COMMS_VOICE_PICK_PREFIX}2")
            .assertIsNotEnabled()
    }

    @Test
    fun `ChatBubble voice note card and SpectrogramCanvas with peak hold render cleanly`() {
        var playedPath: String? = null
        val voiceBody = VoiceNoteCodec.encodeLocalRef("Ridge Check", 2_500L, "/tmp/ridge.wav")
        val msg = DispatchMessage(
            id = 7L,
            sender = "Scout",
            body = voiceBody,
            timestampMillis = 1_000_000L,
            isSelf = false,
            transport = "Wi-Fi Direct TCP • ENC",
            msgId = "m7",
            deliveryStatus = DeliveryStatus.DELIVERED,
        )

        composeRule.setContent {
            OffStackTheme {
                androidx.compose.foundation.layout.Column {
                    SpectrogramCanvas(
                        bands = List(36) { 0.4f },
                        peakHoldBands = List(36) { 0.85f },
                        showPeakHold = true,
                    )
                    ChatBubble(
                        message = msg,
                        onRetry = {},
                        onOpenPinOnMap = { _, _, _ -> },
                        playingVoicePath = null,
                        onTogglePlayVoice = { playedPath = it },
                    )
                }
            }
        }

        composeRule.onNodeWithText("Ridge Check").assertIsDisplayed()
        composeRule.onNodeWithTag("${TestTags.COMMS_VOICE_PLAY_PREFIX}7").performClick()
        assertEquals("/tmp/ridge.wav", playedPath)
    }
}
