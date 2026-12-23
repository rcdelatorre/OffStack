package com.example.core.domain.model

/** Contrast palette option persisted via Jetpack DataStore. */
enum class ThemeContrastMode(val displayName: String) {
    OBSIDIAN("Obsidian"),
    AMOLED("AMOLED"),
    DYNAMIC("Dynamic"),
}

/** Preferred global coordinate display format persisted via Jetpack DataStore. */
enum class CoordinateFormat(val label: String) {
    DD("DD"),
    DMS("DMS"),
    UTM("UTM"),
    MGRS("MGRS");

    fun next(): CoordinateFormat = entries[(ordinal + 1) % entries.size]

    companion object {
        fun fromStorage(raw: String?): CoordinateFormat =
            entries.firstOrNull { it.name == raw } ?: DD
    }
}

/** Persisted user preferences for OffStack. */
data class AppPreferences(
    val themeContrast: ThemeContrastMode = ThemeContrastMode.OBSIDIAN,
    val autoSaveSensorLogs: Boolean = false,
    val keepScreenAwake: Boolean = true,
    val useMetricUnits: Boolean = true,
    val micGainPercent: Int = 65,
    val seaLevelPressureHpa: Float = 1013.25f,
    val callsign: String = "Field-Node",
    val encryptedP2pPassphrase: String = "",
    val useTrueNorth: Boolean = false,
    val autoReconnectP2p: Boolean = true,
    val lastP2pHost: String = "",
    val gpsOnlyMode: Boolean = false,
    val coordinateFormat: CoordinateFormat = CoordinateFormat.DD,
)

/** Gear & safety checklist categories stored persistently in Room. */
enum class ChecklistCategory(val label: String) {
    ESSENTIALS("Essentials"),
    NAVIGATION("Navigation"),
    SHELTER("Shelter"),
    WATER_FOOD("Water/Food"),
    MEDICAL("Medical"),
    COMMS("Comms"),
    TOOLS("Tools");

    companion object {
        fun fromStorage(raw: String): ChecklistCategory {
            return entries.firstOrNull { it.name.equals(raw.trim(), ignoreCase = true) } ?: ESSENTIALS
        }
    }
}

/** Persistent offline field checklist or gear-kit entry. */
data class ChecklistItem(
    val id: Long = 0L,
    val title: String,
    val category: ChecklistCategory = ChecklistCategory.ESSENTIALS,
    val isChecked: Boolean = false,
    val createdAtMillis: Long = System.currentTimeMillis(),
)

/** Local network interface inspection record. */
data class NetworkInterfaceInfo(
    val name: String,
    val displayName: String,
    val addresses: List<String>,
    val isUp: Boolean,
    val isLoopback: Boolean,
)

/** Result of checking active local network connectivity without cloud calls. */
data class NetworkDiagnosticsReport(
    val isOnline: Boolean,
    val transportLabel: String,
    val interfaces: List<NetworkInterfaceInfo>,
    val gatewayAddress: String?,
    val gatewayReachable: Boolean?,
    val checkedAtMillis: Long,
)

/** Disk storage breakdown computed from real app files and database size. */
data class StorageSummary(
    val totalBytes: Long,
    val recordingsBytes: Long,
    val databaseBytes: Long,
    val mapArchivesBytes: Long,
    val recordingCount: Int,
    val logCount: Int,
)

/** Categories for the offline unit and coordinate converter. */
enum class ConverterCategory {
    COORDINATES,
    ELEVATION,
    TEMPERATURE,
    PRESSURE,
}

/** Connectivity badge status reflected in the Top App Bar. */
enum class NetworkBadgeState {
    ZERO_NETWORK,
    LOCAL_LINK,
    CONNECTED,
}
