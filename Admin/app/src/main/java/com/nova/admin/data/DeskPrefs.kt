package com.nova.admin.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * This phone's desk settings (not secret, so plain SharedPreferences). Kept as Compose state
 * so screens update when a setting changes.
 */
object DeskPrefs {
    private lateinit var prefs: SharedPreferences

    var onboarded by mutableStateOf(false); private set
    var callRouting by mutableStateOf("sim"); private set          // app | forward | sim
    var greeting by mutableStateOf(""); private set
    var areaName by mutableStateOf(""); private set
    var shiftStart by mutableStateOf("07:00"); private set
    var shiftEnd by mutableStateOf("15:00"); private set
    var takeCash by mutableStateOf(true); private set
    var biggerText by mutableStateOf(false); private set
    var loudSos by mutableStateOf(true); private set
    var screenCalls by mutableStateOf(true); private set
    var signOutAfterShift by mutableStateOf(false); private set

    // Off until Bhavya decides; see docs/admin-app/android-17.md.
    var recordCalls by mutableStateOf(false); private set
    var totalMobility by mutableStateOf(false); private set
    var appFunctions by mutableStateOf(false); private set
    var voiceAi by mutableStateOf(false); private set

    fun init(context: Context) {
        if (::prefs.isInitialized) return
        prefs = context.applicationContext.getSharedPreferences("desk_prefs", Context.MODE_PRIVATE)
        onboarded = prefs.getBoolean("onboarded", false)
        callRouting = prefs.getString("call_routing", "sim") ?: "sim"
        greeting = prefs.getString("greeting", "") ?: ""
        areaName = prefs.getString("area_name", "") ?: ""
        shiftStart = prefs.getString("shift_start", "07:00") ?: "07:00"
        shiftEnd = prefs.getString("shift_end", "15:00") ?: "15:00"
        takeCash = prefs.getBoolean("take_cash", true)
        biggerText = prefs.getBoolean("bigger_text", false)
        loudSos = prefs.getBoolean("loud_sos", true)
        screenCalls = prefs.getBoolean("screen_calls", true)
        signOutAfterShift = prefs.getBoolean("sign_out_after_shift", false)
        recordCalls = prefs.getBoolean("record_calls", false)
        totalMobility = prefs.getBoolean("total_mobility", false)
        appFunctions = prefs.getBoolean("app_functions", false)
        voiceAi = prefs.getBoolean("voice_ai", false)
    }

    fun saveOnboarded(v: Boolean) { onboarded = v; prefs.edit().putBoolean("onboarded", v).apply() }
    fun saveCallRouting(v: String) { callRouting = v; prefs.edit().putString("call_routing", v).apply() }
    fun saveGreeting(v: String) { greeting = v; prefs.edit().putString("greeting", v).apply() }
    fun saveAreaName(v: String) { areaName = v; prefs.edit().putString("area_name", v).apply() }

    /** The areas this desk covers (none = all areas). Kept in area_name, "|" between names. */
    val areas: List<String> get() = areaName.split('|').map { it.trim() }.filter { it.isNotEmpty() }
    fun saveAreas(v: List<String>) = saveAreaName(v.joinToString("|"))
    fun setShift(start: String, end: String) {
        shiftStart = start; shiftEnd = end
        prefs.edit().putString("shift_start", start).putString("shift_end", end).apply()
    }
    fun saveTakeCash(v: Boolean) { takeCash = v; prefs.edit().putBoolean("take_cash", v).apply() }
    fun saveBiggerText(v: Boolean) { biggerText = v; prefs.edit().putBoolean("bigger_text", v).apply() }
    fun saveLoudSos(v: Boolean) { loudSos = v; prefs.edit().putBoolean("loud_sos", v).apply() }
    fun saveScreenCalls(v: Boolean) { screenCalls = v; prefs.edit().putBoolean("screen_calls", v).apply() }
    fun saveSignOutAfterShift(v: Boolean) { signOutAfterShift = v; prefs.edit().putBoolean("sign_out_after_shift", v).apply() }
    fun saveRecordCalls(v: Boolean) { recordCalls = v; prefs.edit().putBoolean("record_calls", v).apply() }
    fun saveTotalMobility(v: Boolean) { totalMobility = v; prefs.edit().putBoolean("total_mobility", v).apply() }
    fun saveAppFunctions(v: Boolean) { appFunctions = v; prefs.edit().putBoolean("app_functions", v).apply() }
    fun saveVoiceAi(v: Boolean) { voiceAi = v; prefs.edit().putBoolean("voice_ai", v).apply() }

    /** Bookings made while offline, sent when the connection is back. JSON list of [SavedBooking]. */
    fun savedBookings(): List<SavedBooking> = runCatching {
        Api.json.decodeFromString(
            kotlinx.serialization.builtins.ListSerializer(SavedBooking.serializer()),
            prefs.getString("saved_bookings", "[]") ?: "[]",
        )
    }.getOrDefault(emptyList())

    fun putSavedBookings(list: List<SavedBooking>) {
        prefs.edit().putString(
            "saved_bookings",
            Api.json.encodeToString(kotlinx.serialization.builtins.ListSerializer(SavedBooking.serializer()), list),
        ).apply()
    }
}

/** A booking kept on the phone: the draft is resent as a fresh quote + dispatch when online. */
@kotlinx.serialization.Serializable
data class SavedBooking(
    val id: String,
    val savedAt: Long,
    val callerName: String,
    val callerPhone: String,
    val pickup: PlaceDetails,
    val dropoff: PlaceDetails,
    val productId: String,
    val productName: String,
    val note: String? = null,
    val wheelchair: Boolean = false,
)
