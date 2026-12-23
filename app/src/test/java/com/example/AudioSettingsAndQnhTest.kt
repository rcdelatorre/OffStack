package com.example

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.UUID
import java.util.concurrent.Executor

/**
 * Tests covering Audio clip management & gain persistence, Settings contrast &
 * diagnostics, Sensors QNH calibration & sparkline ring cap, and Map GPX import.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AudioSettingsAndQnhTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val testDispatcher = UnconfinedTestDispatcher()
    private val syncExecutor = Executor { command -> command.run() }

    private lateinit var context: Context
    private lateinit var database: OffStackDatabase
    private lateinit var repository: FieldDataRepository
    private lateinit var dataStoreScope: CoroutineScope
    private lateinit var preferences: OffStackPreferences
    private lateinit var viewModelStore: ViewModelStore

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        context = ApplicationProvider.getApplicationContext()
        viewModelStore = ViewModelStore()
        database = Room.inMemoryDatabaseBuilder(context, OffStackDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor(syncExecutor)
            .setTransactionExecutor(syncExecutor)
            .build()
        repository = FieldDataRepository(database, DefaultDispatchersProvider())
        dataStoreScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        val testDataStore = PreferenceDataStoreFactory.create(
            scope = dataStoreScope,
            produceFile = { tempFolder.newFile("offstack_prefs_${UUID.randomUUID()}.preferences_pb") },
        )
        preferences = OffStackPreferences(context, dataStoreOverride = testDataStore)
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
        dataStoreScope.cancel()
        database.close()
        Dispatchers.resetMain()
    }

    private fun <T : ViewModel> register(key: String, viewModel: T): T {
        viewModelStore.put(key, viewModel)
        return viewModel
    }

    private suspend fun <T> Flow<T>.awaitFirst(
        timeoutMillis: Long = 10_000L,
        predicate: (T) -> Boolean,
    ): T = withContext(Dispatchers.Default.limitedParallelism(1)) {
        withTimeout(timeoutMillis) { first(predicate) }
    }

    @Test
    fun `AudioViewModel renames, rejects blank titles, clamps mic gain, and deletes clips`() = runTest {
        val viewModel = register(
            "audio",
            AudioViewModel(
                audioEngine = AudioCaptureEngine(context),
                preferences = preferences,
                repository = repository,
            ),
        )
        backgroundScope.launch { viewModel.uiState.collect {} }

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
        advanceUntilIdle()
        assertEquals("Initial Clip", repository.observeRecordings().awaitFirst { it.isNotEmpty() }.single().title)
        assertNotNull(viewModel.uiState.awaitFirst { it.feedbackMessage != null }.feedbackMessage)

        viewModel.consumeFeedback()
        viewModel.renameClip(inserted, "  Canyon Echo  ")
        advanceUntilIdle()
        val renamed = repository.observeRecordings().awaitFirst { it.singleOrNull()?.title == "Canyon Echo" }.single()
        assertEquals("Canyon Echo", renamed.title)

        viewModel.updateMicGain(150)
        advanceUntilIdle()
        assertEquals(100, preferences.preferencesFlow.awaitFirst { it.micGainPercent == 100 }.micGainPercent)

        viewModel.updateMicGain(2)
        advanceUntilIdle()
        assertEquals(10, preferences.preferencesFlow.awaitFirst { it.micGainPercent == 10 }.micGainPercent)

        viewModel.deleteClip(renamed)
        advanceUntilIdle()
        assertTrue(repository.observeRecordings().awaitFirst { it.isEmpty() }.isEmpty())
    }

    @Test
    fun `SettingsViewModel persists contrast mode, refreshes diagnostics, and clears logs`() = runTest {
        val viewModel = register(
            "settings",
            SettingsViewModel(
                preferences = preferences,
                repository = repository,
                storageInspector = StorageInspector(context),
                sensorSource = SensorTelemetrySource(context),
            ),
        )
        backgroundScope.launch { viewModel.uiState.collect {} }

        viewModel.setThemeContrast(ThemeContrastMode.AMOLED)
        advanceUntilIdle()
        assertEquals(
            ThemeContrastMode.AMOLED,
            viewModel.uiState.awaitFirst { it.preferences.themeContrast == ThemeContrastMode.AMOLED }.preferences.themeContrast,
        )

        viewModel.setHardwareDialogVisible(true)
        advanceUntilIdle()
        assertTrue(viewModel.uiState.awaitFirst { it.showHardwareDialog }.showHardwareDialog)

        viewModel.clearLogs()
        advanceUntilIdle()
        assertEquals(0, viewModel.uiState.value.storageSummary.logCount)
    }

    @Test
    fun `SensorsViewModel clamps QNH pressure, ignores non-finite values, and caps sparkline samples`() = runTest {
        val viewModel = register(
            "sensors",
            SensorsViewModel(
                sensorSource = SensorTelemetrySource(context),
                locationSource = LocationSource(context),
                preferences = preferences,
                repository = repository,
            ),
        )
        backgroundScope.launch { viewModel.uiState.collect {} }

        viewModel.setQnhDialogVisible(true)
        viewModel.updateQnhPressure(Float.NaN)
        advanceUntilIdle()
        assertEquals(OffStackPreferences.STANDARD_QNH_HPA, viewModel.uiState.value.qnhPressureHpa, 0.01f)

        viewModel.updateQnhPressure(500f)
        advanceUntilIdle()
        val lowState = viewModel.uiState.awaitFirst {
            it.qnhPressureHpa == OffStackPreferences.MIN_QNH_HPA && !it.showQnhDialog
        }
        assertFalse(lowState.showQnhDialog)

        viewModel.updateQnhPressure(1200f)
        advanceUntilIdle()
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
    }

    @Test
    fun `MapViewModel imports GPX waypoints and route overlay, exports GPX, and clears overlay`() = runTest {
        val viewModel = register(
            "map",
            MapViewModel(
                locationSource = LocationSource(context),
                repository = repository,
                storageInspector = StorageInspector(context),
                preferences = preferences,
            ),
        )
        backgroundScope.launch { viewModel.uiState.collect {} }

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
        advanceUntilIdle()

        val stateWithRoute = viewModel.uiState.awaitFirst { it.importedRoutePoints.size == 2 && it.waypoints.size == 1 }
        assertEquals("Base", stateWithRoute.waypoints.single().label)

        val exported = viewModel.buildGpxExport()
        assertTrue(exported.contains("<name>Base</name>"))

        viewModel.clearImportedRoute()
        advanceUntilIdle()
        assertTrue(viewModel.uiState.awaitFirst { it.importedRoutePoints.isEmpty() }.importedRoutePoints.isEmpty())
    }
}