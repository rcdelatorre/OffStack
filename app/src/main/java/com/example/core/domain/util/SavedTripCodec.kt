package com.example.core.domain.util

import com.example.core.domain.model.TrackPoint
import org.json.JSONArray
import org.json.JSONObject

/**
 * Pure serializer/deserializer for compact [TrackPoint] arrays stored inside
 * Room's `saved_trips.pointsJson` column using Android's built-in `org.json`.
 */
object SavedTripCodec {

    private const val KEY_LAT = "lat"
    private const val KEY_LON = "lon"
    private const val KEY_ALT = "alt"
    private const val KEY_ACC = "acc"
    private const val KEY_TS = "ts"

    /** Encodes finite, bounds-checked track points into a compact JSON array string. */
    fun encodePoints(points: List<TrackPoint>): String {
        val array = JSONArray()
        points.forEach { pt ->
            if (!pt.latitude.isFinite() || pt.latitude !in -90.0..90.0) return@forEach
            if (!pt.longitude.isFinite() || pt.longitude !in -180.0..180.0) return@forEach
            val obj = JSONObject()
            obj.put(KEY_LAT, pt.latitude)
            obj.put(KEY_LON, pt.longitude)
            pt.altitudeMeters?.takeIf { it.isFinite() }?.let { obj.put(KEY_ALT, it) }
            val safeAcc = if (pt.accuracyMeters.isFinite() && pt.accuracyMeters >= 0f) {
                pt.accuracyMeters.toDouble()
            } else {
                0.0
            }
            obj.put(KEY_ACC, safeAcc)
            obj.put(KEY_TS, pt.timestampMillis)
            array.put(obj)
        }
        return array.toString()
    }

    /** Decodes a JSON array back into [TrackPoint] rows, skipping malformed entries safely. */
    fun decodePoints(json: String): List<TrackPoint> {
        if (json.isBlank()) return emptyList()
        return runCatching {
            val array = JSONArray(json)
            val result = ArrayList<TrackPoint>(array.length())
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val lat = obj.optDouble(KEY_LAT, Double.NaN)
                val lon = obj.optDouble(KEY_LON, Double.NaN)
                if (!lat.isFinite() || lat !in -90.0..90.0) continue
                if (!lon.isFinite() || lon !in -180.0..180.0) continue
                val alt = if (obj.has(KEY_ALT) && !obj.isNull(KEY_ALT)) {
                    obj.optDouble(KEY_ALT, Double.NaN).takeIf { it.isFinite() }
                } else {
                    null
                }
                val accRaw = obj.optDouble(KEY_ACC, 0.0)
                val acc = if (accRaw.isFinite() && accRaw >= 0.0) accRaw.toFloat() else 0f
                val ts = obj.optLong(KEY_TS, 0L)
                result.add(
                    TrackPoint(
                        id = 0L,
                        latitude = lat,
                        longitude = lon,
                        altitudeMeters = alt,
                        accuracyMeters = acc,
                        timestampMillis = ts,
                    ),
                )
            }
            result
        }.getOrDefault(emptyList())
    }

    /** Sanitizes a saved trip title for use as a portable `.gpx` filename stem. */
    fun sanitizeFileStem(name: String): String {
        val cleaned = name.trim()
            .lowercase()
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')
            .take(40)
        return cleaned.ifEmpty { "offstack_trip" }
    }
}
