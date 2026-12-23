package com.example

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.common.AppResult
import com.example.core.common.DefaultDispatchersProvider
import com.example.core.data.local.OffStackDatabase
import com.example.core.data.preferences.OffStackPreferences
import com.example.core.data.repository.FieldDataRepository
import com.example.core.domain.model.AudioRecording
import com.example.core.domain.model.ThemeContrastMode
import com.example.core.hardware.AudioCaptureEngine
import com.example.core.hardware.LocationSource
import com.example.core.hardware.SensorTelemetrySource
import com.example.core.hardware.StorageInspector
import com.example.ui.audio.AudioViewModel
import com.example.ui.map.MapViewModel
import com.example.ui.sensors.SensorsViewModel
import com.example.ui.settings.SettingsViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.Executor
import java.util.concurrent.Executors

/**
 * In-memory [DataStore] for deterministic ViewModel tests (real disk-backed
 * DataStore persistence is verified in `FieldDataRepositoryTest`).
 */
private class InMemoryPreferencesDataStore : DataStore<Preferences> {
    private val mutex = Mutex()
    private val state = MutableStateFlow(emptyPreferences())

    override val data: Flow<Preferences> = state

    override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
        mutex.withLock {
            val updated = transform(state.value)
            state.value = updated
            updated
        }
}

