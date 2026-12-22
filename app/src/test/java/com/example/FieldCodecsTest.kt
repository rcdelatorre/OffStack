package com.example

import com.example.core.common.AppResult
import com.example.core.domain.model.FieldWaypoint
import com.example.core.domain.model.SensorLogEntry
import com.example.core.domain.util.FieldExportCodec
import com.example.core.domain.util.GpxRouteParser
import com.example.core.domain.util.P2pMessageCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Unit tests covering RFC 4180 CSV serialization, GPX 1.1 export & hardened
 * pull-parsing (including XXE/size limits), and Wi-Fi Direct wire framing.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FieldCodecsTest {

    @Test
    fun `FieldExportCodec emits header and escapes commas, quotes, and formula prefixes`() {
        val log = SensorLogEntry(
            id = 7L,
            timestampMillis = 1_700_000_000_000L,
            elevationMeters = 450.25f,
            pressureHpa = 965.5f,
            temperatureCelsius = 18.4f,
            magneticFieldUt = 47.2f,
            illuminanceLux = 1200f,
            pitchDegrees = 2.1f,
            rollDegrees = -1.4f,
        )

        val csv = FieldExportCodec.sensorLogsToCsv(listOf(log))
        val lines = csv.trim().lines()
        assertEquals(2, lines.size)
        assertTrue(lines[0].startsWith("timestamp_utc,elevation_m,pressure_hpa"))
        assertTrue(lines[1].contains("450.25"))
        assertTrue(lines[1].contains("965.50"))

        assertEquals("'=CMD()", FieldExportCodec.escapeCsvField("=CMD()"))
        assertEquals("'+SUM(A1)", FieldExportCodec.escapeCsvField("+SUM(A1)"))
        assertEquals("'-1+1", FieldExportCodec.escapeCsvField("-1+1"))
        assertEquals("'@evil", FieldExportCodec.escapeCsvField("@evil"))
        assertEquals("\"alpha, \"\"beta\"\"\"", FieldExportCodec.escapeCsvField("alpha, \"beta\""))
    }

    @Test
    fun `FieldExportCodec serializes waypoints as valid XML-escaped GPX 1_1`() {
        val wp = FieldWaypoint(
            id = 1L,
            label = "Ridge & <Camp> \"A\"",
            note = "Water's edge",
            latitude = 14.5176,
            longitude = 121.0509,
            altitudeMeters = 240.5,
            createdAtMillis = 1_700_000_000_000L,
        )

        val gpx = FieldExportCodec.waypointsToGpx(listOf(wp))
        assertTrue(gpx.contains("version=\"1.1\""))
        assertTrue(gpx.contains("lat=\"14.517600\" lon=\"121.050900\""))
        assertTrue(gpx.contains("<ele>240.50</ele>"))
        assertTrue(gpx.contains("<name>Ridge &amp; &lt;Camp&gt; &quot;A&quot;</name>"))
        assertTrue(gpx.contains("<desc>Water&apos;s edge</desc>"))

        val reparsed = GpxRouteParser.parse(gpx)
        assertTrue(reparsed is AppResult.Success)
        val parsedWp = (reparsed as AppResult.Success).data.waypoints.single()
        assertEquals("Ridge & <Camp> \"A\"", parsedWp.label)
        assertEquals("Water's edge", parsedWp.note)
        assertEquals(14.5176, parsedWp.latitude, 0.0001)
    }

    @Test
    fun `GpxRouteParser parses waypoints, routes, and multi-segment tracks while skipping invalid coords`() {
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <gpx version="1.1">
              <wpt lat="14.5" lon="121.0">
                <ele>100</ele>
                <name>Trailhead</name>
                <desc>Start</desc>
              </wpt>
              <wpt lat="999" lon="121.0"><name>Invalid</name></wpt>
              <rte>
                <rtept lat="14.51" lon="121.01"/>
                <rtept lat="14.52" lon="121.02"/>
              </rte>
              <trk>
                <trkseg>
                  <trkpt lat="14.60" lon="121.10"/>
                  <trkpt lat="14.61" lon="121.11"/>
                </trkseg>
                <trkseg>
                  <trkpt lat="14.70" lon="121.20"/>
                </trkseg>
              </trk>
            </gpx>
        """.trimIndent()

        val result = GpxRouteParser.parse(xml)
        assertTrue(result is AppResult.Success)
        val data = (result as AppResult.Success).data
        assertEquals(1, data.waypoints.size)
        assertEquals("Trailhead", data.waypoints.single().label)
        assertEquals(5, data.routePoints.size)
        val segments = data.routePoints.map { it.segmentIndex }.distinct()
        assertEquals(3, segments.size)
    }

    @Test
    fun `GpxRouteParser rejects DOCTYPE, ENTITY declarations, blank input, and oversized XML`() {
        val xxe = "<!DOCTYPE gpx [<!ENTITY xxe SYSTEM \"file:///etc/passwd\">]><gpx/>"
        assertTrue(GpxRouteParser.parse(xxe) is AppResult.Error)
        assertTrue(GpxRouteParser.parse("<!ENTITY foo \"bar\"><gpx/>") is AppResult.Error)
        assertTrue(GpxRouteParser.parse("   ") is AppResult.Error)

        val huge = "a".repeat(GpxRouteParser.MAX_INPUT_CHARS + 1)
        assertTrue(GpxRouteParser.parse(huge) is AppResult.Error)
    }

    @Test
    fun `P2pMessageCodec round-trips messages, strips delimiters, caps length, and rejects malformed lines`() {
        val wire = P2pMessageCodec.encode("Node|One\nExtra", "Hello\r\nworld|check")
        assertTrue(!wire.contains('\n'))

        val decoded = P2pMessageCodec.decode(wire)
        assertNotNull(decoded)
        assertEquals("Node One Extra", decoded!!.sender)
        assertEquals("Hello  world check", decoded.body)

        assertNull(P2pMessageCodec.decode("no-separator-here"))
        assertNull(P2pMessageCodec.decode("sender|   "))
        assertNull(P2pMessageCodec.decode("|missing sender"))

        val longBody = "x".repeat(P2pMessageCodec.MAX_BODY_CHARS + 200)
        val longEncoded = P2pMessageCodec.encode("A".repeat(80), longBody)
        val longDecoded = P2pMessageCodec.decode(longEncoded)
        assertNotNull(longDecoded)
        assertEquals(P2pMessageCodec.MAX_SENDER_CHARS, longDecoded!!.sender.length)
        assertEquals(P2pMessageCodec.MAX_BODY_CHARS, longDecoded.body.length)
    }
}
