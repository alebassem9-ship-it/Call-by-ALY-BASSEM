package com.alybassem.call.connect

import android.content.Context
import com.google.android.gms.nearby.Nearby
import com.google.android.gms.nearby.connection.ConnectionInfo
import com.google.android.gms.nearby.connection.ConnectionLifecycleCallback
import com.google.android.gms.nearby.connection.ConnectionResolution
import com.google.android.gms.nearby.connection.ConnectionsClient
import com.google.android.gms.nearby.connection.Payload
import com.google.android.gms.nearby.connection.PayloadCallback
import com.google.android.gms.nearby.connection.PayloadTransferUpdate
import com.google.android.gms.nearby.connection.Strategy
import com.google.android.gms.nearby.connection.DiscoveredEndpointInfo
import com.google.android.gms.nearby.connection.EndpointDiscoveryCallback
import com.google.android.gms.nearby.connection.DiscoveryOptions
import com.google.android.gms.nearby.connection.AdvertisingOptions
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap

data class NearbyDevice(
    val endpointId: String,
    val displayName: String,
    val model: String,
)

sealed interface NearbyEvent {
    data class IncomingConnection(val endpointId: String, val displayName: String) : NearbyEvent
    data class Connected(val endpointId: String, val displayName: String) : NearbyEvent
    data class Disconnected(val endpointId: String) : NearbyEvent
    data class TextReceived(val endpointId: String, val text: String) : NearbyEvent
    data class TypingChanged(val endpointId: String, val typing: Boolean) : NearbyEvent
    data class VoiceNoteReceived(val endpointId: String, val file: File) : NearbyEvent
    data class IncomingCall(val endpointId: String, val video: Boolean) : NearbyEvent
    data class CallAccepted(val endpointId: String, val video: Boolean) : NearbyEvent
    data class CallRejected(val endpointId: String) : NearbyEvent
    data class CallEnded(val endpointId: String) : NearbyEvent
    data class AudioStreamReceived(val endpointId: String, val stream: InputStream) : NearbyEvent
    data class VideoFrameReceived(val endpointId: String, val frame: ByteArray) : NearbyEvent
    data class TransferFailed(val message: String) : NearbyEvent
}

class NearbyConnectionManager(context: Context) {
    private val appContext = context.applicationContext
    private val client: ConnectionsClient = Nearby.getConnectionsClient(appContext)
    private val peers = ConcurrentHashMap<String, String>()
    private val pendingAudioStreams = ConcurrentHashMap<String, InputStream>()
    private val fileTransferLock = Any()
    private val completedPayloads = mutableSetOf<Long>()
    private val _devices = MutableStateFlow<List<NearbyDevice>>(emptyList())
    val devices = _devices.asStateFlow()
    private val _connected = MutableStateFlow<Map<String, String>>(emptyMap())
    val connected = _connected.asStateFlow()
    private val _events = MutableSharedFlow<NearbyEvent>(extraBufferCapacity = 32)
    val events = _events.asSharedFlow()

    private var pendingEndpoint: String? = null
    private var ownEndpointName = "Call by ALY BASSEM"

    private val discoveryCallback = object : EndpointDiscoveryCallback() {
        override fun onEndpointFound(endpointId: String, info: DiscoveredEndpointInfo) {
            val (name, model) = parseEndpointName(info.endpointName)
            _devices.value = (_devices.value.filterNot { it.endpointId == endpointId } +
                NearbyDevice(endpointId, name, model))
        }

        override fun onEndpointLost(endpointId: String) {
            _devices.value = _devices.value.filterNot { it.endpointId == endpointId }
        }
    }

    private val lifecycleCallback = object : ConnectionLifecycleCallback() {
        override fun onConnectionInitiated(endpointId: String, info: ConnectionInfo) {
            val (name, _) = parseEndpointName(info.endpointName)
            peers[endpointId] = name
            pendingEndpoint = endpointId
            _events.tryEmit(NearbyEvent.IncomingConnection(endpointId, name))
        }

        override fun onConnectionResult(endpointId: String, result: ConnectionResolution) {
            if (result.status.isSuccess) {
                val name = peers[endpointId] ?: endpointId
                _connected.value = _connected.value + (endpointId to name)
                _devices.value = _devices.value.filterNot { it.endpointId == endpointId }
                _events.tryEmit(NearbyEvent.Connected(endpointId, name))
            } else {
                peers.remove(endpointId)
            }
            if (pendingEndpoint == endpointId) pendingEndpoint = null
        }

        override fun onDisconnected(endpointId: String) {
            peers.remove(endpointId)
            _connected.value = _connected.value - endpointId
            _events.tryEmit(NearbyEvent.Disconnected(endpointId))
        }
    }

