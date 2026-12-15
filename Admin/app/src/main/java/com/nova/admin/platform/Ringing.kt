package com.nova.admin.platform

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.telecom.TelecomManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import com.nova.admin.data.CallerInfo

/**
 * The call ringing on the Nova line right now, if any. The call screening service sets it when
 * a call comes in and the notification clears it, so the Desk home can show "ringing" without
 * polling. A ring older than a minute is treated as over even if nothing cleared it.
 */
object Ringing {
    var phone by mutableStateOf<String?>(null); private set
    var info by mutableStateOf<CallerInfo?>(null); private set
    var since by mutableLongStateOf(0L); private set

    fun start(phone: String, info: CallerInfo?, at: Long = System.currentTimeMillis()) {
        this.phone = phone; this.info = info; since = at
    }

    fun clear() { phone = null; info = null; since = 0L }

    fun active(now: Long = System.currentTimeMillis()): Boolean = phone != null && now - since < 60_000

    fun seconds(now: Long = System.currentTimeMillis()): Long = ((now - since) / 1000).coerceAtLeast(0)
}

/** Picking up and turning down the ringing call from inside Nova Desk. */
object CallControl {
    fun canAnswer(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ANSWER_PHONE_CALLS) == PackageManager.PERMISSION_GRANTED

    /** Answers the ringing call. Without the permission the dispatcher answers on the phone itself. */
    fun pickUp(context: Context): Boolean {
        if (!canAnswer(context)) return false
        return runCatching {
            @Suppress("DEPRECATION")
            context.getSystemService(TelecomManager::class.java)?.acceptRingingCall()
            true
        }.getOrDefault(false)
    }

    /** Rejects the ringing call (Android 9 and up, with the answer-calls permission). */
    fun decline(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P || !canAnswer(context)) return false
        return runCatching {
            @Suppress("DEPRECATION")
            context.getSystemService(TelecomManager::class.java)?.endCall() == true
        }.getOrDefault(false)
    }
}
