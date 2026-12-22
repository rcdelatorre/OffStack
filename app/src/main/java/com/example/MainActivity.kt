package com.example

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.audio.AudioViewModel
import com.example.ui.comms.CommsViewModel
import com.example.ui.map.MapViewModel
import com.example.ui.navigation.OffStackApp
import com.example.ui.sensors.SensorsViewModel
import com.example.ui.settings.SettingsViewModel
import com.example.ui.tools.ToolsViewModel

/**
 * Single-activity entry point for OffStack configuring edge-to-edge dark system
 * bars and instantiating feature ViewModels via constructor injection.
 */
class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Match dark Obsidian surface seamlessly behind status and navigation bars.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )

        val container = (application as OffStackApplication).container

        setContent {
            val sensorsViewModel: SensorsViewModel = viewModel(
                factory = simpleFactory {
                    SensorsViewModel(
                        sensorSource = container.sensorTelemetrySource,
                        locationSource = container.locationSource,
                        preferences = container.preferences,
                        repository = container.repository,
                    )
                },
            )

            val commsViewModel: CommsViewModel = viewModel(
                factory = simpleFactory {
                    CommsViewModel(
                        repository = container.repository,
                        rfScanner = container.rfScannerSource,
                        messagingEngine = container.wifiDirectMessagingEngine,
                        preferences = container.preferences,
                        audioEngine = container.audioCaptureEngine,
                    )
                },
            )

            val mapViewModel: MapViewModel = viewModel(
                factory = simpleFactory {
                    MapViewModel(
                        locationSource = container.locationSource,
                        repository = container.repository,
                        storageInspector = container.storageInspector,
                        preferences = container.preferences,
                        sensorSource = container.sensorTelemetrySource,
                    )
                },
            )

            val audioViewModel: AudioViewModel = viewModel(
                factory = simpleFactory {
                    AudioViewModel(
                        audioEngine = container.audioCaptureEngine,
                        preferences = container.preferences,
                        repository = container.repository,
                    )
                },
            )

            val toolsViewModel: ToolsViewModel = viewModel(
                factory = simpleFactory {
                    ToolsViewModel(
                        preferences = container.preferences,
                        repository = container.repository,
                        torchController = container.torchController,
                        toneEngine = container.toneGeneratorEngine,
                        networkDiagnostics = container.networkDiagnosticsSource,
                    )
                },
            )

            val settingsViewModel: SettingsViewModel = viewModel(
                factory = simpleFactory {
                    SettingsViewModel(
                        preferences = container.preferences,
                        repository = container.repository,
                        storageInspector = container.storageInspector,
                        sensorSource = container.sensorTelemetrySource,
                    )
                },
            )

            OffStackApp(
                container = container,
                sensorsViewModel = sensorsViewModel,
                commsViewModel = commsViewModel,
                mapViewModel = mapViewModel,
                audioViewModel = audioViewModel,
                toolsViewModel = toolsViewModel,
                settingsViewModel = settingsViewModel,
            )
        }
    }

    private fun <T : ViewModel> simpleFactory(creator: () -> T): ViewModelProvider.Factory {
        return object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <VM : ViewModel> create(modelClass: Class<VM>): VM = creator() as VM
        }
    }
}
