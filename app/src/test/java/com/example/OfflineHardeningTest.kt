package com.example

import android.content.Context
import android.content.pm.ApplicationInfo
import androidx.test.core.app.ApplicationProvider
import com.example.core.domain.util.LocalHostValidator
import com.example.core.hardware.P2pSocketState
import com.example.core.hardware.WifiDirectMessagingEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OfflineHardeningTest {

    @Test
    fun `LocalHostValidator allows local IPv4 and IPv6 literals`() {
        val allowed = listOf(
            "127.0.0.1",
            "127.255.255.254",
            "10.0.0.1",
            "172.16.0.1",
            "172.31.255.254",
            "192.168.49.1",
            "169.254.12.34",
            "::1",
            "[::1]",
            "fe80::1",
            "fe80::1%wlan0",
            "[fe80::abcd:1234%p2p-wlan0-0]",
            "fc00::1",
            "fd12:3456:789a::1",
            "::ffff:192.168.49.1",
        )
        allowed.forEach { host ->
            assertTrue("Expected allowed local host: $host", LocalHostValidator.isAllowedLocalHost(host))
        }
    }

    @Test
    fun `LocalHostValidator rejects public IPs, hostnames, and malformed strings`() {
        val rejected = listOf(
            "",
            "   ",
            "example.com",
            "localhost",
            "8.8.8.8",
            "1.1.1.1",
            "0.0.0.0",
            "172.15.255.255",
            "172.32.0.1",
            "192.169.1.1",
            "224.0.0.1",
            "2001:4860:4860::8888",
            "::",
            "::ffff:8.8.8.8",
            "999.168.1.1",
            "192.168.1",
            "192.168.1.1:8988",
            "fe80:::1",
        )
        rejected.forEach { host ->
            assertFalse("Expected rejected host: $host", LocalHostValidator.isAllowedLocalHost(host))
        }
    }

    @Test
    fun `WifiDirectMessagingEngine blocks non-local targets and ignores non-local restored hosts`() {
        val engine = WifiDirectMessagingEngine(port = 0)
        try {
            engine.restoreLastHostAddress("8.8.8.8")
            assertNull(engine.lastHostAddress.value)

            engine.restoreLastHostAddress("example.com")
            assertNull(engine.lastHostAddress.value)

            engine.connectToHost("8.8.8.8")
            val state = engine.state.value
            assertTrue("Expected P2pSocketState.Error for public IP, got $state", state is P2pSocketState.Error)
            assertNull(engine.lastHostAddress.value)

            engine.restoreLastHostAddress("192.168.49.1")
            assertEquals("192.168.49.1", engine.lastHostAddress.value)
        } finally {
            engine.stop()
        }
    }

    @Test
    fun `AndroidManifest disables OS cloud auto-backup`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val allowBackup = (context.applicationInfo.flags and ApplicationInfo.FLAG_ALLOW_BACKUP) != 0
        assertFalse("FLAG_ALLOW_BACKUP must be false for strict offline posture", allowBackup)
    }
}
