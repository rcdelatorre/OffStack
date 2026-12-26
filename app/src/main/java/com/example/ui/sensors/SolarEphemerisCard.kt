package com.example.ui.sensors

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.NightsStay
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material.icons.rounded.WbTwilight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.common.TestTags
import com.example.core.domain.model.GnssFix
import com.example.core.domain.util.SolarDayState
import com.example.core.domain.util.SolarEphemerisCalculator
import com.example.ui.components.IconBadge
import com.example.ui.components.SquishCard
import com.example.ui.theme.telemetryColors
import java.util.Locale
import java.util.TimeZone

/**
 * Offline solar schedule card showing sunrise, sunset, civil twilight, solar noon,
 * and total daylight length derived strictly from the live GNSS fix.
 */
@Composable
internal fun SolarEphemerisCard(
    currentFix: GnssFix?,
    modifier: Modifier = Modifier,
    timeZone: TimeZone = TimeZone.getDefault(),
) {
    val colors = MaterialTheme.telemetryColors
    val ephemeris = remember(
        currentFix?.latitude,
        currentFix?.longitude,
        currentFix?.timestampMillis?.div(60_000L),
        timeZone.id,
    ) {
        currentFix?.let { fix ->
            SolarEphemerisCalculator.calculate(
                latitude = fix.latitude,
                longitude = fix.longitude,
                epochMillis = fix.timestampMillis,
                timeZone = timeZone,
            )
        }
    }

    SquishCard(
        modifier = modifier
            .fillMaxWidth()
            .testTag(TestTags.SENSOR_SOLAR_CARD),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                IconBadge(
                    icon = Icons.Rounded.WbSunny,
                    tint = colors.illuminance,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.solar_card_title),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    val subtitle = if (currentFix != null && ephemeris != null) {
                        String.format(
                            Locale.US,
                            "%.2f°, %.2f° • %s",
                            currentFix.latitude,
                            currentFix.longitude,
                            ephemeris.timeZoneId.substringAfterLast('/'),
                        )
                    } else {
                        stringResource(R.string.solar_card_subtitle_offline)
                    }
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }

            if (ephemeris == null) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                ) {
                    Text(
                        text = stringResource(R.string.solar_waiting_fix),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                    )
                }
            } else {
                when (ephemeris.dayState) {
                    SolarDayState.POLAR_DAY -> SolarBanner(
                        icon = Icons.Rounded.LightMode,
                        text = stringResource(R.string.solar_polar_day),
                        accent = colors.illuminance,
                    )
                    SolarDayState.POLAR_NIGHT -> SolarBanner(
                        icon = Icons.Rounded.Bedtime,
                        text = stringResource(R.string.solar_polar_night),
                        accent = colors.elevation,
                    )
                    SolarDayState.NORMAL -> {
                        if (ephemeris.isTwilightContinuous) {
                            SolarBanner(
                                icon = Icons.Rounded.WbTwilight,
                                text = stringResource(R.string.solar_twilight_continuous),
                                accent = colors.illuminance,
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    SolarStatCell(
                        label = stringResource(R.string.solar_label_sunrise),
                        value = SolarEphemerisCalculator.formatClockMinutes(ephemeris.sunriseMinutes),
                        icon = Icons.Rounded.WbTwilight,
                        accent = colors.illuminance,
                        modifier = Modifier.weight(1f),
                    )
                    SolarStatCell(
                        label = stringResource(R.string.solar_label_sunset),
                        value = SolarEphemerisCalculator.formatClockMinutes(ephemeris.sunsetMinutes),
                        icon = Icons.Rounded.NightsStay,
                        accent = colors.thermalAlert,
                        modifier = Modifier.weight(1f),
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    SolarStatCell(
                        label = stringResource(R.string.solar_label_civil_dawn),
                        value = SolarEphemerisCalculator.formatClockMinutes(ephemeris.civilDawnMinutes),
                        icon = Icons.Rounded.WbTwilight,
                        accent = colors.elevation,
                        modifier = Modifier.weight(1f),
                    )
                    SolarStatCell(
                        label = stringResource(R.string.solar_label_civil_dusk),
                        value = SolarEphemerisCalculator.formatClockMinutes(ephemeris.civilDuskMinutes),
                        icon = Icons.Rounded.Bedtime,
                        accent = colors.elevation,
                        modifier = Modifier.weight(1f),
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    SolarStatCell(
                        label = stringResource(R.string.solar_label_solar_noon),
                        value = SolarEphemerisCalculator.formatClockMinutes(ephemeris.solarNoonMinutes),
                        icon = Icons.Rounded.WbSunny,
                        accent = colors.signalGood,
                        modifier = Modifier.weight(1f),
                    )
                    SolarStatCell(
                        label = stringResource(R.string.solar_label_daylight),
                        value = SolarEphemerisCalculator.formatDaylightDuration(ephemeris.daylightMinutes),
                        icon = Icons.Rounded.Schedule,
                        accent = colors.signalGood,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun SolarBanner(
    icon: ImageVector,
    text: String,
    accent: Color,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
private fun SolarStatCell(
    label: String,
    value: String,
    icon: ImageVector,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        modifier = modifier,
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
            )
        }
    }
}
