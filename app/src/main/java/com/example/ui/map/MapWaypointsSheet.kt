package com.example.ui.map

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.Search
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.common.TelemetryFormatters
import com.example.core.common.TestTags
import com.example.core.domain.model.CoordinateFormat
import com.example.core.domain.model.FieldWaypoint
import com.example.core.domain.model.WaypointCategory
import com.example.core.domain.util.CoordinateConverter
import com.example.ui.theme.telemetryColors
import kotlin.math.roundToInt

/** Dialog for creating or editing a field waypoint with category color and field notes. */
@Composable
internal fun AddWaypointDialog(
    initialLabel: String = "",
    initialNote: String = "",
    initialCategory: WaypointCategory = WaypointCategory.GENERAL,
    isEditing: Boolean = false,
    onDismiss: () -> Unit,
    onSave: (String, String, WaypointCategory) -> Unit,
) {
    var label by remember(initialLabel) { mutableStateOf(initialLabel) }
    var note by remember(initialNote) { mutableStateOf(initialNote) }
    var selectedCategory by remember(initialCategory) { mutableStateOf(initialCategory) }
    val telemetry = MaterialTheme.telemetryColors

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = {
            Text(
                stringResource(
                    if (isEditing) R.string.map_waypoint_edit_title else R.string.map_waypoint_dialog_title,
                ),
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text(stringResource(R.string.map_waypoint_label_hint)) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(TestTags.MAP_WAYPOINT_LABEL_INPUT),
                )

                Text(
                    text = stringResource(R.string.map_waypoint_category_label),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    items(WaypointCategory.entries, key = { it.name }) { cat ->
                        val catColor = telemetry.waypointColor(cat)
                        FilterChip(
                            selected = selectedCategory == cat,
                            onClick = { selectedCategory = cat },
                            leadingIcon = {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .background(catColor, CircleShape),
                                )
                            },
                            label = { Text(cat.label) },
                            modifier = Modifier.testTag(TestTags.MAP_WAYPOINT_CATEGORY_PREFIX + cat.name.lowercase()),
                        )
                    }
                }

                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text(stringResource(R.string.map_waypoint_note_hint)) },
                    maxLines = 3,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(TestTags.MAP_WAYPOINT_NOTE_INPUT),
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
                onClick = { onSave(label, note, selectedCategory) },
                modifier = Modifier.testTag(TestTags.MAP_WAYPOINT_SAVE_BUTTON),
            ) {
                Text(
                    stringResource(
                        if (isEditing) R.string.map_waypoint_save_changes else R.string.map_waypoint_save,
                    ),
                )
            }
        },
    )
}

