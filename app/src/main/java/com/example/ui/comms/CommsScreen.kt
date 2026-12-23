package com.example.ui.comms

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.common.TestTags
import com.example.core.domain.model.AudioRecording
import com.example.core.domain.model.CommsTab
import com.example.core.domain.model.DispatchMessage
import com.example.core.domain.model.MeshPeer
import com.example.core.domain.model.RfSignal
import com.example.core.domain.util.FieldExportCodec
import com.example.ui.components.ExpressiveFilterChip
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Local communications hub featuring real Wi-Fi Direct P2P TCP socket chat
 * persisted in Room and a permission-gated Wi-Fi RF scanner.
 */
@Composable
fun CommsScreen(
    uiState: CommsUiState,
    onSelectTab: (CommsTab) -> Unit,
    onDraftChange: (String) -> Unit,
    onSendMessage: () -> Unit,
    onSendGpsPin: () -> Unit = {},
    onSendSosAlert: () -> Unit = {},
    onSetVoicePickerVisible: (Boolean) -> Unit = {},
    onSendVoiceNote: (AudioRecording) -> Unit = {},
    onTogglePlayVoice: (String) -> Unit = {},
    onToggleAutoReconnect: (Boolean) -> Unit = {},
    onReconnectLastPeer: () -> Unit = {},
    onRetryMessage: (DispatchMessage) -> Unit = {},
    onOpenPinOnMap: (Double, Double, String) -> Unit = { _, _, _ -> },
    hasGnssFix: Boolean = false,
    onClearMessages: () -> Unit,
    onToggleDiscovery: () -> Unit,
    onConnectPeer: (MeshPeer) -> Unit,
    onDisconnectPeer: () -> Unit,
    onSetIdentityDialogVisible: (Boolean) -> Unit,
    onSaveIdentity: (String, String) -> Unit,
    onScanRf: (String) -> Unit,
    onShowMessage: (String) -> Unit,
    onConsumeNotice: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val hiddenLabel = stringResource(R.string.comms_rf_hidden_network)
    val exportSavedMsg = stringResource(R.string.comms_export_saved)
    val exportFailedMsg = stringResource(R.string.comms_export_failed)
    val rfExportSavedMsg = stringResource(R.string.comms_rf_export_saved)
    val rfExportFailedMsg = stringResource(R.string.comms_rf_export_failed)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pendingRfExport by remember { mutableStateOf<List<RfSignal>>(emptyList()) }

    val exportLogLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val payload = FieldExportCodec.dispatchMessagesToText(uiState.messages)
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(payload.toByteArray(Charsets.UTF_8))
                        out.flush()
                        true
                    } ?: false
                }.getOrDefault(false)
            }
            onShowMessage(if (ok) exportSavedMsg else exportFailedMsg)
        }
    }

    val exportRfCsvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val snapshot = pendingRfExport
        scope.launch {
            val payload = FieldExportCodec.rfSignalsToCsv(snapshot)
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(payload.toByteArray(Charsets.UTF_8))
                        out.flush()
                        true
                    } ?: false
                }.getOrDefault(false)
            }
            onShowMessage(if (ok) rfExportSavedMsg else rfExportFailedMsg)
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        onScanRf(hiddenLabel)
    }

    LaunchedEffect(uiState.statusNotice) {
        uiState.statusNotice?.let { notice ->
            onShowMessage(notice)
            onConsumeNotice()
        }
    }

    val requestNearbyPermissions = {
        val requested = buildList {
            add(Manifest.permission.ACCESS_FINE_LOCATION)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.NEARBY_WIFI_DEVICES)
            }
        }.toTypedArray()
        permissionLauncher.launch(requested)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ExpressiveFilterChip(
                label = stringResource(R.string.comms_tab_mesh),
                selected = uiState.activeTab == CommsTab.MESH,
                icon = Icons.Rounded.Forum,
                onClick = { onSelectTab(CommsTab.MESH) },
                modifier = Modifier.testTag(TestTags.COMMS_CHIP_MESH),
            )

            ExpressiveFilterChip(
                label = stringResource(R.string.comms_tab_rf),
                selected = uiState.activeTab == CommsTab.RF_SCANNER,
                icon = Icons.Rounded.Wifi,
                onClick = { onSelectTab(CommsTab.RF_SCANNER) },
                modifier = Modifier.testTag(TestTags.COMMS_CHIP_RF),
            )
        }

        AnimatedContent(
            targetState = uiState.activeTab,
            modifier = Modifier.weight(1f),
            label = "comms_tab_transition",
        ) { tab ->
            when (tab) {
                CommsTab.MESH -> MeshDispatchPanel(
                    uiState = uiState,
                    hasGnssFix = hasGnssFix,
                    onDraftChange = onDraftChange,
                    onSendMessage = onSendMessage,
                    onSendGpsPin = onSendGpsPin,
                    onSendSosAlert = onSendSosAlert,
                    onOpenVoicePicker = { onSetVoicePickerVisible(true) },
                    onTogglePlayVoice = onTogglePlayVoice,
                    onToggleAutoReconnect = onToggleAutoReconnect,
                    onReconnectLastPeer = onReconnectLastPeer,
                    onRetryMessage = onRetryMessage,
                    onOpenPinOnMap = onOpenPinOnMap,
                    onExportMessages = {
                        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
                        exportLogLauncher.launch("offstack_comms_$stamp.txt")
                    },
                    onClearMessages = onClearMessages,
                    onConnectPeer = onConnectPeer,
                    onDisconnectPeer = onDisconnectPeer,
                    onOpenIdentity = { onSetIdentityDialogVisible(true) },
                    onToggleDiscovery = {
                        if (!uiState.hasRfPermission) {
                            requestNearbyPermissions()
                        } else {
                            onToggleDiscovery()
                        }
                    },
                )

                CommsTab.RF_SCANNER -> RfScannerPanel(
                    uiState = uiState,
                    onRequestPermission = requestNearbyPermissions,
                    onScan = { onScanRf(hiddenLabel) },
                    onExportCsv = { visible ->
                        pendingRfExport = visible
                        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
                        exportRfCsvLauncher.launch("offstack_rf_scan_$stamp.csv")
                    },
                )
            }
        }
    }

    if (uiState.showIdentityDialog) {
        CommsIdentityDialog(
            currentCallsign = uiState.callsign,
            isEncrypted = uiState.isEncrypted,
            keyFingerprint = uiState.keyFingerprint,
            onSave = onSaveIdentity,
            onDismiss = { onSetIdentityDialogVisible(false) },
        )
    }

    if (uiState.showVoicePickerDialog) {
        VoiceNotePickerDialog(
            clips = uiState.savedAudioClips,
            onSelectClip = onSendVoiceNote,
            onDismiss = { onSetVoicePickerVisible(false) },
        )
    }
}
