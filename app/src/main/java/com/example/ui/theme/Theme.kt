package com.example.ui.theme

import android.os.Build
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.example.core.domain.model.ThemeContrastMode
import com.example.core.domain.model.WaypointCategory

/**
 * Semantic telemetry accents exposed alongside [MaterialTheme.colorScheme] so
 * gauge indicators, RF signal bars, and spectrogram bands never hardcode hex values.
 */
@Immutable
data class TelemetryColors(
    val elevation: Color = AccentGlacierBlue,
    val signalGood: Color = AccentSageMint,
    val illuminance: Color = AccentSolarAmber,
    val thermalAlert: Color = AccentCoral,
    val onThermalAlert: Color = AccentOnCoral,
    val gaugeTrack: Color = ObsidianSurfaceDim,
    val sosStrobeBright: Color = SosStrobeBright,
    val sosStrobeAlert: Color = SosStrobeAlert,
    val sosStrobeInk: Color = SosStrobeInk,
    val sosStrobeOnAlert: Color = SosStrobeOnAlert,
    val waypointSummit: Color = WaypointSummit,
    val waypointVehicle: Color = WaypointVehicle,
    val waypointCache: Color = WaypointCache,
) {
    fun waypointColor(category: WaypointCategory): Color = when (category) {
        WaypointCategory.GENERAL -> signalGood
        WaypointCategory.CAMP -> illuminance
        WaypointCategory.WATER -> elevation
        WaypointCategory.HAZARD -> thermalAlert
        WaypointCategory.SUMMIT -> waypointSummit
        WaypointCategory.VEHICLE -> waypointVehicle
        WaypointCategory.CACHE -> waypointCache
    }
}

val LocalTelemetryColors = staticCompositionLocalOf { TelemetryColors() }

private val ObsidianDarkScheme = darkColorScheme(
    primary = LavenderPrimary,
    onPrimary = LavenderOnPrimary,
    primaryContainer = LavenderPrimaryContainer,
    onPrimaryContainer = LavenderOnPrimaryContainer,
    secondary = SlateSecondary,
    onSecondary = SlateOnSecondary,
    secondaryContainer = SlateSecondaryContainer,
    onSecondaryContainer = SlateOnSecondaryContainer,
    tertiary = AccentSageMint,
    background = ObsidianSurface,
    onBackground = ObsidianOnSurface,
    surface = ObsidianSurface,
    onSurface = ObsidianOnSurface,
    surfaceVariant = ObsidianSurfaceContainerHighest,
    onSurfaceVariant = ObsidianOnSurfaceVariant,
    surfaceContainerLowest = ObsidianSurfaceDim,
    surfaceContainerLow = ObsidianSurfaceContainerLow,
    surfaceContainer = ObsidianSurfaceContainer,
    surfaceContainerHigh = ObsidianSurfaceContainerHigh,
    surfaceContainerHighest = ObsidianSurfaceContainerHighest,
    outline = ObsidianOutline,
    outlineVariant = ObsidianOutlineVariant,
    errorContainer = AccentErrorContainer,
    onErrorContainer = AccentOnErrorContainer,
)

private val AmoledDarkScheme = ObsidianDarkScheme.copy(
    background = AmoledBlack,
    surface = AmoledBlack,
    surfaceContainerLowest = AmoledBlack,
    surfaceContainerLow = AmoledContainerLow,
    surfaceContainer = AmoledContainer,
    surfaceContainerHigh = AmoledContainerHigh,
    surfaceContainerHighest = AmoledContainerHighest,
)

/** Convenience accessor matching MaterialTheme conventions. */
val MaterialTheme.telemetryColors: TelemetryColors
    @Composable get() = LocalTelemetryColors.current

/**
 * Root theme wrapper supporting Obsidian dark (prototype default), AMOLED high
 * contrast for battery saving, and Android 12+ dynamic wallpaper theming.
 */
@Composable
fun OffStackTheme(
    contrastMode: ThemeContrastMode = ThemeContrastMode.OBSIDIAN,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current

    val colorScheme = when (contrastMode) {
        ThemeContrastMode.OBSIDIAN -> ObsidianDarkScheme
        ThemeContrastMode.AMOLED -> AmoledDarkScheme
        ThemeContrastMode.DYNAMIC -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                dynamicDarkColorScheme(context)
            } else {
                ObsidianDarkScheme
            }
        }
    }

    val telemetry = if (contrastMode == ThemeContrastMode.AMOLED) {
        TelemetryColors(gaugeTrack = AmoledBlack)
    } else {
        TelemetryColors()
    }

    CompositionLocalProvider(LocalTelemetryColors provides telemetry) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = OffStackTypography,
            shapes = OffStackShapes,
            content = content,
        )
    }
}
