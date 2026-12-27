package com.alybassem.call

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import java.io.File
import java.io.IOException

class VoiceNoteRecorder(private val context: Context) {
    private val outputDirectory = File(context.filesDir, "voice-notes")
    private var recorder: MediaRecorder? = null
    private var currentFile: File? = null

    fun start() {
        if (recorder != null) return
        outputDirectory.mkdirs()
        val file = File(outputDirectory, "note-${System.currentTimeMillis()}.m4a")
        val activeRecorder = if (Build.VERSION.SDK_INT >= 31) {
            MediaRecorder(context)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }
        try {
            activeRecorder.setAudioSource(MediaRecorder.AudioSource.MIC)
            activeRecorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            activeRecorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            activeRecorder.setAudioEncodingBitRate(64_000)
            activeRecorder.setAudioSamplingRate(16_000)
            activeRecorder.setOutputFile(file.absolutePath)
            activeRecorder.prepare()
            activeRecorder.start()
            recorder = activeRecorder
            currentFile = file
        } catch (exception: IOException) {
            activeRecorder.release()
            throw exception
        } catch (exception: IllegalStateException) {
            activeRecorder.release()
            throw exception
        }
    }

    fun stop(): File? {
        val activeRecorder = recorder ?: return null
        recorder = null
        return try {
            activeRecorder.stop()
            currentFile?.takeIf { it.exists() && it.length() > 0 }
        } catch (_: RuntimeException) {
            currentFile?.delete()
            null
        } finally {
            activeRecorder.release()
            currentFile = null
        }
    }
}