    private val payloadCallback = object : PayloadCallback() {
        override fun onPayloadReceived(endpointId: String, payload: Payload) {
            when (payload.type) {
                Payload.Type.BYTES -> {
                    val bytes = payload.asBytes() ?: return
                    val value = bytes.toString(Charsets.UTF_8)
                    if (value.startsWith(TEXT_PREFIX)) {
                        _events.tryEmit(NearbyEvent.TextReceived(endpointId, value.removePrefix(TEXT_PREFIX)))
                    } else if (value.startsWith(TYPING_PREFIX)) {
                        _events.tryEmit(
                            NearbyEvent.TypingChanged(
                                endpointId,
                                value.removePrefix(TYPING_PREFIX) == "1",
                            ),
                        )
                    } else if (value == "CALL:VOICE_REQUEST" || value == "CALL:VIDEO_REQUEST") {
                        _events.tryEmit(
                            NearbyEvent.IncomingCall(
                                endpointId,
                                video = value == "CALL:VIDEO_REQUEST",
                            ),
                        )
                    } else if (value == "CALL:VOICE_ACCEPT" || value == "CALL:VIDEO_ACCEPT") {
                        _events.tryEmit(
                            NearbyEvent.CallAccepted(
                                endpointId,
                                video = value == "CALL:VIDEO_ACCEPT",
                            ),
                        )
                    } else if (value == "CALL:REJECT") {
                        _events.tryEmit(NearbyEvent.CallRejected(endpointId))
                    } else if (value == "CALL:END") {
                        _events.tryEmit(NearbyEvent.CallEnded(endpointId))
                    } else if (value.startsWith(VIDEO_PREFIX)) {
                        _events.tryEmit(
                            NearbyEvent.VideoFrameReceived(
                                endpointId,
                                bytes.copyOfRange(VIDEO_PREFIX.length, bytes.size),
                            ),
                        )
                    }
                }
                Payload.Type.FILE -> {
                    val file = payload.asFile()?.asJavaFile() ?: return
                    val ready = synchronized(fileTransferLock) {
                        receivedFiles[payload.id] = file
                        if (completedPayloads.remove(payload.id)) receivedFiles.remove(payload.id) else null
                    }
                    ready?.let { saveReceivedFile(it, endpointId) }
                }
                Payload.Type.STREAM -> {
                    val stream = payload.asStream()?.asInputStream() ?: return
                    pendingAudioStreams.put(endpointId, stream)?.close()
                    _events.tryEmit(NearbyEvent.AudioStreamReceived(endpointId, stream))
                }
                else -> Unit
            }
        }

        override fun onPayloadTransferUpdate(endpointId: String, update: PayloadTransferUpdate) {
            when (update.status) {
                PayloadTransferUpdate.Status.SUCCESS -> {
                    val ready = synchronized(fileTransferLock) {
                        receivedFiles.remove(update.payloadId) ?: run {
                            completedPayloads.add(update.payloadId)
                            null
                        }
                    }
                    ready?.let { saveReceivedFile(it, endpointId) }
                }
                PayloadTransferUpdate.Status.FAILURE -> {
                    synchronized(fileTransferLock) {
                        receivedFiles.remove(update.payloadId)
                        completedPayloads.remove(update.payloadId)
                    }
                    _events.tryEmit(NearbyEvent.TransferFailed("Nearby transfer failed"))
                }
                else -> Unit
            }
        }
    }

    private val receivedFiles = mutableMapOf<Long, File>()

    private fun saveReceivedFile(source: File, endpointId: String) {
        val directory = File(appContext.filesDir, "voice-notes").apply { mkdirs() }
        val target = File(directory, "voice-${System.currentTimeMillis()}.m4a")
        try {
            source.copyTo(target, overwrite = true)
            _events.tryEmit(NearbyEvent.VoiceNoteReceived(endpointId, target))
        } catch (exception: java.io.IOException) {
            _events.tryEmit(NearbyEvent.TransferFailed("Could not save voice note"))
        }
    }

    fun start(displayName: String, model: String) {
        val endpointName = "${displayName.trim().take(40)}|${model.trim().take(40)}"
        ownEndpointName = endpointName
        val strategy = Strategy.P2P_STAR
        client.startAdvertising(
            endpointName,
            SERVICE_ID,
            lifecycleCallback,
            AdvertisingOptions.Builder().setStrategy(strategy).build(),
        ).addOnFailureListener {
            _events.tryEmit(NearbyEvent.TransferFailed("Could not start nearby advertising"))
        }
        client.startDiscovery(
            SERVICE_ID,
            discoveryCallback,
            DiscoveryOptions.Builder().setStrategy(strategy).build(),
        ).addOnFailureListener {
            _events.tryEmit(NearbyEvent.TransferFailed("Could not start nearby discovery"))
        }
    }

