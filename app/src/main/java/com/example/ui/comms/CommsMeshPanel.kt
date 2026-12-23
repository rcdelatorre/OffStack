package com.example.ui.comms

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.domain.model.DispatchMessage
import com.example.core.domain.model.MeshPeer
import com.example.core.domain.model.PeerDiscoveryState
import com.example.core.hardware.P2pSocketState
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.SquishCard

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
    onExportMessages: () -> Unit = {},
    onClearMessages: () -> Unit,
    onConnectPeer: (MeshPeer) -> Unit,
    onDisconnectPeer: () -> Unit,
    onOpenIdentity: () -> Unit,
    onToggleDiscovery: () -> Unit,
) {
    val listState = rememberLazyListState()
    var showSosConfirm by remember { mutableStateOf(false) }
    var showSearch by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }

    val visibleMessages = remember(uiState.messages, searchQuery) {
        val needle = searchQuery.trim()
        if (needle.isEmpty()) {
            uiState.messages
        } else {
            uiState.messages.filter { msg ->
                msg.body.contains(needle, ignoreCase = true) ||
                    msg.sender.contains(needle, ignoreCase = true) ||
                    msg.transport.contains(needle, ignoreCase = true)
            }
        }
    }

    LaunchedEffect(uiState.messages.size, searchQuery) {
        if (searchQuery.isBlank() && uiState.messages.isNotEmpty()) {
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
        MeshStatusHeader(
            uiState = uiState,
            isLinkActive = isLinkActive,
            showSearch = showSearch,
            onRequestSos = { showSosConfirm = true },
            onOpenIdentity = onOpenIdentity,
            onDisconnectPeer = onDisconnectPeer,
            onToggleDiscovery = onToggleDiscovery,
            onToggleSearch = {
                showSearch = !showSearch
                if (!showSearch) searchQuery = ""
            },
            onExportMessages = onExportMessages,
            onClearMessages = onClearMessages,
        )

        if (showSearch && uiState.messages.isNotEmpty()) {
            MeshSearchBar(
                query = searchQuery,
                onQueryChange = { searchQuery = it },
            )
        }

        MeshReconnectStrip(
            uiState = uiState,
            onToggleAutoReconnect = onToggleAutoReconnect,
            onReconnectLastPeer = onReconnectLastPeer,
        )

        if (uiState.peers.isNotEmpty()) {
            MeshPeersStrip(
                peers = uiState.peers,
                onConnectPeer = onConnectPeer,
            )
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
            } else if (visibleMessages.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(R.string.comms_search_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    items(visibleMessages, key = { it.id }) { msg ->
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

        MeshComposerBar(
            draftMessage = uiState.draftMessage,
            hasSavedAudioClips = uiState.savedAudioClips.isNotEmpty(),
            hasGnssFix = hasGnssFix,
            onDraftChange = onDraftChange,
            onOpenVoicePicker = onOpenVoicePicker,
            onSendGpsPin = onSendGpsPin,
            onSendMessage = onSendMessage,
        )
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
