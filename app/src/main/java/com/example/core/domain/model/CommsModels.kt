package com.example.core.domain.model

/** Active sub-tab inside the Comms screen. */
enum class CommsTab {
    MESH,
    RF_SCANNER,
}

/** Delivery lifecycle labels persisted alongside outgoing P2P messages. */
object DeliveryStatus {
    const val LOCAL = "LOCAL"
    const val PENDING = "PENDING"
    const val SENT = "SENT"
    const val DELIVERED = "DELIVERED"
    const val FAILED = "FAILED"
}

/** Represents a local dispatch or Wi-Fi Direct message persisted in Room. */
data class DispatchMessage(
    val id: Long = 0L,
    val sender: String,
    val body: String,
    val timestampMillis: Long,
    val isSelf: Boolean,
    val transport: String = "Local Log",
    val msgId: String = "",
    val deliveryStatus: String = DeliveryStatus.LOCAL,
)

/** Discovered Wi-Fi Direct peer metadata. */
data class MeshPeer(
    val deviceName: String,
    val deviceAddress: String,
    val statusLabel: String,
)

/** Real RF signal captured from the Android Wi-Fi or Bluetooth scanner. */
data class RfSignal(
    val id: String,
    val ssid: String,
    val radioType: RadioType,
    val channelLabel: String,
    val rssiDbm: Int,
    val strengthPercent: Int,
    val isSecured: Boolean,
)

/** Radio family for an observed RF signal. */
enum class RadioType {
    WIFI,
    BLUETOOTH,
}

/** Live status of the Wi-Fi Direct discovery controller. */
enum class PeerDiscoveryState {
    IDLE,
    DISCOVERING,
    UNAVAILABLE,
}
