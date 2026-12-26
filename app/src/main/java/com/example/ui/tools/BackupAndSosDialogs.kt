package com.example.ui.tools

import android.content.ClipData
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Sos
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import com.example.core.domain.util.MgrsUtmConverter
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.core.common.TelemetryFormatters
import com.example.core.common.TestTags
import com.example.core.domain.model.GnssFix
import com.example.core.domain.util.CoordinateConverter
import com.example.ui.theme.telemetryColors
import kotlinx.coroutines.launch

/**
 * Dialog for exporting and restoring OffStack's entire Room database as either
 * plaintext JSON or an AES-256-GCM encrypted backup envelope.
 */
@Composable
fun BackupRestoreDialog(
    onExport: (passphrase: String) -> Unit,
    onImport: (passphrase: String, replaceExisting: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    var passphrase by remember { mutableStateOf("") }
    var showPassphrase by remember { mutableStateOf(false) }
    var replaceExisting by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        icon = {
            Icon(
                imageVector = Icons.Rounded.Backup,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
        },
        title = { Text(stringResource(R.string.backup_dialog_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = stringResource(R.string.backup_dialog_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                OutlinedTextField(
                    value = passphrase,
                    onValueChange = { passphrase = it },
                    label = { Text(stringResource(R.string.backup_passphrase_label)) },
                    singleLine = true,
                    visualTransformation = if (showPassphrase) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    trailingIcon = {
                        IconButton(onClick = { showPassphrase = !showPassphrase }) {
                            Icon(
                                imageVector = if (showPassphrase) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = stringResource(
                                    if (showPassphrase) R.string.cd_hide_passphrase else R.string.cd_show_passphrase,
                                ),
                            )
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(TestTags.BACKUP_PASSPHRASE_INPUT),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.backup_replace_title),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = stringResource(
                                if (replaceExisting) R.string.backup_replace_clear else R.string.backup_replace_merge,
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Switch(
                        checked = replaceExisting,
                        onCheckedChange = { replaceExisting = it },
                        modifier = Modifier.testTag(TestTags.BACKUP_REPLACE_SWITCH),
                    )
                }

                FilledTonalButton(
                    onClick = { onExport(passphrase) },
                    shape = CircleShape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag(TestTags.BACKUP_EXPORT_BUTTON),
                ) {
                    Icon(Icons.Rounded.FileDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        stringResource(
                            if (passphrase.isBlank()) R.string.backup_export_plain else R.string.backup_export_encrypted,
                        ),
                    )
                }

                OutlinedButton(
                    onClick = { onImport(passphrase, replaceExisting) },
                    shape = CircleShape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag(TestTags.BACKUP_IMPORT_BUTTON),
                ) {
                    Icon(Icons.Rounded.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.backup_import_action))
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag(TestTags.BACKUP_DONE_BUTTON),
            ) {
                Text(stringResource(R.string.action_done))
            }
        },
    )
}

/**
 * Full-screen high-contrast SOS Emergency Beacon with optional screen strobe,
 * LED torch SOS cadence, repeating audio distress chime, and live GNSS card.
 */
@Composable
fun SosBeaconDialog(
    currentFix: GnssFix?,
    isTorchAvailable: Boolean,
    isActive: Boolean,
    activePulse: Boolean,
    onStart: (useTorch: Boolean, useTone: Boolean) -> Unit,
    onStop: () -> Unit,
    onCopyMessage: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var useStrobe by remember { mutableStateOf(true) }
    var useTorch by remember { mutableStateOf(isTorchAvailable) }
    var useTone by remember { mutableStateOf(true) }

    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val copiedSosMsg = stringResource(R.string.sos_copied_message)
    val telemetry = MaterialTheme.telemetryColors

    DisposableEffect(Unit) {
        onDispose { onStop() }
    }

    val backgroundColor = when {
        isActive && useStrobe && activePulse -> telemetry.sosStrobeBright
        isActive && useStrobe -> telemetry.sosStrobeAlert
        else -> MaterialTheme.colorScheme.surfaceContainerLowest
    }
    val foregroundColor = when {
        isActive && useStrobe && activePulse -> telemetry.sosStrobeInk
        isActive && useStrobe -> telemetry.sosStrobeOnAlert
        else -> MaterialTheme.colorScheme.onSurface
    }

    Dialog(
        onDismissRequest = {
            onStop()
            onDismiss()
        },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(backgroundColor)
                .safeDrawingPadding()
                .padding(24.dp),
        ) {
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = if (isActive) Icons.Rounded.Sos else Icons.Rounded.Warning,
                        contentDescription = null,
                        tint = if (isActive && useStrobe) foregroundColor else telemetry.thermalAlert,
                        modifier = Modifier.size(64.dp),
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = stringResource(if (isActive) R.string.sos_title_active else R.string.sos_title_idle),
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = foregroundColor,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        text = stringResource(if (isActive) R.string.sos_subtitle_active else R.string.sos_subtitle_idle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = foregroundColor.copy(alpha = 0.85f),
                        textAlign = TextAlign.Center,
                    )
                }

                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.96f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = stringResource(
                                if (currentFix != null) R.string.sos_card_gnss_ready else R.string.sos_card_gnss_waiting,
                            ),
                            style = MaterialTheme.typography.labelLarge,
                            color = telemetry.thermalAlert,
                        )
                        if (currentFix != null) {
                            val decText = TelemetryFormatters.formatCoordPair(currentFix.latitude, currentFix.longitude)
                            val dmsText = "${CoordinateConverter.decimalToDms(currentFix.latitude, true)}  ${CoordinateConverter.decimalToDms(currentFix.longitude, false)}"
                            val mgrsText = MgrsUtmConverter.latLonToMgrs(currentFix.latitude, currentFix.longitude)
                            Text(
                                text = decText,
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            if (mgrsText != null) {
                                Text(
                                    text = "MGRS: $mgrsText",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = telemetry.signalGood,
                                )
                            }
                            Text(
                                text = dmsText,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = stringResource(R.string.sos_accuracy_format, currentFix.accuracyMeters.toInt()) +
                                    (currentFix.altitudeMeters?.let { stringResource(R.string.sos_altitude_suffix_format, it.toInt()) } ?: ""),
                                style = MaterialTheme.typography.labelMedium,
                                color = telemetry.elevation,
                            )
                            FilledTonalButton(
                                onClick = {
                                    scope.launch {
                                        val payload = buildString {
                                            append("SOS Position: ").append(decText)
                                            if (mgrsText != null) {
                                                append(" | MGRS: ").append(mgrsText)
                                            }
                                            append(" | DMS: ").append(dmsText)
                                        }
                                        clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("SOS", payload)))
                                        onCopyMessage(copiedSosMsg)
                                    }
                                },
                                shape = CircleShape,
                                modifier = Modifier.height(48.dp),
                            ) {
                                Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.sos_action_copy_coords))
                            }
                        } else {
                            Text(
                                text = stringResource(R.string.sos_waiting_body),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                if (!isActive) {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            BeaconToggle(stringResource(R.string.sos_toggle_strobe), useStrobe) { useStrobe = it }
                            BeaconToggle(stringResource(R.string.sos_toggle_torch), useTorch, enabled = isTorchAvailable) { useTorch = it }
                            BeaconToggle(stringResource(R.string.sos_toggle_tone), useTone) { useTone = it }
                        }
                    }
                }

                }

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (isActive) {
                        Button(
                            onClick = onStop,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = telemetry.sosStrobeInk,
                                contentColor = telemetry.sosStrobeOnAlert,
                            ),
                            shape = CircleShape,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(60.dp)
                                .testTag(TestTags.SOS_STOP_BUTTON),
                        ) {
                            Icon(Icons.Rounded.Stop, contentDescription = null, modifier = Modifier.size(24.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.sos_action_stop), style = MaterialTheme.typography.titleMedium)
                        }
                    } else {
                        Button(
                            onClick = { onStart(useTorch, useTone) },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = telemetry.thermalAlert,
                                contentColor = telemetry.onThermalAlert,
                            ),
                            shape = CircleShape,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(60.dp),
                        ) {
                            Icon(Icons.Rounded.Sos, contentDescription = null, modifier = Modifier.size(24.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.sos_action_activate), style = MaterialTheme.typography.titleMedium)
                        }
                    }

                    TextButton(
                        onClick = {
                            onStop()
                            onDismiss()
                        },
                        modifier = Modifier.align(Alignment.CenterHorizontally),
                    ) {
                        Text(
                            text = stringResource(R.string.action_close),
                            color = if (isActive && useStrobe) foregroundColor else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BeaconToggle(
    label: String,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Switch(
            checked = checked && enabled,
            enabled = enabled,
            onCheckedChange = onCheckedChange,
        )
    }
}
