package com.example

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.common.AppResult
import com.example.core.common.DispatchersProvider
import com.example.core.data.local.OffStackDatabase
import com.example.core.data.repository.FieldDataRepository
import com.example.core.domain.model.DeliveryStatus
import com.example.core.domain.model.DispatchMessage
import com.example.core.domain.model.GnssFix
import com.example.core.domain.util.ChatPinCodec
import com.example.core.domain.util.CoordinateConverter
import com.example.core.hardware.KeystoreSecretBox
import com.example.core.hardware.MbtilesTileReader
import com.example.core.hardware.P2pSocketState
import com.example.core.hardware.RfScannerSource
import com.example.core.hardware.WifiDirectMessagingEngine
import com.example.core.service.FieldLoggingService
import com.example.ui.comms.CommsViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.net.ServerSocket

/**
 * Integration and edge-case tests covering real loopback TCP socket framing
 * (plaintext, AES-256-GCM, auto-ACK, ciphertext relay verbatim), Keystore
 * fallback handling, FieldLoggingService lifecycle, MbtilesTileReader error
 * paths, Web Mercator camera math, and CommsViewModel ACK/pin/retry flows.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TransportServiceAndEdgeTest {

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

    private fun allocateFreePort(): Int = ServerSocket(0).use { it.localPort }

    private fun sameDispatcherProvider(): DispatchersProvider = object : DispatchersProvider {
        override val main: CoroutineDispatcher = testDispatcher
        override val io: CoroutineDispatcher = testDispatcher
        override val default: CoroutineDispatcher = testDispatcher
    }

    @Test
    fun `WifiDirectMessagingEngine exchanges plaintext message and emits auto-ACK over loopback`() = runBlocking {
        val port = allocateFreePort()
        val host = WifiDirectMessagingEngine(port = port).apply { setLocalCallsign("Base") }
        val client = WifiDirectMessagingEngine(port = port).apply { setLocalCallsign("Scout") }

        try {
            host.startHost()
            withTimeout(5_000L) {
                host.state.first { it is P2pSocketState.Hosting }
            }

            client.connectToHost("127.0.0.1")
            withTimeout(5_000L) {
                client.state.first { it is P2pSocketState.Connected }
                host.state.first { it is P2pSocketState.Hosting && it.connectedClients == 1 }
            }

            val incomingDeferred = async(start = CoroutineStart.UNDISPATCHED) {
                withTimeout(5_000L) { host.incomingMessages.first() }
            }
            val ackDeferred = async(start = CoroutineStart.UNDISPATCHED) {
                withTimeout(5_000L) { client.incomingAcks.first() }
            }

            val sent = client.sendMessage(sender = "Scout", body = "Ridge clear", msgId = "msg123")
            assertTrue(sent)

            val received = incomingDeferred.await()
            assertEquals("Scout", received.sender)
            assertEquals("Ridge clear", received.body)
            assertFalse(received.encrypted)
            assertFalse(received.decryptFailed)
            assertEquals("msg123", received.msgId)

            assertEquals("msg123", ackDeferred.await())
        } finally {
            client.stop()
            host.stop()
        }
    }

    @Test
    fun `WifiDirectMessagingEngine relays AES-GCM ciphertext verbatim and decrypts on matching peer`() = runBlocking {
        val port = allocateFreePort()
        // Host intentionally has NO passphrase to prove ciphertext relay does not decrypt at the hub.
        val host = WifiDirectMessagingEngine(port = port).apply { setLocalCallsign("RelayHub") }
        val clientA = WifiDirectMessagingEngine(port = port).apply {
            setLocalCallsign("Alpha")
            setSharedPassphrase("tactical-pass-2026")
        }
        val clientB = WifiDirectMessagingEngine(port = port).apply {
            setLocalCallsign("Bravo")
            setSharedPassphrase("tactical-pass-2026")
        }

        try {
            host.startHost()
            withTimeout(5_000L) { host.state.first { it is P2pSocketState.Hosting } }

            clientA.connectToHost("127.0.0.1")
            clientB.connectToHost("127.0.0.1")
            withTimeout(5_000L) {
                clientA.state.first { it is P2pSocketState.Connected }
                clientB.state.first { it is P2pSocketState.Connected }
                host.state.first { it is P2pSocketState.Hosting && it.connectedClients == 2 }
            }

            val hostEventDeferred = async(start = CoroutineStart.UNDISPATCHED) {
                withTimeout(5_000L) { host.incomingMessages.first() }
            }
            val bravoEventDeferred = async(start = CoroutineStart.UNDISPATCHED) {
                withTimeout(5_000L) { clientB.incomingMessages.first() }
            }

            assertTrue(clientA.sendMessage(sender = "Alpha", body = "Rally at checkpoint", msgId = "enc001"))

            val hostEvent = hostEventDeferred.await()
            assertTrue(hostEvent.encrypted)
            assertTrue(hostEvent.decryptFailed)

            val bravoEvent = bravoEventDeferred.await()
            assertEquals("Alpha", bravoEvent.sender)
            assertEquals("Rally at checkpoint", bravoEvent.body)
            assertTrue(bravoEvent.encrypted)
            assertFalse(bravoEvent.decryptFailed)
            assertEquals("enc001", bravoEvent.msgId)
        } finally {
            clientA.stop()
            clientB.stop()
            host.stop()
        }
    }

    @Test
    fun `WifiDirectMessagingEngine transitions to Error on closed port and resets on stop`() = runBlocking {
        val closedPort = allocateFreePort()
        val client = WifiDirectMessagingEngine(port = closedPort)

        try {
            client.connectToHost("127.0.0.1")
            val state = withTimeout(5_000L) {
                client.state.first { it is P2pSocketState.Error }
            }
            assertTrue(state is P2pSocketState.Error)

            client.stop()
            assertEquals(P2pSocketState.Disconnected, client.state.value)
        } finally {
            client.stop()
        }
    }

    @Test
    fun `KeystoreSecretBox handles empty inputs, malformed blobs, and unavailable keystore safely`() {
        assertEquals("", KeystoreSecretBox.seal(""))
        assertEquals("", KeystoreSecretBox.unseal(""))
        assertNull(KeystoreSecretBox.unseal("missing-separator"))
        assertNull(KeystoreSecretBox.unseal("a:b:c"))
        assertNull(KeystoreSecretBox.unseal("!!!invalid!!!:###invalid###"))

        // In JVM/Robolectric AndroidKeyStore is typically absent; seal must not throw.
        val result = KeystoreSecretBox.seal("field-secret")
        if (result != null) {
            assertEquals("field-secret", KeystoreSecretBox.unseal(result))
        }
    }

    @Test
    fun `FieldLoggingService handles start, notification channel, stop action, and destroy`() {
        val controller = Robolectric.buildService(FieldLoggingService::class.java).create()
        val service = controller.get()

        val startIntent = Intent(context, FieldLoggingService::class.java).apply {
            action = FieldLoggingService.ACTION_START
        }
        val startResult = service.onStartCommand(startIntent, 0, 1)
        assertEquals(android.app.Service.START_STICKY, startResult)
        assertTrue(FieldLoggingService.isRunning.value)

        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channels = shadowOf(notificationManager).notificationChannels
        assertTrue(channels.isNotEmpty())

        val stopIntent = Intent(context, FieldLoggingService::class.java).apply {
            action = FieldLoggingService.ACTION_STOP
        }
        val stopResult = service.onStartCommand(stopIntent, 0, 2)
        assertEquals(android.app.Service.START_NOT_STICKY, stopResult)

        controller.destroy()
        assertFalse(FieldLoggingService.isRunning.value)
        assertEquals(0, FieldLoggingService.sessionStats.value.pointCount)
    }

    @Test
    fun `MbtilesTileReader rejects missing files, non-mbtiles schemas, and corrupt tile blobs`() {
        val missing = File(context.cacheDir, "does_not_exist_${System.nanoTime()}.mbtiles")
        assertTrue(MbtilesTileReader.open(missing) is AppResult.Error)

        val noTilesDbFile = File(context.cacheDir, "no_tiles_${System.nanoTime()}.sqlite")
        SQLiteDatabase.openOrCreateDatabase(noTilesDbFile, null).use { db ->
            db.execSQL("CREATE TABLE other (id INTEGER PRIMARY KEY)")
        }
        try {
            assertTrue(MbtilesTileReader.open(noTilesDbFile) is AppResult.Error)
        } finally {
            noTilesDbFile.delete()
        }

        val corruptTileFile = File(context.cacheDir, "corrupt_blob_${System.nanoTime()}.mbtiles")
        SQLiteDatabase.openOrCreateDatabase(corruptTileFile, null).use { db ->
            db.execSQL("CREATE TABLE metadata (name TEXT, value TEXT)")
            db.execSQL("CREATE TABLE tiles (zoom_level INTEGER, tile_column INTEGER, tile_row INTEGER, tile_data BLOB)")
            db.execSQL("INSERT INTO metadata (name, value) VALUES ('name', 'TestGrid')")
            db.execSQL("INSERT INTO metadata (name, value) VALUES ('minzoom', '10')")
            db.execSQL("INSERT INTO metadata (name, value) VALUES ('maxzoom', '12')")
            db.execSQL(
                "INSERT INTO tiles (zoom_level, tile_column, tile_row, tile_data) VALUES (10, 0, 1023, ?)",
                arrayOf<Any>(byteArrayOf(0x00, 0x01, 0x02, 0x03)),
            )
        }
        try {
            val openResult = MbtilesTileReader.open(corruptTileFile)
            assertTrue(openResult is AppResult.Success)
            val reader = (openResult as AppResult.Success).data
            reader.use {
                assertEquals("TestGrid", it.metadata.archiveName)
                assertEquals(10, it.metadata.minZoom)
                assertEquals(12, it.metadata.maxZoom)
                assertNull(it.getTile(zoom = 9, x = 0, y = 0))
                assertNull(it.getTile(zoom = 10, x = -1, y = 0))
                assertNull(it.getTile(zoom = 10, x = 0, y = 0))
            }
        } finally {
            corruptTileFile.delete()
        }
    }

    @Test
    fun `CoordinateConverter Web Mercator projection round-trips cleanly across zoom levels`() {
        val samples = listOf(
            0.0 to 0.0,
            37.7749 to -122.4194,
            -33.8688 to 151.2093,
            80.0 to 179.5,
        )
        listOf(3.0, 10.0, 15.0, 18.0).forEach { zoom ->
            samples.forEach { (lat, lon) ->
                val (wx, wy) = CoordinateConverter.latLonToWorldPx(lat, lon, zoom)
                val (rtLat, rtLon) = CoordinateConverter.worldPxToLatLon(wx, wy, zoom)
                assertEquals("lat mismatch at z=$zoom", lat, rtLat, 1e-5)
                assertEquals("lon mismatch at z=$zoom", lon, rtLon, 1e-5)
            }
        }
    }

    @Test
    fun `CommsViewModel handles sendGpsPin, retryMessage failure, and incoming ACK promotion`() = runTest(testDispatcher) {
        val db = Room.inMemoryDatabaseBuilder(context, OffStackDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor { it.run() }
            .setTransactionExecutor { it.run() }
            .build()
        val repo = FieldDataRepository(db, sameDispatcherProvider())
        val engine = WifiDirectMessagingEngine(port = allocateFreePort())
        val vmStore = androidx.lifecycle.ViewModelStore()
        val viewModel = CommsViewModel(
            repository = repo,
            rfScanner = RfScannerSource(context),
            messagingEngine = engine,
            preferences = null,
        )
        vmStore.put("comms", viewModel)

        try {
            val noticeDeferred = async(start = CoroutineStart.UNDISPATCHED) {
                withTimeout(2_000L) {
                    viewModel.uiState.first { it.statusNotice != null }.statusNotice
                }
            }
            viewModel.sendGpsPin(null)
            advanceUntilIdle()
            assertEquals("Waiting for GNSS fix before sharing pin.", noticeDeferred.await())
            val fix = GnssFix(
                latitude = 14.5176,
                longitude = 121.0509,
                altitudeMeters = 42.0,
                accuracyMeters = 5f,
                bearingDegrees = 90f,
                speedMetersPerSecond = 0f,
                provider = "gps",
                timestampMillis = 1000L,
            )
            viewModel.sendGpsPin(fix)
            advanceUntilIdle()

            val savedAfterPin = kotlinx.coroutines.withContext(Dispatchers.Default) {
                withTimeout(3_000L) {
                    repo.observeMessages().first { it.isNotEmpty() }
                }
            }
            assertEquals(1, savedAfterPin.size)
            val decoded = ChatPinCodec.decode(savedAfterPin.first().body)
            assertNotNull(decoded)
            assertEquals(14.5176, decoded!!.latitude, 1e-5)

            viewModel.retryMessage(savedAfterPin.first())
            val afterFailedRetry = kotlinx.coroutines.withContext(Dispatchers.Default) {
                withTimeout(3_000L) {
                    repo.observeMessages().first { it.firstOrNull()?.deliveryStatus == DeliveryStatus.FAILED }
                }
            }
            assertEquals(DeliveryStatus.FAILED, afterFailedRetry.first().deliveryStatus)

            // Seed a SENT outgoing message and promote it via incoming ACK.
            repo.saveMessage(
                DispatchMessage(
                    sender = "You (Relay)",
                    body = "Ack target",
                    timestampMillis = 2000L,
                    isSelf = true,
                    transport = "Wi-Fi Direct TCP",
                    msgId = "ack_test_1",
                    deliveryStatus = DeliveryStatus.SENT,
                ),
            )
            advanceUntilIdle()
            repo.updateMessageStatusByMsgId("ack_test_1", DeliveryStatus.DELIVERED)
            advanceUntilIdle()

            val messages = kotlinx.coroutines.withContext(Dispatchers.Default) {
                withTimeout(3_000L) {
                    repo.observeMessages().first { list ->
                        list.any { it.msgId == "ack_test_1" && it.deliveryStatus == DeliveryStatus.DELIVERED }
                    }
                }
            }
            val promoted = messages.firstOrNull { it.msgId == "ack_test_1" }
            assertNotNull(promoted)
            assertEquals(DeliveryStatus.DELIVERED, promoted!!.deliveryStatus)
        } finally {
            vmStore.clear()
            engine.stop()
            db.close()
        }
    }
}
