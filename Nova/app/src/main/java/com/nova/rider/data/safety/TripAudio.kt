package com.nova.rider.data.safety

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File

/**
 * Safety audio recording, Uber's model: the rider starts it, the audio stays in this app's private
 * storage on the phone (nobody can play it in the app, Nova never uploads it on its own), and old
 * recordings are deleted after 7 days. Turning it off keeps the file for a safety report.
 */
object TripAudio {
    var recording: Boolean by mutableStateOf(false)
        private set
    var startedAt: Long? by mutableStateOf(null)
        private set

    private var recorder: MediaRecorder? = null
    private const val KEEP_MS = 7L * 24 * 60 * 60 * 1000

    private fun dir(context: Context) = File(context.filesDir, "trip-audio").apply { mkdirs() }

    /** Starts recording (RECORD_AUDIO must be granted). Returns false if the mic isn't available. */
    fun start(context: Context, rideId: String?): Boolean {
        if (recording) return true
        prune(context)
        val file = File(dir(context), "${rideId ?: "trip"}-${System.currentTimeMillis()}.m4a")
        val r = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(context) else @Suppress("DEPRECATION") MediaRecorder()
        return runCatching {
            r.setAudioSource(MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioEncodingBitRate(64_000)
            r.setAudioSamplingRate(22_050)
            r.setOutputFile(file.absolutePath)
            r.prepare()
            r.start()
            recorder = r
            recording = true
            startedAt = System.currentTimeMillis()
        }.onFailure { r.release(); file.delete() }.isSuccess
    }

    fun stop() {
        recorder?.let { runCatching { it.stop() }; it.release() }
        recorder = null
        recording = false
        startedAt = null
    }

    /** Recordings still kept on the phone, newest first. */
    fun saved(context: Context): List<File> = dir(context).listFiles()?.sortedByDescending { it.lastModified() }.orEmpty()

    private fun prune(context: Context) {
        val cutoff = System.currentTimeMillis() - KEEP_MS
        dir(context).listFiles()?.filter { it.lastModified() < cutoff }?.forEach { it.delete() }
    }
}
