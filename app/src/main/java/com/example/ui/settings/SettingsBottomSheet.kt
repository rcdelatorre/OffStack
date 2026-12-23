package com.example.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GpsFixed
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.R
import com.example.core.common.TelemetryFormatters
import com.example.core.common.TestTags
import com.example.core.domain.model.CoordinateFormat
import com.example.core.domain.model.ThemeContrastMode
import com.example.ui.components.IconBadge
import com.example.ui.components.SquishCard
import java.util.Locale

/**
 * Expressive Material 3 bottom sheet for theme contrast modes, real local disk
 * usage management, and the onboard hardware sensor inventory.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsBottomSheet(
    uiState: SettingsUiState,
    onRefreshDiagnostics: () -> Unit,
    onSelectContrast: (ThemeContrastMode) -> Unit,
    onToggleGpsOnly: (Boolean) -> Unit = {},
    onSelectCoordinateFormat: (CoordinateFormat) -> Unit = {},
    onClearLogs: () -> Unit,
    onSetHardwareDialogVisible: (Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    LaunchedEffect(Unit) {
        onRefreshDiagnostics()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(topStart = 36.dp, topEnd = 36.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = stringResource(R.string.settings_title),
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )

            // Theme Contrast Card
            SquishCard(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        IconBadge(
                            icon = Icons.Rounded.Palette,
                            tint = MaterialTheme.colorScheme.primary,
                            sizeDp = 42,
                        )
                        Column {
                            Text(
                                text = stringResource(R.string.settings_contrast_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = stringResource(R.string.settings_contrast_desc),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ThemeContrastMode.entries.forEach { mode ->
                            val label = when (mode) {
                                ThemeContrastMode.OBSIDIAN -> stringResource(R.string.settings_contrast_standard)
                                ThemeContrastMode.AMOLED -> stringResource(R.string.settings_contrast_high)
                                ThemeContrastMode.DYNAMIC -> stringResource(R.string.settings_contrast_dynamic)
                            }
                            FilterChip(
                                selected = uiState.preferences.themeContrast == mode,
                                onClick = { onSelectContrast(mode) },
                                label = { Text(label, maxLines = 1) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }

            // Storage Management Card
            SquishCard(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        modifier = Modifier.weight(1f).padding(end = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        IconBadge(
                            icon = Icons.Rounded.Storage,
                            tint = MaterialTheme.colorScheme.secondary,
                            sizeDp = 42,
                        )
                        Column {
                            Text(
                                text = stringResource(R.string.settings_storage_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = stringResource(
                                    R.string.settings_storage_format,
                                    TelemetryFormatters.formatBytes(uiState.storageSummary.totalBytes),
                                    uiState.storageSummary.recordingCount,
                                    uiState.storageSummary.logCount,
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    TextButton(
                        onClick = onClearLogs,
                        enabled = uiState.storageSummary.logCount > 0,
                        modifier = Modifier.testTag(TestTags.SETTINGS_CLEAR_LOGS_BUTTON),
                    ) {
                        Text(stringResource(R.string.settings_storage_clear_logs))
                    }
                }
            }

            // Hardware Inventory Card
            SquishCard(
                onClick = { onSetHardwareDialogVisible(true) },
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    IconBadge(
                        icon = Icons.Rounded.Memory,
                        tint = MaterialTheme.colorScheme.tertiary,
                        sizeDp = 42,
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.settings_hardware_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "${stringResource(R.string.settings_hardware_desc)} (${uiState.hardwareInventory.size} detected)",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // GPS-Only Privacy Mode Card
            SquishCard(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        IconBadge(
                            icon = Icons.Rounded.GpsFixed,
                            tint = MaterialTheme.colorScheme.primary,
                            sizeDp = 42,
                        )
                        Column {
                            Text(
                                text = stringResource(R.string.settings_gps_only_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = stringResource(R.string.settings_gps_only_desc),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    Switch(
                        checked = uiState.preferences.gpsOnlyMode,
                        onCheckedChange = onToggleGpsOnly,
                        modifier = Modifier.testTag(TestTags.SETTINGS_GPS_ONLY_SWITCH),
                    )
                }
            }

            // Coordinate Format Card
            SquishCard(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        IconBadge(
                            icon = Icons.Rounded.MyLocation,
                            tint = MaterialTheme.colorScheme.secondary,
                            sizeDp = 42,
                        )
                        Column {
                            Text(
                                text = stringResource(R.string.settings_coord_format_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = stringResource(R.string.settings_coord_format_desc),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CoordinateFormat.entries.forEach { format ->
                            FilterChip(
                                selected = uiState.preferences.coordinateFormat == format,
                                onClick = { onSelectCoordinateFormat(format) },
                                label = { Text(format.label, maxLines = 1) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag(TestTags.SETTINGS_COORD_FORMAT_PREFIX + format.name.lowercase()),
                            )
                        }
                    }
                }
            }

            // About & Build Info Card
            SquishCard(
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.testTag(TestTags.SETTINGS_ABOUT_CARD),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    IconBadge(
                        icon = Icons.Rounded.Info,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        sizeDp = 42,
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.settings_about_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = stringResource(
                                R.string.settings_about_version_format,
                                BuildConfig.VERSION_NAME,
                                BuildConfig.VERSION_CODE,
                                BuildConfig.BUILD_TYPE,
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = stringResource(R.string.settings_about_posture),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            Button(
                onClick = onDismiss,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag(TestTags.SETTINGS_DONE_BUTTON),
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ),
            ) {
                Text(
                    text = stringResource(R.string.settings_done),
                    style = MaterialTheme.typography.titleSmall,
                )
            }
        }
    }

    if (uiState.showHardwareDialog) {
        AlertDialog(
            onDismissRequest = { onSetHardwareDialogVisible(false) },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text(stringResource(R.string.settings_hardware_title)) },
            text = {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(uiState.hardwareInventory) { sensor ->
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerLowest,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(
                                    text = sensor.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = "${sensor.vendor} • ${sensor.typeLabel}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                Text(
                                    text = String.format(
                                        Locale.US,
                                        "Max: %.1f • Res: %.4f • %.2f mA",
                                        sensor.maxRange,
                                        sensor.resolution,
                                        sensor.powerMa,
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = { onSetHardwareDialogVisible(false) }) {
                    Text(stringResource(R.string.action_close))
                }
            },
        )
    }
}
