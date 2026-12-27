package com.alybassem.call

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.alybassem.call.call.PcmAudioEngine
import com.alybassem.call.connect.NearbyEvent
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect

class VoiceCallActivity : ComponentActivity() {
    private val app get() = application as CallApplication

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val endpointId = intent.getStringExtra(EXTRA_ENDPOINT).orEmpty()
        val peer = intent.getStringExtra(EXTRA_PEER).orEmpty()
        val outgoing = intent.getBooleanExtra(EXTRA_OUTGOING, false)
        setContent {
            val engine = remember { PcmAudioEngine(this, app.nearby, endpointId) }
            var active by remember { mutableStateOf(!outgoing) }
            var muted by remember { mutableStateOf(false) }
            var speaker by remember { mutableStateOf(true) }
            var elapsed by remember { mutableIntStateOf(0) }
            var problem by remember { mutableStateOf<String?>(null) }

            LaunchedEffect(Unit) {
                if (outgoing) app.nearby.sendCallRequest(endpointId, video = false)
                app.nearby.events.collect { event ->
                    when (event) {
                        is NearbyEvent.CallAccepted -> if (!active) {
                            active = true
                            try {
                                engine.start()
                            } catch (exception: RuntimeException) {
                                problem = exception.message ?: "Could not start audio"
                            }
                        }
                        is NearbyEvent.AudioStreamReceived -> if (event.endpointId == endpointId) {
                            engine.playRemote(app.nearby.takePendingAudioStream(endpointId) ?: event.stream)
                        }
                        is NearbyEvent.CallRejected -> if (event.endpointId == endpointId) finish()
                        is NearbyEvent.CallEnded -> if (event.endpointId == endpointId) finish()
                        is NearbyEvent.Disconnected -> if (event.endpointId == endpointId) finish()
                        else -> Unit
                    }
                }
            }
            DisposableEffect(Unit) {
                if (!outgoing) {
                    try {
                        engine.start()
                        app.nearby.takePendingAudioStream(endpointId)?.let(engine::playRemote)
                        app.nearby.acceptCall(endpointId, video = false)
                    } catch (exception: RuntimeException) {
                        problem = exception.message ?: "Could not start audio"
                    }
                }
                onDispose { engine.stop() }
            }
            LaunchedEffect(active) {
                while (active) {
                    delay(1_000)
                    elapsed++
                }
            }

            MaterialTheme(colorScheme = MaterialTheme.colorScheme.copy(primary = Color(0xFF00D9FF))) {
                Surface(Modifier.fillMaxSize(), color = Color(0xFF071321)) {
                    Column(
                        Modifier.fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text("Call by ALY BASSEM", color = Color(0xFF00D9FF), style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(56.dp))
                        androidx.compose.foundation.layout.Box(
                            Modifier.size(120.dp).background(Color(0xFF102237), CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(peer.take(1).uppercase(), color = Color.White, style = MaterialTheme.typography.displayMedium)
                        }
                        Spacer(Modifier.height(20.dp))
                        Text(peer.ifBlank { "Nearby phone" }, color = Color.White, style = MaterialTheme.typography.headlineSmall)
                        Spacer(Modifier.height(8.dp))
                        Text(
                            problem ?: if (active) elapsed.asCallTime() else "Calling…",
                            color = if (problem == null) Color(0xFF91A7BB) else Color(0xFFFF7373),
                        )
                        Spacer(Modifier.height(72.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(42.dp), verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = { muted = engine.toggleMute() }) {
                                Icon(
                                    if (muted) Icons.Default.MicOff else Icons.Default.Mic,
                                    contentDescription = "Mute microphone",
                                    tint = Color.White,
                                )
                            }
                            IconButton(
                                onClick = {
                                    app.nearby.endCall(endpointId)
                                    engine.stop()
                                    finish()
                                },
                                modifier = Modifier.size(72.dp).background(Color(0xFFEF5350), CircleShape),
                            ) {
                                Icon(Icons.Default.CallEnd, contentDescription = "End call", tint = Color.White)
                            }
                            IconButton(onClick = { speaker = engine.toggleSpeaker() }) {
                                Icon(Icons.Default.VolumeUp, contentDescription = "Speakerphone", tint = if (speaker) Color(0xFF00D9FF) else Color.White)
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        if (isFinishing) {
            intent.getStringExtra(EXTRA_ENDPOINT)?.let(app.nearby::endCall)
        }
        super.onDestroy()
    }

    companion object {
        const val EXTRA_ENDPOINT = "endpoint"
        const val EXTRA_PEER = "peer"
        const val EXTRA_OUTGOING = "outgoing"
    }
}

internal fun Int.asCallTime(): String = "%02d:%02d".format(this / 60, this % 60)
