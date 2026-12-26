package com.example.core.domain.util

import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos

/** Human-friendly scale bar specification computed for the current Web Mercator zoom/latitude. */
data class MapScaleSpec(
    val distanceMeters: Double,
    val widthPx: Float,
    val label: String,
)

/**
 * Pure-Kotlin Web Mercator map scale calculator accounting for cosine latitude
 * distortion and picking clean 1–2–5 scale bar steps for metric or imperial units.
 */
object MapScaleCalculator {

    private const val EARTH_CIRCUMFERENCE_METERS = 40_075_016.68557849
    private const val TILE_SIZE_PX = 256.0
    private const val METERS_PER_FOOT = 0.3048
    private const val FEET_PER_MILE = 5280.0

    private val METRIC_STEPS_METERS = doubleArrayOf(
        1.0, 2.0, 5.0,
        10.0, 20.0, 50.0,
        100.0, 200.0, 500.0,
        1_000.0, 2_000.0, 5_000.0,
        10_000.0, 20_000.0, 50_000.0,
        100_000.0, 200_000.0, 500_000.0,
        1_000_000.0, 2_000_000.0, 5_000_000.0,
    )

    private val IMPERIAL_STEPS_FEET = doubleArrayOf(
        5.0, 10.0, 20.0, 50.0,
        100.0, 200.0, 500.0,
        1_000.0, 2_000.0,
        FEET_PER_MILE,
        2.0 * FEET_PER_MILE,
        5.0 * FEET_PER_MILE,
        10.0 * FEET_PER_MILE,
        20.0 * FEET_PER_MILE,
        50.0 * FEET_PER_MILE,
        100.0 * FEET_PER_MILE,
        200.0 * FEET_PER_MILE,
        500.0 * FEET_PER_MILE,
        1_000.0 * FEET_PER_MILE,
        2_000.0 * FEET_PER_MILE,
    )

    /** Ground meters represented by one screen pixel at [zoomLevel] and [latitudeDeg]. */
    fun metersPerPixel(latitudeDeg: Double, zoomLevel: Double): Double {
        val safeLat = latitudeDeg.coerceIn(-85.05112878, 85.05112878)
        val scale = Math.pow(2.0, zoomLevel.coerceIn(0.0, 22.0))
        return (EARTH_CIRCUMFERENCE_METERS * cos(safeLat * PI / 180.0)) / (TILE_SIZE_PX * scale)
    }

    /**
     * Picks the largest clean metric or imperial step whose rendered width does
     * not exceed [maxWidthPx], clamped to at least 1 pixel.
     */
    fun computeScaleBar(
        latitudeDeg: Double,
        zoomLevel: Double,
        useMetricUnits: Boolean,
        maxWidthPx: Float,
    ): MapScaleSpec {
        val safeMaxPx = maxWidthPx.coerceAtLeast(32f).toDouble()
        val mpp = metersPerPixel(latitudeDeg, zoomLevel).coerceAtLeast(1e-6)
        val maxMeters = mpp * safeMaxPx

        return if (useMetricUnits) {
            val chosen = METRIC_STEPS_METERS.lastOrNull { it <= maxMeters } ?: METRIC_STEPS_METERS.first()
            val widthPx = (chosen / mpp).toFloat().coerceIn(24f, safeMaxPx.toFloat())
            val label = if (chosen >= 1_000.0) {
                val km = chosen / 1_000.0
                if (km % 1.0 == 0.0) "${km.toInt()} km" else String.format(Locale.US, "%.1f km", km)
            } else {
                "${chosen.toInt()} m"
            }
            MapScaleSpec(distanceMeters = chosen, widthPx = widthPx, label = label)
        } else {
            val maxFeet = maxMeters / METERS_PER_FOOT
            val chosenFeet = IMPERIAL_STEPS_FEET.lastOrNull { it <= maxFeet } ?: IMPERIAL_STEPS_FEET.first()
            val chosenMeters = chosenFeet * METERS_PER_FOOT
            val widthPx = (chosenMeters / mpp).toFloat().coerceIn(24f, safeMaxPx.toFloat())
            val label = if (chosenFeet >= FEET_PER_MILE) {
                val miles = chosenFeet / FEET_PER_MILE
                if (miles % 1.0 == 0.0) "${miles.toInt()} mi" else String.format(Locale.US, "%.1f mi", miles)
            } else {
                "${chosenFeet.toInt()} ft"
            }
            MapScaleSpec(distanceMeters = chosenMeters, widthPx = widthPx, label = label)
        }
    }
}
