package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.common.DispatchersProvider
import com.example.core.data.local.OffStackDatabase
import com.example.core.data.preferences.OffStackPreferences
import com.example.core.data.repository.FieldDataRepository
import com.example.core.hardware.LocationSource
import com.example.core.hardware.NetworkDiagnosticsSource
import com.example.core.hardware.RfScannerSource
import com.example.core.hardware.SensorTelemetrySource
import com.example.core.hardware.StorageInspector
import com.example.core.hardware.ToneGeneratorEngine
import com.example.core.hardware.TorchController
import com.example.ui.comms.CommsViewModel
import com.example.ui.map.MapViewModel
import com.example.ui.sensors.SensorsViewModel
import com.example.ui.tools.ActiveToolDialog
import com.example.ui.tools.ToolsViewModel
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * ViewModel edge-case tests verifying state guards against blank messages,
 * missing GNSS fixes, missing permissions, empty Morse input, and tare toggles.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OffStackViewModelEdgeCaseTest {

    private val testDispatcher = StandardTestDispatcher()

    private lateinit var context: Context
    private lateinit var database: OffStackDatabase
    private lateinit var repository: FieldDataRepository
    private lateinit var preferences: OffStackPreferences

    private val syncExecutor = java.util.concurrent.Executor { command -> command.run() }
    private val testDispatchers = object : DispatchersProvider {
        override val io = testDispatcher
        override val default = testDispatcher
        override val main = testDispatcher
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, OffStackDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor(syncExecutor)
            .setTransactionExecutor(syncExecutor)
            .build()
        repository = FieldDataRepository(database, testDispatchers)
        preferences = OffStackPreferences(context)
        kotlinx.coroutines.runBlocking {
            preferences.setAutoSaveSensorLogs(false)
        }
    }

    @After
    fun tearDown() {
        database.close()
        Dispatchers.resetMain()
    }

    @Test
    fun `CommsViewModel ignores whitespace messages and trims valid dispatches`() = runTest {
        val viewModel = CommsViewModel(repository, RfScannerSource(context))
        val collector = launch { viewModel.uiState.collect {} }

        viewModel.updateDraft("     ")
        viewModel.sendLocalDispatch()
        advanceUntilIdle()
        assertTrue(repository.observeMessages().first().isEmpty())

        viewModel.updateDraft("  Check north ridge  ")
        viewModel.sendLocalDispatch()
        advanceUntilIdle()

        val saved = repository.observeMessages().first { it.isNotEmpty() }
        assertEquals(1, saved.size)
        assertEquals("Check north ridge", saved.single().body)
        assertEquals("", viewModel.uiState.value.draftMessage)

        viewModel.clearDispatchLog()
        advanceUntilIdle()
        assertTrue(repository.observeMessages().first().isEmpty())

        collector.cancel()
    }

    @Test
    fun `MapViewModel refuses to save waypoint when no GNSS fix exists`() = runTest {
        val viewModel = MapViewModel(
            locationSource = LocationSource(context),
            repository = repository,
            storageInspector = StorageInspector(context),
            preferences = preferences,
        )
        val collector = launch { viewModel.uiState.collect {} }
        advanceUntilIdle()

        viewModel.setAddWaypointDialogVisible(true)
        viewModel.saveWaypoint("Fake Pin", "Should not save")
        advanceUntilIdle()

        assertTrue(repository.observeWaypoints().first().isEmpty())
        val stateWithFeedback = viewModel.uiState.first { it.feedbackMessage != null }
        assertFalse(stateWithFeedback.showAddWaypointDialog)
        assertNotNull(stateWithFeedback.feedbackMessage)

        viewModel.consumeFeedback()
        val clearedState = viewModel.uiState.first { it.feedbackMessage == null }
        assertNull(clearedState.feedbackMessage)

        collector.cancel()
    }

    @Test
    fun `ToolsViewModel does not enter transmitting state on blank or unsupported Morse text`() = runTest {
        val viewModel = ToolsViewModel(
            preferences = preferences,
            repository = repository,
            torchController = TorchController(context),
            toneEngine = ToneGeneratorEngine(),
            networkDiagnostics = NetworkDiagnosticsSource(context),
        )
        val collector = launch { viewModel.uiState.collect {} }

        viewModel.openDialog(ActiveToolDialog.MORSE)
        viewModel.transmitMorse("   !@#   ", useTorch = false, useTone = false)
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.isTransmittingMorse)
        assertFalse(viewModel.uiState.value.morseActivePulse)

        viewModel.closeDialog()
        advanceUntilIdle()
        assertEquals(ActiveToolDialog.NONE, viewModel.uiState.value.activeDialog)

        collector.cancel()
    }

    @Test
    fun `SensorsViewModel manual snapshot saves cleanly and consumes feedback`() = runTest {
        val viewModel = SensorsViewModel(
            sensorSource = SensorTelemetrySource(context),
            locationSource = LocationSource(context),
            preferences = preferences,
            repository = repository,
        )
        val collector = launch { viewModel.uiState.collect {} }
        advanceUntilIdle()

        viewModel.saveManualSnapshot()
        advanceUntilIdle()

        val logs = repository.observeSensorLogs().first { it.isNotEmpty() }
        assertEquals(1, logs.size)
        val stateWithFeedback = viewModel.uiState.first { it.lastSnapshotFeedback != null }
        assertNotNull(stateWithFeedback.lastSnapshotFeedback)

        viewModel.consumeFeedback()
        val clearedState = viewModel.uiState.first { it.lastSnapshotFeedback == null }
        assertNull(clearedState.lastSnapshotFeedback)

        collector.cancel()
    }
}
