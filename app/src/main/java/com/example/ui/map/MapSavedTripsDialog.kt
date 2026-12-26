package com.example.ui.map

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.common.TelemetryFormatters
import com.example.core.common.TestTags
import com.example.core.domain.model.SavedTrip
import com.example.ui.theme.telemetryColors

/**
 * Dialog for archiving the active GNSS track into a named trip copy and
 * managing the offline Saved Trips library (overlay, export GPX, rename, delete).
 * Uses a single outer `verticalScroll` Column to avoid nested-scroll clipping.
 */
@Composable
fun SavedTripsDialog(
    liveTrackPointCount: Int,
    savedTrips: List<SavedTrip>,
    activeOverlayTripId: Long?,
    useMetricUnits: Boolean,
    onArchiveCurrentTrack: (name: String, note: String) -> Unit,
    onToggleOverlay: (SavedTrip) -> Unit,
    onExportTripGpx: (SavedTrip) -> Unit,
    onRenameTrip: (id: Long, newName: String, newNote: String) -> Unit,
    onDeleteTrip: (Long) -> Unit,
    onDismiss: () -> Unit,
) {
    var newName by remember { mutableStateOf("") }
    var newNote by remember { mutableStateOf("") }
    var tripPendingRename by remember { mutableStateOf<SavedTrip?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        icon = {
            Icon(
                imageVector = Icons.Rounded.Route,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
        },
        title = { Text(stringResource(R.string.map_saved_trips_title)) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it.take(60) },
                    label = { Text(stringResource(R.string.map_trip_name_label)) },
                    placeholder = { Text(stringResource(R.string.map_trip_name_hint)) },
                    singleLine = true,
                    enabled = liveTrackPointCount >= 2,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(TestTags.MAP_TRIP_NAME_INPUT),
                )
                OutlinedTextField(
                    value = newNote,
                    onValueChange = { newNote = it.take(200) },
                    label = { Text(stringResource(R.string.map_trip_note_label)) },
                    singleLine = true,
                    enabled = liveTrackPointCount >= 2,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(TestTags.MAP_TRIP_NOTE_INPUT),
                )
                FilledTonalButton(
                    onClick = {
                        onArchiveCurrentTrack(newName, newNote)
                        newName = ""
                        newNote = ""
                    },
                    enabled = liveTrackPointCount >= 2,
                    shape = CircleShape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag(TestTags.MAP_TRIP_SAVE_BUTTON),
                ) {
                    Icon(Icons.Rounded.BookmarkAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.map_trip_save_current, liveTrackPointCount))
                }
                if (liveTrackPointCount < 2) {
                    Text(
                        text = stringResource(R.string.map_trip_empty_live),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                if (savedTrips.isEmpty()) {
                    Text(
                        text = stringResource(R.string.map_trip_empty_library),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    savedTrips.forEach { trip ->
                        SavedTripCard(
                            trip = trip,
                            isActiveOverlay = trip.id == activeOverlayTripId,
                            useMetricUnits = useMetricUnits,
                            onToggleOverlay = {
                                onToggleOverlay(trip)
                                onDismiss()
                            },
                            onExportGpx = { onExportTripGpx(trip) },
                            onRename = { tripPendingRename = trip },
                            onDelete = { onDeleteTrip(trip.id) },
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) {
                Text(stringResource(R.string.action_done))
            }
        },
    )

    tripPendingRename?.let { target ->
        RenameSavedTripDialog(
            initialName = target.name,
            initialNote = target.note,
            onDismiss = { tripPendingRename = null },
            onConfirm = { updatedName, updatedNote ->
                onRenameTrip(target.id, updatedName, updatedNote)
                tripPendingRename = null
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SavedTripCard(
    trip: SavedTrip,
    isActiveOverlay: Boolean,
    useMetricUnits: Boolean,
    onToggleOverlay: () -> Unit,
    onExportGpx: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    val ptsLabel = pluralStringResource(R.plurals.map_trip_points_count, trip.pointCount, trip.pointCount)
    val metaLine = buildString {
        append(formatDistance(trip.totalDistanceMeters, useMetricUnits))
        append(" • ")
        append(formatDuration(trip.elapsedMillis))
        append(" • +")
        append(formatAltitude(trip.elevationGainMeters, useMetricUnits))
        append(" • ")
        append(ptsLabel)
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (isActiveOverlay) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerLowest
        },
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = trip.name,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                    )
                    Text(
                        text = TelemetryFormatters.formatLogTimestamp(trip.createdAtMillis),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (isActiveOverlay) {
                    Text(
                        text = stringResource(R.string.map_trip_overlay_active),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.telemetryColors.signalGood,
                    )
                }
            }

            if (trip.note.isNotBlank()) {
                Text(
                    text = trip.note,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Text(
                text = metaLine,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.telemetryColors.elevation,
            )

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                FilledTonalButton(
                    onClick = onToggleOverlay,
                    shape = CircleShape,
                    modifier = Modifier.testTag(TestTags.MAP_TRIP_OVERLAY_PREFIX + trip.id),
                ) {
                    Icon(Icons.Rounded.Layers, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = stringResource(
                            if (isActiveOverlay) R.string.map_trip_overlay_active else R.string.map_trip_overlay_show,
                        ),
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
                IconButton(
                    onClick = onExportGpx,
                    modifier = Modifier.testTag(TestTags.MAP_TRIP_EXPORT_PREFIX + trip.id),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FileDownload,
                        contentDescription = stringResource(R.string.cd_export_trip_gpx),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                }
                IconButton(
                    onClick = onRename,
                    modifier = Modifier.testTag(TestTags.MAP_TRIP_RENAME_PREFIX + trip.id),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Edit,
                        contentDescription = stringResource(R.string.cd_rename_trip),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.testTag(TestTags.MAP_TRIP_DELETE_PREFIX + trip.id),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = stringResource(R.string.cd_delete_trip),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun RenameSavedTripDialog(
    initialName: String,
    initialNote: String,
    onDismiss: () -> Unit,
    onConfirm: (String, String) -> Unit,
) {
    var name by remember(initialName) { mutableStateOf(initialName) }
    var note by remember(initialNote) { mutableStateOf(initialNote) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = { Text(stringResource(R.string.map_trip_rename_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(60) },
                    label = { Text(stringResource(R.string.map_trip_name_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it.take(200) },
                    label = { Text(stringResource(R.string.map_trip_note_label)) },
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
            Button(
                onClick = { onConfirm(name, note) },
                enabled = name.isNotBlank(),
            ) {
                Text(stringResource(R.string.map_waypoint_save))
            }
        },
    )
}
