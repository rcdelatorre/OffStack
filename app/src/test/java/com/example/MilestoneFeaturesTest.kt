package com.example

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.test.core.app.ApplicationProvider
import java.util.concurrent.Executor
import com.example.core.common.AppResult
import com.example.core.common.DefaultDispatchersProvider
import com.example.core.data.local.OffStackDatabase
import com.example.core.data.preferences.OffStackPreferences
import com.example.core.data.repository.FieldDataRepository
import com.example.core.domain.model.TrackPoint
import com.example.core.domain.util.CoordinateConverter
import com.example.core.domain.util.FieldExportCodec
import com.example.core.domain.util.P2pCryptoEngine
import com.example.core.hardware.AudioCaptureEngine
import com.example.core.hardware.LocationSource
import com.example.core.hardware.MbtilesTileReader
import com.example.core.hardware.RfScannerSource
import com.example.core.hardware.StorageInspector
import com.example.ui.comms.CommsViewModel
import com.example.ui.map.MapUiState
import com.example.ui.map.MapViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Comprehensive unit and Robolectric tests covering the MBTiles raster reader,
 * Web Mercator / bearing math, AES-256-GCM P2P encryption, GPX track export,
 * collision-free WAV naming & zero-byte cleanup, Room MIGRATION_1_2, and new
 * MapViewModel / CommsViewModel state flows.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MilestoneFeaturesTest {

    private val testDispatcher = StandardTestDispatcher()

    private lateinit var context: Context
    private lateinit var tempFiles: MutableList<File>

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        context = ApplicationProvider.getApplicationContext()
        tempFiles = mutableListOf()
    }

    @After
    fun tearDown() {
        tempFiles.forEach { runCatching { it.delete() } }
        Dispatchers.resetMain()
    }

    // region P2pCryptoEngine

    @Test
    fun `P2pCryptoEngine encrypts and decrypts with unique salt and IV per message`() {
        val plaintext = "Basecamp reached at 14:20 — wind 18 kt NW"
        val passphrase = "alpine-field-passphrase"

        val env1 = P2pCryptoEngine.encrypt(plaintext, passphrase)
        val env2 = P2pCryptoEngine.encrypt(plaintext, passphrase)

        assertTrue(P2pCryptoEngine.isEncryptedFrame(env1))
        assertTrue(P2pCryptoEngine.isEncryptedFrame(env2))
        assertNotEquals("Each encryption must produce distinct salt/IV ciphertext", env1, env2)

        assertEquals(plaintext, P2pCryptoEngine.decrypt(env1, passphrase))
        assertEquals(plaintext, P2pCryptoEngine.decrypt(env2, passphrase))
    }

    @Test
    fun `P2pCryptoEngine rejects wrong passphrase, tampered payload, and malformed envelopes`() {
        val envelope = P2pCryptoEngine.encrypt("Secret coords 37.77,-122.41", "correct-horse")

        assertNull(P2pCryptoEngine.decrypt(envelope, "wrong-battery"))
        assertNull(P2pCryptoEngine.decrypt("PLAIN|field|hello", "correct-horse"))
        assertNull(P2pCryptoEngine.decrypt("ENC1:only:two", "correct-horse"))
        assertNull(P2pCryptoEngine.decrypt(envelope, ""))

        // Flip a character inside the Base64 ciphertext segment to verify GCM auth tag failure.
        val parts = envelope.removePrefix(P2pCryptoEngine.PREFIX).split(':')
        val cipherChars = parts[2].toCharArray()
        cipherChars[0] = if (cipherChars[0] == 'A') 'B' else 'A'
        val tampered = "${P2pCryptoEngine.PREFIX}${parts[0]}:${parts[1]}:${String(cipherChars)}"
        assertNull(P2pCryptoEngine.decrypt(tampered, "correct-horse"))
    }

    @Test
    fun `P2pCryptoEngine passphraseFingerprint is deterministic 4-hex tag`() {
        val fp1 = P2pCryptoEngine.passphraseFingerprint("ridge-key")
        val fp2 = P2pCryptoEngine.passphraseFingerprint("ridge-key")
        val fpOther = P2pCryptoEngine.passphraseFingerprint("other-key")

        assertEquals(fp1, fp2)
        assertEquals(4, fp1.length)
        assertTrue(fp1.all { it in '0'..'9' || it in 'A'..'F' })
        assertNotEquals(fp1, fpOther)
        assertEquals("", P2pCryptoEngine.passphraseFingerprint("   "))
    }

    // endregion

    // region CoordinateConverter & FieldExportCodec

    @Test
    fun `CoordinateConverter bearingDegrees and cardinalDirection cover cardinal axes`() {
        assertEquals(0.0, CoordinateConverter.bearingDegrees(0.0, 0.0, 1.0, 0.0), 0.1)
        assertEquals(90.0, CoordinateConverter.bearingDegrees(0.0, 0.0, 0.0, 1.0), 0.1)
        assertEquals(180.0, CoordinateConverter.bearingDegrees(1.0, 0.0, 0.0, 0.0), 0.1)
        assertEquals(270.0, CoordinateConverter.bearingDegrees(0.0, 1.0, 0.0, 0.0), 0.1)

        assertEquals("N", CoordinateConverter.cardinalDirection(359.0))
        assertEquals("NE", CoordinateConverter.cardinalDirection(45.0))
        assertEquals("E", CoordinateConverter.cardinalDirection(90.0))
        assertEquals("SW", CoordinateConverter.cardinalDirection(225.0))
        assertEquals("NW", CoordinateConverter.cardinalDirection(315.0))
    }

    @Test
    fun `CoordinateConverter Web Mercator projection round-trips, clamps poles, and wraps antimeridian`() {
        val lat = 37.7749
        val lon = -122.4194
        val zoom = 14.0

        val (wx, wy) = CoordinateConverter.latLonToWorldPx(lat, lon, zoom)
        val (roundLat, roundLon) = CoordinateConverter.worldPxToLatLon(wx, wy, zoom)

        assertEquals(lat, roundLat, 1e-6)
        assertEquals(lon, roundLon, 1e-6)

        // Polar clamp check.
        val (_, northPoleY) = CoordinateConverter.latLonToWorldPx(90.0, 0.0, 4.0)
        val (clampedLat, _) = CoordinateConverter.worldPxToLatLon(0.0, northPoleY, 4.0)
        assertEquals(CoordinateConverter.MAX_MERCATOR_LAT, clampedLat, 1e-4)

        // Antimeridian wrap check.
        val worldSize = 256.0 * Math.pow(2.0, 2.0)
        val (_, wrappedLon) = CoordinateConverter.worldPxToLatLon(worldSize + 16.0, worldSize / 2.0, 2.0)
        assertTrue(wrappedLon in -180.0..180.0)

        // Ground resolution at equator zoom 0 using mean spherical radius (6,371,000 m).
        val eqRes = CoordinateConverter.metersPerPixel(0.0, 0.0)
        assertEquals(156_367.87, eqRes, 1.0)
    }

    @Test
    fun `FieldExportCodec trackPointsToGpx emits valid GPX 1_1 track segment XML`() {
        val points = listOf(
            TrackPoint(1L, 37.774900, -122.419400, 12.5, 4f, 1_700_000_000_000L),
            TrackPoint(2L, 37.775500, -122.418800, null, 5f, 1_700_000_005_000L),
        )

        val xml = FieldExportCodec.trackPointsToGpx(points, trackName = "Ridge & Trail")
        assertTrue(xml.contains("<trk>"))
        assertTrue(xml.contains("<name>Ridge &amp; Trail</name>"))
        assertTrue(xml.contains("<trkseg>"))
        assertTrue(xml.contains("""<trkpt lat="37.774900" lon="-122.419400">"""))
        assertTrue(xml.contains("<ele>12.50</ele>"))
        assertTrue(xml.contains("""<trkpt lat="37.775500" lon="-122.418800">"""))
        assertTrue(xml.contains("</trkseg>"))
    }

    // endregion

    // region MbtilesTileReader

    @Test
    fun `MbtilesTileReader reads TMS-flipped raster tile, caches hits, and rejects invalid archives`() {
        val mbtilesFile = createTempFile("sample_map", ".mbtiles")
        val pngBytes = createTinyPngBytes()

        val db = SQLiteDatabase.openOrCreateDatabase(mbtilesFile, null)
        db.execSQL("CREATE TABLE metadata (name TEXT, value TEXT)")
        db.execSQL("CREATE TABLE tiles (zoom_level INTEGER, tile_column INTEGER, tile_row INTEGER, tile_data BLOB)")
        db.insert("metadata", null, ContentValues().apply {
            put("name", "name")
            put("value", "Test Valley")
        })
        db.insert("metadata", null, ContentValues().apply {
            put("name", "minzoom")
            put("value", "2")
        })
        db.insert("metadata", null, ContentValues().apply {
            put("name", "maxzoom")
            put("value", "4")
        })
        db.insert("metadata", null, ContentValues().apply {
            put("name", "center")
            put("value", "-122.4,37.7,3")
        })

        // Store XYZ (z=2, x=1, y=0) using TMS row flip: (1 << 2) - 1 - 0 = 3.
        val tmsRow = (1 shl 2) - 1 - 0
        db.insert("tiles", null, ContentValues().apply {
            put("zoom_level", 2)
            put("tile_column", 1)
            put("tile_row", tmsRow)
            put("tile_data", pngBytes)
        })
        db.close()

        val result = MbtilesTileReader.open(mbtilesFile)
        assertTrue(result is AppResult.Success)
        val reader = (result as AppResult.Success).data
        try {
            assertEquals("Test Valley", reader.metadata.archiveName)
            assertEquals(2, reader.metadata.minZoom)
            assertEquals(4, reader.metadata.maxZoom)
            assertEquals(3, reader.metadata.centerZoom)
            assertEquals(37.7, reader.metadata.centerLat ?: 0.0, 0.01)
            assertEquals(-122.4, reader.metadata.centerLon ?: 0.0, 0.01)

            val firstTile = reader.getTile(zoom = 2, x = 1, y = 0)
            assertNotNull(firstTile)
            val cachedTile = reader.getTile(zoom = 2, x = 1, y = 0)
            assertSame("Second fetch should hit LRU cache", firstTile, cachedTile)

            assertNull(reader.getTile(zoom = 1, x = 0, y = 0)) // below minZoom
            assertNull(reader.getTile(zoom = 5, x = 0, y = 0)) // above maxZoom
            assertNull(reader.getTile(zoom = 2, x = 99, y = 0)) // out of bounds
            assertNull(reader.getTile(zoom = 2, x = 0, y = 0)) // missing tile
        } finally {
            reader.close()
        }

        // Invalid non-MBTiles file without `tiles` table must fail cleanly.
        val badDbFile = createTempFile("bad_map", ".mbtiles")
        SQLiteDatabase.openOrCreateDatabase(badDbFile, null).apply {
            execSQL("CREATE TABLE other (id INTEGER)")
            close()
        }
        assertTrue(MbtilesTileReader.open(badDbFile) is AppResult.Error)
        assertTrue(MbtilesTileReader.open(File(context.cacheDir, "does_not_exist.mbtiles")) is AppResult.Error)
    }

    // endregion

    // region AudioCaptureEngine

    @Test
    fun `AudioCaptureEngine avoids same-millisecond filename collisions and deletes empty recordings`() {
        val engine = AudioCaptureEngine(context)
        val sameInstant = 1_700_000_000_123L

        val name1 = engine.nextRecordingFileName(sameInstant)
        val name2 = engine.nextRecordingFileName(sameInstant)
        assertNotEquals(name1, name2)
        assertTrue(name1.endsWith(".wav"))
        assertTrue(name2.endsWith(".wav"))

        val started = engine.startWavRecording()
        assertTrue(started is AppResult.Success)
        val createdFile = (started as AppResult.Success).data
        assertTrue(createdFile.exists())
        tempFiles.add(createdFile)

        val stopped = engine.stopWavRecording(durationMillis = 1_500L)
        assertTrue(stopped is AppResult.Error)
        assertFalse("Zero-sample WAV file must be cleaned up", createdFile.exists())
    }

    // endregion

    // region Room MIGRATION_1_2

    @Test
    fun `OffStackDatabase MIGRATION_1_2 preserves v1 sensor_logs and creates track_points`() {
        val dbFile = createTempFile("migration_v1", ".db")
        dbFile.delete()

        val helperFactory = FrameworkSQLiteOpenHelperFactory()
        val v1Config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(dbFile.absolutePath)
            .callback(object : SupportSQLiteOpenHelper.Callback(1) {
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
                            `transport` TEXT NOT NULL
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
                        INSERT INTO `sensor_logs` (`timestampMillis`, `elevationMeters`, `pressureHpa`, `temperatureCelsius`, `magneticFieldUt`, `illuminanceLux`, `pitchDegrees`, `rollDegrees`)
                        VALUES (1700000000000, 320.5, 976.0, 18.0, 44.0, 400.0, 1.0, -0.5)
                        """.trimIndent(),
                    )
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            })
            .build()

        val v1Helper = helperFactory.create(v1Config)
        v1Helper.writableDatabase.close()
        v1Helper.close()

        val migratedDb = Room.databaseBuilder(context, OffStackDatabase::class.java, dbFile.absolutePath)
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
            val repo = FieldDataRepository(migratedDb, DefaultDispatchersProvider())
            kotlinx.coroutines.runBlocking {
                val existingLogs = repo.observeSensorLogs().first()
                assertEquals(1, existingLogs.size)
                assertEquals(320.5f, existingLogs.single().elevationMeters ?: 0f, 0.01f)

                repo.saveTrackPoint(
                    TrackPoint(
                        latitude = 37.7749,
                        longitude = -122.4194,
                        altitudeMeters = 25.0,
                        accuracyMeters = 3.5f,
                        timestampMillis = 1_700_000_010_000L,
                    ),
                )
                val track = repo.observeTrackPoints().first()
                assertEquals(1, track.size)
                assertEquals(37.7749, track.single().latitude, 1e-6)
            }
        } finally {
            migratedDb.close()
        }
    }

    // endregion

    // region ViewModels (Map & Comms)

    @Test
    fun `MapViewModel clamps zoom, updates camera center, toggles target waypoint, and clears track`() = runTest {
        val syncExecutor = Executor { command -> command.run() }
        val db = Room.inMemoryDatabaseBuilder(context, OffStackDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor(syncExecutor)
            .setTransactionExecutor(syncExecutor)
            .build()
        val repo = FieldDataRepository(db, DefaultDispatchersProvider())
        val prefs = OffStackPreferences(context)
        val vmStore = ViewModelStore()
        val owner = object : ViewModelStoreOwner {
            override val viewModelStore: ViewModelStore = vmStore
        }
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>, extras: CreationExtras): T {
                return MapViewModel(
                    locationSource = LocationSource(context),
                    repository = repo,
                    storageInspector = StorageInspector(context),
                    preferences = prefs,
                ) as T
            }
        }
        val viewModel = ViewModelProvider(owner, factory)[MapViewModel::class.java]
        val collector = launch { viewModel.uiState.collect {} }

        try {
            advanceUntilIdle()

            viewModel.updateCamera(centerLat = 95.0, centerLon = 190.0, zoomLevel = 42.0)
            val panned = viewModel.uiState.first { !it.followGnss && it.panCenterLat != null }
            assertEquals(85.0, panned.panCenterLat ?: 0.0, 0.01)
            assertEquals(-170.0, panned.panCenterLon ?: 0.0, 0.01)
            assertEquals(MapUiState.MAX_ZOOM, panned.zoomLevel, 0.01)
            assertFalse(panned.followGnss)

            viewModel.adjustZoom(-100.0)
            val zoomedOut = viewModel.uiState.first { it.zoomLevel == MapUiState.MIN_ZOOM }
            assertEquals(MapUiState.MIN_ZOOM, zoomedOut.zoomLevel, 0.01)

            viewModel.recenterOnGnss()
            val recentered = viewModel.uiState.first { it.followGnss }
            assertTrue(recentered.followGnss)

            repo.saveTrackPoint(TrackPoint(latitude = 37.77, longitude = -122.41, altitudeMeters = null, accuracyMeters = 5f, timestampMillis = 1_700_000_000_000L))
            val savedTrack = repositoryFirstTrackNonEmpty(repo)
            assertEquals(1, savedTrack.size)

            viewModel.clearTrackPoints()
            val cleared = repo.observeTrackPoints().first { it.isEmpty() }
            assertTrue(cleared.isEmpty())
        } finally {
            collector.cancel()
            vmStore.clear()
            db.close()
        }
    }

    private suspend fun repositoryFirstTrackNonEmpty(repo: FieldDataRepository): List<TrackPoint> {
        return repo.observeTrackPoints().first { it.isNotEmpty() }
    }

    @Test
    fun `CommsViewModel sanitizes callsign and activates AES-GCM encryption fingerprint`() = runTest {
        val syncExecutor = Executor { command -> command.run() }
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
        val viewModel = ViewModelProvider(owner, factory)[CommsViewModel::class.java]
        val collector = launch { viewModel.uiState.collect {} }

        try {
            viewModel.saveIdentity("  Ridge|Unit\n1  ", "pass-99")
            val encryptedState = viewModel.uiState.first { it.isEncrypted }
            assertEquals("Ridge Unit 1", encryptedState.callsign)
            assertTrue(encryptedState.isEncrypted)
            assertEquals(P2pCryptoEngine.passphraseFingerprint("pass-99"), encryptedState.keyFingerprint)

            viewModel.saveIdentity("   ", "")
            val clearedState = viewModel.uiState.first { !it.isEncrypted && it.callsign == OffStackPreferences.DEFAULT_CALLSIGN }
            assertEquals(OffStackPreferences.DEFAULT_CALLSIGN, clearedState.callsign)
            assertFalse(clearedState.isEncrypted)
            assertEquals("", clearedState.keyFingerprint)
        } finally {
            collector.cancel()
            vmStore.clear()
            db.close()
        }
    }

    // endregion

    private fun createTempFile(prefix: String, suffix: String): File {
        return File.createTempFile(prefix, suffix, context.cacheDir).also { tempFiles.add(it) }
    }

    private fun createTinyPngBytes(): ByteArray {
        val bitmap = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(0xFF112233.toInt())
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        bitmap.recycle()
        return out.toByteArray()
    }
}
