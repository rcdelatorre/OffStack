package com.example

import android.app.Application
import com.example.core.common.DefaultDispatchersProvider
import com.example.core.common.DispatchersProvider
import com.example.core.data.local.OffStackDatabase
import com.example.core.data.preferences.OffStackPreferences
import com.example.core.data.repository.FieldDataRepository
import com.example.core.hardware.AudioCaptureEngine
import com.example.core.hardware.LocationSource
import com.example.core.hardware.NetworkDiagnosticsSource
import com.example.core.hardware.RfScannerSource
import com.example.core.hardware.SensorTelemetrySource
import com.example.core.hardware.StorageInspector
import com.example.core.hardware.ToneGeneratorEngine
import com.example.core.hardware.TorchController
import com.example.core.hardware.WifiDirectMessagingEngine

/**
 * Lightweight manual dependency injection container scoped to the application
 * lifecycle. Keeps ViewModels cleanly constructor-injected without heavy DI
 * framework overhead or reflection.
 */
class AppContainer(application: Application) {

    val dispatchers: DispatchersProvider = DefaultDispatchersProvider()

    val database: OffStackDatabase by lazy { OffStackDatabase.create(application) }

    val preferences: OffStackPreferences by lazy { OffStackPreferences(application) }

    val repository: FieldDataRepository by lazy {
        FieldDataRepository(
            database = database,
            dispatchers = dispatchers,
        )
    }

    val sensorTelemetrySource: SensorTelemetrySource by lazy { SensorTelemetrySource(application) }

    val locationSource: LocationSource by lazy { LocationSource(application) }

    val audioCaptureEngine: AudioCaptureEngine by lazy { AudioCaptureEngine(application) }

    val rfScannerSource: RfScannerSource by lazy { RfScannerSource(application) }

    val wifiDirectMessagingEngine: WifiDirectMessagingEngine by lazy { WifiDirectMessagingEngine() }

    val torchController: TorchController by lazy { TorchController(application) }

    val toneGeneratorEngine: ToneGeneratorEngine by lazy { ToneGeneratorEngine() }

    val networkDiagnosticsSource: NetworkDiagnosticsSource by lazy { NetworkDiagnosticsSource(application) }

    val storageInspector: StorageInspector by lazy { StorageInspector(application) }
}

/** Custom [Application] entry point holding the shared [AppContainer]. */
class OffStackApplication : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
