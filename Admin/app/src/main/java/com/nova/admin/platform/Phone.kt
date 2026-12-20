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

    /** Emergency services for the device's country (SIM -> network -> locale, GSM 112 fallback). */
    fun emergencyNumber(context: Context): String {
        val tm = context.getSystemService(android.telephony.TelephonyManager::class.java)
        val region = listOfNotNull(tm?.simCountryIso, tm?.networkCountryIso, java.util.Locale.getDefault().country)
            .map { it.uppercase() }
            .firstOrNull { it.length == 2 }
        return when (region) {
            "NZ" -> "111"
            "AU" -> "000"
            "GB", "IE" -> "999"
            "US", "CA" -> "911"
            "IN" -> "112"
            else -> "112"
        }
    }

    /** Opens the dialer with the local emergency services number filled in. */
    fun emergency(context: Context) = dial(context, emergencyNumber(context))

    private fun start(context: Context, intent: Intent) {
        try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: ActivityNotFoundException) {
        }
    }
}
