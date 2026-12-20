package com.nova.admin.platform

import android.content.Context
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

/** Picking up and turning down phone calls is handled by the device Phone app (no restricted call permissions). */
object CallControl {
    fun canAnswer(context: Context): Boolean = false
    fun pickUp(context: Context): Boolean = false
    fun decline(context: Context): Boolean = false
}
