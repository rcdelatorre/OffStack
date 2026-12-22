package com.example.core.domain.util

import com.example.core.domain.model.FieldWaypoint
import com.example.core.domain.model.SensorLogEntry
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Pure Kotlin serializers for exporting OffStack records into portable,
 * zero-network open formats (RFC 4180 CSV and GPX 1.1 XML).
 */
object FieldExportCodec {

    private const val CSV_HEADER =
        "timestamp_utc,elevation_m,pressure_hpa,temperature_c,emf_ut,illuminance_lux,pitch_deg,roll_deg"

    /** Serializes persisted sensor telemetry snapshots to RFC 4180 CSV. */
    fun sensorLogsToCsv(logs: List<SensorLogEntry>): String {
        val isoFormatter = utcIsoFormatter()
        val builder = StringBuilder()
        builder.appendLine(CSV_HEADER)

        logs.forEach { entry ->
            builder.append(isoFormatter.format(Date(entry.timestampMillis))).append(',')
            builder.append(formatOptionalFloat(entry.elevationMeters)).append(',')
            builder.append(formatOptionalFloat(entry.pressureHpa)).append(',')
            builder.append(formatOptionalFloat(entry.temperatureCelsius)).append(',')
            builder.append(formatOptionalFloat(entry.magneticFieldUt)).append(',')
            builder.append(formatOptionalFloat(entry.illuminanceLux)).append(',')
            builder.append(String.format(Locale.US, "%.2f", entry.pitchDegrees)).append(',')
            builder.append(String.format(Locale.US, "%.2f", entry.rollDegrees))
            builder.appendLine()
        }

        return builder.toString()
    }