/** Modal bottom sheet content displaying saved waypoints, category filters, editing, and GPX actions. */
@Composable
internal fun WaypointsSheetContent(
    waypoints: List<FieldWaypoint>,
    targetWaypointId: Long?,
    trackPointCount: Int,
    currentLat: Double?,
    currentLon: Double?,
    coordinateFormat: CoordinateFormat = CoordinateFormat.DD,
    onCopyCoords: (String) -> Unit = {},
    onSelectTarget: (Long?) -> Unit,
    onEdit: (FieldWaypoint, String, String, WaypointCategory) -> Unit = { _, _, _, _ -> },
    onDelete: (Long) -> Unit,
    onClearTrack: () -> Unit,
    onImportGpx: () -> Unit,
    onExportGpx: () -> Unit,
) {
    var activeFilter by remember { mutableStateOf<WaypointCategory?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    var editingWaypoint by remember { mutableStateOf<FieldWaypoint?>(null) }
    val telemetry = MaterialTheme.telemetryColors

    val visibleWaypoints = remember(waypoints, activeFilter, searchQuery) {
        val needle = searchQuery.trim()
        waypoints.filter { wp ->
            val matchesCategory = activeFilter == null || wp.category == activeFilter
            val matchesSearch = needle.isEmpty() ||
                wp.label.contains(needle, ignoreCase = true) ||
                wp.note.contains(needle, ignoreCase = true) ||
                wp.category.label.contains(needle, ignoreCase = true)
            matchesCategory && matchesSearch
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .padding(bottom = 28.dp),
    ) {
        Text(
            text = stringResource(R.string.map_waypoints_sheet_title),
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(modifier = Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedButton(
                onClick = onImportGpx,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag(TestTags.MAP_IMPORT_GPX_BUTTON),
                shape = CircleShape,
            ) {
                Icon(Icons.Rounded.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.map_action_import_gpx))
            }

            FilledTonalButton(
                onClick = onExportGpx,
                enabled = waypoints.isNotEmpty() || trackPointCount > 0,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag(TestTags.MAP_EXPORT_GPX_BUTTON),
                shape = CircleShape,
            ) {
                Icon(Icons.Rounded.FileDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.map_action_export_gpx))
            }
        }

        if (trackPointCount > 0) {
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.map_recorded_track_format, trackPointCount),
                    style = MaterialTheme.typography.labelLarge,
                    color = telemetry.elevation,
                )
                TextButton(onClick = onClearTrack) {
                    Text(stringResource(R.string.map_action_clear_track))
                }
            }
        }

        if (waypoints.isNotEmpty()) {
            Spacer(modifier = Modifier.height(10.dp))
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text(stringResource(R.string.map_waypoint_search_hint)) },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(Icons.Rounded.Clear, contentDescription = stringResource(R.string.action_cancel))
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(TestTags.MAP_WAYPOINT_SEARCH_INPUT),
            )
            Spacer(modifier = Modifier.height(8.dp))
            LazyRow(
                contentPadding = PaddingValues(end = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                item(key = "ALL") {
                    FilterChip(
                        selected = activeFilter == null,
                        onClick = { activeFilter = null },
                        label = { Text(stringResource(R.string.map_waypoint_filter_all)) },
                        modifier = Modifier.testTag(TestTags.MAP_WAYPOINT_FILTER_PREFIX + "all"),
                    )
                }
                items(WaypointCategory.entries, key = { it.name }) { cat ->
                    FilterChip(
                        selected = activeFilter == cat,
                        onClick = { activeFilter = if (activeFilter == cat) null else cat },
                        leadingIcon = {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .background(telemetry.waypointColor(cat), CircleShape),
                            )
                        },
                        label = { Text(cat.label) },
                        modifier = Modifier.testTag(TestTags.MAP_WAYPOINT_FILTER_PREFIX + cat.name.lowercase()),
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        if (visibleWaypoints.isEmpty()) {
            Text(
                text = stringResource(
                    if (waypoints.isEmpty()) R.string.map_waypoints_empty else R.string.map_waypoints_no_match,
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 24.dp),
            )
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(visibleWaypoints, key = { it.id }) { wp ->
                    val isTarget = wp.id == targetWaypointId
                    val catColor = telemetry.waypointColor(wp.category)
                    val formattedWpCoords = TelemetryFormatters.formatCoordinates(
                        wp.latitude,
                        wp.longitude,
                        coordinateFormat,
                    )
                    Surface(
                        color = if (isTarget) {
                            MaterialTheme.colorScheme.secondaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                        shape = RoundedCornerShape(20.dp),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(10.dp)
                                            .background(catColor, CircleShape),
                                    )
                                    Text(
                                        text = wp.label,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    Surface(
                                        color = catColor.copy(alpha = 0.18f),
                                        shape = CircleShape,
                                    ) {
                                        Text(
                                            text = wp.category.label,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = catColor,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                        )
                                    }
                                }
                                Text(
                                    text = formattedWpCoords,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = telemetry.signalGood,
                                )
                                if (currentLat != null && currentLon != null) {
                                    val dist = CoordinateConverter.distanceMeters(
                                        currentLat,
                                        currentLon,
                                        wp.latitude,
                                        wp.longitude,
                                    )
                                    val brg = CoordinateConverter.bearingDegrees(
                                        currentLat,
                                        currentLon,
                                        wp.latitude,
                                        wp.longitude,
                                    )
                                    Text(
                                        text = "${dist.toInt()} m • ${brg.roundToInt()}° ${CoordinateConverter.cardinalDirection(brg)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                if (wp.note.isNotBlank()) {
                                    Text(
                                        text = wp.note,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }

                            IconButton(
                                onClick = { onCopyCoords(formattedWpCoords) },
                                modifier = Modifier.testTag(TestTags.MAP_WAYPOINT_COPY_PREFIX + wp.id),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ContentCopy,
                                    contentDescription = stringResource(R.string.cd_copy_waypoint_coords),
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp),
                                )
                            }

                            IconButton(
                                onClick = { editingWaypoint = wp },
                                modifier = Modifier.testTag(TestTags.MAP_WAYPOINT_EDIT_PREFIX + wp.id),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Edit,
                                    contentDescription = stringResource(R.string.cd_edit_waypoint),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp),
                                )
                            }

                            IconButton(onClick = { onSelectTarget(wp.id) }) {
                                Icon(
                                    imageVector = Icons.Rounded.Navigation,
                                    contentDescription = stringResource(
                                        if (isTarget) R.string.cd_clear_bearing_target else R.string.cd_navigate_to_waypoint,
                                    ),
                                    tint = if (isTarget) {
                                        telemetry.thermalAlert
                                    } else {
                                        MaterialTheme.colorScheme.primary
                                    },
                                )
                            }

                            IconButton(onClick = { onDelete(wp.id) }) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = stringResource(R.string.cd_delete_waypoint),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    editingWaypoint?.let { target ->
        AddWaypointDialog(
            initialLabel = target.label,
            initialNote = target.note,
            initialCategory = target.category,
            isEditing = true,
            onDismiss = { editingWaypoint = null },
            onSave = { updatedLabel, updatedNote, updatedCategory ->
                onEdit(target, updatedLabel, updatedNote, updatedCategory)
                editingWaypoint = null
            },
        )
    }
}
