package com.example.core.hardware

import com.example.core.domain.util.LocalHostValidator
import com.example.core.domain.util.P2pCryptoEngine
import com.example.core.domain.util.P2pMessageCodec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList

/** Connection role/state for the Wi-Fi Direct TCP chat socket engine. */
sealed interface P2pSocketState {
    data object Disconnected : P2pSocketState
    data class Hosting(val connectedClients: Int) : P2pSocketState
    data class Connecting(val hostAddress: String) : P2pSocketState
    data class Connected(val hostAddress: String) : P2pSocketState
    data class Error(val message: String) : P2pSocketState
}

/**
 * Decoded message emitted by [WifiDirectMessagingEngine] including whether the
 * transport frame was authenticated with AES-256-GCM encryption or carries a
 * Base64-encoded WAV voice note.
 */
data class IncomingP2pEvent(
    val sender: String,
    val body: String,
    val encrypted: Boolean,
    val decryptFailed: Boolean = false,
    val msgId: String = "",
    val isVoiceNote: Boolean = false,
)

/**
 * Real TCP socket chat transport running directly over a Wi-Fi Direct group
 * interface (no router or internet needed).
 *
 * Supports:
 * - End-to-end `ENC1:` AES-256-GCM encryption (Group Owner relays raw ciphertext)
 * - Bounded Base64 WAV voice notes (`VOICE|...`)
 * - Delivery receipts (`ACK|...`)
 * - Optional exponential-backoff auto-reconnect when a client link drops unexpectedly
 */
