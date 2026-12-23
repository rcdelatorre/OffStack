package com.example.core.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.core.domain.model.AppPreferences
import com.example.core.domain.model.CoordinateFormat
import com.example.core.domain.model.ThemeContrastMode
import com.example.core.domain.util.LocalHostValidator
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.offStackDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "offstack_preferences",
)

/**
 * Typed wrapper around Jetpack DataStore Preferences for client-side toggles,
 * unit systems, contrast theme modes, QNH pressure calibration, and mic gain.
 */
class OffStackPreferences(
    private val context: Context,
    private val dataStoreOverride: DataStore<Preferences>? = null,
) {

    private val dataStore: DataStore<Preferences>
        get() = dataStoreOverride ?: context.offStackDataStore

    private object Keys {
        val THEME_CONTRAST = stringPreferencesKey("theme_contrast")
        val AUTO_SAVE_SENSOR_LOGS = booleanPreferencesKey("auto_save_sensor_logs")
        val KEEP_SCREEN_AWAKE = booleanPreferencesKey("keep_screen_awake")
        val USE_METRIC_UNITS = booleanPreferencesKey("use_metric_units")
        val MIC_GAIN_PERCENT = intPreferencesKey("mic_gain_percent")
        val SEA_LEVEL_PRESSURE_HPA = floatPreferencesKey("sea_level_pressure_hpa")
        val CALLSIGN = stringPreferencesKey("p2p_callsign")
        val ENCRYPTED_P2P_PASSPHRASE = stringPreferencesKey("encrypted_p2p_passphrase")
        val USE_TRUE_NORTH = booleanPreferencesKey("use_true_north")
        val AUTO_RECONNECT_P2P = booleanPreferencesKey("auto_reconnect_p2p")
        val LAST_P2P_HOST = stringPreferencesKey("last_p2p_host")
        val GPS_ONLY_MODE = booleanPreferencesKey("gps_only_mode")
        val COORDINATE_FORMAT = stringPreferencesKey("coordinate_format")
    }

    /** Continuously emits validated [AppPreferences], falling back cleanly on I/O errors. */
    val preferencesFlow: Flow<AppPreferences> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(androidx.datastore.preferences.core.emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { prefs ->
            val modeName = prefs[Keys.THEME_CONTRAST]
            val contrastMode = ThemeContrastMode.entries.firstOrNull { it.name == modeName }
                ?: ThemeContrastMode.OBSIDIAN

            AppPreferences(
                themeContrast = contrastMode,
                autoSaveSensorLogs = prefs[Keys.AUTO_SAVE_SENSOR_LOGS] ?: false,
                keepScreenAwake = prefs[Keys.KEEP_SCREEN_AWAKE] ?: true,
                useMetricUnits = prefs[Keys.USE_METRIC_UNITS] ?: true,
                micGainPercent = (prefs[Keys.MIC_GAIN_PERCENT] ?: 65).coerceIn(10, 100),
                seaLevelPressureHpa = (prefs[Keys.SEA_LEVEL_PRESSURE_HPA] ?: STANDARD_QNH_HPA)
                    .coerceIn(MIN_QNH_HPA, MAX_QNH_HPA),
                callsign = prefs[Keys.CALLSIGN]?.takeIf { it.isNotBlank() } ?: DEFAULT_CALLSIGN,
                encryptedP2pPassphrase = prefs[Keys.ENCRYPTED_P2P_PASSPHRASE].orEmpty(),
                useTrueNorth = prefs[Keys.USE_TRUE_NORTH] ?: false,
                autoReconnectP2p = prefs[Keys.AUTO_RECONNECT_P2P] ?: true,
                lastP2pHost = prefs[Keys.LAST_P2P_HOST].orEmpty(),
                gpsOnlyMode = prefs[Keys.GPS_ONLY_MODE] ?: false,
                coordinateFormat = CoordinateFormat.fromStorage(prefs[Keys.COORDINATE_FORMAT]),
            )
        }

    suspend fun setThemeContrast(mode: ThemeContrastMode) {
        dataStore.edit { it[Keys.THEME_CONTRAST] = mode.name }
    }

    suspend fun setAutoSaveSensorLogs(enabled: Boolean) {
        dataStore.edit { it[Keys.AUTO_SAVE_SENSOR_LOGS] = enabled }
    }

    suspend fun setKeepScreenAwake(enabled: Boolean) {
        dataStore.edit { it[Keys.KEEP_SCREEN_AWAKE] = enabled }
    }

    suspend fun setUseMetricUnits(metric: Boolean) {
        dataStore.edit { it[Keys.USE_METRIC_UNITS] = metric }
    }

    suspend fun setMicGainPercent(percent: Int) {
        dataStore.edit {
            it[Keys.MIC_GAIN_PERCENT] = percent.coerceIn(10, 100)
        }
    }

    suspend fun setSeaLevelPressureHpa(hpa: Float) {
        if (!hpa.isFinite()) return
        dataStore.edit {
            it[Keys.SEA_LEVEL_PRESSURE_HPA] = hpa.coerceIn(MIN_QNH_HPA, MAX_QNH_HPA)
        }
    }

    suspend fun setCallsign(raw: String) {
        val clean = raw
            .replace("|", " ")
            .replace("\n", " ")
            .replace("\r", " ")
            .trim()
            .take(MAX_CALLSIGN_CHARS)
            .ifEmpty { DEFAULT_CALLSIGN }
        dataStore.edit {
            it[Keys.CALLSIGN] = clean
        }
    }

    suspend fun setEncryptedP2pPassphrase(sealedBlob: String) {
        dataStore.edit {
            it[Keys.ENCRYPTED_P2P_PASSPHRASE] = sealedBlob
        }
    }

    suspend fun setUseTrueNorth(enabled: Boolean) {
        dataStore.edit {
            it[Keys.USE_TRUE_NORTH] = enabled
        }
    }

    suspend fun setAutoReconnectP2p(enabled: Boolean) {
        dataStore.edit {
            it[Keys.AUTO_RECONNECT_P2P] = enabled
        }
    }

    suspend fun setLastP2pHost(hostAddress: String) {
        val clean = hostAddress.trim().take(64)
        if (clean.isNotEmpty() && !LocalHostValidator.isAllowedLocalHost(clean)) return
        dataStore.edit {
            it[Keys.LAST_P2P_HOST] = clean
        }
    }

    suspend fun setGpsOnlyMode(enabled: Boolean) {
        dataStore.edit {
            it[Keys.GPS_ONLY_MODE] = enabled
        }
    }

    suspend fun setCoordinateFormat(format: CoordinateFormat) {
        dataStore.edit {
            it[Keys.COORDINATE_FORMAT] = format.name
        }
    }

    companion object {
        const val STANDARD_QNH_HPA = 1013.25f
        const val MIN_QNH_HPA = 870f
        const val MAX_QNH_HPA = 1085f
        const val DEFAULT_CALLSIGN = "Field-Node"
        const val MAX_CALLSIGN_CHARS = 24
    }
}
