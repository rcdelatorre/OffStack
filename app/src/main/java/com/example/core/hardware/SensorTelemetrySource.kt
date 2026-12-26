package com.example.core.hardware

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.BatteryManager
import android.os.Handler
import android.os.HandlerThread
import com.example.core.domain.model.ElevationSource
import com.example.core.domain.model.HardwareSensorInfo
import com.example.core.domain.model.SensorTelemetry
import com.example.core.domain.model.TemperatureSource
import com.example.core.domain.util.SignalProcessing
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.shareIn

/**
 * Streams real environmental and inertial telemetry from Android's [SensorManager].
 * Uses a single shared background [HandlerThread] stream so concurrent observers
 * (e.g. during tab crossfades) never register duplicate hardware listeners or block
 * the main thread. Missing sensors are represented explicitly as `null`.
 */
class SensorTelemetrySource(private val context: Context) {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager

    private val pressureSensor: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_PRESSURE)
    private val ambientTempSensor: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_AMBIENT_TEMPERATURE)
    private val magnetSensor: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)
    private val lightSensor: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_LIGHT)
    private val rotationSensor: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    private val accelerometerSensor: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

    private val sharedScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val sharedTelemetryFlow: Flow<SensorTelemetry> by lazy {
        createRawTelemetryFlow().shareIn(
            scope = sharedScope,
            started = SharingStarted.WhileSubscribed(stopTimeoutMillis = 0L, replayExpirationMillis = 0L),
            replay = 1,
        )
    }

    /** Observes live hardware telemetry while at least one collector remains active. */
    fun observeTelemetry(): Flow<SensorTelemetry> = sharedTelemetryFlow

    private fun createRawTelemetryFlow(): Flow<SensorTelemetry> = callbackFlow {
        val sensorThread = HandlerThread("OffStackSensors").apply { start() }
        val sensorHandler = Handler(sensorThread.looper)

        var elevationMeters: Float? = null
        var pressureHpa: Float? = null
        var temperatureCelsius: Float? = null
        var tempSource = TemperatureSource.UNAVAILABLE
        var magneticUt: Float? = null
        var peakMagneticUt = 0f
        var illuminanceLux: Float? = null
        var pitchDeg = 0f
        var rollDeg = 0f
        var azimuthDeg = 0f

        val rotationMatrix = FloatArray(9)
        val orientationAngles = FloatArray(3)
        val lastAccel = FloatArray(3)
        val lastMagnet = FloatArray(3)
        var hasAccelSample = false
        var hasMagnetSample = false
        var lastEmitMillis = 0L

        fun smoothAzimuth(previous: Float, incoming: Float): Float {
            val normalizedIncoming = (incoming + 360f) % 360f
            var delta = normalizedIncoming - previous
            if (delta > 180f) delta -= 360f
            if (delta < -180f) delta += 360f
            return (previous + 0.25f * delta + 360f) % 360f
        }

        fun emitSnapshot(force: Boolean = false) {
            val now = System.currentTimeMillis()
            if (!force && now - lastEmitMillis < MIN_EMIT_INTERVAL_MS) return

            lastEmitMillis = now
            trySend(
                SensorTelemetry(
                    elevationMeters = elevationMeters,
                    elevationSource = if (elevationMeters != null) ElevationSource.BAROMETER else ElevationSource.UNAVAILABLE,
                    pressureHpa = pressureHpa,
                    temperatureCelsius = temperatureCelsius,
                    temperatureSource = tempSource,
                    magneticFieldUt = magneticUt,
                    peakMagneticFieldUt = peakMagneticUt,
                    illuminanceLux = illuminanceLux,
                    pitchDegrees = pitchDeg,
                    rollDegrees = rollDeg,
                    azimuthDegrees = azimuthDeg,
                    hasBarometer = pressureSensor != null,
                    hasAmbientTemp = ambientTempSensor != null,
                    hasMagnetometer = magnetSensor != null,
                    hasLightSensor = lightSensor != null,
                    hasAttitudeSensor = rotationSensor != null || accelerometerSensor != null,
                    updatedAtMillis = now,
                ),
            )
        }

        // Register battery temperature listener as honest fallback when ambient probe is absent.
        val batteryReceiver = if (ambientTempSensor == null) {
            object : BroadcastReceiver() {
                override fun onReceive(ctx: Context?, intent: Intent?) {
                    val tenthsCelsius = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
                        ?: Int.MIN_VALUE
                    if (tenthsCelsius != Int.MIN_VALUE) {
                        temperatureCelsius = tenthsCelsius / 10f
                        tempSource = TemperatureSource.BATTERY_THERMAL
                        emitSnapshot(force = true)
                    }
                }
            }.also { receiver ->
                val stickyIntent = runCatching {
                    context.registerReceiver(
                        receiver,
                        IntentFilter(Intent.ACTION_BATTERY_CHANGED),
                        null,
                        sensorHandler,
                    )
                }.getOrElse {
                    context.registerReceiver(
                        receiver,
                        IntentFilter(Intent.ACTION_BATTERY_CHANGED),
                    )
                }
                val initialTenths = stickyIntent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
                    ?: Int.MIN_VALUE
                if (initialTenths != Int.MIN_VALUE) {
                    temperatureCelsius = initialTenths / 10f
                    tempSource = TemperatureSource.BATTERY_THERMAL
                }
            }
        } else {
            null
        }

        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                when (event.sensor.type) {
                    Sensor.TYPE_PRESSURE -> {
                        val hpa = event.values[0]
                        pressureHpa = hpa
                        elevationMeters = SensorManager.getAltitude(
                            SensorManager.PRESSURE_STANDARD_ATMOSPHERE,
                            hpa,
                        )
                    }

                    Sensor.TYPE_AMBIENT_TEMPERATURE -> {
                        temperatureCelsius = event.values[0]
                        tempSource = TemperatureSource.AMBIENT_SENSOR
                    }

                    Sensor.TYPE_MAGNETIC_FIELD -> {
                        System.arraycopy(event.values, 0, lastMagnet, 0, 3)
                        hasMagnetSample = true

                        val magnitude = SignalProcessing.computeVectorMagnitude(
                            event.values[0],
                            event.values[1],
                            event.values[2],
                        )
                        magneticUt = magnitude
                        if (magnitude > peakMagneticUt) {
                            peakMagneticUt = magnitude
                        }

                        if (rotationSensor == null && hasAccelSample) {
                            if (SensorManager.getRotationMatrix(rotationMatrix, null, lastAccel, lastMagnet)) {
                                SensorManager.getOrientation(rotationMatrix, orientationAngles)
                                val rawAzimuth = Math.toDegrees(orientationAngles[0].toDouble()).toFloat()
                                azimuthDeg = smoothAzimuth(azimuthDeg, rawAzimuth)
                            }
                        }
                    }

                    Sensor.TYPE_LIGHT -> {
                        illuminanceLux = event.values[0]
                    }

                    Sensor.TYPE_ROTATION_VECTOR -> {
                        SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
                        SensorManager.getOrientation(rotationMatrix, orientationAngles)
                        val rawAzimuth = Math.toDegrees(orientationAngles[0].toDouble()).toFloat()
                        val rawPitch = Math.toDegrees(orientationAngles[1].toDouble()).toFloat()
                        val rawRoll = Math.toDegrees(orientationAngles[2].toDouble()).toFloat()
                        azimuthDeg = smoothAzimuth(azimuthDeg, rawAzimuth)
                        pitchDeg = SignalProcessing.lowPassFilter(pitchDeg, rawPitch, alpha = ATTITUDE_LPF_ALPHA)
                        rollDeg = SignalProcessing.lowPassFilter(rollDeg, rawRoll, alpha = ATTITUDE_LPF_ALPHA)
                    }

                    Sensor.TYPE_ACCELEROMETER -> {
                        System.arraycopy(event.values, 0, lastAccel, 0, 3)
                        hasAccelSample = true

                        if (rotationSensor == null) {
                            val (rawPitch, rawRoll) = SignalProcessing.computeTiltFromAccelerometer(
                                event.values[0],
                                event.values[1],
                                event.values[2],
                            )
                            pitchDeg = SignalProcessing.lowPassFilter(pitchDeg, rawPitch, alpha = ATTITUDE_LPF_ALPHA)
                            rollDeg = SignalProcessing.lowPassFilter(rollDeg, rawRoll, alpha = ATTITUDE_LPF_ALPHA)

                            if (hasMagnetSample && SensorManager.getRotationMatrix(rotationMatrix, null, lastAccel, lastMagnet)) {
                                SensorManager.getOrientation(rotationMatrix, orientationAngles)
                                val rawAzimuth = Math.toDegrees(orientationAngles[0].toDouble()).toFloat()
                                azimuthDeg = smoothAzimuth(azimuthDeg, rawAzimuth)
                            }
                        }
                    }
                }

                emitSnapshot()
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
                // Accuracy updates do not mutate telemetry values directly.
            }
        }

        // Fast sampling for inertial attitude/heading; UI-appropriate cadence for slow environmental probes.
        val envSampling = SensorManager.SENSOR_DELAY_UI
        val attitudeSampling = SensorManager.SENSOR_DELAY_GAME
        pressureSensor?.let { sensorManager.registerListener(listener, it, envSampling, sensorHandler) }
        ambientTempSensor?.let { sensorManager.registerListener(listener, it, envSampling, sensorHandler) }
        magnetSensor?.let { sensorManager.registerListener(listener, it, envSampling, sensorHandler) }
        lightSensor?.let { sensorManager.registerListener(listener, it, envSampling, sensorHandler) }
        rotationSensor?.let { sensorManager.registerListener(listener, it, attitudeSampling, sensorHandler) }
        if (rotationSensor == null) {
            accelerometerSensor?.let { sensorManager.registerListener(listener, it, attitudeSampling, sensorHandler) }
        }

        // Emit initial availability snapshot immediately so UI renders accurate badges.
        emitSnapshot(force = true)

        awaitClose {
            sensorManager.unregisterListener(listener)
            batteryReceiver?.let { receiver ->
                runCatching { context.unregisterReceiver(receiver) }
            }
            runCatching { sensorThread.quitSafely() }
        }
    }

    /** Returns an inventory of every physical and fused sensor installed on the device. */
    fun getHardwareInventory(): List<HardwareSensorInfo> {
        return sensorManager.getSensorList(Sensor.TYPE_ALL)
            .sortedBy { it.name.lowercase() }
            .map { sensor ->
                HardwareSensorInfo(
                    name = sensor.name,
                    vendor = sensor.vendor.ifBlank { "Unknown" },
                    typeLabel = sensor.stringType.substringAfterLast('.').replace('_', ' '),
                    maxRange = sensor.maximumRange,
                    resolution = sensor.resolution,
                    powerMa = sensor.power,
                )
            }
    }

    companion object {
        private const val MIN_EMIT_INTERVAL_MS = 33L
        private const val ATTITUDE_LPF_ALPHA = 0.28f
    }
}
