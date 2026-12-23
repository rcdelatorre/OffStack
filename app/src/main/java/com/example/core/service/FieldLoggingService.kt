package com.example.core.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.example.MainActivity
import com.example.OffStackApplication
import com.example.R
import com.example.core.domain.model.SensorLogEntry
import com.example.core.domain.model.TrackPoint
import com.example.core.domain.util.CoordinateConverter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale

/** Live point count and distance recorded during the current foreground session. */
data class TrackSessionStats(
    val pointCount: Int = 0,
    val distanceMeters: Double = 0.0,
)

/**
 * Play-policy-compliant foreground service (`foregroundServiceType="location"`)
 * that keeps GNSS breadcrumb track recording and periodic sensor snapshot
 * logging alive when OffStack moves to the background or the screen turns off.
 */
class FieldLoggingService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var locationJob: Job? = null
    private var sensorJob: Job? = null

    @Volatile
    private var latestTelemetry: SensorLogEntry? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }

        ensureNotificationChannel()
        val notification = buildNotification("Recording GPS track & sensor snapshots offline")

        val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        } else {
            0
        }

        runCatching {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgsType)
        }.onFailure {
            _isRunning.value = false
            stopSelf()
            return START_NOT_STICKY
        }

        if (!_isRunning.value) {
            _isRunning.value = true
            startBackgroundCollectors()
        }

        return START_STICKY
    }

    private fun startBackgroundCollectors() {
        val container = (application as? OffStackApplication)?.container ?: run {
            stopSelf()
            return
        }

        // Reset live session stats when starting a fresh logging run.
        _sessionStats.value = TrackSessionStats()
        updateNotification(formatSessionNotification(0, 0.0, useMetric = true))

        // Record GNSS breadcrumbs into Room whenever a valid fix arrives.
        locationJob?.cancel()
        locationJob = serviceScope.launch {
            var lastRecordedMillis = 0L
            var prevLat: Double? = null
            var prevLon: Double? = null
            var sessionPoints = 0
            var sessionDistanceMeters = 0.0

            @OptIn(ExperimentalCoroutinesApi::class)
            val locationUpdates = container.preferences.preferencesFlow
                .map { it.gpsOnlyMode }
                .distinctUntilChanged()
                .flatMapLatest { gpsOnly -> container.locationSource.observeLocation(gpsOnly) }

            locationUpdates.collect { (_, fix) ->
                if (fix == null) return@collect
                val now = System.currentTimeMillis()
                if (now - lastRecordedMillis < TRACK_SAMPLE_INTERVAL_MS) return@collect
                lastRecordedMillis = now

                val lastLat = prevLat
                val lastLon = prevLon
                if (lastLat != null && lastLon != null) {
                    val seg = CoordinateConverter.distanceMeters(lastLat, lastLon, fix.latitude, fix.longitude)
                    if (seg.isFinite() && seg >= 0.0) {
                        sessionDistanceMeters += seg
                    }
                }
                prevLat = fix.latitude
                prevLon = fix.longitude
                sessionPoints += 1

                container.repository.saveTrackPoint(
                    TrackPoint(
                        latitude = fix.latitude,
                        longitude = fix.longitude,
                        altitudeMeters = fix.altitudeMeters,
                        accuracyMeters = fix.accuracyMeters,
                        timestampMillis = now,
                    ),
                )

                val useMetric = runCatching {
                    container.preferences.preferencesFlow.first().useMetricUnits
                }.getOrDefault(true)

                _sessionStats.value = TrackSessionStats(
                    pointCount = sessionPoints,
                    distanceMeters = sessionDistanceMeters,
                )
                updateNotification(formatSessionNotification(sessionPoints, sessionDistanceMeters, useMetric))
            }
        }

        // Keep the latest hardware snapshot warm and persist every 15 seconds.
        sensorJob?.cancel()
        sensorJob = serviceScope.launch {
            launch {
                container.sensorTelemetrySource.observeTelemetry().collect { t ->
                    latestTelemetry = SensorLogEntry(
                        timestampMillis = System.currentTimeMillis(),
                        elevationMeters = t.elevationMeters,
                        pressureHpa = t.pressureHpa,
                        temperatureCelsius = t.temperatureCelsius,
                        magneticFieldUt = t.magneticFieldUt,
                        illuminanceLux = t.illuminanceLux,
                        pitchDegrees = t.pitchDegrees,
                        rollDegrees = t.rollDegrees,
                    )
                }
            }

            while (isActive) {
                delay(SENSOR_LOG_INTERVAL_MS)
                latestTelemetry?.let { snapshot ->
                    container.repository.saveSensorLog(
                        snapshot.copy(timestampMillis = System.currentTimeMillis()),
                    )
                }
            }
        }
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Field Tracking & Logging",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Active offline GPS breadcrumb recording and sensor telemetry logging"
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(contentText: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val stopIntent = Intent(this, FieldLoggingService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPending = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("OffStack Field Logger Active")
            .setContentText(contentText)
            .setContentIntent(openPending)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .addAction(0, "Stop", stopPending)
            .build()
    }

    private fun updateNotification(contentText: String) {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        runCatching {
            manager.notify(NOTIFICATION_ID, buildNotification(contentText))
        }
    }

    override fun onDestroy() {
        _isRunning.value = false
        _sessionStats.value = TrackSessionStats()
        locationJob?.cancel()
        sensorJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "com.example.action.START_FIELD_LOGGING"
        const val ACTION_STOP = "com.example.action.STOP_FIELD_LOGGING"
        private const val CHANNEL_ID = "offstack_field_logging"
        private const val NOTIFICATION_ID = 4102
        private const val TRACK_SAMPLE_INTERVAL_MS = 5_000L
        private const val SENSOR_LOG_INTERVAL_MS = 15_000L

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        private val _sessionStats = MutableStateFlow(TrackSessionStats())
        val sessionStats: StateFlow<TrackSessionStats> = _sessionStats.asStateFlow()

        /** Formats compact live tracking metrics for the ongoing foreground notification. */
        internal fun formatSessionNotification(
            pointCount: Int,
            distanceMeters: Double,
            useMetric: Boolean,
        ): String {
            val distanceLabel = if (useMetric) {
                if (distanceMeters >= 1000.0) {
                    String.format(Locale.US, "%.2f km", distanceMeters / 1000.0)
                } else {
                    String.format(Locale.US, "%.0f m", distanceMeters)
                }
            } else {
                val feet = CoordinateConverter.metersToFeet(distanceMeters)
                if (feet >= 5280.0) {
                    String.format(Locale.US, "%.2f mi", feet / 5280.0)
                } else {
                    String.format(Locale.US, "%.0f ft", feet)
                }
            }
            val ptLabel = if (pointCount == 1) "1 pt" else "$pointCount pts"
            return "$ptLabel • $distanceLabel recorded offline"
        }

        fun start(context: Context) {
            val intent = Intent(context, FieldLoggingService::class.java).apply {
                action = ACTION_START
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, FieldLoggingService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }
}
