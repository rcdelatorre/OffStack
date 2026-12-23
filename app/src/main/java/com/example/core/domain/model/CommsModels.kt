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

/** Wi-Fi frequency band bucket for RF scanner filtering. */
enum class RfBand(val label: String) {
    ALL("All"),
    GHZ_2_4("2.4 GHz"),
    GHZ_5("5 GHz"),
    GHZ_6("6 GHz"),
    OTHER("Other");

    companion object {
        fun fromFrequencyMhz(freqMhz: Int, channelLabel: String = ""): RfBand {
            return when (freqMhz) {
                in 2400..2500 -> GHZ_2_4
                in 5150..5924 -> GHZ_5
                in 5925..7125 -> GHZ_6
                else -> inferFromChannelLabel(channelLabel)
            }
        }

        private fun inferFromChannelLabel(channelLabel: String): RfBand {
            val ch = Regex("""Ch\s+(\d+)""", RegexOption.IGNORE_CASE)
                .find(channelLabel)
                ?.groupValues?.getOrNull(1)
                ?.toIntOrNull()
            if (ch != null) {
                return when (ch) {
                    in 1..14 -> GHZ_2_4
                    in 32..177 -> GHZ_5
                    else -> OTHER
                }
            }
            val mhz = Regex("""(\d{4})\s*MHz""", RegexOption.IGNORE_CASE)
                .find(channelLabel)
                ?.groupValues?.getOrNull(1)
                ?.toIntOrNull()
            return when (mhz) {
                in 2400..2500 -> GHZ_2_4
                in 5150..5924 -> GHZ_5
                in 5925..7125 -> GHZ_6
                else -> OTHER
            }
        }
    }
}

/** Real RF signal captured from the Android Wi-Fi or Bluetooth scanner. */
data class RfSignal(
    val id: String,
    val ssid: String,
    val radioType: RadioType,
    val channelLabel: String,
    val rssiDbm: Int,
    val strengthPercent: Int,
    val isSecured: Boolean,
    val frequencyMhz: Int = 0,
) {
    val band: RfBand
        get() = RfBand.fromFrequencyMhz(frequencyMhz, channelLabel)
}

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
