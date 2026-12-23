package com.example.core.domain.util

import com.example.core.domain.model.DispatchMessage
import com.example.core.domain.model.FieldWaypoint
import com.example.core.domain.model.RfSignal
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

    /** Serializes local P2P dispatch messages to a readable plain-text UTC log. */
    fun dispatchMessagesToText(messages: List<DispatchMessage>): String {
        val isoFormatter = utcIsoFormatter()
        val builder = StringBuilder()
        builder.appendLine("OffStack Dispatch Log (${messages.size} message(s))")
        builder.appendLine("=============================================")

        messages.forEach { msg ->
            val stamp = isoFormatter.format(Date(msg.timestampMillis))
            val direction = if (msg.isSelf) "OUT" else "IN"
            val readableBody = if (msg.body.startsWith("VOICEREF:")) {
                "[Voice Note]"
            } else {
                msg.body
            }
            builder.appendLine("[$stamp] [$direction | ${msg.transport} | ${msg.deliveryStatus}] ${msg.sender}: $readableBody")
        }

        return builder.toString()
    }

    /** Serializes captured RF scan signals to formula-injection-safe RFC 4180 CSV. */
    fun rfSignalsToCsv(signals: List<RfSignal>): String {
        val builder = StringBuilder()
        builder.appendLine("id,ssid,radio_type,band,channel,frequency_mhz,rssi_dbm,strength_percent,secured")

        signals.forEach { sig ->
            builder.append(escapeCsvField(sig.id)).append(',')
            builder.append(escapeCsvField(sig.ssid)).append(',')
            builder.append(sig.radioType.name).append(',')
            builder.append(escapeCsvField(sig.band.label)).append(',')
            builder.append(escapeCsvField(sig.channelLabel)).append(',')
            builder.append(sig.frequencyMhz).append(',')
            builder.append(sig.rssiDbm).append(',')
            builder.append(sig.strengthPercent).append(',')
            builder.append(sig.isSecured)
            builder.appendLine()
        }

        return builder.toString()
    }

    /** Computed min/max/avg summary for a single numeric sensor series. */
    data class MetricRange(val min: Float, val max: Float, val avg: Float)

    /** Aggregate telemetry summary across a list of sensor snapshots. */
    data class SensorLogSummary(
        val count: Int,
        val elevationMeters: MetricRange?,
        val temperatureCelsius: MetricRange?,
        val emfUt: MetricRange?,
        val illuminanceLux: MetricRange?,
    )

    /** Computes finite min/max/average ranges across persisted sensor log entries. */
    fun computeSensorLogSummary(logs: List<SensorLogEntry>): SensorLogSummary {
        fun rangeOf(values: List<Float>): MetricRange? {
            val finite = values.filter { it.isFinite() }
            if (finite.isEmpty()) return null
            return MetricRange(
                min = finite.minOrNull() ?: 0f,
                max = finite.maxOrNull() ?: 0f,
                avg = finite.average().toFloat(),
            )
        }
        return SensorLogSummary(
            count = logs.size,
            elevationMeters = rangeOf(logs.mapNotNull { it.elevationMeters }),
            temperatureCelsius = rangeOf(logs.mapNotNull { it.temperatureCelsius }),
            emfUt = rangeOf(logs.mapNotNull { it.magneticFieldUt }),
            illuminanceLux = rangeOf(logs.mapNotNull { it.illuminanceLux }),
        )
    }

    /** Serializes persisted sensor telemetry snapshots to a readable plain-text UTC log. */
    fun sensorLogsToText(logs: List<SensorLogEntry>, metricUnits: Boolean = true): String {
        val isoFormatter = utcIsoFormatter()
        val summary = computeSensorLogSummary(logs)
        val builder = StringBuilder()
        builder.appendLine("OffStack Sensor Logbook (${logs.size} entry/entries)")
        builder.appendLine("=============================================")

        summary.elevationMeters?.let { r ->
            val unit = if (metricUnits) "m" else "ft"
            val f = if (metricUnits) 1f else 3.28084f
            builder.appendLine(String.format(Locale.US, "Elevation: min %.1f %s | avg %.1f %s | max %.1f %s", r.min * f, unit, r.avg * f, unit, r.max * f, unit))
        }
        summary.temperatureCelsius?.let { r ->
            val unit = if (metricUnits) "°C" else "°F"
            fun conv(c: Float) = if (metricUnits) c else c * 9f / 5f + 32f
            builder.appendLine(String.format(Locale.US, "Temp:      min %.1f %s | avg %.1f %s | max %.1f %s", conv(r.min), unit, conv(r.avg), unit, conv(r.max), unit))
        }
        summary.emfUt?.let { r ->
            builder.appendLine(String.format(Locale.US, "EMF:       min %.1f uT | avg %.1f uT | max %.1f uT", r.min, r.avg, r.max))
        }
        summary.illuminanceLux?.let { r ->
            builder.appendLine(String.format(Locale.US, "Light:     min %.0f lx | avg %.0f lx | max %.0f lx", r.min, r.avg, r.max))
        }
        if (logs.isNotEmpty()) builder.appendLine("---------------------------------------------")

        logs.forEach { entry ->
            val stamp = isoFormatter.format(Date(entry.timestampMillis))
            val elev = entry.elevationMeters?.let {
                if (metricUnits) String.format(Locale.US, "%.1f m", it) else String.format(Locale.US, "%.1f ft", it * 3.28084f)
            } ?: "N/A"
            val temp = entry.temperatureCelsius?.let {
                if (metricUnits) String.format(Locale.US, "%.1f °C", it) else String.format(Locale.US, "%.1f °F", it * 9f / 5f + 32f)
            } ?: "N/A"
            val emf = entry.magneticFieldUt?.let { String.format(Locale.US, "%.1f uT", it) } ?: "N/A"
            val lux = entry.illuminanceLux?.let { String.format(Locale.US, "%.0f lx", it) } ?: "N/A"
            builder.appendLine(
                String.format(
                    Locale.US,
                    "[%s] Elev %s | Temp %s | EMF %s | Lux %s | P %.1f° R %.1f°",
                    stamp,
                    elev,
                    temp,
                    emf,
                    lux,
                    entry.pitchDegrees,
                    entry.rollDegrees,
                ),
            )
        }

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
