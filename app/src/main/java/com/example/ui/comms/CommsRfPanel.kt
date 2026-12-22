package com.example.ui.comms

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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WifiFind
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.common.TestTags
import com.example.core.domain.model.RfSignal
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.SquishCard
import com.example.ui.theme.telemetryColors

/** Permission-gated Wi-Fi RF scanner list and empty/permission states. */
@Composable
internal fun RfScannerPanel(
    uiState: CommsUiState,
    onRequestPermission: () -> Unit,
    onScan: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = if (!uiState.isWifiEnabled && uiState.hasRfPermission) {
                    stringResource(R.string.comms_rf_wifi_disabled)
                } else {
                    "${uiState.rfSignals.size} signal(s) detected"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            FilledTonalButton(
                onClick = {
                    if (uiState.hasRfPermission) onScan() else onRequestPermission()
                },
                modifier = Modifier
                    .height(48.dp)
                    .testTag(TestTags.COMMS_RF_SCAN_BUTTON),
                shape = CircleShape,
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.comms_rf_action_scan))
            }
        }

        if (!uiState.hasRfPermission) {
            EmptyStateCard(
                icon = Icons.Rounded.WifiFind,
                title = stringResource(R.string.comms_rf_permission_title),
                body = stringResource(R.string.comms_rf_permission_body),
                actionLabel = stringResource(R.string.comms_rf_grant_permission),
                onAction = onRequestPermission,
            )
        } else if (uiState.rfSignals.isEmpty()) {
            EmptyStateCard(
                icon = Icons.Rounded.Wifi,
                title = stringResource(R.string.comms_rf_empty_title),
                body = stringResource(R.string.comms_rf_empty_body),
                actionLabel = stringResource(R.string.comms_rf_action_scan),
                onAction = onScan,
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(uiState.rfSignals, key = { it.id }) { signal ->
                    RfSignalCard(signal = signal)
                }
            }
        }
    }
}

@Composable
private fun RfSignalCard(signal: RfSignal) {
    val signalColor = when {
        signal.strengthPercent >= 65 -> MaterialTheme.telemetryColors.signalGood
        signal.strengthPercent >= 35 -> MaterialTheme.telemetryColors.illuminance
        else -> MaterialTheme.telemetryColors.thermalAlert
    }

    SquishCard(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = signal.ssid,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                    )
                    if (signal.isSecured) {
                        Icon(
                            imageVector = Icons.Rounded.Lock,
                            contentDescription = "Secured",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "${signal.radioType.name} • ${signal.channelLabel}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = "${signal.rssiDbm} dBm",
                    style = MaterialTheme.typography.labelLarge,
                    color = signalColor,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Box(
                    modifier = Modifier
                        .width(96.dp)
                        .height(8.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(signal.strengthPercent / 100f)
                            .height(8.dp)
                            .clip(CircleShape)
                            .background(signalColor),
                    )
                }
            }
        }
    }
}

/** Dialog for configuring the operator callsign and optional AES-256-GCM shared passphrase. */
@Composable
internal fun CommsIdentityDialog(
    currentCallsign: String,
    isEncrypted: Boolean,
    keyFingerprint: String,
    onSave: (String, String) -> Unit,
    onDismiss: () -> Unit,
) {
    var callsign by remember(currentCallsign) { mutableStateOf(currentCallsign) }
    var passphrase by remember { mutableStateOf("") }
    var showPassphrase by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        icon = {
            Icon(
                imageVector = if (isEncrypted) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
                contentDescription = null,
                tint = if (isEncrypted) {
                    MaterialTheme.telemetryColors.signalGood
                } else {
                    MaterialTheme.colorScheme.primary
                },
            )
        },
        title = { Text(stringResource(R.string.comms_identity_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = if (isEncrypted && keyFingerprint.isNotEmpty()) {
                        stringResource(R.string.comms_identity_encrypted_hint, keyFingerprint)
                    } else {
                        stringResource(R.string.comms_identity_unencrypted_hint)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (isEncrypted) {
                        MaterialTheme.telemetryColors.signalGood
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )

                OutlinedTextField(
                    value = callsign,
                    onValueChange = { callsign = it.take(24) },
                    label = { Text(stringResource(R.string.comms_identity_callsign_label)) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(TestTags.COMMS_CALLSIGN_INPUT),
                )

                OutlinedTextField(
                    value = passphrase,
                    onValueChange = { passphrase = it },
                    label = { Text(stringResource(R.string.comms_identity_passphrase_label)) },
                    singleLine = true,
                    visualTransformation = if (showPassphrase) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    trailingIcon = {
                        IconButton(onClick = { showPassphrase = !showPassphrase }) {
                            Icon(
                                imageVector = if (showPassphrase) {
                                    Icons.Rounded.VisibilityOff
                                } else {
                                    Icons.Rounded.Visibility
                                },
                                contentDescription = stringResource(
                                    if (showPassphrase) R.string.cd_hide_passphrase else R.string.cd_show_passphrase,
                                ),
                            )
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(TestTags.COMMS_PASSPHRASE_INPUT),
                )

                if (isEncrypted) {
                    OutlinedButton(
                        onClick = { onSave(callsign, "") },
                        modifier = Modifier.fillMaxWidth(),
                        shape = CircleShape,
                    ) {
                        Text(stringResource(R.string.comms_identity_disable_encryption))
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(callsign, passphrase) },
                modifier = Modifier.testTag(TestTags.COMMS_IDENTITY_SAVE_BUTTON),
            ) {
                Text(stringResource(R.string.comms_identity_save))
            }
        },
    )
}
