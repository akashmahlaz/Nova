package com.nova.rider.data.trip

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.location.LocationManager
import android.net.Uri
import android.provider.Settings

/**
 * Where the rider stands on location, in the order an app has to fix it:
 * permission (ask, or Settings once Android stops showing the prompt), then the phone's
 * Location switch (the one-tap system dialog), then a fix.
 */
object LocationAccess {
    val PERMISSIONS = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)

    enum class Permission { Granted, CanAsk, Blocked }

    private fun prefs(context: Context) = context.getSharedPreferences("nova_location", Context.MODE_PRIVATE)

    /** Call right before launching the system prompt. */
    fun markAsked(context: Context) = prefs(context).edit().putBoolean("asked", true).apply()

    /**
     * Blocked = asked before and Android no longer shows the prompt ("Don't ask again", or denied
     * twice). Before the first ask the rationale flag is also false, so "asked" tells them apart.
     */
    fun permission(context: Context): Permission {
        if (TripStore.hasLocationPermission(context)) return Permission.Granted
        val activity = context.findActivity() ?: return Permission.CanAsk
        val asked = prefs(context).getBoolean("asked", false)
        val rationale = PERMISSIONS.any { activity.shouldShowRequestPermissionRationale(it) }
        return if (asked && !rationale) Permission.Blocked else Permission.CanAsk
    }

    /** The phone's Location switch (any provider on). */
    fun servicesOn(context: Context): Boolean {
        val lm = context.getSystemService(LocationManager::class.java) ?: return false
        return lm.isLocationEnabled
    }

    /** Nova's page in system Settings, where a blocked permission can be allowed. */
    fun openAppSettings(context: Context) {
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    private tailrec fun Context.findActivity(): Activity? = when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }
}
