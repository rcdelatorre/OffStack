package com.example.ui.comms

import android.content.BroadcastReceiver
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.common.AppResult
import com.example.core.data.preferences.OffStackPreferences
import com.example.core.data.repository.FieldDataRepository
import com.example.core.domain.model.AudioRecording
import com.example.core.domain.model.CommsTab
import com.example.core.domain.model.DeliveryStatus
import com.example.core.domain.model.DispatchMessage
import com.example.core.domain.model.GnssFix
import com.example.core.domain.model.MeshPeer
import com.example.core.domain.model.PeerDiscoveryState
import com.example.core.domain.model.RfSignal
import com.example.core.domain.util.ChatPinCodec
import com.example.core.domain.util.P2pCryptoEngine
import com.example.core.domain.util.VoiceNoteCodec
import com.example.core.hardware.AudioCaptureEngine
import com.example.core.hardware.KeystoreSecretBox
import com.example.core.hardware.P2pSocketState
import com.example.core.hardware.RfScannerSource
import com.example.core.hardware.WifiDirectMessagingEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/** Immutable UI state for the Comms (P2P Mesh TCP chat + RF Scanner) screen. */
data class CommsUiState(
    val activeTab: CommsTab = CommsTab.MESH,
    val messages: List<DispatchMessage> = emptyList(),
    val draftMessage: String = "",
    val peers: List<MeshPeer> = emptyList(),
    val discoveryState: PeerDiscoveryState = PeerDiscoveryState.IDLE,
    val socketState: P2pSocketState = P2pSocketState.Disconnected,
    val callsign: String = OffStackPreferences.DEFAULT_CALLSIGN,
    val isEncrypted: Boolean = false,
    val keyFingerprint: String = "",
    val showIdentityDialog: Boolean = false,
    val showVoicePickerDialog: Boolean = false,
    val savedAudioClips: List<AudioRecording> = emptyList(),
    val playingVoicePath: String? = null,
    val autoReconnectEnabled: Boolean = true,
    val lastHostAddress: String? = null,
    val reconnectAttempt: Int = 0,
    val rfSignals: List<RfSignal> = emptyList(),
    val hasRfPermission: Boolean = false,
    val isWifiEnabled: Boolean = false,
    val statusNotice: String? = null,
)

/**
 * Manages local dispatch log persistence in Room, custom callsign identity,
 * AES-256-GCM encryption, bounded WAV voice notes, peer auto-reconnect,
 * real Wi-Fi Direct TCP socket chat, and RF scans.
 */
