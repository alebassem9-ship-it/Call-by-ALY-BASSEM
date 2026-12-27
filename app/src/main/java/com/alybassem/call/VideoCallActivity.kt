package com.alybassem.call

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.alybassem.call.call.PcmAudioEngine
import com.alybassem.call.connect.NearbyEvent
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import java.io.ByteArrayOutputStream
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.roundToInt

class VideoCallActivity : ComponentActivity() {
    private val app get() = application as CallApplication
    private val cameraExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private var previewView: PreviewView? = null
    private var cameraProvider: ProcessCameraProvider? = null
    private val frameBusy = AtomicBoolean(false)
    private val lastFrameAt = AtomicLong(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val endpointId = intent.getStringExtra(VoiceCallActivity.EXTRA_ENDPOINT).orEmpty()
        val peer = intent.getStringExtra(VoiceCallActivity.EXTRA_PEER).orEmpty()
        val outgoing = intent.getBooleanExtra(VoiceCallActivity.EXTRA_OUTGOING, false)
        setContent {
            val engine = remember { PcmAudioEngine(this, app.nearby, endpointId) }
            var remoteFrame by remember { mutableStateOf<Bitmap?>(null) }
            var cameraFacing by remember { mutableIntStateOf(CameraSelector.LENS_FACING_FRONT) }
            var preview by remember { mutableStateOf<PreviewView?>(null) }
            var active by remember { mutableStateOf(!outgoing) }
            var muted by remember { mutableStateOf(false) }
            var elapsed by remember { mutableIntStateOf(0) }
            var speaker by remember { mutableStateOf(true) }
            var pipOffset by remember { mutableStateOf(IntOffset.Zero) }

            LaunchedEffect(Unit) {
                if (outgoing) app.nearby.sendCallRequest(endpointId, video = true)
                app.nearby.events.collect { event ->
                    when (event) {
                        is NearbyEvent.CallAccepted -> if (!active) {
                            active = true
                            engine.start()
                        }
                        is NearbyEvent.AudioStreamReceived -> if (event.endpointId == endpointId) {
                            engine.playRemote(app.nearby.takePendingAudioStream(endpointId) ?: event.stream)
                        }
                        is NearbyEvent.VideoFrameReceived -> if (event.endpointId == endpointId) {
                            remoteFrame = BitmapFactory.decodeByteArray(event.frame, 0, event.frame.size)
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
                    engine.start()
                    app.nearby.takePendingAudioStream(endpointId)?.let(engine::playRemote)
                    app.nearby.acceptCall(endpointId, video = true)
                }
                onDispose {
                    engine.stop()
                    cameraProvider?.unbindAll()
                }
            }
            LaunchedEffect(preview, cameraFacing) {
                preview?.let { bindCamera(it, cameraFacing, endpointId) }
            }
            LaunchedEffect(active) {
                while (active) {
                    delay(1_000)
                    elapsed++
                }
            }

            Box(Modifier.fillMaxSize().background(Color(0xFF071321))) {
                if (remoteFrame != null) {
                    Image(
                        bitmap = remoteFrame!!.asImageBitmap(),
                        contentDescription = "Remote video",
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Column(
                        Modifier.fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(peer.ifBlank { "Nearby phone" }, color = Color.White)
                        Text("Waiting for video…", color = Color(0xFF91A7BB))
                    }
                }
                Text(
                    if (active) elapsed.asCallTime() else "Connecting…",
                    color = Color.White,
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = 36.dp),
                )
                AndroidView(
                    factory = { context ->
                        PreviewView(context).apply {
                            scaleType = PreviewView.ScaleType.FILL_CENTER
                            previewView = this
                            preview = this
                        }
                    },
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset { pipOffset }
                        .padding(top = 76.dp, end = 16.dp)
                        .size(width = 112.dp, height = 160.dp)
                        .pointerInput(Unit) {
                            detectDragGestures { change, drag ->
                                change.consume()
                                pipOffset = IntOffset(
                                    pipOffset.x + drag.x.roundToInt(),
                                    pipOffset.y + drag.y.roundToInt(),
                                )
                            }
                        }
                        .background(Color.Black, RoundedCornerShape(14.dp)),
                )
                Row(
                    Modifier.align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(Color(0xCC071321))
                        .padding(vertical = 18.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = { muted = engine.toggleMute() }) {
                        Icon(if (muted) Icons.Default.MicOff else Icons.Default.Mic, "Mute", tint = Color.White)
                    }
                    IconButton(
                        onClick = {
                            app.nearby.endCall(endpointId)
                            engine.stop()
                            finish()
                        },
                        modifier = Modifier.size(64.dp).background(Color(0xFFEF5350), CircleShape),
                    ) { Icon(Icons.Default.CallEnd, "End call", tint = Color.White) }
                    IconButton(onClick = { speaker = engine.toggleSpeaker() }) {
                        Icon(Icons.Default.VolumeUp, "Speakerphone", tint = if (speaker) Color(0xFF00D9FF) else Color.White)
                    }
                    IconButton(onClick = { cameraFacing = if (cameraFacing == CameraSelector.LENS_FACING_FRONT) CameraSelector.LENS_FACING_BACK else CameraSelector.LENS_FACING_FRONT }) {
                        Icon(Icons.Default.Cameraswitch, "Switch camera", tint = Color.White)
                    }
                }
            }
        }
    }

    private fun bindCamera(view: PreviewView, facing: Int, endpointId: String) {
        val providerTask = ProcessCameraProvider.getInstance(this)
        providerTask.addListener({
            val provider = providerTask.get()
            cameraProvider = provider
            val preview = Preview.Builder().build().also { it.setSurfaceProvider(view.surfaceProvider) }
            val analysis = ImageAnalysis.Builder()
                .setTargetResolution(android.util.Size(320, 240))
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
            analysis.setAnalyzer(cameraExecutor) { image ->
                try {
                    val now = System.currentTimeMillis()
                    if (now - lastFrameAt.get() >= 100 && frameBusy.compareAndSet(false, true)) {
                        lastFrameAt.set(now)
                        val bitmap = image.toBitmap()
                        val scaled = Bitmap.createScaledBitmap(bitmap, 320, 240, true)
                        val output = ByteArrayOutputStream()
                        scaled.compress(Bitmap.CompressFormat.JPEG, 38, output)
                        if (scaled !== bitmap) scaled.recycle()
                        if (bitmap !== scaled) bitmap.recycle()
                        val bytes = output.toByteArray()
                        if (bytes.size < 30_000) app.nearby.sendVideoFrame(endpointId, bytes) {
                            frameBusy.set(false)
                        } else frameBusy.set(false)
                    }
                } finally {
                    image.close()
                }
            }
            provider.unbindAll()
            provider.bindToLifecycle(
                this,
                CameraSelector.Builder().requireLensFacing(facing).build(),
                preview,
                analysis,
            )
        }, ContextCompatMain.executor(this))
    }

    override fun onDestroy() {
        cameraProvider?.unbindAll()
        cameraExecutor.shutdown()
        if (isFinishing) intent.getStringExtra(VoiceCallActivity.EXTRA_ENDPOINT)?.let(app.nearby::endCall)
        super.onDestroy()
    }
}

private object ContextCompatMain {
    fun executor(context: android.content.Context) =
        androidx.core.content.ContextCompat.getMainExecutor(context)
}
