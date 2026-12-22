package com.example.ui.map

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.EditLocationAlt
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.common.TelemetryFormatters
import com.example.core.common.TestTags
import com.example.core.domain.model.MapArchiveEntry
import com.example.core.domain.util.CoordinateConverter
import com.example.core.domain.util.ElevationProfile
import com.example.core.domain.util.TrackStats
import com.example.ui.theme.telemetryColors
import java.io.File
import java.util.Locale

/** Multi-map MBTiles Archive Manager allowing import, switching, and deletion. */
@Composable
fun OfflineMapManagerDialog(
    directoryPath: String,
    entries: List<MapArchiveEntry>,
    activeArchivePath: String?,
    activeArchiveName: String?,
    onLoadMbtiles: () -> Unit,
    onSelectArchive: (File) -> Unit,
    onDeleteArchive: (MapArchiveEntry) -> Unit,
    onCloseActiveMap: () -> Unit,
    onDismiss: () -> Unit,
    onCopyPath: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        icon = {
            Icon(
                imageVector = Icons.Rounded.Map,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
        },
        title = {
            Text(
                text = stringResource(R.string.map_setup_title),
                textAlign = TextAlign.Center,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = stringResource(R.string.map_setup_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                FilledTonalButton(
                    onClick = onLoadMbtiles,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag(TestTags.MAP_LOAD_MBTILES_BUTTON),
                    shape = CircleShape,
                ) {
                    Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.map_action_import_mbtiles))
                }

                if (entries.isNotEmpty()) {
                    Text(
                        text = stringResource(R.string.map_saved_archives_format, entries.size),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 180.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        items(entries, key = { it.filePath }) { entry ->
                            val isActive = entry.filePath == activeArchivePath
                            val isLoadable = entry.fileName.endsWith(".mbtiles", ignoreCase = true) ||
                                entry.fileName.endsWith(".sqlite", ignoreCase = true)

                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = if (isActive) {
                                    MaterialTheme.colorScheme.secondaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerLowest
                                },
                                onClick = {
                                    if (isLoadable) {
                                        onSelectArchive(File(entry.filePath))
                                        onDismiss()
                                    }
                                },
                                modifier = Modifier.testTag(TestTags.MAP_ARCHIVE_ITEM_PREFIX + entry.fileName),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    if (isActive) {
                                        Icon(
                                            imageVector = Icons.Rounded.CheckCircle,
                                            contentDescription = "Active map",
                                            tint = MaterialTheme.telemetryColors.signalGood,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = entry.fileName,
                                            style = MaterialTheme.typography.labelLarge,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                        )
                                        Text(
                                            text = formatBytes(entry.sizeBytes) +
                                                if (isActive) " • Active" else if (isLoadable) " • Tap to load" else "",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    IconButton(
                                        onClick = { onDeleteArchive(entry) },
                                        modifier = Modifier.testTag(TestTags.MAP_ARCHIVE_DELETE_PREFIX + entry.fileName),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.DeleteOutline,
                                            contentDescription = "Delete ${entry.fileName}",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                if (activeArchiveName != null) {
                    OutlinedButton(
                        onClick = onCloseActiveMap,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag(TestTags.MAP_SWITCH_GRID_BUTTON),
                        shape = CircleShape,
                    ) {
                        Text(stringResource(R.string.map_action_switch_vector_grid))
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp))
                        .padding(10.dp),
                ) {
                    Text(
                        text = directoryPath.ifEmpty { "Android/data/com.aistudio.offstack.qxvktr/files/osmdroid" },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.telemetryColors.elevation,
                    )
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onCopyPath) {
                Text(stringResource(R.string.action_copy))
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                modifier = Modifier.testTag(TestTags.MAP_SETUP_DONE_BUTTON),
            ) {
                Text(stringResource(R.string.map_setup_done))
            }
        },
    )
}

/** Dialog accepting Decimal or DMS coordinates to jump the map or save a waypoint. */
@Composable
fun CoordinateEntryDialog(
    onJump: (Double, Double) -> Unit,
    onSaveWaypoint: (String, String, Double, Double) -> Unit,
    onDismiss: () -> Unit,
) {
    var input by remember { mutableStateOf("") }
    var label by remember { mutableStateOf("") }
    val parsed = remember(input) { CoordinateConverter.parseCoordinatePair(input) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        icon = {
            Icon(
                imageVector = Icons.Rounded.EditLocationAlt,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
        },
        title = { Text(stringResource(R.string.map_coord_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = stringResource(R.string.map_coord_dialog_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    label = { Text(stringResource(R.string.map_coord_input_label)) },
                    singleLine = true,
                    isError = input.isNotBlank() && parsed == null,
                    supportingText = {
                        if (parsed != null) {
                            Text(
                                text = TelemetryFormatters.formatCoordPair(parsed.first, parsed.second),
                                color = MaterialTheme.telemetryColors.signalGood,
                            )
                        } else if (input.isNotBlank()) {
                            Text(stringResource(R.string.map_coord_input_error))
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(TestTags.MAP_COORD_INPUT),
                )
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it.take(40) },
                    label = { Text(stringResource(R.string.map_coord_label_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { parsed?.let { onJump(it.first, it.second) } },
                    enabled = parsed != null,
                    modifier = Modifier.testTag(TestTags.MAP_COORD_JUMP_BUTTON),
                ) {
                    Icon(Icons.Rounded.MyLocation, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(stringResource(R.string.map_coord_action_jump))
                }
                Button(
                    onClick = {
                        parsed?.let { onSaveWaypoint(label, "", it.first, it.second) }
                    },
                    enabled = parsed != null,
                    modifier = Modifier.testTag(TestTags.MAP_COORD_SAVE_BUTTON),
                ) {
                    Text(stringResource(R.string.map_coord_action_save_pin))
                }
            }
        },
    )
}

/** Detailed breakdown dialog for recorded GNSS track statistics and elevation profiles. */
@Composable
fun TripStatsDialog(
    stats: TrackStats,
    useMetricUnits: Boolean,
    onClearTrack: () -> Unit,
    onDismiss: () -> Unit,
    trackProfile: ElevationProfile = ElevationProfile(),
    routeProfile: ElevationProfile = ElevationProfile(),
) {
    var showRouteProfile by remember(trackProfile.hasChartData, routeProfile.hasChartData) {
        mutableStateOf(!trackProfile.hasChartData && routeProfile.hasChartData)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        icon = {
            Icon(
                imageVector = Icons.Rounded.Route,
                contentDescription = null,
                tint = MaterialTheme.telemetryColors.elevation,
            )
        },
        title = { Text(stringResource(R.string.map_trip_stats_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                StatRow(stringResource(R.string.map_trip_stats_distance), formatDistance(stats.totalDistanceMeters, useMetricUnits))
                StatRow(stringResource(R.string.map_trip_stats_duration), formatDuration(stats.elapsedMillis))
                StatRow(stringResource(R.string.map_trip_stats_avg_speed), formatSpeed(stats.averageSpeedMps, useMetricUnits))
                StatRow(stringResource(R.string.map_trip_stats_elev_gain), "+${formatAltitude(stats.elevationGainMeters, useMetricUnits)}")
                StatRow(stringResource(R.string.map_trip_stats_elev_loss), "-${formatAltitude(stats.elevationLossMeters, useMetricUnits)}")
                if (stats.minAltitudeMeters != null && stats.maxAltitudeMeters != null) {
                    StatRow(
                        stringResource(R.string.map_trip_stats_alt_range),
                        "${formatAltitude(stats.minAltitudeMeters, useMetricUnits)} – ${formatAltitude(stats.maxAltitudeMeters, useMetricUnits)}",
                    )
                }
                StatRow(stringResource(R.string.map_trip_stats_points), "${stats.pointCount}")

                if (trackProfile.hasChartData || routeProfile.hasChartData) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.map_elev_profile_title),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    if (trackProfile.hasChartData && routeProfile.hasChartData) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FilterChip(
                                selected = !showRouteProfile,
                                onClick = { showRouteProfile = false },
                                label = { Text(stringResource(R.string.map_elev_tab_track)) },
                                modifier = Modifier.testTag(TestTags.MAP_ELEV_TAB_TRACK),
                            )
                            FilterChip(
                                selected = showRouteProfile,
                                onClick = { showRouteProfile = true },
                                label = { Text(stringResource(R.string.map_elev_tab_route)) },
                                modifier = Modifier.testTag(TestTags.MAP_ELEV_TAB_ROUTE),
                            )
                        }
                    }
                    ElevationProfileChart(
                        profile = if (showRouteProfile) routeProfile else trackProfile,
                        useMetricUnits = useMetricUnits,
                    )
                }
            }
        },
        dismissButton = {
            if (stats.pointCount > 0) {
                TextButton(
                    onClick = {
                        onClearTrack()
                        onDismiss()
                    },
                    modifier = Modifier.testTag(TestTags.MAP_TRIP_CLEAR_BUTTON),
                ) {
                    Text(stringResource(R.string.map_action_clear_track))
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                modifier = Modifier.testTag(TestTags.MAP_TRIP_DONE_BUTTON),
            ) {
                Text(stringResource(R.string.action_done))
            }
        },
    )
}

@Composable
private fun StatRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

internal fun formatDistance(meters: Double, useMetric: Boolean): String {
    return if (useMetric) {
        if (meters >= 1000.0) String.format(Locale.US, "%.2f km", meters / 1000.0)
        else String.format(Locale.US, "%.0f m", meters)
    } else {
        val ft = CoordinateConverter.metersToFeet(meters)
        if (ft >= 5280.0) String.format(Locale.US, "%.2f mi", ft / 5280.0)
        else String.format(Locale.US, "%.0f ft", ft)
    }
}

internal fun formatAltitude(meters: Double, useMetric: Boolean): String {
    return if (useMetric) {
        String.format(Locale.US, "%.0f m", meters)
    } else {
        String.format(Locale.US, "%.0f ft", CoordinateConverter.metersToFeet(meters))
    }
}

internal fun formatSpeed(mps: Double, useMetric: Boolean): String {
    return if (useMetric) {
        String.format(Locale.US, "%.1f km/h", mps * 3.6)
    } else {
        String.format(Locale.US, "%.1f mph", mps * 2.23694)
    }
}

internal fun formatDuration(millis: Long): String {
    val totalSec = (millis / 1000L).coerceAtLeast(0L)
    val hrs = totalSec / 3600L
    val mins = (totalSec % 3600L) / 60L
    val secs = totalSec % 60L
    return if (hrs > 0L) {
        String.format(Locale.US, "%dh %02dm", hrs, mins)
    } else {
        String.format(Locale.US, "%02dm %02ds", mins, secs)
    }
}

private fun formatBytes(bytes: Long): String {
    return when {
        bytes >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
        bytes >= 1024L -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
        else -> "$bytes B"
    }
}