class CommsViewModel(
    private val repository: FieldDataRepository,
    private val rfScanner: RfScannerSource,
    private val messagingEngine: WifiDirectMessagingEngine = WifiDirectMessagingEngine(),
    private val preferences: OffStackPreferences? = null,
    private val audioEngine: AudioCaptureEngine? = null,
) : ViewModel() {

    private var peerReceiver: BroadcastReceiver? = null
    private val localState = MutableStateFlow(
        LocalCommsState(
            hasRfPermission = rfScanner.hasRfScanPermission(),
            isWifiEnabled = rfScanner.isWifiEnabled(),
            discoveryState = if (rfScanner.isWifiDirectSupported()) PeerDiscoveryState.IDLE else PeerDiscoveryState.UNAVAILABLE,
        ),
    )

    private data class LocalCommsState(
        val activeTab: CommsTab = CommsTab.MESH,
        val draftMessage: String = "",
        val peers: List<MeshPeer> = emptyList(),
        val discoveryState: PeerDiscoveryState = PeerDiscoveryState.IDLE,
        val callsign: String = OffStackPreferences.DEFAULT_CALLSIGN,
        val activePassphrase: String = "",
        val showIdentityDialog: Boolean = false,
        val showVoicePickerDialog: Boolean = false,
        val playingVoicePath: String? = null,
        val autoReconnectEnabled: Boolean = true,
        val rfSignals: List<RfSignal> = emptyList(),
        val hasRfPermission: Boolean = false,
        val isWifiEnabled: Boolean = false,
        val statusNotice: String? = null,
    )

    private val engineLinkFlow = combine(
        messagingEngine.state,
        messagingEngine.lastHostAddress,
        messagingEngine.reconnectAttempt,
    ) { socketState, lastHost, attempt ->
        Triple(socketState, lastHost, attempt)
    }

    val uiState: StateFlow<CommsUiState> = combine(
        repository.observeMessages(),
        repository.observeRecordings(),
        engineLinkFlow,
        localState,
    ) { messages, clips, link, local ->
        CommsUiState(
            activeTab = local.activeTab,
            messages = messages,
            draftMessage = local.draftMessage,
            peers = local.peers,
            discoveryState = local.discoveryState,
            socketState = link.first,
            callsign = local.callsign,
            isEncrypted = local.activePassphrase.isNotEmpty(),
            keyFingerprint = P2pCryptoEngine.passphraseFingerprint(local.activePassphrase),
            showIdentityDialog = local.showIdentityDialog,
            showVoicePickerDialog = local.showVoicePickerDialog,
            savedAudioClips = clips,
            playingVoicePath = local.playingVoicePath,
            autoReconnectEnabled = local.autoReconnectEnabled,
            lastHostAddress = link.second,
            reconnectAttempt = link.third,
            rfSignals = local.rfSignals,
            hasRfPermission = local.hasRfPermission,
            isWifiEnabled = local.isWifiEnabled,
            statusNotice = local.statusNotice,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), CommsUiState())

    init {
        if (preferences != null) {
            viewModelScope.launch {
                preferences.preferencesFlow.collect { prefs ->
                    val unsealed = if (prefs.encryptedP2pPassphrase.isNotEmpty()) {
                        KeystoreSecretBox.unseal(prefs.encryptedP2pPassphrase).orEmpty()
                    } else {
                        ""
                    }
                    val resolvedKey = unsealed.ifEmpty { localState.value.activePassphrase }
                    messagingEngine.setSharedPassphrase(resolvedKey)
                    messagingEngine.setLocalCallsign(prefs.callsign)
                    messagingEngine.setAutoReconnectEnabled(prefs.autoReconnectP2p)
                    if (prefs.lastP2pHost.isNotBlank()) {
                        messagingEngine.restoreLastHostAddress(prefs.lastP2pHost)
                    }
                    localState.update {
                        it.copy(
                            callsign = prefs.callsign,
                            activePassphrase = resolvedKey,
                            autoReconnectEnabled = prefs.autoReconnectP2p,
                        )
                    }
                }
            }
        }

        viewModelScope.launch {
            messagingEngine.incomingMessages.collect { event ->
                val transportLabel = when {
                    event.decryptFailed -> "Decrypt Error"
                    event.encrypted -> "Wi-Fi Direct TCP • ENC"
                    else -> "Wi-Fi Direct TCP"
                }
                val bodyToStore = if (event.isVoiceNote) {
                    handleIncomingVoiceNote(event.sender, event.body) ?: return@collect
                } else {
                    event.body
                }
                repository.saveMessage(
                    DispatchMessage(
                        sender = event.sender,
                        body = bodyToStore,
                        timestampMillis = System.currentTimeMillis(),
                        isSelf = false,
                        transport = transportLabel,
                        msgId = event.msgId,
                        deliveryStatus = DeliveryStatus.DELIVERED,
                    ),
                )
            }
        }

        viewModelScope.launch {
            messagingEngine.incomingAcks.collect { msgId ->
                repository.updateMessageStatusByMsgId(msgId, DeliveryStatus.DELIVERED)
            }
        }
    }

    private suspend fun handleIncomingVoiceNote(sender: String, rawWirePayload: String): String? {
        val decoded = VoiceNoteCodec.decodeWirePayload(rawWirePayload) ?: return null
        val targetDir = audioEngine?.getRecordingsDirectory() ?: return null
        val file = withContext(Dispatchers.IO) {
            runCatching {
                targetDir.mkdirs()
                val out = File(targetDir, "p2p_voice_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}.wav")
                out.writeBytes(decoded.wavBytes)
                out
            }.getOrNull()
        } ?: return null

        repository.saveRecording(
            AudioRecording(
                title = decoded.title,
                filePath = file.absolutePath,
                durationMillis = decoded.durationMillis,
                sizeBytes = decoded.wavBytes.size.toLong(),
                createdAtMillis = System.currentTimeMillis(),
            ),
        )
        localState.update { it.copy(statusNotice = "Received voice note from $sender") }
        return VoiceNoteCodec.encodeLocalRef(decoded.title, decoded.durationMillis, file.absolutePath)
    }

    fun selectTab(tab: CommsTab) {
        localState.update {
            it.copy(
                activeTab = tab,
                hasRfPermission = rfScanner.hasRfScanPermission(),
                isWifiEnabled = rfScanner.isWifiEnabled(),
            )
        }
    }

    fun updateDraft(text: String) = localState.update { it.copy(draftMessage = text) }

    fun setIdentityDialogVisible(visible: Boolean) = localState.update { it.copy(showIdentityDialog = visible) }

    fun setVoicePickerVisible(visible: Boolean) = localState.update { it.copy(showVoicePickerDialog = visible) }

    fun setAutoReconnectEnabled(enabled: Boolean) {
        messagingEngine.setAutoReconnectEnabled(enabled)
        localState.update { it.copy(autoReconnectEnabled = enabled) }
        preferences?.let { prefs -> viewModelScope.launch { prefs.setAutoReconnectP2p(enabled) } }
    }

    fun reconnectLastPeer() {
        val started = messagingEngine.reconnectToLastHost()
        val host = messagingEngine.lastHostAddress.value
        localState.update {
            it.copy(
                statusNotice = if (started && host != null) "Reconnecting to $host…" else "No previous peer host saved.",
            )
        }
    }

    fun togglePlayVoiceNote(filePath: String) {
        val engine = audioEngine ?: return
        if (localState.value.playingVoicePath == filePath) {
            engine.stopPlayback()
            localState.update { it.copy(playingVoicePath = null) }
            return
        }
        when (val result = engine.playClip(filePath) { localState.update { it.copy(playingVoicePath = null) } }) {
            is AppResult.Success -> localState.update { it.copy(playingVoicePath = filePath) }
            is AppResult.Error -> localState.update { it.copy(statusNotice = result.message) }
        }
    }

    fun sendVoiceNote(clip: AudioRecording) {
        localState.update { it.copy(showVoicePickerDialog = false) }
        val file = File(clip.filePath)
        if (!file.exists() || !file.isFile) {
            localState.update { it.copy(statusNotice = "Voice-note audio file is missing on disk.") }
            return
        }
        if (file.length() > VoiceNoteCodec.MAX_VOICE_BYTES) {
            localState.update { it.copy(statusNotice = "Clip exceeds 512 KB P2P voice-note limit.") }
            return
        }
        val callsign = localState.value.callsign
        val encrypted = messagingEngine.isEncryptionEnabled()
        val msgId = newMessageId()

        viewModelScope.launch {
            val bytes = withContext(Dispatchers.IO) { runCatching { file.readBytes() }.getOrNull() }
            if (bytes == null) {
                localState.update { it.copy(statusNotice = "Unable to read WAV clip from storage.") }
                return@launch
            }
            when (val encoded = VoiceNoteCodec.encodeWirePayload(clip.title, clip.durationMillis, bytes)) {
                is AppResult.Error -> localState.update { it.copy(statusNotice = encoded.message) }
                is AppResult.Success -> {
                    val sent = messagingEngine.sendVoiceNote(callsign, encoded.data, msgId)
                    val transport = transportLabel(sent, encrypted)
                    val status = if (sent) DeliveryStatus.SENT else DeliveryStatus.LOCAL
                    val refBody = VoiceNoteCodec.encodeLocalRef(clip.title, clip.durationMillis, clip.filePath)
                    repository.saveMessage(
                        DispatchMessage(
                            sender = "You ($callsign)",
                            body = refBody,
                            timestampMillis = System.currentTimeMillis(),
                            isSelf = true,
                            transport = transport,
                            msgId = msgId,
                            deliveryStatus = status,
                        ),
                    )
                    if (sent) {
                        localState.update { it.copy(statusNotice = "Voice note queued on P2P link") }
                    }
                }
            }
        }
    }

    fun saveIdentity(rawCallsign: String, rawPassphrase: String) {
        val cleanCallsign = rawCallsign
            .replace("|", " ").replace("\n", " ").replace("\r", " ")
            .trim().take(OffStackPreferences.MAX_CALLSIGN_CHARS)
            .ifEmpty { OffStackPreferences.DEFAULT_CALLSIGN }
        val cleanPassphrase = rawPassphrase.trim()
        messagingEngine.setSharedPassphrase(cleanPassphrase)
        messagingEngine.setLocalCallsign(cleanCallsign)
        localState.update {
            it.copy(
                callsign = cleanCallsign,
                activePassphrase = cleanPassphrase,
                showIdentityDialog = false,
                statusNotice = if (cleanPassphrase.isNotEmpty()) {
                    "Identity saved as $cleanCallsign (AES-GCM #${P2pCryptoEngine.passphraseFingerprint(cleanPassphrase)})"
                } else {
                    "Identity saved as $cleanCallsign (Unencrypted)"
                },
            )
        }
        if (preferences != null) {
            viewModelScope.launch {
                preferences.setCallsign(cleanCallsign)
                val sealed = if (cleanPassphrase.isEmpty()) "" else KeystoreSecretBox.seal(cleanPassphrase).orEmpty()
                preferences.setEncryptedP2pPassphrase(sealed)
            }
        }
    }

    fun sendLocalDispatch() {
        val text = localState.value.draftMessage.trim()
        if (text.isEmpty()) return
        localState.update { it.copy(draftMessage = "") }
        dispatchPayload(text)
    }

    fun sendGpsPin(fix: GnssFix?) {
        if (fix == null) {
            localState.update { it.copy(statusNotice = "Waiting for GNSS fix before sharing pin.") }
            return
        }
        val callsign = localState.value.callsign
        dispatchPayload(ChatPinCodec.encode(fix.latitude, fix.longitude, fix.altitudeMeters, "$callsign Pin"))
    }

    fun sendSosAlert(fix: GnssFix?) {
        if (fix == null) {
            localState.update { it.copy(statusNotice = "Waiting for GNSS fix before broadcasting SOS alert.") }
            return
        }
        val callsign = localState.value.callsign
        dispatchPayload(ChatPinCodec.encode(fix.latitude, fix.longitude, fix.altitudeMeters, "SOS • $callsign", isSos = true))
        localState.update { it.copy(statusNotice = "SOS GPS alert broadcast") }
    }

    fun retryMessage(message: DispatchMessage) {
        if (!message.isSelf) return
        val callsign = localState.value.callsign
        val msgId = message.msgId.ifEmpty { newMessageId() }
        val encrypted = messagingEngine.isEncryptionEnabled()

        viewModelScope.launch {
            val voiceRef = VoiceNoteCodec.decodeLocalRef(message.body)
            val sent = if (voiceRef != null) {
                val bytes = withContext(Dispatchers.IO) {
                    runCatching { File(voiceRef.filePath).takeIf { it.exists() && it.length() <= VoiceNoteCodec.MAX_VOICE_BYTES }?.readBytes() }.getOrNull()
                }
                val encoded = bytes?.let { VoiceNoteCodec.encodeWirePayload(voiceRef.title, voiceRef.durationMillis, it) }
                if (encoded is AppResult.Success) messagingEngine.sendVoiceNote(callsign, encoded.data, msgId) else false
            } else {
                messagingEngine.sendMessage(callsign, message.body, msgId)
            }
            if (sent) {
                repository.updateMessageStatusById(message.id, DeliveryStatus.SENT, transportLabel(true, encrypted))
                localState.update { it.copy(statusNotice = "Message resent — awaiting ACK.") }
            } else {
                repository.updateMessageStatusById(message.id, DeliveryStatus.FAILED, "Local Log")
                localState.update { it.copy(statusNotice = "No active P2P socket link to retry.") }
            }
        }
    }

    private fun dispatchPayload(body: String) {
        val callsign = localState.value.callsign
        val encrypted = messagingEngine.isEncryptionEnabled()
        val msgId = newMessageId()
        viewModelScope.launch {
            val sent = messagingEngine.sendMessage(callsign, body, msgId)
            repository.saveMessage(
                DispatchMessage(
                    sender = "You ($callsign)",
                    body = body,
                    timestampMillis = System.currentTimeMillis(),
                    isSelf = true,
                    transport = transportLabel(sent, encrypted),
                    msgId = msgId,
                    deliveryStatus = if (sent) DeliveryStatus.SENT else DeliveryStatus.LOCAL,
                ),
            )
        }
    }

    private fun transportLabel(sent: Boolean, encrypted: Boolean): String = when {
        sent && encrypted -> "Wi-Fi Direct TCP • ENC"
        sent -> "Wi-Fi Direct TCP"
        else -> "Local Log"
    }

    private fun newMessageId(): String = UUID.randomUUID().toString().replace("-", "").take(12)

    fun connectToPeer(peer: MeshPeer) {
        rfScanner.connectToPeer(peer.deviceAddress) { message -> localState.update { it.copy(statusNotice = message) } }
        localState.update { it.copy(statusNotice = "Negotiating link with ${peer.deviceName}…") }
    }

    fun disconnectPeer() {
        messagingEngine.stop()
        rfScanner.disconnectPeer()
        localState.update { it.copy(statusNotice = "Disconnected from P2P group.") }
    }

    fun clearDispatchLog() {
        viewModelScope.launch { repository.clearMessages() }
    }

    fun refreshPermissionsAndScan(hiddenLabel: String) {
        val granted = rfScanner.hasRfScanPermission()
        val wifiOn = rfScanner.isWifiEnabled()
        localState.update { it.copy(hasRfPermission = granted, isWifiEnabled = wifiOn) }
        if (!granted) return
        when (val result = rfScanner.scanWifiSignals(hiddenLabel)) {
            is AppResult.Success -> localState.update {
                it.copy(
                    rfSignals = result.data,
                    statusNotice = if (result.data.isEmpty()) "Scan completed — no access points reported." else "Captured ${result.data.size} Wi-Fi beacon(s).",
                )
            }
            is AppResult.Error -> localState.update { it.copy(statusNotice = result.message) }
        }
    }

    fun togglePeerDiscovery() {
        if (localState.value.discoveryState == PeerDiscoveryState.DISCOVERING) {
            rfScanner.stopPeerDiscovery(peerReceiver)
            peerReceiver = null
            localState.update { it.copy(discoveryState = PeerDiscoveryState.IDLE) }
            return
        }
        if (!rfScanner.isWifiDirectSupported()) {
            localState.update { it.copy(discoveryState = PeerDiscoveryState.UNAVAILABLE, statusNotice = "Wi-Fi Direct unavailable on this device.") }
            return
        }
        val receiver = rfScanner.startPeerDiscovery(
            onPeersChanged = { peers -> localState.update { it.copy(peers = peers) } },
            onConnectionChanged = { isGroupOwner, groupOwnerAddress ->
                if (isGroupOwner) {
                    messagingEngine.startHost()
                    localState.update { it.copy(statusNotice = "Hosting P2P chat hub on port ${WifiDirectMessagingEngine.DEFAULT_PORT}") }
                } else if (!groupOwnerAddress.isNullOrBlank()) {
                    messagingEngine.connectToHost(groupOwnerAddress)
                    preferences?.let { prefs -> viewModelScope.launch { prefs.setLastP2pHost(groupOwnerAddress) } }
                    localState.update { it.copy(statusNotice = "Joining P2P chat host at $groupOwnerAddress") }
                } else {
                    messagingEngine.stop()
                }
            },
            onError = { message -> localState.update { it.copy(discoveryState = PeerDiscoveryState.IDLE, statusNotice = message) } },
        )
        if (receiver != null) {
            peerReceiver = receiver
            localState.update { it.copy(discoveryState = PeerDiscoveryState.DISCOVERING) }
        }
    }

    fun consumeNotice() = localState.update { it.copy(statusNotice = null) }

    override fun onCleared() {
        audioEngine?.stopPlayback()
        messagingEngine.stop()
        rfScanner.stopPeerDiscovery(peerReceiver)
        peerReceiver = null
        super.onCleared()
    }
}