class WifiDirectMessagingEngine(
    private val port: Int = DEFAULT_PORT,
    private val reconnectBaseDelayMs: Long = DEFAULT_RECONNECT_BASE_DELAY_MS,
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var serverJob: Job? = null
    private var clientJob: Job? = null
    private var reconnectJob: Job? = null
    private var serverSocket: ServerSocket? = null
    private var clientSocket: Socket? = null
    private var clientWriter: BufferedWriter? = null

    private val hostClients = CopyOnWriteArrayList<ClientHandle>()

    @Volatile
    private var sharedPassphrase: String = ""

    @Volatile
    private var localCallsign: String = "Peer"

    @Volatile
    private var autoReconnectEnabled: Boolean = true

    @Volatile
    private var manualDisconnectRequested: Boolean = false

    private val _state = MutableStateFlow<P2pSocketState>(P2pSocketState.Disconnected)
    val state: StateFlow<P2pSocketState> = _state.asStateFlow()

    private val _lastHostAddress = MutableStateFlow<String?>(null)
    val lastHostAddress: StateFlow<String?> = _lastHostAddress.asStateFlow()

    private val _reconnectAttempt = MutableStateFlow(0)
    val reconnectAttempt: StateFlow<Int> = _reconnectAttempt.asStateFlow()

    private val _incomingMessages = MutableSharedFlow<IncomingP2pEvent>(extraBufferCapacity = 64)
    val incomingMessages: SharedFlow<IncomingP2pEvent> = _incomingMessages.asSharedFlow()

    private val _incomingAcks = MutableSharedFlow<String>(extraBufferCapacity = 64)
    val incomingAcks: SharedFlow<String> = _incomingAcks.asSharedFlow()

    private class ClientHandle(
        val socket: Socket,
        val writer: BufferedWriter,
    )

    fun setLocalCallsign(callsign: String) {
        localCallsign = callsign.trim().ifEmpty { "Peer" }
    }

    /** Updates the in-memory shared passphrase used for AES-256-GCM framing. */
    fun setSharedPassphrase(passphrase: String) {
        sharedPassphrase = passphrase
    }

    /** Enables or disables exponential-backoff reconnection on unexpected client drops. */
    fun setAutoReconnectEnabled(enabled: Boolean) {
        autoReconnectEnabled = enabled
        if (!enabled) {
            reconnectJob?.cancel()
            reconnectJob = null
            _reconnectAttempt.value = 0
        }
    }

    /** Pre-seeds the last known local host address (e.g., hydrated from DataStore). */
    fun restoreLastHostAddress(hostAddress: String) {
        val clean = hostAddress.trim()
        if (LocalHostValidator.isAllowedLocalHost(clean) && _lastHostAddress.value == null) {
            _lastHostAddress.value = clean
        }
    }

    /** Returns true when outgoing frames will be encrypted with AES-256-GCM. */
    fun isEncryptionEnabled(): Boolean = sharedPassphrase.isNotEmpty()

    /** Starts listening as the Wi-Fi Direct Group Owner TCP chat hub. */
    fun startHost() {
        stop()
        manualDisconnectRequested = false
        serverJob = scope.launch {
            try {
                val socket = ServerSocket().apply {
                    reuseAddress = true
                    bind(InetSocketAddress(port))
                }
                serverSocket = socket
                _state.value = P2pSocketState.Hosting(connectedClients = 0)

                while (isActive && !socket.isClosed) {
                    val accepted = socket.accept()
                    val writer = BufferedWriter(OutputStreamWriter(accepted.getOutputStream(), Charsets.UTF_8))
                    val handle = ClientHandle(accepted, writer)
                    hostClients.add(handle)
                    _state.value = P2pSocketState.Hosting(connectedClients = hostClients.size)

                    launch { readFromHostClient(handle) }
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (throwable: Throwable) {
                if (_state.value !is P2pSocketState.Disconnected) {
                    _state.value = P2pSocketState.Error(
                        throwable.localizedMessage ?: "Host socket closed.",
                    )
                }
            }
        }
    }

    /** Connects to the Wi-Fi Direct Group Owner host as a local-only TCP client. */
    fun connectToHost(hostAddress: String, isReconnectAttempt: Boolean = false) {
        val cleanHost = hostAddress.trim()
        if (cleanHost.isEmpty()) return
        if (!LocalHostValidator.isAllowedLocalHost(cleanHost)) {
            reconnectJob?.cancel()
            reconnectJob = null
            _reconnectAttempt.value = 0
            _state.value = P2pSocketState.Error(
                "Blocked non-local address. OffStack P2P allows local/link-local IPs only.",
            )
            return
        }

        if (!isReconnectAttempt) {
            reconnectJob?.cancel()
            reconnectJob = null
            _reconnectAttempt.value = 0
        }
        closeActiveSockets(resetToDisconnected = false)
        manualDisconnectRequested = false
        _lastHostAddress.value = cleanHost
        _state.value = P2pSocketState.Connecting(cleanHost)

        clientJob = scope.launch {
            var unexpectedDrop = false
            try {
                val socket = Socket()
                socket.connect(InetSocketAddress(cleanHost, port), CONNECT_TIMEOUT_MS)
                val writer = BufferedWriter(OutputStreamWriter(socket.getOutputStream(), Charsets.UTF_8))

                clientSocket = socket
                clientWriter = writer
                _reconnectAttempt.value = 0
                _state.value = P2pSocketState.Connected(cleanHost)

                val reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.UTF_8))
                while (isActive && !socket.isClosed) {
                    val line = reader.readLine() ?: run {
                        unexpectedDrop = true
                        break
                    }
                    dispatchIncomingLine(line, replyWriter = writer)
                }

                if (_state.value !is P2pSocketState.Disconnected) {
                    _state.value = P2pSocketState.Disconnected
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (throwable: Throwable) {
                unexpectedDrop = true
                _state.value = P2pSocketState.Error(
                    throwable.localizedMessage ?: "Unable to connect to peer host.",
                )
            } finally {
                runCatching { clientWriter?.close() }
                clientWriter = null
                runCatching { clientSocket?.close() }
                clientSocket = null
            }

            if (unexpectedDrop && !manualDisconnectRequested && autoReconnectEnabled) {
                scheduleReconnect(cleanHost)
            }
        }
    }

    /** Manually triggers a fresh connection attempt to the most recent peer host. */
    fun reconnectToLastHost(): Boolean {
        val host = _lastHostAddress.value?.takeIf { it.isNotBlank() } ?: return false
        connectToHost(host, isReconnectAttempt = false)
        return true
    }

    /** Sends a text or structured-pin frame over the active link. */
    suspend fun sendMessage(
        sender: String,
        body: String,
        msgId: String = "",
    ): Boolean = withContext(Dispatchers.IO) {
        val plainFrame = P2pMessageCodec.encode(sender = sender, body = body, msgId = msgId)
        val wireFrame = encodeWireFrame(plainFrame)
        sendRawFrame(wireFrame)
    }

    /** Sends a bounded Base64 WAV voice-note frame over the active link. */
    suspend fun sendVoiceNote(
        sender: String,
        voicePayload: String,
        msgId: String = "",
    ): Boolean = withContext(Dispatchers.IO) {
        val plainFrame = P2pMessageCodec.encodeVoice(sender = sender, voicePayload = voicePayload, msgId = msgId)
        val wireFrame = encodeWireFrame(plainFrame)
        sendRawFrame(wireFrame)
    }

    private fun scheduleReconnect(hostAddress: String) {
        val nextAttempt = _reconnectAttempt.value + 1
        if (nextAttempt > MAX_RECONNECT_ATTEMPTS) {
            _reconnectAttempt.value = 0
            return
        }
        _reconnectAttempt.value = nextAttempt
        val delayMs = computeBackoffDelayMs(attempt = nextAttempt, baseDelayMs = reconnectBaseDelayMs)
        reconnectJob?.cancel()
        reconnectJob = scope.launch {
            delay(delayMs)
            if (!manualDisconnectRequested && autoReconnectEnabled && _state.value !is P2pSocketState.Connected) {
                connectToHost(hostAddress, isReconnectAttempt = true)
            }
        }
    }

    private fun encodeWireFrame(plainFrame: String): String {
        val passphrase = sharedPassphrase
        return if (passphrase.isNotEmpty()) {
            P2pCryptoEngine.encrypt(plainFrame, passphrase)
        } else {
            plainFrame
        }
    }

    private fun sendRawFrame(wireFrame: String, targetWriter: BufferedWriter? = null): Boolean {
        if (targetWriter != null) {
            return writeLine(targetWriter, wireFrame)
        }

        var delivered = false
        when (_state.value) {
            is P2pSocketState.Hosting -> {
                hostClients.forEach { handle ->
                    if (writeLine(handle.writer, wireFrame)) {
                        delivered = true
                    } else {
                        removeHostClient(handle)
                    }
                }
            }

            is P2pSocketState.Connected -> {
                val writer = clientWriter ?: return false
                delivered = writeLine(writer, wireFrame)
                if (!delivered) {
                    val host = _lastHostAddress.value
                    closeActiveSockets(resetToDisconnected = true)
                    if (!manualDisconnectRequested && autoReconnectEnabled && host != null) {
                        scheduleReconnect(host)
                    }
                }
            }

            else -> Unit
        }

        return delivered
    }

    /** Cleanly closes all sockets, writers, background readers, and cancels any reconnect loop. */
    fun stop() {
        manualDisconnectRequested = true
        reconnectJob?.cancel()
        reconnectJob = null
        _reconnectAttempt.value = 0
        closeActiveSockets(resetToDisconnected = true)
    }

    private fun closeActiveSockets(resetToDisconnected: Boolean) {
        if (resetToDisconnected) {
            _state.value = P2pSocketState.Disconnected
        }

        serverJob?.cancel()
        serverJob = null
        clientJob?.cancel()
        clientJob = null

        runCatching { serverSocket?.close() }
        serverSocket = null

        hostClients.forEach { handle ->
            runCatching { handle.socket.close() }
        }
        hostClients.clear()

        runCatching { clientWriter?.close() }
        clientWriter = null
        runCatching { clientSocket?.close() }
        clientSocket = null
    }

    private suspend fun readFromHostClient(handle: ClientHandle) = withContext(Dispatchers.IO) {
        try {
            val reader = BufferedReader(InputStreamReader(handle.socket.getInputStream(), Charsets.UTF_8))
            while (true) {
                val line = reader.readLine() ?: break
                dispatchIncomingLine(line, replyWriter = handle.writer)

                // Relay raw wire frame untouched (preserves AES-GCM ciphertext verbatim).
                hostClients.forEach { other ->
                    if (other !== handle && !writeLine(other.writer, line)) {
                        removeHostClient(other)
                    }
                }
            }
        } catch (_: Throwable) {
            // Peer disconnected cleanly or timed out.
        } finally {
            removeHostClient(handle)
        }
    }

    private fun dispatchIncomingLine(rawLine: String, replyWriter: BufferedWriter? = null) {
        val isEncrypted = P2pCryptoEngine.isEncryptedFrame(rawLine)
        val decoded = if (isEncrypted) {
            val decrypted = P2pCryptoEngine.decrypt(rawLine, sharedPassphrase)
            if (decrypted == null) {
                _incomingMessages.tryEmit(
                    IncomingP2pEvent(
                        sender = "System",
                        body = "Encrypted message could not be decrypted — verify shared passphrase.",
                        encrypted = true,
                        decryptFailed = true,
                    ),
                )
                return
            }
            P2pMessageCodec.decode(decrypted)
        } else {
            P2pMessageCodec.decode(rawLine)
        } ?: return

        if (decoded.isAck) {
            _incomingAcks.tryEmit(decoded.msgId)
            return
        }

        _incomingMessages.tryEmit(
            IncomingP2pEvent(
                sender = decoded.sender,
                body = decoded.body,
                encrypted = isEncrypted,
                msgId = decoded.msgId,
                isVoiceNote = decoded.isVoice,
            ),
        )

        if (decoded.msgId.isNotEmpty()) {
            val ackPlain = P2pMessageCodec.encodeAck(msgId = decoded.msgId, sender = localCallsign)
            val ackWire = if (isEncrypted && sharedPassphrase.isNotEmpty()) {
                P2pCryptoEngine.encrypt(ackPlain, sharedPassphrase)
            } else {
                ackPlain
            }
            sendRawFrame(ackWire, targetWriter = replyWriter)
        }
    }

    private fun removeHostClient(handle: ClientHandle) {
        if (hostClients.remove(handle)) {
            runCatching { handle.socket.close() }
            if (_state.value is P2pSocketState.Hosting) {
                _state.value = P2pSocketState.Hosting(connectedClients = hostClients.size)
            }
        }
    }

    private fun writeLine(writer: BufferedWriter, frame: String): Boolean {
        return runCatching {
            synchronized(writer) {
                writer.write(frame)
                writer.newLine()
                writer.flush()
            }
            true
        }.getOrDefault(false)
    }

    companion object {
        const val DEFAULT_PORT = 8988
        const val MAX_RECONNECT_ATTEMPTS = 5
        const val DEFAULT_RECONNECT_BASE_DELAY_MS = 1_000L
        private const val MAX_RECONNECT_DELAY_MS = 16_000L
        private const val CONNECT_TIMEOUT_MS = 6_000

        /** Computes capped exponential backoff delay for retry attempt `1..MAX_RECONNECT_ATTEMPTS`. */
        internal fun computeBackoffDelayMs(
            attempt: Int,
            baseDelayMs: Long = DEFAULT_RECONNECT_BASE_DELAY_MS,
        ): Long {
            val shift = (attempt - 1).coerceIn(0, 10)
            return (baseDelayMs.coerceAtLeast(10L) * (1L shl shift)).coerceAtMost(MAX_RECONNECT_DELAY_MS)
        }
    }
}
