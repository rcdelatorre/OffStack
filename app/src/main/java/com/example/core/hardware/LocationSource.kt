package com.example.core.hardware

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import androidx.core.content.ContextCompat
import com.example.core.domain.model.GnssFix
import com.example.core.domain.model.GnssStatus
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/**
 * Wraps Android's native [LocationManager] to emit live offline GNSS fixes without
 * requiring Google Play Services or network connectivity.
 */
class LocationSource(private val context: Context) {

    private val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager

    /** Returns true when either fine or coarse runtime location permission is granted. */
    fun hasLocationPermission(): Boolean {
        val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION)
        val coarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION)
        return fine == PackageManager.PERMISSION_GRANTED || coarse == PackageManager.PERMISSION_GRANTED
    }

    /** Returns true if at least one hardware or passive location provider is enabled. */
    fun isProviderEnabled(): Boolean {
        val gps = runCatching { locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER) }.getOrDefault(false)
        val network = runCatching { locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER) }.getOrDefault(false)
        return gps || network
    }

    /** Emits paired status and optional [GnssFix] snapshots while collected. */
    @SuppressLint("MissingPermission")
    fun observeLocation(): Flow<Pair<GnssStatus, GnssFix?>> = callbackFlow {
        if (!hasLocationPermission()) {
            trySend(GnssStatus.NO_PERMISSION to null)
            awaitClose {}
            return@callbackFlow
        }

        if (!isProviderEnabled()) {
            trySend(GnssStatus.PROVIDER_DISABLED to null)
        } else {
            trySend(GnssStatus.SEARCHING to null)
        }

        // Seed with the most recent cached fix if available so coordinates appear immediately.
        val lastKnown = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
            .mapNotNull { provider ->
                runCatching { locationManager.getLastKnownLocation(provider) }.getOrNull()
            }
            .maxByOrNull { it.time }

        if (lastKnown != null) {
            trySend(GnssStatus.LOCKED to lastKnown.toGnssFix())
        }

        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                trySend(GnssStatus.LOCKED to location.toGnssFix())
            }

            override fun onProviderEnabled(provider: String) {
                trySend(GnssStatus.SEARCHING to null)
            }

            override fun onProviderDisabled(provider: String) {
                if (!isProviderEnabled()) {
                    trySend(GnssStatus.PROVIDER_DISABLED to null)
                }
            }

            @Deprecated("Deprecated in Java")
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {
                // Retained for API 24-28 compatibility.
            }
        }

        val providers = buildList {
            if (runCatching { locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER) }.getOrDefault(false)) {
                add(LocationManager.GPS_PROVIDER)
            }
            if (runCatching { locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER) }.getOrDefault(false)) {
                add(LocationManager.NETWORK_PROVIDER)
            }
        }

        providers.forEach { provider ->
            runCatching {
                locationManager.requestLocationUpdates(
                    provider,
                    UPDATE_MIN_TIME_MS,
                    UPDATE_MIN_DISTANCE_M,
                    listener,
                    Looper.getMainLooper(),
                )
            }
        }

        awaitClose {
            runCatching { locationManager.removeUpdates(listener) }
        }
    }

    private fun Location.toGnssFix(): GnssFix = GnssFix(
        latitude = latitude,
        longitude = longitude,
        altitudeMeters = if (hasAltitude()) altitude else null,
        accuracyMeters = if (hasAccuracy()) accuracy else 0f,
        bearingDegrees = if (hasBearing()) bearing else null,
        speedMetersPerSecond = if (hasSpeed()) speed else null,
        provider = provider ?: "gps",
        timestampMillis = time,
    )

    companion object {
        private const val UPDATE_MIN_TIME_MS = 1500L
        private const val UPDATE_MIN_DISTANCE_M = 1.0f
    }
}
