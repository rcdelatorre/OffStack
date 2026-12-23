package com.example.ui.map

import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.EditLocationAlt
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.GpsFixed
import androidx.compose.material.icons.rounded.GpsNotFixed
import androidx.compose.material.icons.rounded.GpsOff
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.StopCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.common.TelemetryFormatters
import com.example.core.common.TestTags
import com.example.core.domain.model.FieldWaypoint
import com.example.core.domain.model.GnssStatus
import androidx.compose.material3.minimumInteractiveComponentSize
import com.example.core.domain.util.CoordinateConverter
import com.example.core.domain.util.MagneticDeclinationHelper
import com.example.ui.theme.telemetryColors
import java.util.Locale
import kotlin.math.roundToInt

/** Top map overlay displaying GNSS lock status, compass heading, bearing guidance, and live coordinates. */
@Composable
internal fun MapTopHud(
    uiState: MapUiState,
    cameraLat: Double,
    cameraLon: Double,
    targetWp: FieldWaypoint?,
    onOpenTripStats: () -> Unit,
    onCopyCoords: (String) -> Unit,
    onToggleTrueNorth: () -> Unit = {},
    onCycleCoordinateFormat: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val (statusText, statusColor, statusIcon) = when (uiState.gnssStatus) {
                GnssStatus.LOCKED -> Triple(
                    stringResource(R.string.map_status_gnss_locked),
                    MaterialTheme.telemetryColors.signalGood,
                    Icons.Rounded.GpsFixed,
                )

                GnssStatus.SEARCHING -> Triple(
                    stringResource(R.string.map_status_searching),
                    MaterialTheme.telemetryColors.illuminance,
                    Icons.Rounded.GpsNotFixed,
                )

                GnssStatus.PROVIDER_DISABLED -> Triple(
                    stringResource(R.string.map_status_provider_off),
                    MaterialTheme.telemetryColors.thermalAlert,
                    Icons.Rounded.GpsOff,
                )

                GnssStatus.NO_PERMISSION -> Triple(
                    stringResource(R.string.map_status_no_permission),
                    MaterialTheme.colorScheme.onSurfaceVariant,
                    Icons.Rounded.GpsOff,
                )
            }

            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.94f),
                shadowElevation = 6.dp,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = statusIcon,
                        contentDescription = null,
                        tint = statusColor,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.labelLarge,
                        color = statusColor,
                    )
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val displayHeading = uiState.displayHeadingDegrees
                val northRef = stringResource(
                    if (uiState.isTrueNorthActive) R.string.north_ref_true else R.string.north_ref_mag,
                )
                val declHint = uiState.declinationDegrees?.takeIf { uiState.isTrueNorthActive }?.let {
                    " (${MagneticDeclinationHelper.formatDeclination(it)})"
                }.orEmpty()
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.94f),
                    onClick = onToggleTrueNorth,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag(TestTags.MAP_HEADING_CHIP),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Explore,
                            contentDescription = stringResource(R.string.cd_toggle_north_reference),
                            tint = MaterialTheme.telemetryColors.elevation,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = "${displayHeading.roundToInt()}° $northRef ${CoordinateConverter.cardinalDirection(displayHeading.toDouble())}$declHint",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }

                uiState.currentFix?.let { fix ->
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.94f),
                    ) {
                        Text(
                            text = "±${fix.accuracyMeters.toInt()} m",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        )
                    }
                }
            }
        }

        if (targetWp != null) {
            val distMeters = CoordinateConverter.distanceMeters(
                cameraLat,
                cameraLon,
                targetWp.latitude,
                targetWp.longitude,
            )
            val bearing = CoordinateConverter.bearingDegrees(
                cameraLat,
                cameraLon,
                targetWp.latitude,
                targetWp.longitude,
            )
            Surface(
                shape = CircleShape,
                color = MaterialTheme.telemetryColors.thermalAlert.copy(alpha = 0.92f),
                modifier = Modifier.testTag(TestTags.MAP_BEARING_CHIP),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Navigation,
                        contentDescription = null,
                        tint = MaterialTheme.telemetryColors.onThermalAlert,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "${targetWp.label} • ${distMeters.toInt()} m • ${bearing.roundToInt()}° ${CoordinateConverter.cardinalDirection(bearing)}",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.telemetryColors.onThermalAlert,
                    )
                }
            }
        }

        if (uiState.trackPoints.isNotEmpty() || uiState.isBackgroundLogging) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.94f),
                onClick = onOpenTripStats,
                modifier = Modifier.testTag(TestTags.MAP_TRIP_STATS_CHIP),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Route,
                        contentDescription = "Trip statistics",
                        tint = MaterialTheme.telemetryColors.elevation,
                        modifier = Modifier.size(16.dp),
                    )
                    val distLabel = formatDistance(uiState.trackStats.totalDistanceMeters, uiState.useMetricUnits)
                    val gainLabel = "+${formatAltitude(uiState.trackStats.elevationGainMeters, uiState.useMetricUnits)}"
                    Text(
                        text = "$distLabel • $gainLabel • ${uiState.trackStats.pointCount} pts",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }

        if (uiState.currentFix != null) {
            val formattedCoords = TelemetryFormatters.formatCoordinates(
                uiState.currentFix.latitude,
                uiState.currentFix.longitude,
                uiState.coordinateFormat,
            )
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = formattedCoords,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                        )
                        Text(
                            text = "z${String.format(Locale.US, "%.1f", uiState.zoomLevel)}" +
                                (uiState.activeMbtiles?.let { " • ${it.archiveName}" } ?: " • Tactical Grid"),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        onClick = onCycleCoordinateFormat,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag(TestTags.MAP_COORD_FORMAT_CHIP),
                    ) {
                        Text(
                            text = uiState.coordinateFormat.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        )
                    }
                    IconButton(onClick = { onCopyCoords(formattedCoords) }) {
                        Icon(
                            imageVector = Icons.Rounded.ContentCopy,
                            contentDescription = stringResource(R.string.action_copy),
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}

/** Right-side map camera zoom, recenter, track logging, and coordinate entry buttons. */
@Composable
internal fun MapSideControls(
    uiState: MapUiState,
    onAdjustZoom: (Double) -> Unit,
    onRecenter: () -> Unit,
    onToggleBackgroundLogging: (needsNotificationPermission: Boolean) -> Unit,
    onOpenCoordEntry: () -> Unit,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(end = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        SmallFloatingActionButton(
            onClick = { onAdjustZoom(1.0) },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.95f),
            contentColor = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.testTag(TestTags.MAP_ZOOM_IN_BUTTON),
        ) {
            Icon(Icons.Rounded.Add, contentDescription = "Zoom in")
        }

        SmallFloatingActionButton(
            onClick = { onAdjustZoom(-1.0) },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.95f),
            contentColor = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.testTag(TestTags.MAP_ZOOM_OUT_BUTTON),
        ) {
            Icon(Icons.Rounded.Remove, contentDescription = "Zoom out")
        }

        SmallFloatingActionButton(
            onClick = onRecenter,
            containerColor = if (uiState.followGnss) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.95f)
            },
            contentColor = if (uiState.followGnss) {
                MaterialTheme.colorScheme.onPrimaryContainer
            } else {
                MaterialTheme.colorScheme.onSurface
            },
            modifier = Modifier.testTag(TestTags.MAP_RECENTER_BUTTON),
        ) {
            Icon(Icons.Rounded.MyLocation, contentDescription = "Recenter on GNSS fix")
        }

        SmallFloatingActionButton(
            onClick = {
                when {
                    uiState.isBackgroundLogging -> onToggleBackgroundLogging(false)
                    uiState.gnssStatus == GnssStatus.NO_PERMISSION ->
                        onShowMessage("Grant location permission before starting track logging")
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU ->
                        onToggleBackgroundLogging(true)
                    else -> onToggleBackgroundLogging(false)
                }
            },
            containerColor = if (uiState.isBackgroundLogging) {
                MaterialTheme.telemetryColors.thermalAlert
            } else {
                MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.95f)
            },
            contentColor = if (uiState.isBackgroundLogging) {
                MaterialTheme.telemetryColors.onThermalAlert
            } else {
                MaterialTheme.telemetryColors.elevation
            },
            modifier = Modifier.testTag(TestTags.MAP_TRACK_TOGGLE_BUTTON),
        ) {
            Icon(
                imageVector = if (uiState.isBackgroundLogging) Icons.Rounded.StopCircle else Icons.Rounded.Route,
                contentDescription = if (uiState.isBackgroundLogging) {
                    "Stop background track logging"
                } else {
                    "Start background track logging"
                },
            )
        }

        SmallFloatingActionButton(
            onClick = onOpenCoordEntry,
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.95f),
            contentColor = MaterialTheme.colorScheme.primary,
            modifier = Modifier.testTag(TestTags.MAP_COORD_ENTRY_BUTTON),
        ) {
            Icon(Icons.Rounded.EditLocationAlt, contentDescription = "Enter coordinates")
        }
    }
}
