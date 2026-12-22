package com.example.core.domain.util

/**
 * Pure, DNS-free validator restricting Wi-Fi Direct P2P TCP socket targets to
 * local-only numeric IP literals (loopback, link-local, RFC 1918 private LAN,
 * and IPv6 ULA). Hostnames and public routable addresses are rejected without
 * issuing any DNS lookup.
 */
object LocalHostValidator {

    /**
     * Returns true if [rawHost] is a valid numeric IPv4 or IPv6 literal within
     * a local/private/loopback range suitable for offline peer-to-peer links.
     */
    fun isAllowedLocalHost(rawHost: String): Boolean {
        val trimmed = rawHost.trim()
        if (trimmed.isEmpty() || trimmed.length > 64) return false

        val unbracketed = if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
            trimmed.substring(1, trimmed.length - 1)
        } else {
            trimmed
        }

        // Strip optional IPv6 zone identifier (e.g., fe80::1%wlan0 or %p2p-wlan0-0).
        val hostPart = unbracketed.substringBefore('%')
        if (hostPart.isEmpty()) return false

        return if (':' in hostPart) {
            isAllowedLocalIpv6(hostPart)
        } else {
            parseIpv4Octets(hostPart)?.let(::isAllowedLocalIpv4) ?: false
        }
    }

    private fun parseIpv4Octets(host: String): IntArray? {
        val parts = host.split('.')
        if (parts.size != 4) return null
        val octets = IntArray(4)
        for (i in 0 until 4) {
            val part = parts[i]
            if (part.isEmpty() || part.length > 3 || !part.all { it in '0'..'9' }) return null
            val value = part.toIntOrNull() ?: return null
            if (value !in 0..255) return null
            octets[i] = value
        }
        return octets
    }

    private fun isAllowedLocalIpv4(octets: IntArray): Boolean {
        val o0 = octets[0]
        val o1 = octets[1]
        return when {
            o0 == 127 -> true // Loopback 127.0.0.0/8
            o0 == 10 -> true // Private 10.0.0.0/8
            o0 == 172 && o1 in 16..31 -> true // Private 172.16.0.0/12
            o0 == 192 && o1 == 168 -> true // Private 192.168.0.0/16 (Wi-Fi Direct GO 192.168.49.1)
            o0 == 169 && o1 == 254 -> true // Link-local 169.254.0.0/16
            else -> false
        }
    }

    private fun isAllowedLocalIpv6(host: String): Boolean {
        // Handle IPv4-mapped IPv6 literals such as ::ffff:192.168.49.1.
        if ('.' in host) {
            val lastColon = host.lastIndexOf(':')
            if (lastColon < 0) return false
            val mappedIpv4 = parseIpv4Octets(host.substring(lastColon + 1)) ?: return false
            val prefix = host.substring(0, lastColon + 1) + "0:0"
            val hextets = parseIpv6Hextets(prefix) ?: return false
            val isIpv4Mapped = (0..4).all { hextets[it] == 0 } && hextets[5] == 0xFFFF
            return isIpv4Mapped && isAllowedLocalIpv4(mappedIpv4)
        }

        val hextets = parseIpv6Hextets(host) ?: return false
        val isLoopback = (0..6).all { hextets[it] == 0 } && hextets[7] == 1
        if (isLoopback) return true

        val first = hextets[0]
        val isLinkLocal = (first and 0xFFC0) == 0xFE80 // fe80::/10
        val isUniqueLocal = (first and 0xFE00) == 0xFC00 // fc00::/7
        return isLinkLocal || isUniqueLocal
    }

    private fun parseIpv6Hextets(input: String): IntArray? {
        if (input.isEmpty() || !input.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' || it == ':' }) {
            return null
        }
        val compressionSplit = input.split("::")
        if (compressionSplit.size > 2) return null

        val result = IntArray(8)
        if (compressionSplit.size == 1) {
            val groups = input.split(':')
            if (groups.size != 8) return null
            for (i in 0 until 8) {
                result[i] = parseHextet(groups[i]) ?: return null
            }
            return result
        }

        val leftGroups = if (compressionSplit[0].isEmpty()) emptyList() else compressionSplit[0].split(':')
        val rightGroups = if (compressionSplit[1].isEmpty()) emptyList() else compressionSplit[1].split(':')
        if (leftGroups.size + rightGroups.size >= 8) return null

        for (i in leftGroups.indices) {
            result[i] = parseHextet(leftGroups[i]) ?: return null
        }
        val rightStart = 8 - rightGroups.size
        for (i in rightGroups.indices) {
            result[rightStart + i] = parseHextet(rightGroups[i]) ?: return null
        }
        return result
    }

    private fun parseHextet(group: String): Int? {
        if (group.isEmpty() || group.length > 4) return null
        return group.toIntOrNull(16)?.takeIf { it in 0..0xFFFF }
    }
}
