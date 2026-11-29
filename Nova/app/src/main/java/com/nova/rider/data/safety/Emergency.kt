package com.nova.rider.data.safety

import android.content.Context
import android.telephony.TelephonyManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import java.util.Locale

/**
 * The emergency number where the phone is now: the mobile network's country first (right when
 * travelling), then the SIM's, then the phone's region. 112 works on every GSM phone and is the
 * answer for most of the world, so it is the default.
 */
object Emergency {
    private val numbers = mapOf(
        "NZ" to "111", "AU" to "000",
        "US" to "911", "CA" to "911", "MX" to "911", "PR" to "911", "PH" to "911", "AR" to "911", "CO" to "123", "PE" to "105",
        "GB" to "999", "IE" to "112", "HK" to "999", "MY" to "999", "SG" to "999", "BD" to "999", "AE" to "999", "QA" to "999",
        "SA" to "911", "JP" to "110", "CN" to "110", "TW" to "110", "BR" to "190", "ZA" to "10111", "NG" to "112", "KE" to "999",
        "PK" to "15", "LK" to "119", "TH" to "191", "VN" to "113", "ID" to "112", "IN" to "112",
    )

    fun number(context: Context): String {
        val tm = context.getSystemService(TelephonyManager::class.java)
        val country = listOfNotNull(tm?.networkCountryIso, tm?.simCountryIso, Locale.getDefault().country)
            .map { it.uppercase(Locale.ROOT) }.firstOrNull { it.length == 2 }
        return numbers[country] ?: "112"
    }
}

@Composable
fun rememberEmergencyNumber(): String {
    val context = LocalContext.current
    return remember(context) { Emergency.number(context) }
}
