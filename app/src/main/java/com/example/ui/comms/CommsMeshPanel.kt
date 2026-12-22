package com.example.ui.comms

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Sos
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.common.TestTags
import com.example.core.domain.model.DispatchMessage
import com.example.core.domain.model.MeshPeer
import com.example.core.domain.model.PeerDiscoveryState
import com.example.core.hardware.P2pSocketState
import com.example.core.hardware.WifiDirectMessagingEngine
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.SquishCard
import com.example.ui.theme.telemetryColors

/** Wi-Fi Direct P2P TCP socket chat dispatch panel with peer discovery carousel, voice notes, and GPS pin cards. */
@Composable
internal fun MeshDispatchPanel(
    uiState: CommsUiState,
    hasGnssFix: Boolean,
    onDraftChange: (String) -> Unit,
    onSendMessage: () -> Unit,
    onSendGpsPin: () -> Unit,
    onSendSosAlert: () -> Unit = {},
    onOpenVoicePicker: () -> Unit = {},
    onTogglePlayVoice: (String) -> Unit = {},
    onToggleAutoReconnect: (Boolean) -> Unit = {},
    onReconnectLastPeer: () -> Unit = {},
    onRetryMessage: (DispatchMessage) -> Unit,
    onOpenPinOnMap: (Double, Double, String) -> Unit,
    onClearMessages: () -> Unit,
    onConnectPeer: (MeshPeer) -> Unit,
    onDisconnectPeer: () -> Unit,
    onOpenIdentity: () -> Unit,
    onToggleDiscovery: () -> Unit,
) {
    val listState = rememberLazyListState()
    var showSosConfirm by remember { mutableStateOf(false) }

    LaunchedEffect(uiState.messages.size) {
        if (uiState.messages.isNotEmpty()) {
            listState.animateScrollToItem(uiState.messages.lastIndex)
        }
    }

    val isLinkActive = uiState.socketState is P2pSocketState.Hosting ||
        uiState.socketState is P2pSocketState.Connected ||
        uiState.socketState is P2pSocketState.Connecting

    SquishCard(
        modifier = Modifier
            .fillMaxSize()
            .padding(bottom = 8.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f),
            ) {
                val dotColor = when {
                    uiState.socketState is P2pSocketState.Hosting ||
                        uiState.socketState is P2pSocketState.Connected -> MaterialTheme.telemetryColors.signalGood
                    uiState.socketState is P2pSocketState.Connecting ||
                        uiState.discoveryState == PeerDiscoveryState.DISCOVERING -> MaterialTheme.telemetryColors.illuminance
                    uiState.socketState is P2pSocketState.Error -> MaterialTheme.telemetryColors.thermalAlert
                    else -> MaterialTheme.colorScheme.outline
                }

                val subtitle = when {
                    uiState.reconnectAttempt > 0 && uiState.lastHostAddress != null -> stringResource(
                        R.string.comms_reconnecting_format,
                        uiState.lastHostAddress,
                        uiState.reconnectAttempt,
                        WifiDirectMessagingEngine.MAX_RECONNECT_ATTEMPTS,
                    )
                    else -> when (val socket = uiState.socketState) {
                        is P2pSocketState.Hosting -> "Hosting TCP • ${socket.connectedClients} peer(s)"
                        is P2pSocketState.Connecting -> "Connecting ${socket.hostAddress}…"
                        is P2pSocketState.Connected -> "Connected • ${socket.hostAddress}"
                        is P2pSocketState.Error -> "Link error: ${socket.message}"
                        P2pSocketState.Disconnected -> when (uiState.discoveryState) {
                            PeerDiscoveryState.DISCOVERING -> stringResource(R.string.comms_wifi_direct_discovering)
                            PeerDiscoveryState.UNAVAILABLE -> stringResource(R.string.comms_wifi_direct_unavailable)
                            PeerDiscoveryState.IDLE -> stringResource(R.string.comms_peers_format, uiState.peers.size)
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .background(dotColor, CircleShape),
                )
                Column {
                    Text(
                        text = stringResource(R.string.comms_channel_title),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = { showSosConfirm = true },
                    modifier = Modifier.testTag(TestTags.COMMS_SOS_ALERT_BUTTON),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Sos,
                        contentDescription = stringResource(R.string.comms_action_send_sos),
                        tint = MaterialTheme.telemetryColors.thermalAlert,
                    )
                }

                IconButton(
                    onClick = onOpenIdentity,
                    modifier = Modifier.testTag(TestTags.COMMS_IDENTITY_BUTTON),
                ) {
                    Icon(
                        imageVector = if (uiState.isEncrypted) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
                        contentDescription = "Configure callsign and encryption",
                        tint = if (uiState.isEncrypted) {
                            MaterialTheme.telemetryColors.signalGood
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }

                if (isLinkActive) {
                    IconButton(onClick = onDisconnectPeer) {
                        Icon(
                            imageVector = Icons.Rounded.LinkOff,
                            contentDescription = "Disconnect peer link",
                            tint = MaterialTheme.telemetryColors.thermalAlert,
                        )
                    }
                }

                IconButton(
                    onClick = onToggleDiscovery,
                    modifier = Modifier.testTag(TestTags.COMMS_DISCOVER_BUTTON),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Radar,
                        contentDescription = stringResource(R.string.comms_action_discover),
                        tint = if (uiState.discoveryState == PeerDiscoveryState.DISCOVERING) {
                            MaterialTheme.telemetryColors.illuminance
                        } else {
                            MaterialTheme.colorScheme.primary
                        },
                    )
                }

                if (uiState.messages.isNotEmpty()) {
                    IconButton(onClick = onClearMessages) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteSweep,
                            contentDescription = stringResource(R.string.comms_action_clear_chat),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        // Auto-reconnect & saved host quick-reconnect strip
        LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .padding(vertical = 4.dp),
            contentPadding = PaddingValues(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item(key = "auto_reconnect") {
                FilterChip(
                    selected = uiState.autoReconnectEnabled,
                    onClick = { onToggleAutoReconnect(!uiState.autoReconnectEnabled) },
                    leadingIcon = {
                        Icon(Icons.Rounded.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
                    },
                    label = {
                        Text(
                            text = stringResource(R.string.comms_auto_reconnect_label),
                            style = MaterialTheme.typography.labelSmall,
                        )
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag(TestTags.COMMS_AUTO_RECONNECT_CHIP),
                )
            }
            val savedHost = uiState.lastHostAddress
            if (!savedHost.isNullOrBlank() && uiState.socketState is P2pSocketState.Disconnected) {
                item(key = "reconnect_last") {
                    FilterChip(
                        selected = false,
                        onClick = onReconnectLastPeer,
                        leadingIcon = {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        },
                        label = {
                            Text(
                                text = stringResource(R.string.comms_reconnect_last_format, savedHost),
                                style = MaterialTheme.typography.labelSmall,
                            )
                        },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag(TestTags.COMMS_RECONNECT_LAST_CHIP),
                    )
                }
            }
        }

        if (uiState.peers.isNotEmpty()) {
            LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .padding(vertical = 8.dp),
                contentPadding = PaddingValues(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(uiState.peers, key = { it.deviceAddress }) { peer ->
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        shape = CircleShape,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .clip(CircleShape)
                            .clickable { onConnectPeer(peer) },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Devices,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = "${peer.deviceName} • ${peer.statusLabel}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                        }
                    }
                }
            }
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            if (uiState.messages.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    EmptyStateCard(
                        icon = Icons.Rounded.Forum,
                        title = stringResource(R.string.comms_empty_messages_title),
                        body = stringResource(R.string.comms_empty_messages_body),
                        actionLabel = if (uiState.discoveryState == PeerDiscoveryState.DISCOVERING) {
                            stringResource(R.string.comms_action_stop_discover)
                        } else {
                            stringResource(R.string.comms_action_discover)
                        },
                        onAction = onToggleDiscovery,
                    )
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    items(uiState.messages, key = { it.id }) { msg ->
                        ChatBubble(
                            message = msg,
                            onRetry = { onRetryMessage(msg) },
                            onOpenPinOnMap = onOpenPinOnMap,
                            playingVoicePath = uiState.playingVoicePath,
                            onTogglePlayVoice = onTogglePlayVoice,
                        )
                    }
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp)
                .clip(RoundedCornerShape(28.dp))
                .background(MaterialTheme.colorScheme.surface)
                .padding(start = 18.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(modifier = Modifier.weight(1f)) {
                if (uiState.draftMessage.isEmpty()) {
                    Text(
                        text = stringResource(R.string.comms_input_hint),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                BasicTextField(
                    value = uiState.draftMessage,
                    onValueChange = onDraftChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(
                        color = MaterialTheme.colorScheme.onSurface,
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { onSendMessage() }),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(TestTags.COMMS_MESSAGE_INPUT),
                )
            }

            Spacer(modifier = Modifier.width(4.dp))

            IconButton(
                onClick = onOpenVoicePicker,
                modifier = Modifier.testTag(TestTags.COMMS_ATTACH_VOICE_BUTTON),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Mic,
                    contentDescription = stringResource(R.string.comms_action_attach_voice),
                    tint = if (uiState.savedAudioClips.isNotEmpty()) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }

            IconButton(
                onClick = onSendGpsPin,
                modifier = Modifier.testTag(TestTags.COMMS_SHARE_PIN_BUTTON),
            ) {
                Icon(
                    imageVector = Icons.Rounded.LocationOn,
                    contentDescription = "Share live GPS pin",
                    tint = if (hasGnssFix) {
                        MaterialTheme.telemetryColors.signalGood
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }

            IconButton(
                onClick = onSendMessage,
                modifier = Modifier
                    .background(MaterialTheme.colorScheme.primaryContainer, CircleShape)
                    .testTag(TestTags.COMMS_SEND_BUTTON),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.Send,
                    contentDescription = stringResource(R.string.comms_action_send),
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
        }
    }

    if (showSosConfirm) {
        CommsSosConfirmDialog(
            hasGnssFix = hasGnssFix,
            onConfirm = {
                showSosConfirm = false
                onSendSosAlert()
            },
            onDismiss = { showSosConfirm = false },
        )
    }
}
