package com.alybassem.call

import android.Manifest
import android.content.pm.PackageManager
import android.content.Intent
import android.media.RingtoneManager
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.alybassem.call.connect.NearbyDevice
import com.alybassem.call.connect.NearbyEvent
import com.alybassem.call.data.Message
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val Navy = Color(0xFF071321)
private val Panel = Color(0xFF102237)
private val Cyan = Color(0xFF00D9FF)
private val Muted = Color(0xFF91A7BB)
private val AvatarColors = listOf(0xFF00D9FF, 0xFF8B7CFF, 0xFFFFB454, 0xFFFF6B8A)

class MainActivity : ComponentActivity() {
    private val app get() = application as CallApplication
    private var onPermissionsGranted: (() -> Unit)? = null
    private var onMicPermissionGranted: (() -> Unit)? = null
    private var onCallPermissionsGranted: (() -> Unit)? = null

    private val permissionRequest = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { result ->
        if (result.values.all { it }) onPermissionsGranted?.invoke()
        onPermissionsGranted = null
    }
    private val microphonePermissionRequest = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) onMicPermissionGranted?.invoke()
        onMicPermissionGranted = null
    }
    private val callPermissionRequest = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { result ->
        if (result.values.all { it }) onCallPermissionsGranted?.invoke()
        onCallPermissionsGranted = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val context = LocalContext.current
            val preferences = remember {
                context.getSharedPreferences("profile", MODE_PRIVATE)
            }
            var displayName by rememberSaveable { mutableStateOf(preferences.getString("name", "").orEmpty()) }
            var avatarColor by rememberSaveable { mutableStateOf(preferences.getInt("color", AvatarColors.first().toInt())) }
            var arabic by rememberSaveable { mutableStateOf(preferences.getBoolean("arabic", false)) }
            val devices by app.nearby.devices.collectAsState()
            val connected by app.nearby.connected.collectAsState()
            var selectedEndpoint by rememberSaveable { mutableStateOf<String?>(null) }
            var selectedName by rememberSaveable { mutableStateOf<String?>(null) }
            var scanning by rememberSaveable { mutableStateOf(false) }
            var error by rememberSaveable { mutableStateOf<String?>(null) }
            var microphoneGranted by rememberSaveable {
                mutableStateOf(
                    ContextCompat.checkSelfPermission(
                        this@MainActivity,
                        Manifest.permission.RECORD_AUDIO,
                    ) == PackageManager.PERMISSION_GRANTED,
                )
            }
            var pending by remember { mutableStateOf<NearbyEvent.IncomingConnection?>(null) }
            var pendingCall by remember { mutableStateOf<NearbyEvent.IncomingCall?>(null) }
            var typing by remember { mutableStateOf(false) }
            val scope = rememberCoroutineScope()
            val threadMessages by app.database.messageDao()
                .observeThread(selectedName.orEmpty())
                .collectAsState(initial = emptyList())
            LaunchedEffect(Unit) {
                app.nearby.events.collectLatest { event ->
                    when (event) {
                        is NearbyEvent.IncomingConnection -> pending = event
                        is NearbyEvent.IncomingCall -> pendingCall = event
                        is NearbyEvent.TextReceived -> {
                            val peer = connected[event.endpointId] ?: return@collectLatest
                            app.database.messageDao().insert(
                                Message(threadId = peer, text = event.text, outgoing = false, delivered = true),
                            )
                        }
                        is NearbyEvent.TypingChanged -> typing = event.typing
                        is NearbyEvent.VoiceNoteReceived -> {
                            val peer = connected[event.endpointId] ?: return@collectLatest
                            app.database.messageDao().insert(
                                Message(
                                    threadId = peer,
                                    text = if (arabic) "مذكرة صوتية" else "Voice note",
                                    outgoing = false,
                                    delivered = true,
                                    mediaPath = event.file.absolutePath,
                                    kind = "audio",
                                ),
                            )
                        }
                        is NearbyEvent.TransferFailed -> error = event.message
                        else -> Unit
                    }
                }
            }
            DisposableEffect(pendingCall) {
                val ringtone = if (pendingCall != null) {
                    RingtoneManager.getRingtone(
                        this@MainActivity,
                        RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE),
                    )?.apply { play() }
                } else null
                val vibrator = if (pendingCall == null) null else if (Build.VERSION.SDK_INT >= 31) {
                    getSystemService(VibratorManager::class.java).defaultVibrator
                } else {
                    @Suppress("DEPRECATION")
                    getSystemService(VIBRATOR_SERVICE) as Vibrator
                }
                if (vibrator != null) {
                    if (Build.VERSION.SDK_INT >= 26) {
                        vibrator.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 450, 550), 0))
                    } else {
                        @Suppress("DEPRECATION")
                        vibrator.vibrate(longArrayOf(0, 450, 550), 0)
                    }
                }
                onDispose {
                    ringtone?.stop()
                    vibrator?.cancel()
                }
            }

            CompositionLocalProvider(
                LocalLayoutDirection provides if (arabic) LayoutDirection.Rtl else LayoutDirection.Ltr,
            ) {
                MaterialTheme(
                    colorScheme = MaterialTheme.colorScheme.copy(
                        primary = Cyan,
                        onPrimary = Navy,
                        background = Navy,
                        surface = Panel,
                        onSurface = Color.White,
                    ),
                ) {
                    Surface(modifier = Modifier.fillMaxSize(), color = Navy) {
                        if (displayName.isBlank()) {
                            ProfileSetup(
                                arabic = arabic,
                                selectedColor = avatarColor,
                                onColor = { avatarColor = it },
                                onSave = { name ->
                                    displayName = name.trim()
                                    preferences.edit().putString("name", displayName)
                                        .putInt("color", avatarColor).apply()
                                },
                            )
                        } else if (selectedEndpoint != null && selectedName != null) {
                            ChatScreen(
                                arabic = arabic,
                                peerName = selectedName.orEmpty(),
                                messages = threadMessages,
                                typing = typing,
                                onBack = { selectedEndpoint = null; selectedName = null },
                                onSend = { text ->
                                    val endpoint = selectedEndpoint ?: return@ChatScreen
                                    val peer = selectedName ?: return@ChatScreen
                                    scope.launch {
                                        val id = app.database.messageDao().insert(
                                            Message(threadId = peer, text = text, outgoing = true),
                                        )
                                        app.nearby.sendText(endpoint, text) { sent ->
                                            if (sent) lifecycleScope.launch {
                                                app.database.messageDao().markDelivered(id)
                                            } else error = if (arabic) "تعذر إرسال الرسالة" else "Message could not be sent"
                                        }
                                    }
                                },
                                onVoiceNote = { file ->
                                    val endpoint = selectedEndpoint ?: return@ChatScreen
                                    val peer = selectedName ?: return@ChatScreen
                                    scope.launch {
                                        app.database.messageDao().insert(
                                            Message(
                                                threadId = peer,
                                                text = if (arabic) "مذكرة صوتية" else "Voice note",
                                                outgoing = true,
                                                delivered = false,
                                                mediaPath = file.absolutePath,
                                                kind = "audio",
                                            ),
                                        )
                                        app.nearby.sendFile(endpoint, file) { sent ->
                                            if (!sent) error = if (arabic) "تعذر إرسال المقطع" else "Voice note could not be sent"
                                        }
                                    }
                                },
                                onRecordError = { message -> error = message },
                                onRequestMic = {
                                    if (!microphoneGranted) {
                                        onMicPermissionGranted = { microphoneGranted = true }
                                        microphonePermissionRequest.launch(Manifest.permission.RECORD_AUDIO)
                                    }
                                },
                                recordingPermission = microphoneGranted,
                                onVoiceCall = {
                                    requestCallPermissions(video = false) {
                                        startActivity(
                                            Intent(this@MainActivity, VoiceCallActivity::class.java)
                                                .putExtra(VoiceCallActivity.EXTRA_ENDPOINT, selectedEndpoint)
                                                .putExtra(VoiceCallActivity.EXTRA_PEER, selectedName)
                                                .putExtra(VoiceCallActivity.EXTRA_OUTGOING, true),
                                        )
                                    }
                                },
                                onVideoCall = {
                                    requestCallPermissions(video = true) {
                                        startActivity(
                                            Intent(this@MainActivity, VideoCallActivity::class.java)
                                                .putExtra(VoiceCallActivity.EXTRA_ENDPOINT, selectedEndpoint)
                                                .putExtra(VoiceCallActivity.EXTRA_PEER, selectedName)
                                                .putExtra(VoiceCallActivity.EXTRA_OUTGOING, true),
                                        )
                                    }
                                },
                                onTyping = { app.nearby.sendTyping(selectedEndpoint.orEmpty(), it) },
                            )
                        } else {
                            RadarScreen(
                                arabic = arabic,
                                displayName = displayName,
                                avatarColor = avatarColor,
                                devices = devices,
                                connected = connected,
                                scanning = scanning,
                                onLanguage = {
                                    arabic = !arabic
                                    preferences.edit().putBoolean("arabic", arabic).apply()
                                },
                                onScan = {
                                    requestNearbyPermissions {
                                        app.nearby.start(displayName, Build.MODEL)
                                        scanning = true
                                    }
                                },
                                onConnect = { device ->
                                    requestNearbyPermissions { app.nearby.connect(device.endpointId) }
                                },
                                onChat = { endpoint, name ->
                                    selectedEndpoint = endpoint
                                    selectedName = name
                                },
                            )
                        }
                    }
                }
            }

            pending?.let { request ->
                AlertDialog(
                    onDismissRequest = { app.nearby.reject(request.endpointId); pending = null },
                    title = { Text(if (arabic) "طلب اتصال" else "Connection request") },
                    text = { Text(if (arabic) "${request.displayName} يريد الاتصال بك" else "${request.displayName} wants to connect") },
                    confirmButton = {
                        TextButton(onClick = {
                            app.nearby.accept(request.endpointId)
                            pending = null
                        }) { Text(if (arabic) "قبول" else "Accept") }
                    },
                    dismissButton = {
                        TextButton(onClick = {
                            app.nearby.reject(request.endpointId)
                            pending = null
                        }) { Text(if (arabic) "رفض" else "Reject") }
                    },
                )
            }
            pendingCall?.let { request ->
                AlertDialog(
                    onDismissRequest = {
                        app.nearby.rejectCall(request.endpointId)
                        pendingCall = null
                    },
                    title = { Text(if (request.video) "Incoming video call" else "Incoming voice call") },
                    text = {
                        Text(
                            "${connected[request.endpointId] ?: "Nearby phone"} is calling",
                        )
                    },
                    confirmButton = {
                        TextButton(onClick = {
                            requestCallPermissions(request.video) {
                                val activity = if (request.video) VideoCallActivity::class.java else VoiceCallActivity::class.java
                                startActivity(
                                    Intent(this@MainActivity, activity)
                                        .putExtra(VoiceCallActivity.EXTRA_ENDPOINT, request.endpointId)
                                        .putExtra(VoiceCallActivity.EXTRA_PEER, connected[request.endpointId].orEmpty())
                                        .putExtra(VoiceCallActivity.EXTRA_OUTGOING, false),
                                )
                                pendingCall = null
                            }
                        }) { Text(if (arabic) "قبول" else "Answer") }
                    },
                    dismissButton = {
                        TextButton(onClick = {
                            app.nearby.rejectCall(request.endpointId)
                            pendingCall = null
                        }) { Text(if (arabic) "رفض" else "Decline") }
                    },
                )
            }
            error?.let {
                AlertDialog(
                    onDismissRequest = { error = null },
                    title = { Text(if (arabic) "تعذر الإكمال" else "Couldn't complete action") },
                    text = { Text(it) },
                    confirmButton = { TextButton(onClick = { error = null }) { Text("OK") } },
                )
            }
        }
    }

    private fun requestNearbyPermissions(onGranted: () -> Unit) {
        val permissions = buildList {
            if (Build.VERSION.SDK_INT >= 31) {
                add(Manifest.permission.BLUETOOTH_SCAN)
                add(Manifest.permission.BLUETOOTH_ADVERTISE)
                add(Manifest.permission.BLUETOOTH_CONNECT)
            } else {
                add(Manifest.permission.ACCESS_FINE_LOCATION)
            }
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.NEARBY_WIFI_DEVICES)
        }.distinct()
        val missing = permissions.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) onGranted() else {
            onPermissionsGranted = onGranted
            permissionRequest.launch(missing.toTypedArray())
        }
    }

    private fun requestCallPermissions(video: Boolean, onGranted: () -> Unit) {
        val permissions = buildList {
            add(Manifest.permission.RECORD_AUDIO)
            if (video) add(Manifest.permission.CAMERA)
        }
        val missing = permissions.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) onGranted() else {
            onCallPermissionsGranted = onGranted
            callPermissionRequest.launch(missing.toTypedArray())
        }
    }

}

