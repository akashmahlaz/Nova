package com.nova.driver.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

/** Small on-device choices: maps app, request chime, chat read-aloud and voice guidance. */
object NavPrefs {
    private const val FILE = "nova_driver_prefs"
    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun app(context: Context): String = prefs(context).getString("nav_app", "google") ?: "google"
    fun setApp(context: Context, value: String) = prefs(context).edit().putString("nav_app", value).apply()
    fun chime(context: Context): Boolean = prefs(context).getBoolean("chime", true)
    fun setChime(context: Context, value: Boolean) = prefs(context).edit().putBoolean("chime", value).apply()
    /** Chat: read the rider's new messages aloud while driving. */
    fun readAloud(context: Context): Boolean = prefs(context).getBoolean("read_aloud", true)
    fun setReadAloud(context: Context, value: Boolean) = prefs(context).edit().putBoolean("read_aloud", value).apply()
    /** Spoken turn-by-turn instructions on the pickup and trip maps. */
    fun voice(context: Context): Boolean = prefs(context).getBoolean("voice_guidance", true)
    fun setVoice(context: Context, value: Boolean) = prefs(context).edit().putBoolean("voice_guidance", value).apply()
}

/** Light / dark choice from Settings › Theme. Observable, so the whole app re-themes on change. */
enum class ThemeMode { Auto, Light, Dark }

object ThemePrefs {
    private const val KEY = "theme_mode"
    var mode by androidx.compose.runtime.mutableStateOf(ThemeMode.Auto)
        private set

    fun init(context: Context) {
        val saved = context.applicationContext.getSharedPreferences("nova_driver_prefs", Context.MODE_PRIVATE).getString(KEY, null)
        mode = ThemeMode.entries.firstOrNull { it.name == saved } ?: ThemeMode.Auto
    }

    fun set(context: Context, value: ThemeMode) {
        mode = value
        context.applicationContext.getSharedPreferences("nova_driver_prefs", Context.MODE_PRIVATE).edit().putString(KEY, value.name).apply()
    }
}