    fun connect(endpointId: String) {
        val name = _devices.value.firstOrNull { it.endpointId == endpointId }?.displayName ?: endpointId
        peers[endpointId] = name
        client.requestConnection(localEndpointName(), endpointId, lifecycleCallback)
            .addOnFailureListener {
                _events.tryEmit(NearbyEvent.TransferFailed("Could not request connection"))
            }
    }

    fun accept(endpointId: String) {
        client.acceptConnection(endpointId, payloadCallback).addOnFailureListener {
            _events.tryEmit(NearbyEvent.TransferFailed("Could not accept connection"))
        }
    }

    fun reject(endpointId: String) {
        client.rejectConnection(endpointId).addOnFailureListener {
            _events.tryEmit(NearbyEvent.TransferFailed("Could not reject connection"))
        }
        if (pendingEndpoint == endpointId) pendingEndpoint = null
    }

    fun sendText(endpointId: String, text: String, onSent: (Boolean) -> Unit = {}) {
        val bytes = "$TEXT_PREFIX$text".toByteArray(Charsets.UTF_8)
        client.sendPayload(endpointId, Payload.fromBytes(bytes))
            .addOnSuccessListener { onSent(true) }
            .addOnFailureListener { onSent(false) }
    }

    fun sendTyping(endpointId: String, typing: Boolean) {
        client.sendPayload(
            endpointId,
            Payload.fromBytes("$TYPING_PREFIX${if (typing) "1" else "0"}".toByteArray(Charsets.UTF_8)),
        )
    }

    fun sendCallRequest(endpointId: String, video: Boolean) {
        sendControl(endpointId, if (video) "CALL:VIDEO_REQUEST" else "CALL:VOICE_REQUEST")
    }

    fun acceptCall(endpointId: String, video: Boolean) {
        sendControl(endpointId, if (video) "CALL:VIDEO_ACCEPT" else "CALL:VOICE_ACCEPT")
    }

    fun rejectCall(endpointId: String) = sendControl(endpointId, "CALL:REJECT")

    fun endCall(endpointId: String) = sendControl(endpointId, "CALL:END")

    fun takePendingAudioStream(endpointId: String): InputStream? = pendingAudioStreams.remove(endpointId)

    fun sendAudioStream(endpointId: String, stream: InputStream) {
        client.sendPayload(endpointId, Payload.fromStream(stream))
            .addOnFailureListener {
                stream.close()
                _events.tryEmit(NearbyEvent.TransferFailed("Audio stream could not be started"))
            }
    }

    fun sendVideoFrame(endpointId: String, frame: ByteArray, onComplete: () -> Unit = {}) {
        if (frame.size + VIDEO_PREFIX.length > MAX_BYTES_PAYLOAD) return
        val payload = VIDEO_PREFIX.toByteArray(Charsets.UTF_8) + frame
        client.sendPayload(endpointId, Payload.fromBytes(payload))
            .addOnCompleteListener { onComplete() }
    }

    fun sendFile(endpointId: String, file: File, onSent: (Boolean) -> Unit = {}) {
        client.sendPayload(endpointId, Payload.fromFile(file))
            .addOnSuccessListener { onSent(true) }
            .addOnFailureListener { onSent(false) }
    }

    private fun sendControl(endpointId: String, control: String) {
        client.sendPayload(endpointId, Payload.fromBytes(control.toByteArray(Charsets.UTF_8)))
            .addOnFailureListener {
                _events.tryEmit(NearbyEvent.TransferFailed("Call signaling failed"))
            }
    }

    fun stop() {
        client.stopAdvertising()
        client.stopDiscovery()
        client.stopAllEndpoints()
        peers.clear()
        pendingAudioStreams.values.forEach { it.close() }
        pendingAudioStreams.clear()
        _connected.value = emptyMap()
        _devices.value = emptyList()
    }

    private fun localEndpointName() = ownEndpointName

    private fun parseEndpointName(value: String): Pair<String, String> {
        val parts = value.split('|', limit = 2)
        return parts.firstOrNull().orEmpty().ifBlank { "Nearby phone" } to
            parts.getOrNull(1).orEmpty().ifBlank { "Android device" }
    }

    companion object {
        const val SERVICE_ID = "com.alybassem.call.nearby"
        private const val TEXT_PREFIX = "TEXT:"
        private const val TYPING_PREFIX = "TYPING:"
        private const val VIDEO_PREFIX = "VIDEO:"
        private const val MAX_BYTES_PAYLOAD = 32 * 1024
    }
}