@Composable
private fun ProfileSetup(
    arabic: Boolean,
    selectedColor: Int,
    onColor: (Int) -> Unit,
    onSave: (String) -> Unit,
) {
    var name by rememberSaveable { mutableStateOf("") }
    Column(
        modifier = Modifier.fillMaxSize().padding(28.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        BrandMark()
        Spacer(Modifier.height(22.dp))
        Text(if (arabic) "أنشئ ملفك الشخصي" else "Set up your profile", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text(if (arabic) "يظهر اسمك للأجهزة القريبة فقط" else "Your name is shown only to nearby devices", color = Muted, textAlign = TextAlign.Center)
        Spacer(Modifier.height(24.dp))
        BasicTextField(
            value = name,
            onValueChange = { name = it.take(40) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(14.dp)).padding(16.dp),
            decorationBox = { inner ->
                if (name.isEmpty()) Text(if (arabic) "اسم العرض" else "Display name", color = Muted)
                inner()
            },
        )
        Spacer(Modifier.height(18.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            AvatarColors.forEach { color ->
                Box(
                    Modifier.size(38.dp).background(Color(color), CircleShape)
                        .clickable { onColor(color.toInt()) },
                    contentAlignment = Alignment.Center,
                ) {
                    if (selectedColor == color.toInt()) Text("✓", color = Navy, fontWeight = FontWeight.Bold)
                }
            }
        }
        Spacer(Modifier.height(24.dp))
        Button(onClick = { if (name.isNotBlank()) onSave(name) }, enabled = name.isNotBlank()) {
            Text(if (arabic) "متابعة" else "Continue")
        }
    }
}

@Composable
private fun RadarScreen(
    arabic: Boolean,
    displayName: String,
    avatarColor: Int,
    devices: List<NearbyDevice>,
    connected: Map<String, String>,
    scanning: Boolean,
    onLanguage: () -> Unit,
    onScan: () -> Unit,
    onConnect: (NearbyDevice) -> Unit,
    onChat: (String, String) -> Unit,
) {
    Column(Modifier.fillMaxSize().padding(20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BrandMark(Modifier.size(54.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Call by ALY BASSEM", color = Color.White, fontWeight = FontWeight.Bold)
                Text(if (arabic) "اتصال قريب، دون إنترنت" else "Nearby. Private. Offline.", color = Muted, style = MaterialTheme.typography.bodySmall)
            }
            IconButton(onClick = onLanguage) { Icon(Icons.Default.Language, contentDescription = "Language", tint = Cyan) }
        }
        Spacer(Modifier.height(28.dp))
        Text(if (arabic) "مرحباً، $displayName" else "Hello, $displayName", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(18.dp))
        Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(20.dp)) {
            Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(80.dp).background(Color(avatarColor), CircleShape), contentAlignment = Alignment.Center) {
                    Text(displayName.take(1).uppercase(), color = Navy, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(12.dp))
                Text(if (arabic) "الأجهزة القريبة" else "Nearby radar", fontWeight = FontWeight.SemiBold)
                Text(
                    if (scanning) {
                        if (arabic) "البحث عن أجهزة حولك..." else "Searching for nearby phones…"
                    } else {
                        if (arabic) "ابدأ البحث للعثور على أصدقاء" else "Start discovery to find nearby friends"
                    },
                    color = Muted,
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(14.dp))
                Button(onClick = onScan) {
                    if (scanning) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Navy)
                    else Text(if (arabic) "ابدأ البحث" else "Start discovery")
                }
            }
        }
        Spacer(Modifier.height(18.dp))
        Text(if (arabic) "الأجهزة المتاحة" else "Available devices", fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(devices, key = { it.endpointId }) { device ->
                Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
                    Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(device.displayName, fontWeight = FontWeight.SemiBold)
                            Text(device.model, color = Muted, style = MaterialTheme.typography.bodySmall)
                        }
                        Button(onClick = { onConnect(device) }) { Text(if (arabic) "اتصال" else "Connect") }
                    }
                }
            }
            if (connected.isNotEmpty()) {
                item { Spacer(Modifier.height(8.dp)); Text(if (arabic) "متصل الآن" else "Connected", fontWeight = FontWeight.SemiBold) }
                items(connected.entries.toList(), key = { it.key }) { entry ->
                    Card(
                        modifier = Modifier.fillMaxWidth().clickable { onChat(entry.key, entry.value) },
                        colors = CardDefaults.cardColors(containerColor = Panel),
                    ) {
                        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(entry.value, Modifier.weight(1f))
                            Text(if (arabic) "فتح الدردشة ←" else "Open chat →", color = Cyan)
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            if (arabic) "تعمل الاتصالات القريبة دون بيانات الجوال أو جهاز توجيه Wi-Fi." else "Nearby Connections moves data directly between phones; no mobile data or Wi‑Fi router is used.",
            color = Muted,
            style = MaterialTheme.typography.labelSmall,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun ChatScreen(
    arabic: Boolean,
    peerName: String,
    messages: List<Message>,
    typing: Boolean,
    onBack: () -> Unit,
    onSend: (String) -> Unit,
    onVoiceNote: (File) -> Unit,
    onRecordError: (String) -> Unit,
    onRequestMic: () -> Unit,
    recordingPermission: Boolean,
    onVoiceCall: () -> Unit,
    onVideoCall: () -> Unit,
    onTyping: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    var draft by rememberSaveable { mutableStateOf("") }
    val recorder = remember { VoiceNoteRecorder(context) }
    DisposableEffect(recorder) {
        onDispose { recorder.stop() }
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text(if (arabic) "رجوع" else "Back", color = Cyan) }
            Column(Modifier.weight(1f)) {
                Text(peerName, fontWeight = FontWeight.Bold)
                Text(if (arabic) "اتصال محلي مشفّر بواسطة Play Services" else "Nearby connection", style = MaterialTheme.typography.labelSmall, color = Muted)
            }
            IconButton(onClick = onVoiceCall) { Icon(Icons.Default.Call, contentDescription = "Voice call", tint = Cyan) }
            IconButton(onClick = onVideoCall) { Icon(Icons.Default.Videocam, contentDescription = "Video call", tint = Cyan) }
        }
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            reverseLayout = false,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(messages, key = { it.id }) { message ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = if (message.outgoing) Arrangement.End else Arrangement.Start) {
                    Column(
                        Modifier.background(if (message.outgoing) Color(0xFF064F61) else Panel, RoundedCornerShape(16.dp))
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        if (message.kind == "audio" && message.mediaPath != null) {
                            AudioMessage(message.mediaPath)
                        } else Text(message.text, color = Color.White)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(message.timestamp)),
                                color = Muted,
                                style = MaterialTheme.typography.labelSmall,
                            )
                            if (message.outgoing) {
                                Spacer(Modifier.width(6.dp))
                                Text(if (message.delivered) "✓✓" else "✓", color = if (message.delivered) Cyan else Muted, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
        }
        if (typing) Text(if (arabic) "$peerName يكتب..." else "$peerName is typing…", color = Cyan, style = MaterialTheme.typography.labelSmall)
        Row(
            Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(24.dp)).padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Default.Mic,
                contentDescription = if (arabic) "اضغط مطولاً للتسجيل" else "Hold to record",
                tint = Cyan,
                modifier = Modifier
                    .size(44.dp)
                    .padding(8.dp)
                    .pointerInput(recordingPermission, recorder) {
                        detectTapGestures(
                            onPress = {
                                if (!recordingPermission) {
                                    onRequestMic()
                                } else {
                                    try {
                                        recorder.start()
                                        tryAwaitRelease()
                                        val file = recorder.stop()
                                        if (file != null) onVoiceNote(file)
                                        else onRecordError(if (arabic) "لم يتم تسجيل صوت" else "No audio was recorded")
                                    } catch (exception: Exception) {
                                        recorder.stop()
                                        onRecordError(exception.message ?: "Could not record audio")
                                    }
                                }
                            },
                        )
                    },
            )
            BasicTextField(
                value = draft,
                onValueChange = {
                    draft = it
                    onTyping(it.isNotBlank())
                },
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                decorationBox = { inner ->
                    if (draft.isEmpty()) Text(if (arabic) "اكتب رسالة..." else "Message…", color = Muted)
                    inner()
                },
            )
            IconButton(
                enabled = draft.isNotBlank(),
                onClick = {
                    val text = draft.trim()
                    draft = ""
                    onTyping(false)
                    onSend(text)
                },
            ) { Icon(Icons.Default.Send, contentDescription = "Send", tint = Cyan) }
        }
    }
}

@Composable
private fun AudioMessage(path: String) {
    TextButton(onClick = {
        android.media.MediaPlayer().apply {
            setDataSource(path)
            setOnCompletionListener { it.release() }
            setOnErrorListener { player, _, _ -> player.release(); true }
            prepare()
            start()
        }
    }) {
        Icon(Icons.Default.Mic, contentDescription = null, tint = Cyan)
        Spacer(Modifier.width(6.dp))
        Text("▶  Audio note", color = Color.White)
    }
}

@Composable
private fun BrandMark(modifier: Modifier = Modifier.size(76.dp)) {
    Box(modifier.background(Panel, RoundedCornerShape(20.dp)), contentAlignment = Alignment.Center) {
        Icon(Icons.Default.Call, contentDescription = null, tint = Cyan, modifier = Modifier.size(38.dp))
    }
}
