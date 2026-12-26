package com.example.ui.tools

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.common.TelemetryFormatters
import com.example.core.common.TestTags
import com.example.core.domain.model.NetworkDiagnosticsReport
import com.example.core.domain.model.SensorLogEntry
import com.example.core.domain.util.FieldExportCodec
import com.example.ui.theme.telemetryColors

private enum class LogbookFilter(val label: String) {
    ALL("All"),
    ELEV("Elev"),
    TEMP("Temp"),
    EMF("EMF"),
    LUX("Lux"),
}

/** Displays Room-persisted sensor telemetry snapshots with summary stats, filtering, and export. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LogbookToolDialog(
    logs: List<SensorLogEntry>,
    metricUnits: Boolean,
    onExportCsv: () -> Unit,
    onExportText: () -> Unit = {},
    onDeleteEntry: (Long) -> Unit = {},
    onClearAll: () -> Unit,
    onDismiss: () -> Unit,
) {
    var searchQuery by remember { mutableStateOf("") }
    var activeFilter by remember { mutableStateOf(LogbookFilter.ALL) }

    val filteredLogs = remember(logs, searchQuery, activeFilter, metricUnits) {
        val needle = searchQuery.trim()
        logs.filter { entry ->
            val filterMatches = when (activeFilter) {
                LogbookFilter.ALL -> true
                LogbookFilter.ELEV -> entry.elevationMeters != null
                LogbookFilter.TEMP -> entry.temperatureCelsius != null
                LogbookFilter.EMF -> entry.magneticFieldUt != null
                LogbookFilter.LUX -> entry.illuminanceLux != null
            }
            if (!filterMatches) return@filter false
            if (needle.isEmpty()) return@filter true
            val ts = TelemetryFormatters.formatLogTimestamp(entry.timestampMillis)
            val elev = TelemetryFormatters.formatElevation(entry.elevationMeters, metricUnits)
            val temp = TelemetryFormatters.formatTemperature(entry.temperatureCelsius, metricUnits)
            val emf = TelemetryFormatters.formatEmf(entry.magneticFieldUt)
            val lux = TelemetryFormatters.formatLux(entry.illuminanceLux)
            ts.contains(needle, ignoreCase = true) ||
                elev.contains(needle, ignoreCase = true) ||
                temp.contains(needle, ignoreCase = true) ||
                emf.contains(needle, ignoreCase = true) ||
                lux.contains(needle, ignoreCase = true)
        }
    }

    val summary = remember(filteredLogs) {
        FieldExportCodec.computeSensorLogSummary(filteredLogs)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = { Text(stringResource(R.string.logbook_dialog_title)) },
        text = {
            if (logs.isEmpty()) {
                Text(
                    text = stringResource(R.string.logbook_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            onClick = onExportCsv,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag(TestTags.LOGBOOK_EXPORT_CSV_BUTTON),
                            shape = CircleShape,
                            contentPadding = PaddingValues(horizontal = 10.dp),
                        ) {
                            Icon(Icons.Rounded.FileDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(stringResource(R.string.logbook_export_csv), maxLines = 1)
                        }

                        OutlinedButton(
                            onClick = onExportText,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag(TestTags.LOGBOOK_EXPORT_TXT_BUTTON),
                            shape = CircleShape,
                            contentPadding = PaddingValues(horizontal = 10.dp),
                        ) {
                            Icon(Icons.Rounded.FileDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(stringResource(R.string.logbook_export_txt), maxLines = 1)
                        }
                    }

                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag(TestTags.LOGBOOK_STATS_CARD),
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = pluralStringResource(R.plurals.logbook_stats_title, summary.count, summary.count),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            summary.elevationMeters?.let { r ->
                                Text(
                                    text = stringResource(
                                        R.string.logbook_summary_elev_format,
                                        TelemetryFormatters.formatElevation(r.min, metricUnits),
                                        TelemetryFormatters.formatElevation(r.max, metricUnits),
                                        TelemetryFormatters.formatElevation(r.avg, metricUnits),
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                            summary.temperatureCelsius?.let { r ->
                                Text(
                                    text = stringResource(
                                        R.string.logbook_summary_temp_format,
                                        TelemetryFormatters.formatTemperature(r.min, metricUnits),
                                        TelemetryFormatters.formatTemperature(r.max, metricUnits),
                                        TelemetryFormatters.formatTemperature(r.avg, metricUnits),
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                            summary.emfUt?.let { r ->
                                Text(
                                    text = stringResource(
                                        R.string.logbook_summary_emf_format,
                                        TelemetryFormatters.formatEmf(r.avg),
                                        TelemetryFormatters.formatEmf(r.max),
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }

                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text(stringResource(R.string.logbook_search_hint)) },
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                        trailingIcon = {
                            if (searchQuery.isNotEmpty()) {
                                IconButton(onClick = { searchQuery = "" }) {
                                    Icon(Icons.Rounded.Clear, contentDescription = stringResource(R.string.action_cancel))
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag(TestTags.LOGBOOK_SEARCH_INPUT),
                    )

                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        LogbookFilter.entries.forEach { filter ->
                            FilterChip(
                                selected = activeFilter == filter,
                                onClick = { activeFilter = filter },
                                label = { Text(filter.label, style = MaterialTheme.typography.labelSmall) },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag(TestTags.LOGBOOK_FILTER_PREFIX + filter.name.lowercase()),
                            )
                        }
                    }

                    if (filteredLogs.isEmpty()) {
                        Text(
                            text = stringResource(R.string.logbook_no_match),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 12.dp),
                        )
                    } else {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            filteredLogs.forEach { entry ->
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = TelemetryFormatters.formatLogTimestamp(entry.timestampMillis),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary,
                                            )
                                            Spacer(modifier = Modifier.height(2.dp))
                                            Text(
                                                text = stringResource(
                                                    R.string.logbook_entry_readings_format,
                                                    TelemetryFormatters.formatElevation(entry.elevationMeters, metricUnits),
                                                    TelemetryFormatters.formatTemperature(entry.temperatureCelsius, metricUnits),
                                                    TelemetryFormatters.formatEmf(entry.magneticFieldUt),
                                                ),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurface,
                                            )
                                            Text(
                                                text = stringResource(
                                                    R.string.logbook_entry_tilt_lux_format,
                                                    TelemetryFormatters.formatAngle(entry.pitchDegrees),
                                                    TelemetryFormatters.formatAngle(entry.rollDegrees),
                                                    TelemetryFormatters.formatLux(entry.illuminanceLux),
                                                ),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }

                                        IconButton(
                                            onClick = { onDeleteEntry(entry.id) },
                                            modifier = Modifier.testTag(TestTags.LOGBOOK_DELETE_PREFIX + entry.id),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.DeleteOutline,
                                                contentDescription = stringResource(R.string.cd_delete_log_entry),
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        dismissButton = {
            if (logs.isNotEmpty()) {
                TextButton(onClick = onClearAll) {
                    Text(stringResource(R.string.logbook_clear_all))
                }
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) {
                Text(stringResource(R.string.action_close))
            }
        },
    )
}

/** Local-only network interface & gateway reachability diagnostic dialog. */
@Composable
fun NetworkDiagnosticsDialog(
    report: NetworkDiagnosticsReport?,
    isChecking: Boolean,
    onRefresh: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = { Text(stringResource(R.string.netdiag_dialog_title)) },
        text = {
            if (isChecking || report == null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(120.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator()
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(
                                text = report.transportLabel,
                                style = MaterialTheme.typography.titleSmall,
                                color = if (report.isOnline) {
                                    MaterialTheme.telemetryColors.signalGood
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                            report.gatewayAddress?.let { gw ->
                                val status = if (report.gatewayReachable == true) "Reachable" else "Unreachable"
                                Text(
                                    text = "${stringResource(R.string.netdiag_gateway_label)}: $gw ($status)",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }

                    if (report.interfaces.isEmpty()) {
                        Text(
                            text = stringResource(R.string.netdiag_no_interfaces),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        report.interfaces.take(5).forEach { iface ->
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Text(
                                        text = "${iface.name}${if (iface.isLoopback) " (Loopback)" else ""}",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    Text(
                                        text = iface.addresses.joinToString(", "),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.telemetryColors.elevation,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onRefresh) {
                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text(stringResource(R.string.netdiag_action_refresh))
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) {
                Text(stringResource(R.string.action_close))
            }
        },
    )
}
