package com.nova.admin.platform

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import androidx.core.content.ContextCompat
import com.nova.admin.data.LatLng
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

fun hasLocationPermission(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

/**
 * Fetches the dispatcher's current GPS/network location using the platform LocationManager
 * (no extra Play Services dependency required). Prefers a recent (< 5 min) cached fix for
 * instant auto-fill, otherwise requests a fresh fix with a short timeout and falls back to
 * the best last-known location.
 */
@SuppressLint("MissingPermission")
suspend fun currentDeviceLocation(context: Context): LatLng? {
    if (!hasLocationPermission(context)) return null
    val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null

    val lastBest = withContext(Dispatchers.IO) { bestLastKnown(lm) }
    val now = System.currentTimeMillis()
    if (lastBest != null && (now - lastBest.time) < 5 * 60_000L) {
        return LatLng(lastBest.latitude, lastBest.longitude)
    }

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        val providers = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) add(LocationManager.FUSED_PROVIDER)
            add(LocationManager.GPS_PROVIDER)
            add(LocationManager.NETWORK_PROVIDER)
        }
        for (provider in providers) {
            val enabled = runCatching { lm.isProviderEnabled(provider) }.getOrDefault(false)
            if (!enabled) continue
            val fresh = withTimeoutOrNull(4_000L) {
                suspendCancellableCoroutine<Location?> { cont ->
                    val signal = CancellationSignal()
                    cont.invokeOnCancellation { signal.cancel() }
                    runCatching {
                        lm.getCurrentLocation(provider, signal, context.mainExecutor) { loc ->
                            if (cont.isActive) cont.resume(loc)
                        }
                    }.onFailure {
                        if (cont.isActive) cont.resume(null)
                    }
                }
            }
            if (fresh != null) return LatLng(fresh.latitude, fresh.longitude)
        }
    }

    return lastBest?.let { LatLng(it.latitude, it.longitude) }
}

@SuppressLint("MissingPermission")
private fun bestLastKnown(lm: LocationManager): Location? {
    val providers = runCatching { lm.getProviders(true) }.getOrNull().orEmpty()
    var best: Location? = null
    for (p in providers) {
        val loc = runCatching { lm.getLastKnownLocation(p) }.getOrNull() ?: continue
        if (best == null || loc.time > best.time || (loc.time == best.time && loc.accuracy < best.accuracy)) {
            best = loc
        }
    }
    return best
}
