package com.example.core.domain.util

import com.example.core.common.AppResult
import com.example.core.domain.model.FieldWaypoint
import com.example.core.domain.model.GpxRoutePoint
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.StringReader

/** Parsed GPX document containing imported waypoints and route/track polylines. */
data class ParsedGpxDocument(
    val waypoints: List<FieldWaypoint>,
    val routePoints: List<GpxRoutePoint>,
)

/**
 * Hardened pull-based GPX 1.1 parser for importing offline routes and waypoints
 * onto the tactical grid. Rejects DOCTYPE/entity expansion and caps total point
 * count to protect memory budgets on field devices.
 */
object GpxRouteParser {

    const val MAX_POINTS = 5_000
    const val MAX_INPUT_CHARS = 2_000_000

    fun parse(xmlContent: String): AppResult<ParsedGpxDocument> {
        if (xmlContent.isBlank()) {
            return AppResult.Error("GPX file is empty.")
        }

        if (xmlContent.length > MAX_INPUT_CHARS) {
            return AppResult.Error("GPX file exceeds safe size limit.")
        }

        // Defend against XML external entity (XXE) and billion-laughs payloads.
        val upperSample = xmlContent.take(2_048).uppercase()
        if (upperSample.contains("<!DOCTYPE") || upperSample.contains("<!ENTITY")) {
            return AppResult.Error("Unsupported XML declaration in GPX file.")
        }

        return try {
            val factory = XmlPullParserFactory.newInstance().apply {
                isNamespaceAware = false
            }
            val parser = factory.newPullParser().apply {
                setInput(StringReader(xmlContent))
            }

            val waypoints = mutableListOf<FieldWaypoint>()
            val routePoints = mutableListOf<GpxRoutePoint>()

            var inWaypoint = false
            var inRoutePoint = false
            var currentLat: Double? = null
            var currentLon: Double? = null
            var currentEle: Double? = null
            var currentName = ""
            var currentDesc = ""
            var currentTag: String? = null
            var routeIndex = 0
            var eventType = parser.eventType

            while (eventType != XmlPullParser.END_DOCUMENT) {
                when (eventType) {
                    XmlPullParser.START_TAG -> {
                        val name = parser.name?.lowercase().orEmpty()
                        currentTag = name

                        when (name) {
                            "wpt" -> {
                                inWaypoint = true
                                currentLat = parser.getAttributeValue(null, "lat")?.toDoubleOrNull()
                                currentLon = parser.getAttributeValue(null, "lon")?.toDoubleOrNull()
                                currentEle = null
                                currentName = ""
                                currentDesc = ""
                            }

                            "rtept", "trkpt" -> {
                                inRoutePoint = true
                                currentLat = parser.getAttributeValue(null, "lat")?.toDoubleOrNull()
                                currentLon = parser.getAttributeValue(null, "lon")?.toDoubleOrNull()
                                currentEle = null
                            }

                            "rte", "trkseg" -> {
                                if (routePoints.isNotEmpty()) {
                                    routeIndex++
                                }
                            }
                        }
                    }

                    XmlPullParser.TEXT -> {
                        val text = parser.text?.trim().orEmpty()
                        if (text.isNotEmpty()) {
                            if (inWaypoint) {
                                when (currentTag) {
                                    "ele" -> currentEle = text.toDoubleOrNull()
                                    "name" -> currentName += text
                                    "desc" -> currentDesc += text
                                }
                            } else if (inRoutePoint && currentTag == "ele") {
                                currentEle = text.toDoubleOrNull()
                            }
                        }
                    }

                    XmlPullParser.END_TAG -> {
                        val name = parser.name?.lowercase().orEmpty()
                        if (name == "wpt" && inWaypoint) {
                            val lat = currentLat
                            val lon = currentLon
                            if (waypoints.size < MAX_POINTS && lat != null && lon != null && isValidCoord(lat, lon)) {
                                waypoints.add(
                                    FieldWaypoint(
                                        label = currentName.trim().ifEmpty { "GPX Pin ${waypoints.size + 1}" },
                                        note = currentDesc.trim(),
                                        latitude = lat,
                                        longitude = lon,
                                        altitudeMeters = currentEle,
                                        createdAtMillis = System.currentTimeMillis(),
                                    ),
                                )
                            }
                            inWaypoint = false
                        } else if ((name == "rtept" || name == "trkpt") && inRoutePoint) {
                            val lat = currentLat
                            val lon = currentLon
                            if (routePoints.size < MAX_POINTS && lat != null && lon != null && isValidCoord(lat, lon)) {
                                routePoints.add(
                                    GpxRoutePoint(
                                        latitude = lat,
                                        longitude = lon,
                                        segmentIndex = routeIndex,
                                        elevationMeters = currentEle?.takeIf { it.isFinite() },
                                    ),
                                )
                            }
                            inRoutePoint = false
                        }
                        currentTag = null
                    }
                }

                eventType = parser.next()
            }

            if (waypoints.isEmpty() && routePoints.isEmpty()) {
                AppResult.Error("No valid waypoints or route points found in GPX.")
            } else {
                AppResult.Success(ParsedGpxDocument(waypoints = waypoints, routePoints = routePoints))
            }
        } catch (throwable: Throwable) {
            AppResult.Error(throwable.localizedMessage ?: "Malformed GPX file.", throwable)
        }
    }

    private fun isValidCoord(lat: Double?, lon: Double?): Boolean {
        return lat != null &&
            lon != null &&
            lat.isFinite() &&
            lon.isFinite() &&
            lat in -90.0..90.0 &&
            lon in -180.0..180.0
    }
}
