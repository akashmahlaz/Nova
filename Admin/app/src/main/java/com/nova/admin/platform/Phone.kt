package com.nova.admin.platform

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * Calls and texts go through the phone's own dialer and messages app (ACTION_DIAL / ACTION_SENDTO),
 * so Nova Desk needs no CALL_PHONE or SMS permission and the dispatcher always sees the number
 * before anything is sent.
 */
object Phone {
    fun dial(context: Context, number: String?) {
        if (number.isNullOrBlank()) return
        start(context, Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", number, null)))
    }

    fun text(context: Context, number: String?, body: String = "") {
        if (number.isNullOrBlank()) return
        start(context, Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", number, null)).putExtra("sms_body", body))
    }

    /** Emergency services in New Zealand. Opens the dialer with 111 filled in. */
    fun emergency(context: Context) = dial(context, "111")

    private fun start(context: Context, intent: Intent) {
        try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: ActivityNotFoundException) {
        }
    }
}