    /**
     * Escapes a single CSV field and neutralizes spreadsheet formula injection
     * prefixes (`=`, `+`, `-`, `@`, tab, CR) when exporting free-text metadata.
     */
    fun escapeCsvField(raw: String): String {
        val neutralized = if (raw.isNotEmpty() && raw[0] in charArrayOf('=', '+', '-', '@', '\t', '\r')) {
            "'$raw"
        } else {
            raw
        }

        val needsQuotes = neutralized.contains(',') ||
            neutralized.contains('"') ||
            neutralized.contains('\n') ||
            neutralized.contains('\r')

        return if (needsQuotes) {
            "\"${neutralized.replace("\"", "\"\"")}\""
        } else {
            neutralized
        }
    }

    /** Serializes offline waypoints into standards-compliant GPX 1.1 XML. */
    fun waypointsToGpx(waypoints: List<FieldWaypoint>, creator: String = "OffStack Android"): String {
        val isoFormatter = utcIsoFormatter()
        val builder = StringBuilder()

        builder.appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
        builder.appendLine(
            """<gpx version="1.1" creator="${escapeXml(creator)}" xmlns="http://www.topografix.com/GPX/1/1">""",
        )

        waypoints.forEach { wp ->
            builder.appendLine(
                String.format(
                    Locale.US,
                    """  <wpt lat="%.6f" lon="%.6f">""",
                    wp.latitude,
                    wp.longitude,
                ),
            )

            wp.altitudeMeters?.let { alt ->
                builder.appendLine(String.format(Locale.US, "    <ele>%.2f</ele>", alt))
            }

            builder.appendLine("    <time>${isoFormatter.format(Date(wp.createdAtMillis))}</time>")
            builder.appendLine("    <name>${escapeXml(wp.label)}</name>")

            if (wp.note.isNotBlank()) {
                builder.appendLine("    <desc>${escapeXml(wp.note)}</desc>")
            }

            builder.appendLine("  </wpt>")
        }

        builder.appendLine("</gpx>")
        return builder.toString()
    }

    /** Serializes recorded GNSS breadcrumbs into a GPX 1.1 track (`<trk>`). */
    fun trackPointsToGpx(
        trackPoints: List<com.example.core.domain.model.TrackPoint>,
        trackName: String = "OffStack Field Track",
        creator: String = "OffStack Android",
    ): String {
        val isoFormatter = utcIsoFormatter()
        val builder = StringBuilder()

        builder.appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
        builder.appendLine(
            """<gpx version="1.1" creator="${escapeXml(creator)}" xmlns="http://www.topografix.com/GPX/1/1">""",
        )
        builder.appendLine("  <trk>")
        builder.appendLine("    <name>${escapeXml(trackName)}</name>")
        builder.appendLine("    <trkseg>")

        trackPoints.forEach { pt ->
            builder.appendLine(
                String.format(
                    Locale.US,
                    """      <trkpt lat="%.6f" lon="%.6f">""",
                    pt.latitude,
                    pt.longitude,
                ),
            )
            pt.altitudeMeters?.let { alt ->
                builder.appendLine(String.format(Locale.US, "        <ele>%.2f</ele>", alt))
            }
            builder.appendLine("        <time>${isoFormatter.format(Date(pt.timestampMillis))}</time>")
            builder.appendLine("      </trkpt>")
        }

        builder.appendLine("    </trkseg>")
        builder.appendLine("  </trk>")
        builder.appendLine("</gpx>")
        return builder.toString()
    }

    /** Serializes both saved waypoints (`<wpt>`) and recorded track points (`<trk>`) in one GPX 1.1 file. */
    fun waypointsAndTrackToGpx(
        waypoints: List<FieldWaypoint>,
        trackPoints: List<com.example.core.domain.model.TrackPoint>,
        trackName: String = "OffStack Field Track",
        creator: String = "OffStack Android",
    ): String {
        val isoFormatter = utcIsoFormatter()
        val builder = StringBuilder()

        builder.appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
        builder.appendLine(
            """<gpx version="1.1" creator="${escapeXml(creator)}" xmlns="http://www.topografix.com/GPX/1/1">""",
        )

        waypoints.forEach { wp ->
            builder.appendLine(
                String.format(Locale.US, """  <wpt lat="%.6f" lon="%.6f">""", wp.latitude, wp.longitude),
            )
            wp.altitudeMeters?.let { alt ->
                builder.appendLine(String.format(Locale.US, "    <ele>%.2f</ele>", alt))
            }
            builder.appendLine("    <time>${isoFormatter.format(Date(wp.createdAtMillis))}</time>")
            builder.appendLine("    <name>${escapeXml(wp.label)}</name>")
            if (wp.note.isNotBlank()) {
                builder.appendLine("    <desc>${escapeXml(wp.note)}</desc>")
            }
            builder.appendLine("  </wpt>")
        }

        if (trackPoints.isNotEmpty()) {
            builder.appendLine("  <trk>")
            builder.appendLine("    <name>${escapeXml(trackName)}</name>")
            builder.appendLine("    <trkseg>")
            trackPoints.forEach { pt ->
                builder.appendLine(
                    String.format(Locale.US, """      <trkpt lat="%.6f" lon="%.6f">""", pt.latitude, pt.longitude),
                )
                pt.altitudeMeters?.let { alt ->
                    builder.appendLine(String.format(Locale.US, "        <ele>%.2f</ele>", alt))
                }
                builder.appendLine("        <time>${isoFormatter.format(Date(pt.timestampMillis))}</time>")
                builder.appendLine("      </trkpt>")
            }
            builder.appendLine("    </trkseg>")
            builder.appendLine("  </trk>")
        }

        builder.appendLine("</gpx>")
        return builder.toString()
    }

    /** Escapes XML special characters to prevent malformed output or injection. */
    fun escapeXml(raw: String): String {
        return raw
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;")
    }

    private fun formatOptionalFloat(value: Float?): String {
        if (value == null || !value.isFinite()) return ""
        return String.format(Locale.US, "%.2f", value)
    }

    private fun utcIsoFormatter(): SimpleDateFormat {
        return SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
    }
}
