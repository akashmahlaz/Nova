package com.nova.admin.platform

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * The call bar's buttons for the call the dispatcher is on: mute, speaker and hang up. Android
 * gives these to the phone app, so they are best effort: mute and speaker go through the audio
 * system, hang-up through Telecom (Android 9 and up, with the answer-calls permission).
 */
object InCall {
    var muted by mutableStateOf(false)
        internal set
    var speaker by mutableStateOf(false)
        internal set

    private fun audio(context: Context) = context.getSystemService(AudioManager::class.java)

    fun toggleMute(context: Context) {
        val am = audio(context) ?: return
        runCatching { am.isMicrophoneMute = !am.isMicrophoneMute }
        muted = runCatching { am.isMicrophoneMute }.getOrDefault(false)
    }

    fun toggleSpeaker(context: Context) {
        val am = audio(context) ?: return
        val on = !speaker
        val ok = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (on) {
                    val device = am.availableCommunicationDevices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
                    device != null && am.setCommunicationDevice(device)
                } else { am.clearCommunicationDevice(); true }
            } else {
                @Suppress("DEPRECATION")
                am.isSpeakerphoneOn = on
                true
            }
        }.getOrDefault(false)
        if (ok) speaker = on
    }

    /** Hangs up. False when Android won't let Nova Desk do it (then the dispatcher uses the phone). */
    fun end(context: Context): Boolean {
        val ended = CallControl.decline(context)
        if (ended) reset(context)
        return ended
    }

    @Suppress("DEPRECATION")
    private fun speakerOff(am: AudioManager?) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) am?.clearCommunicationDevice() else am?.isSpeakerphoneOn = false
    }

    /** Puts mute and speaker back when the call is over. */
    fun reset(context: Context) {
        val am = audio(context)
        if (muted) runCatching { am?.isMicrophoneMute = false }
        if (speaker) runCatching { speakerOff(am) }
        muted = false; speaker = false
    }
}
