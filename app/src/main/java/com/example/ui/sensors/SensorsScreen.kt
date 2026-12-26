package com.example.ui.sensors

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.FilterTiltShift
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.Terrain
import androidx.compose.material.icons.rounded.Thermostat
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.material3.FilterChip
import com.example.R
import com.example.core.common.TelemetryFormatters
import com.example.core.common.TestTags
import com.example.core.domain.model.ElevationSource
import com.example.core.domain.model.GnssFix
import com.example.core.domain.model.TemperatureSource
import com.example.core.domain.util.MagneticDeclinationHelper
import com.example.ui.components.IconBadge
import com.example.ui.components.SquishCard
import com.example.ui.theme.telemetryColors
import java.util.Locale
import kotlin.math.abs

/**
 * Primary hardware telemetry dashboard showing real-time Elevation (with QNH
 * calibration), Surface/Device Temperature, EMF Magnetic Flux, Illuminance,
 * rolling sparklines, and the Vehicle Level artificial horizon.
 */
@Composable
fun SensorsScreen(
    uiState: SensorsUiState,
    onToggleTare: () -> Unit,
    onSaveSnapshot: () -> Unit,
    onSetQnhDialogVisible: (Boolean) -> Unit,
    onUpdateQnh: (Float) -> Unit,
    onShowMessage: (String) -> Unit,
    onConsumeFeedback: () -> Unit,
    onToggleTrueNorth: () -> Unit = {},
    currentFix: GnssFix? = null,
    modifier: Modifier = Modifier,
) {
    LaunchedEffect(uiState.lastSnapshotFeedback) {
        uiState.lastSnapshotFeedback?.let { feedback ->
            onShowMessage(feedback)
            onConsumeFeedback()
        }
    }

    val t = uiState.telemetry
    val colors = MaterialTheme.telemetryColors

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // First row: Elevation (tap to calibrate QNH) & Temperature
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val elevationSubtitle = when (t.elevationSource) {
                ElevationSource.BAROMETER -> t.pressureHpa?.let {
                    "${TelemetryFormatters.formatPressure(it)} hPa • QNH ${"%.0f".format(Locale.US, uiState.qnhPressureHpa)}"
                } ?: stringResource(R.string.sensor_source_barometer)

                ElevationSource.GNSS -> stringResource(R.string.sensor_source_gnss)
                ElevationSource.UNAVAILABLE -> "Tap to set QNH (${"%.0f".format(Locale.US, uiState.qnhPressureHpa)})"
            }

            SensorMetricTile(
                modifier = Modifier
                    .weight(1f)
                    .testTag(TestTags.SENSOR_CARD_ELEVATION),
                title = stringResource(R.string.sensor_title_elevation),
                value = if (t.elevationMeters != null) {
                    TelemetryFormatters.formatElevation(t.elevationMeters, uiState.useMetricUnits)
                } else {
                    stringResource(R.string.sensor_unavailable)
                },
                unit = if (uiState.useMetricUnits) {
                    stringResource(R.string.sensor_unit_meters)
                } else {
                    stringResource(R.string.sensor_unit_feet)
                },
                meta = elevationSubtitle,
                icon = Icons.Rounded.Terrain,
                accent = colors.elevation,
                samples = uiState.history.elevation,
                onClick = { onSetQnhDialogVisible(true) },
                trailingActionIcon = Icons.Rounded.Tune,
            )

            val tempTitle = if (t.temperatureSource == TemperatureSource.BATTERY_THERMAL) {
                stringResource(R.string.sensor_title_battery_temp)
            } else {
                stringResource(R.string.sensor_title_temperature)
            }
            val tempMeta = when (t.temperatureSource) {
                TemperatureSource.AMBIENT_SENSOR -> stringResource(R.string.sensor_source_ambient)
                TemperatureSource.BATTERY_THERMAL -> stringResource(R.string.sensor_source_battery)
                TemperatureSource.UNAVAILABLE -> stringResource(R.string.sensor_no_hardware)
            }

            SensorMetricTile(
                modifier = Modifier
                    .weight(1f)
                    .testTag(TestTags.SENSOR_CARD_TEMP),
                title = tempTitle,
                value = if (t.temperatureCelsius != null) {
                    TelemetryFormatters.formatTemperature(t.temperatureCelsius, uiState.useMetricUnits)
                } else {
                    stringResource(R.string.sensor_unavailable)
                },
                unit = if (uiState.useMetricUnits) {
                    stringResource(R.string.sensor_unit_celsius)
                } else {
                    stringResource(R.string.sensor_unit_fahrenheit)
                },
                meta = tempMeta,
                icon = Icons.Rounded.Thermostat,
                accent = colors.thermalAlert,
                samples = uiState.history.temperature,
            )
        }

        // Second row: EMF Field & Illuminance
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val emfMeta = if (t.hasMagnetometer) {
                stringResource(R.string.sensor_peak_prefix, "${TelemetryFormatters.formatEmf(uiState.peakEmfUt)} μT")
            } else {
                stringResource(R.string.sensor_no_hardware)
            }

            SensorMetricTile(
                modifier = Modifier
                    .weight(1f)
                    .testTag(TestTags.SENSOR_CARD_EMF),
                title = stringResource(R.string.sensor_title_emf),
                value = if (t.magneticFieldUt != null) {
                    TelemetryFormatters.formatEmf(t.magneticFieldUt)
                } else {
                    stringResource(R.string.sensor_unavailable)
                },
                unit = stringResource(R.string.sensor_unit_microteslas),
                meta = emfMeta,
                icon = Icons.Rounded.Sensors,
                accent = colors.signalGood,
                samples = uiState.history.emf,
            )

            val luxMeta = when {
                !t.hasLightSensor -> stringResource(R.string.sensor_no_hardware)
                t.illuminanceLux == null -> stringResource(R.string.sensor_calibrating)
                t.illuminanceLux > 1000f -> "Bright outdoor"
                t.illuminanceLux > 150f -> "Ambient indoor"
                else -> "Low light"
            }

            SensorMetricTile(
                modifier = Modifier
                    .weight(1f)
                    .testTag(TestTags.SENSOR_CARD_LIGHT),
                title = stringResource(R.string.sensor_title_illuminance),
                value = if (t.illuminanceLux != null) {
                    TelemetryFormatters.formatLux(t.illuminanceLux)
                } else {
                    stringResource(R.string.sensor_unavailable)
                },
                unit = stringResource(R.string.sensor_unit_lux),
                meta = luxMeta,
                icon = Icons.Rounded.LightMode,
                accent = colors.illuminance,
                samples = uiState.history.illuminance,
            )
        }

        // Vehicle Level / Artificial Horizon Card
        SquishCard(
            modifier = Modifier
                .fillMaxWidth()
                .testTag(TestTags.SENSOR_LEVEL_CARD),
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    IconBadge(
                        icon = Icons.Rounded.Explore,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.sensor_title_vehicle_level),
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        val northRef = stringResource(
                            if (uiState.isTrueNorthActive) R.string.north_ref_true else R.string.north_ref_mag,
                        )
                        val declSuffix = uiState.declinationDegrees?.let {
                            " • Δ ${MagneticDeclinationHelper.formatDeclination(it)}"
                        }.orEmpty()
                        Text(
                            text = if (t.hasAttitudeSensor) {
                                "Heading ${uiState.displayHeadingDegrees.toInt()}° $northRef$declSuffix"
                            } else {
                                stringResource(R.string.sensor_no_hardware)
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                    FilterChip(
                        selected = uiState.useTrueNorth,
                        onClick = onToggleTrueNorth,
                        label = {
                            Text(
                                text = stringResource(
                                    if (uiState.useTrueNorth) R.string.north_toggle_true_label else R.string.north_toggle_mag_label,
                                ),
                                style = MaterialTheme.typography.labelSmall,
                            )
                        },
                        modifier = Modifier.testTag(TestTags.SENSOR_NORTH_TOGGLE_CHIP),
                    )
                }

                Spacer(modifier = Modifier.height(20.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
                        Column {
                            Text(
                                text = stringResource(R.string.sensor_label_pitch),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = TelemetryFormatters.formatAngle(abs(uiState.calibratedPitch)),
                                style = MaterialTheme.typography.displayMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }

                        Column {
                            Text(
                                text = stringResource(R.string.sensor_label_roll),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = TelemetryFormatters.formatAngle(abs(uiState.calibratedRoll)),
                                style = MaterialTheme.typography.displayMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }

                    VehicleLevelGauge(
                        pitchDegrees = uiState.calibratedPitch,
                        rollDegrees = uiState.calibratedRoll,
                    )
                }

                Spacer(modifier = Modifier.height(20.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    FilledTonalButton(
                        onClick = onToggleTare,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag(TestTags.SENSOR_TARE_BUTTON),
                        shape = CircleShape,
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = if (uiState.isTared) {
                                MaterialTheme.colorScheme.secondaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHighest
                            },
                            contentColor = MaterialTheme.colorScheme.onSurface,
                        ),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FilterTiltShift,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (uiState.isTared) {
                                stringResource(R.string.sensor_action_reset_tare)
                            } else {
                                stringResource(R.string.sensor_action_tare)
                            },
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }

                    FilledTonalButton(
                        onClick = onSaveSnapshot,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag(TestTags.SENSOR_SNAPSHOT_BUTTON),
                        shape = CircleShape,
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        ),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.BookmarkAdd,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.sensor_action_snapshot),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
            }
        }

        SolarEphemerisCard(currentFix = currentFix)

        Spacer(modifier = Modifier.height(8.dp))
    }

    if (uiState.showQnhDialog) {
        QnhCalibrationDialog(
            currentQnhHpa = uiState.qnhPressureHpa,
            onDismiss = { onSetQnhDialogVisible(false) },
            onApply = onUpdateQnh,
        )
    }
}

@Composable
private fun SensorMetricTile(
    title: String,
    value: String,
    unit: String,
    meta: String,
    icon: ImageVector,
    accent: Color,
    samples: List<Float>,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    trailingActionIcon: ImageVector? = null,
) {
    SquishCard(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        onClick = onClick,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
                if (trailingActionIcon != null) {
                    Icon(
                        imageVector = trailingActionIcon,
                        contentDescription = stringResource(R.string.cd_calibrate_qnh),
                        tint = accent,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = value,
                        style = MaterialTheme.typography.displayMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                    )
                    Text(
                        text = unit,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                IconBadge(
                    icon = icon,
                    tint = accent,
                    sizeDp = 42,
                    iconSizeDp = 20,
                )
            }

            SensorSparkline(
                samples = samples,
                strokeColor = accent,
            )

            Text(
                text = meta,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}
