package com.alybassem.call.call

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import com.alybassem.call.connect.NearbyConnectionManager
import java.io.InputStream
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

class PcmAudioEngine(
    context: Context,
    private val nearby: NearbyConnectionManager,
    private val endpointId: String,
) {
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val running = AtomicBoolean(false)
    private val muted = AtomicBoolean(false)
    private var audioRecord: AudioRecord? = null
    private var audioTrack: AudioTrack? = null
    private var pendingPlayback: InputStream? = null
    private var echoCanceler: AcousticEchoCanceler? = null
    private var pipeInput: PipedInputStream? = null
    private var pipeOutput: PipedOutputStream? = null
    private var previousAudioMode: Int = AudioManager.MODE_NORMAL
    private var previousSpeakerphone: Boolean = false

    fun start() {
        if (!running.compareAndSet(false, true)) return
        previousAudioMode = audioManager.mode
        previousSpeakerphone = audioManager.isSpeakerphoneOn
        audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
        audioManager.isSpeakerphoneOn = true

        val bufferSize = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        ).coerceAtLeast(FRAME_SIZE * 4)
        val recorder = AudioRecord(
            MediaRecorder.AudioSource.VOICE_COMMUNICATION,
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            bufferSize,
        )
        check(recorder.state == AudioRecord.STATE_INITIALIZED) { "Microphone could not be initialized" }
        audioRecord = recorder
        if (AcousticEchoCanceler.isAvailable()) {
            echoCanceler = AcousticEchoCanceler.create(recorder.audioSessionId)?.apply {
                enabled = true
            }
        }
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .build(),
            )
            .setBufferSizeInBytes(bufferSize)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        check(track.state == AudioTrack.STATE_INITIALIZED) { "Speaker could not be initialized" }
        audioTrack = track

        val input = PipedInputStream(PIPE_SIZE)
        val output = PipedOutputStream(input)
        pipeInput = input
        pipeOutput = output
        nearby.sendAudioStream(endpointId, input)

        recorder.startRecording()
        track.play()
        val pending = synchronized(this) {
            pendingPlayback.also { pendingPlayback = null }
        }
        if (pending != null) playRemote(pending)
        thread(name = "call-audio-capture") {
            val frame = ByteArray(FRAME_SIZE)
            try {
                while (running.get()) {
                    val read = recorder.read(frame, 0, frame.size)
                    if (read > 0) {
                        if (!muted.get()) output.write(frame, 0, read)
                        else output.write(SILENCE, 0, minOf(read, SILENCE.size))
                    } else if (read < 0) {
                        throw IllegalStateException("Microphone read failed: $read")
                    }
                }
            } catch (_: java.io.IOException) {
                if (running.get()) stop()
            } catch (_: IllegalStateException) {
                if (running.get()) stop()
            }
        }
    }

    fun playRemote(input: InputStream) {
        val track = synchronized(this) {
            audioTrack?.also { return@synchronized it } ?: run {
                pendingPlayback = input
                return
            }
        }
        playRemote(track, input)
    }

    private fun playRemote(track: AudioTrack, input: InputStream) {
        thread(name = "call-audio-playback") {
            val frame = ByteArray(FRAME_SIZE)
            try {
                while (running.get()) {
                    var read = input.read(frame)
                    if (read < 0) break
                    if (read > 0) {
                        if (read % 2 != 0) {
                            val next = input.read()
                            if (next >= 0) frame[read++] = next.toByte()
                        }
                        track.write(frame, 0, read)
                    }
                }
            } catch (_: java.io.IOException) {
                if (running.get()) stop()
            } finally {
                input.close()
            }
        }
    }

    fun toggleMute(): Boolean {
        val next = !muted.get()
        muted.set(next)
        return next
    }

    fun toggleSpeaker(): Boolean {
        val speaker = !audioManager.isSpeakerphoneOn
        audioManager.isSpeakerphoneOn = speaker
        return speaker
    }

    fun stop() {
        if (!running.getAndSet(false)) return
        runCatching { audioRecord?.stop() }
        runCatching { audioTrack?.pause() }
        runCatching { audioTrack?.flush() }
        audioRecord?.release()
        audioTrack?.release()
        echoCanceler?.release()
        pipeInput?.close()
        pipeOutput?.close()
        synchronized(this) {
            pendingPlayback?.close()
            pendingPlayback = null
        }
        audioRecord = null
        audioTrack = null
        echoCanceler = null
        pipeInput = null
        pipeOutput = null
        audioManager.isSpeakerphoneOn = previousSpeakerphone
        audioManager.mode = previousAudioMode
    }

    companion object {
        private const val SAMPLE_RATE = 16_000
        private const val FRAME_SIZE = 640
        private const val PIPE_SIZE = 256 * 1024
        private val SILENCE = ByteArray(FRAME_SIZE)
    }
}