/**
 * Tests covering Audio clip management & gain persistence, Settings contrast &
 * diagnostics, Sensors QNH calibration & sparkline ring cap, and Map GPX import.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AudioSettingsAndQnhTest {

    private val syncExecutor = Executor { command -> command.run() }

    private lateinit var mainDispatcher: ExecutorCoroutineDispatcher
    private lateinit var context: Context
    private lateinit var database: OffStackDatabase
    private lateinit var repository: FieldDataRepository
    private lateinit var preferences: OffStackPreferences
    private lateinit var viewModelStore: ViewModelStore

    @Before
    fun setUp() {
        mainDispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        Dispatchers.setMain(mainDispatcher)
        context = ApplicationProvider.getApplicationContext()
        viewModelStore = ViewModelStore()
        database = Room.inMemoryDatabaseBuilder(context, OffStackDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor(syncExecutor)
            .setTransactionExecutor(syncExecutor)
            .build()
        repository = FieldDataRepository(database, DefaultDispatchersProvider())
        preferences = OffStackPreferences(context, dataStoreOverride = InMemoryPreferencesDataStore())
        runBlocking {
            preferences.setAutoSaveSensorLogs(false)
            preferences.setSeaLevelPressureHpa(OffStackPreferences.STANDARD_QNH_HPA)
            preferences.setThemeContrast(ThemeContrastMode.OBSIDIAN)
            preferences.setMicGainPercent(65)
        }
    }

    @After
    fun tearDown() {
        viewModelStore.clear()
        database.close()
        Dispatchers.resetMain()
        mainDispatcher.close()
    }

    private fun <T : ViewModel> register(key: String, viewModel: T): T {
        viewModelStore.put(key, viewModel)
        return viewModel
    }

    private suspend fun <T> Flow<T>.awaitFirst(
        timeoutMillis: Long = 10_000L,
        predicate: (T) -> Boolean,
    ): T {
        var lastSeen: T? = null
        return try {
            withTimeout(timeoutMillis) {
                first { value ->
                    lastSeen = value
                    predicate(value)
                }
            }
        } catch (timeout: TimeoutCancellationException) {
            throw AssertionError("Timed out after ${timeoutMillis}ms. Last observed value: $lastSeen", timeout)
        }
    }

    @Test
    fun `AudioViewModel renames, rejects blank titles, clamps mic gain, and deletes clips`() = runBlocking {
        val viewModel = register(
            "audio",
            AudioViewModel(
                audioEngine = AudioCaptureEngine(context),
                preferences = preferences,
                repository = repository,
            ),
        )
        val collector = launch { viewModel.uiState.collect {} }
        try {
            val clipId = repository.saveRecording(
                AudioRecording(
                    title = "Initial Clip",
                    filePath = "/tmp/does_not_exist.wav",
                    durationMillis = 2_500L,
                    sizeBytes = 40_000L,
                    createdAtMillis = 1_700_000_000_000L,
                ),
            )
            assertTrue(clipId is AppResult.Success)
            val inserted = repository.observeRecordings().awaitFirst { it.isNotEmpty() }.single()
            assertEquals((clipId as AppResult.Success).data, inserted.id)

            // Blank rename must fail without mutating stored title.
            viewModel.renameClip(inserted, "   ")
            assertEquals("Initial Clip", repository.observeRecordings().awaitFirst { it.isNotEmpty() }.single().title)
            assertNotNull(viewModel.uiState.awaitFirst { it.feedbackMessage != null }.feedbackMessage)

            viewModel.consumeFeedback()
            viewModel.renameClip(inserted, "  Canyon Echo  ")
            val renamed = repository.observeRecordings().awaitFirst { it.singleOrNull()?.title == "Canyon Echo" }.single()
            assertEquals("Canyon Echo", renamed.title)

            viewModel.updateMicGain(150)
            assertEquals(100, preferences.preferencesFlow.awaitFirst { it.micGainPercent == 100 }.micGainPercent)

            viewModel.updateMicGain(2)
            assertEquals(10, preferences.preferencesFlow.awaitFirst { it.micGainPercent == 10 }.micGainPercent)

            viewModel.deleteClip(renamed)
            assertTrue(repository.observeRecordings().awaitFirst { it.isEmpty() }.isEmpty())
        } finally {
            collector.cancel()
        }
    }

    @Test
    fun `SettingsViewModel persists contrast mode, refreshes diagnostics, and clears logs`() = runBlocking {
        val viewModel = register(
            "settings",
            SettingsViewModel(
                preferences = preferences,
                repository = repository,
                storageInspector = StorageInspector(context),
                sensorSource = SensorTelemetrySource(context),
            ),
        )
        val collector = launch { viewModel.uiState.collect {} }
        try {
            viewModel.setThemeContrast(ThemeContrastMode.AMOLED)
            assertEquals(
                ThemeContrastMode.AMOLED,
                viewModel.uiState.awaitFirst { it.preferences.themeContrast == ThemeContrastMode.AMOLED }.preferences.themeContrast,
            )

            viewModel.setHardwareDialogVisible(true)
            assertTrue(viewModel.uiState.awaitFirst { it.showHardwareDialog }.showHardwareDialog)

            viewModel.clearLogs()
            assertEquals(0, viewModel.uiState.value.storageSummary.logCount)
        } finally {
            collector.cancel()
        }
    }

    @Test
    fun `SensorsViewModel clamps QNH pressure, ignores non-finite values, and caps sparkline samples`() = runBlocking {
        val viewModel = register(
            "sensors",
            SensorsViewModel(
                sensorSource = SensorTelemetrySource(context),
                locationSource = LocationSource(context),
                preferences = preferences,
                repository = repository,
            ),
        )
        val collector = launch { viewModel.uiState.collect {} }
        try {
            viewModel.setQnhDialogVisible(true)
            viewModel.updateQnhPressure(Float.NaN)
            assertEquals(OffStackPreferences.STANDARD_QNH_HPA, viewModel.uiState.value.qnhPressureHpa, 0.01f)

            viewModel.updateQnhPressure(500f)
            val lowState = viewModel.uiState.awaitFirst {
                it.qnhPressureHpa == OffStackPreferences.MIN_QNH_HPA && !it.showQnhDialog
            }
            assertFalse(lowState.showQnhDialog)

            viewModel.updateQnhPressure(1200f)
            assertEquals(
                OffStackPreferences.MAX_QNH_HPA,
                viewModel.uiState.awaitFirst { it.qnhPressureHpa == OffStackPreferences.MAX_QNH_HPA }.qnhPressureHpa,
                0.01f,
            )

            // Verify sparkline ring buffer cap and non-finite filtering.
            var samples = emptyList<Float>()
            repeat(40) { idx ->
                samples = SensorsViewModel.appendSample(samples, idx.toFloat())
            }
            samples = SensorsViewModel.appendSample(samples, null)
            samples = SensorsViewModel.appendSample(samples, Float.POSITIVE_INFINITY)
            assertEquals(SensorsViewModel.MAX_HISTORY_SAMPLES, samples.size)
            assertEquals(16f, samples.first(), 0.001f)
            assertEquals(39f, samples.last(), 0.001f)
        } finally {
            collector.cancel()
        }
    }

    @Test
    fun `MapViewModel imports GPX waypoints and route overlay, exports GPX, and clears overlay`() = runBlocking {
        val viewModel = register(
            "map",
            MapViewModel(
                locationSource = LocationSource(context),
                repository = repository,
                storageInspector = StorageInspector(context),
                preferences = preferences,
            ),
        )
        val collector = launch { viewModel.uiState.collect {} }
        try {
            val gpx = """
                <gpx version="1.1">
                  <wpt lat="14.5176" lon="121.0509"><name>Base</name></wpt>
                  <trk><trkseg>
                    <trkpt lat="14.5180" lon="121.0510"/>
                    <trkpt lat="14.5190" lon="121.0520"/>
                  </trkseg></trk>
                </gpx>
            """.trimIndent()

            viewModel.importGpxContent(gpx)

            val stateWithRoute = viewModel.uiState.awaitFirst { it.importedRoutePoints.size == 2 && it.waypoints.size == 1 }
            assertEquals("Base", stateWithRoute.waypoints.single().label)

            val exported = viewModel.buildGpxExport()
            assertTrue(exported.contains("<name>Base</name>"))

            viewModel.clearImportedRoute()
            assertTrue(viewModel.uiState.awaitFirst { it.importedRoutePoints.isEmpty() }.importedRoutePoints.isEmpty())
        } finally {
            collector.cancel()
        }
    }
}
