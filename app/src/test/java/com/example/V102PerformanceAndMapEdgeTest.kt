package com.example

import android.content.Context
import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.database.sqlite.SQLiteDatabase
import android.graphics.Bitmap
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.common.AppResult
import com.example.core.common.DefaultDispatchersProvider
import com.example.core.data.local.OffStackDatabase
import com.example.core.data.repository.FieldDataRepository
import com.example.core.domain.model.FieldWaypoint
import com.example.core.domain.model.GnssFix
import com.example.core.domain.model.SavedTrip
import com.example.core.domain.model.TrackPoint
import com.example.core.domain.model.WaypointCategory
import com.example.core.domain.util.DeclinationCache
import com.example.core.domain.util.OffStackBackupSnapshot
import com.example.core.domain.util.SavedTripCodec
import com.example.core.domain.util.SignalProcessing
import com.example.core.hardware.MbtilesTileReader
import com.example.ui.map.AsyncMapTileCache
import com.example.ui.map.MapArchiveController
import com.example.ui.map.MapTripsController
import com.example.ui.map.MbtilesCopyResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.PI
import kotlin.math.sin

/**
 * Edge-case and regression tests for v1.0.2 performance overhaul and audit fixes:
 * - [AsyncMapTileCache] (caching, missing-tile memoization, SupervisorJob resilience, archive switches)
 * - [MapArchiveController.copyMbtilesFromUri] and [MbtilesCopyResult]
 * - [MbtilesTileReader] post-close safety
 * - [DeclinationCache] spatial/altitude reuse thresholds
 * - [SignalProcessing] cached FFT tables & thread-local scratch isolation
 * - [MapTripsController] archive/overlay/rename/delete/GPX flows
 * - [FieldDataRepository.restoreBackupSnapshot] preserving `saved_trips`
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class V102PerformanceAndMapEdgeTest {

    private val mainDispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(mainDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    // ------------------------------------------------------------------
    // 1. AsyncMapTileCache (LRU, missing keys, SupervisorJob, lifecycle)
    // ------------------------------------------------------------------

    @Test
    fun asyncTileCacheCachesHitsDeduplicatesInFlightAndMemoizesMissing() {
        val requests = AtomicInteger(0)
        val readyCount = AtomicInteger(0)
        val sampleBitmap = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
        val releaseFetch = CountDownLatch(1)
        val fetchDone = CountDownLatch(1)

        val cache = AsyncMapTileCache(
            tileProvider = { _, x, _ ->
                requests.incrementAndGet()
                releaseFetch.await(2, TimeUnit.SECONDS)
                val result = if (x == 0) sampleBitmap else null
                fetchDone.countDown()
                result
            },
            onTileReady = { readyCount.incrementAndGet() },
        )

        try {
            cache.bindArchive("archive_a")
            // Same-key bind should be a no-op and avoid clearing.
            cache.bindArchive("archive_a")

            // Duplicate request while in-flight must only schedule one IO fetch.
            assertNull(cache.getOrRequest(2, 0, 0))
            assertNull(cache.getOrRequest(2, 0, 0))
            releaseFetch.countDown()
            assertTrue(fetchDone.await(2, TimeUnit.SECONDS))
            waitUntil { cache.getOrRequest(2, 0, 0) != null && readyCount.get() == 1 }

            assertEquals(1, requests.get())
            assertEquals(1, readyCount.get())
            assertNotNull(cache.getOrRequest(2, 0, 0))
            // Cache hit does not invoke provider again.
            assertEquals(1, requests.get())

            // Missing tile is memoized and not re-queried repeatedly.
            assertNull(cache.getOrRequest(2, 1, 0))
            waitUntil { requests.get() == 2 }
            Thread.sleep(60)
            assertEquals(2, requests.get())
            assertNull(cache.getOrRequest(2, 1, 0))
            assertEquals(2, requests.get())

            // Switching archives evicts both hits and missing keys.
            cache.bindArchive("archive_b")
            assertNull(cache.getOrRequest(2, 0, 0))
            waitUntil { requests.get() == 3 }
            assertEquals(3, requests.get())
        } finally {
            cache.dispose()
        }
    }

    @Test
    fun asyncTileCacheSurvivesProviderExceptionViaSupervisorJob() {
        val sampleBitmap = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
        val shouldThrow = AtomicInteger(1)
        val firstAttempted = CountDownLatch(1)
        val readyLatch = CountDownLatch(1)

        val cache = AsyncMapTileCache(
            tileProvider = { _, _, _ ->
                if (shouldThrow.getAndSet(0) == 1) {
                    firstAttempted.countDown()
                    throw IllegalStateException("Simulated corrupt tile decode")
                }
                sampleBitmap
            },
            onTileReady = { readyLatch.countDown() },
        )

        try {
            cache.bindArchive("resilient")
            assertNull(cache.getOrRequest(3, 0, 0))
            assertTrue(firstAttempted.await(2, TimeUnit.SECONDS))
            Thread.sleep(60)

            // Subsequent tile fetch must still succeed because SupervisorJob kept the scope alive.
            assertNull(cache.getOrRequest(3, 1, 1))
            assertTrue(readyLatch.await(2, TimeUnit.SECONDS))
            assertNotNull(cache.getOrRequest(3, 1, 1))
        } finally {
            cache.dispose()
        }
    }

    @Test
    fun asyncTileCacheDisposePreventsPostDisposeCallbacks() {
        val started = CountDownLatch(1)
        val proceed = CountDownLatch(1)
        val readyCount = AtomicInteger(0)
        val sampleBitmap = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)

        val cache = AsyncMapTileCache(
            tileProvider = { _, _, _ ->
                started.countDown()
                proceed.await(2, TimeUnit.SECONDS)
                sampleBitmap
            },
            onTileReady = { readyCount.incrementAndGet() },
        )

        cache.bindArchive("disposable")
        assertNull(cache.getOrRequest(1, 0, 0))
        assertTrue(started.await(2, TimeUnit.SECONDS))
        cache.dispose()
        proceed.countDown()
        Thread.sleep(80)

        assertEquals(0, readyCount.get())
    }

    private fun waitUntil(timeoutMillis: Long = 2_000L, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMillis
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return
            Thread.sleep(15)
        }
    }

    // ------------------------------------------------------------------
    // 2. MapArchiveController & MbtilesCopyResult
    // ------------------------------------------------------------------

    @Test
    fun copyMbtilesFromUriHandlesValidInvalidCollisionAndMissingStream() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val targetDir = File(context.cacheDir, "mbtiles_copy_test").apply {
            deleteRecursively()
            mkdirs()
        }
        val authority = "com.example.test.mbtilesprovider"
        val fixtureDir = File(context.cacheDir, "mbtiles_fixtures").apply {
            deleteRecursively()
            mkdirs()
        }

        val validBytes = "SQLite format 3\u0000valid_payload".toByteArray(Charsets.US_ASCII)
        val validFile = File(fixtureDir, "valid.bin").apply { writeBytes(validBytes) }
        val invalidFile = File(fixtureDir, "invalid.bin").apply { writeBytes("NOT_A_SQLITE_ARCHIVE_12345".toByteArray()) }
        val tinyFile = File(fixtureDir, "tiny.bin").apply { writeBytes("SQLite".toByteArray()) }

        TestMbtilesProvider.entries = mapOf(
            "valid" to TestMbtilesProvider.Entry(validFile, "My Trail Map! 2026"),
            "invalid" to TestMbtilesProvider.Entry(invalidFile, "bad.mbtiles"),
            "tiny" to TestMbtilesProvider.Entry(tinyFile, "tiny.mbtiles"),
            "missing" to TestMbtilesProvider.Entry(File(fixtureDir, "does_not_exist"), "missing.mbtiles"),
        )
        Robolectric.buildContentProvider(TestMbtilesProvider::class.java).create(authority)

        try {
            val validUri = Uri.parse("content://$authority/valid")
            val first = MapArchiveController.copyMbtilesFromUri(context.contentResolver, validUri, targetDir)
            assertTrue(first is MbtilesCopyResult.Success)
            val firstFile = (first as MbtilesCopyResult.Success).file
            assertTrue(firstFile.name.endsWith(".mbtiles"))
            assertTrue(firstFile.name.matches(Regex("[a-zA-Z0-9._-]+")))
            assertEquals(validBytes.toList(), firstFile.readBytes().toList())

            // Copying the same display name twice must not overwrite the existing file.
            val second = MapArchiveController.copyMbtilesFromUri(context.contentResolver, validUri, targetDir)
            assertTrue(second is MbtilesCopyResult.Success)
            val secondFile = (second as MbtilesCopyResult.Success).file
            assertTrue(firstFile.exists() && secondFile.exists())
            assertTrue(firstFile.name != secondFile.name)

            val invalid = MapArchiveController.copyMbtilesFromUri(
                context.contentResolver,
                Uri.parse("content://$authority/invalid"),
                targetDir,
            )
            assertEquals(MbtilesCopyResult.InvalidArchive, invalid)

            val tiny = MapArchiveController.copyMbtilesFromUri(
                context.contentResolver,
                Uri.parse("content://$authority/tiny"),
                targetDir,
            )
            assertEquals(MbtilesCopyResult.InvalidArchive, tiny)

            val missing = MapArchiveController.copyMbtilesFromUri(
                context.contentResolver,
                Uri.parse("content://$authority/missing"),
                targetDir,
            )
            assertEquals(MbtilesCopyResult.Failed, missing)
        } finally {
            targetDir.deleteRecursively()
            fixtureDir.deleteRecursively()
        }
    }

    // ------------------------------------------------------------------
    // 3. MbtilesTileReader post-close guard
    // ------------------------------------------------------------------

    @Test
    fun mbtilesTileReaderReturnsNullAfterCloseAndCloseIsIdempotent() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbFile = File(context.cacheDir, "post_close_test.mbtiles").apply { delete() }
        val db = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        try {
            db.execSQL("CREATE TABLE metadata (name TEXT, value TEXT)")
            db.execSQL("CREATE TABLE tiles (zoom_level INTEGER, tile_column INTEGER, tile_row INTEGER, tile_data BLOB)")
            db.execSQL("INSERT INTO metadata VALUES ('minzoom', '0')")
            db.execSQL("INSERT INTO metadata VALUES ('maxzoom', '1')")
            val bitmap = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)
            val out = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            db.insert(
                "tiles",
                null,
                ContentValues().apply {
                    put("zoom_level", 0)
                    put("tile_column", 0)
                    put("tile_row", 0)
                    put("tile_data", out.toByteArray())
                },
            )
        } finally {
            db.close()
        }

        val reader = (MbtilesTileReader.open(dbFile) as AppResult.Success).data
        assertNotNull(reader.getTile(0, 0, 0))
        reader.close()
        reader.close() // Must remain idempotent.
        assertNull(reader.getTile(0, 0, 0))
        assertNull(reader.getTile(1, 0, 0))
        dbFile.delete()
    }

    // ------------------------------------------------------------------
    // 4. DeclinationCache thresholds
    // ------------------------------------------------------------------

    @Test
    fun declinationCacheReusesWithinCellRefreshesBeyondThresholdAndRetainsOnNull() {
        val cache = DeclinationCache()
        assertNull(cache.resolve(null))

        val base = GnssFix(
            latitude = 37.7749,
            longitude = -122.4194,
            altitudeMeters = 50.0,
            accuracyMeters = 5f,
            bearingDegrees = null,
            speedMetersPerSecond = null,
            provider = "gps",
            timestampMillis = 1_700_000_000_000L,
        )
        val initial = cache.resolve(base)
        assertNotNull(initial)

        // Null fix retains last cached declination.
        assertEquals(initial, cache.resolve(null))

        // Tiny move inside ~1 km cell and 100 m altitude band keeps exact cached float.
        val tinyMove = base.copy(latitude = 37.7780, longitude = -122.4150, altitudeMeters = 90.0)
        assertEquals(initial, cache.resolve(tinyMove))

        // Moving to a different hemisphere refreshes declination cleanly.
        val distant = base.copy(latitude = 14.5547, longitude = 121.0244, altitudeMeters = 200.0)
        val updated = cache.resolve(distant)
        assertNotNull(updated)
        assertTrue(initial != updated)

        // Altitude change >= 100m triggers recomputation safely.
        val higher = distant.copy(altitudeMeters = 350.0)
        assertNotNull(cache.resolve(higher))
    }

    // ------------------------------------------------------------------
    // 5. SignalProcessing cached FFT tables & thread-local scratch isolation
    // ------------------------------------------------------------------

    @Test
    fun signalProcessingAlternatingSizesAndSilentResetStayDeterministic() {
        fun sineWave(size: Int, freqHz: Double, sampleRate: Int, amp: Double): ShortArray =
            ShortArray(size) { i ->
                (sin(2.0 * PI * freqHz * i / sampleRate) * amp * Short.MAX_VALUE).toInt().toShort()
            }

        val loud512 = sineWave(512, 1000.0, 16_000, 0.7)
        val loud128 = sineWave(128, 1000.0, 16_000, 0.7)
        val loud1024 = sineWave(1024, 1000.0, 16_000, 0.7)
        val silence512 = ShortArray(512)

        val baseline512 = SignalProcessing.analyzeAudioFrame(loud512, 16_000, 1f)
        // Alternate sizes so thread-local scratch reallocates and reuses buffers.
        SignalProcessing.analyzeAudioFrame(loud128, 16_000, 1f)
        SignalProcessing.analyzeAudioFrame(loud1024, 16_000, 1f)
        val afterAlternating = SignalProcessing.analyzeAudioFrame(loud512, 16_000, 1f)

        assertEquals(baseline512.rmsDbFs, afterAlternating.rmsDbFs, 1e-4f)
        assertEquals(baseline512.peakFrequencyHz, afterAlternating.peakFrequencyHz, 1e-4f)
        assertEquals(baseline512.bands, afterAlternating.bands)

        // Silent frame right after loud frame must not retain stale imaginary/real values.
        val silentAfterLoud = SignalProcessing.analyzeAudioFrame(silence512, 16_000, 1f)
        assertEquals(0f, silentAfterLoud.peakFrequencyHz, 1e-4f)
        assertTrue(silentAfterLoud.rmsDbFs <= -89f)
        assertTrue(silentAfterLoud.bands.all { it == 0f })

        // Verify thread-local scratch & ConcurrentHashMap tables are safe concurrently.
        val pool = Executors.newFixedThreadPool(4)
        try {
            val futures = (0 until 12).map { idx ->
                pool.submit<Float> {
                    val sample = if (idx % 2 == 0) loud512 else loud1024
                    SignalProcessing.analyzeAudioFrame(sample, 16_000, 1f).peakFrequencyHz
                }
            }
            futures.forEach { f ->
                val peak = f.get(3, TimeUnit.SECONDS)
                assertTrue("Expected ~1000Hz peak, got $peak", peak in 900f..1100f)
            }
        } finally {
            pool.shutdownNow()
        }
    }

    // ------------------------------------------------------------------
    // 6. MapTripsController & Backup restore preservation
    // ------------------------------------------------------------------

    @Test
    fun mapTripsControllerLifecycleAndBackupRestorePreservesSavedTrips() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, OffStackDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repo = FieldDataRepository(db, DefaultDispatchersProvider())
            val controller = MapTripsController(repo)

            val onePoint = listOf(TrackPoint(latitude = 14.55, longitude = 121.05, altitudeMeters = 100.0, accuracyMeters = 4f, timestampMillis = 1000L))
            assertTrue(controller.archiveCurrentTrack("Too Short", "", onePoint) is AppResult.Error)

            val twoPoints = listOf(
                TrackPoint(latitude = 14.55, longitude = 121.05, altitudeMeters = 100.0, accuracyMeters = 4f, timestampMillis = 1000L),
                TrackPoint(latitude = 14.56, longitude = 121.06, altitudeMeters = 140.0, accuracyMeters = 5f, timestampMillis = 61_000L),
            )
            // Blank name auto-generates a non-empty fallback title.
            val archiveResult = controller.archiveCurrentTrack("   ", "  Recon & Camp  ", twoPoints)
            assertTrue(archiveResult is AppResult.Success)

            val saved = controller.savedTrips.first().single()
            assertTrue(saved.name.startsWith("Trip "))
            assertEquals("Recon & Camp", saved.note)

            // Invalid/1-point JSON overlay is rejected cleanly.
            assertTrue(controller.showOverlay(saved.copy(id = 999L, pointsJson = "[]")) is AppResult.Error)

            // Toggle overlay on, then rename and confirm active overlay title syncs & truncates to 60 chars.
            val showRes = controller.showOverlay(saved)
            assertTrue(showRes is AppResult.Success)
            assertEquals(saved.id, controller.overlay.value.tripId)
            val longName = "A".repeat(75)
            assertTrue(controller.renameTrip(saved.id, longName, "Updated") is AppResult.Success)
            assertEquals("A".repeat(60), controller.overlay.value.tripName)

            // Toggle same trip again clears overlay.
            val hideRes = controller.showOverlay(saved)
            assertTrue(hideRes is AppResult.Success)
            assertNull((hideRes as AppResult.Success).data)
            assertNull(controller.overlay.value.tripId)

            // GPX export escapes XML special characters cleanly.
            val gpx = controller.buildTripGpx(saved.copy(name = "Ridge <A & B>"))
            assertTrue(gpx.contains("<gpx"))
            assertTrue(gpx.contains("Ridge &lt;A &amp; B&gt;"))

            // Restoring a backup with replaceExisting=true replaces legacy tables but preserves saved_trips.
            repo.saveWaypoint(
                FieldWaypoint(label = "Old Pin", note = "", latitude = 1.0, longitude = 1.0, altitudeMeters = null, createdAtMillis = 1L, category = WaypointCategory.GENERAL),
            )
            val snapshot = OffStackBackupSnapshot(
                waypoints = listOf(
                    FieldWaypoint(label = "Restored Pin", note = "", latitude = 2.0, longitude = 2.0, altitudeMeters = null, createdAtMillis = 2L, category = WaypointCategory.CAMP),
                ),
            )
            assertTrue(repo.restoreBackupSnapshot(snapshot, replaceExisting = true) is AppResult.Success)
            assertEquals("Restored Pin", repo.observeWaypoints().first().single().label)
            assertEquals(1, repo.observeSavedTrips().first().size)

            // Deleting the currently overlaid trip clears the active overlay.
            controller.showOverlay(controller.savedTrips.first().single())
            assertEquals(saved.id, controller.overlay.value.tripId)
            assertTrue(controller.deleteTrip(saved.id) is AppResult.Success)
            assertNull(controller.overlay.value.tripId)
            assertTrue(controller.savedTrips.first().isEmpty())
        } finally {
            db.close()
        }
    }

    /** Minimal Robolectric ContentProvider serving fixture files and display names. */
    class TestMbtilesProvider : ContentProvider() {
        data class Entry(val file: File, val displayName: String)

        override fun onCreate(): Boolean = true

        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            selectionArgs: Array<out String>?,
            sortOrder: String?,
        ): Cursor {
            val key = uri.lastPathSegment.orEmpty()
            val entry = entries[key]
            val cursor = MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME))
            if (entry != null) {
                cursor.addRow(arrayOf(entry.displayName))
            }
            return cursor
        }

        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
            val entry = entries[uri.lastPathSegment.orEmpty()] ?: return null
            if (!entry.file.exists()) return null
            return ParcelFileDescriptor.open(entry.file, ParcelFileDescriptor.MODE_READ_ONLY)
        }

        override fun getType(uri: Uri): String = "application/octet-stream"
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0

        companion object {
            var entries: Map<String, Entry> = emptyMap()
        }
    }
}
