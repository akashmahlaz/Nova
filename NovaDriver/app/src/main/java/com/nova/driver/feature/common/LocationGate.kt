package com.nova.driver.feature.common

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.google.android.gms.common.api.ResolvableApiException
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.LocationSettingsRequest
import com.google.android.gms.location.Priority
import com.nova.designsystem.components.NovaButton
import com.nova.designsystem.icons.NovaIcons
import com.nova.driver.data.DriverStore
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

/** Where the driver's location access stands, from best to worst. */
enum class LocationAccess { Ready, LocationOff, NeedsPermission, Rationale, Blocked }

/**
 * Location permission and the phone's Location switch, handled the way the rider app does it:
 *  * asks for precise location as soon as the screen opens (Android shows its own dialog);
 *  * after a "no", explains why and asks again (Android's rationale flow);
 *  * after "don't ask again", only Settings can grant it, so it offers a button to open them;
 *  * with Location switched off, opens Play services' one-tap "Turn on location" dialog;
 *  * re-checks whenever the app comes back to the foreground, and fetches a fix once it is ready.
 */
class LocationGate internal constructor(
    val access: LocationAccess,
    private val onFix: () -> Unit,
    private val requestPermission: () -> Unit,
    private val turnOn: () -> Unit,
    private val openSettings: () -> Unit,
) {
    val ready get() = access == LocationAccess.Ready

    /** Runs the next step toward [LocationAccess.Ready] (permission, rationale, settings, or the switch). */
    fun fix() = when (access) {
        LocationAccess.Ready -> onFix()
        LocationAccess.LocationOff -> turnOn()
        LocationAccess.NeedsPermission, LocationAccess.Rationale -> requestPermission()
        LocationAccess.Blocked -> openSettings()
    }
}

@Composable
fun rememberLocationGate(askOnStart: Boolean = true): LocationGate {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tick by remember { mutableIntStateOf(0) }
    var asked by remember { mutableStateOf(false) }
    var deniedOnce by remember { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        asked = true
        if (result.values.none { it }) deniedOnce = true
        tick++
    }
    val turnOnLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { tick++ }
    // Coming back from Settings or the notification shade: look again.
    LifecycleResumeEffect(Unit) { tick++; onPauseOrDispose { } }

    val granted = remember(tick) { hasLocationPermission(context) }
    val on = remember(tick) { isLocationOn(context) }
    val activity = context.findActivity()
    val rationale = activity?.shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_FINE_LOCATION) == true
    val access = when {
        !granted && rationale -> LocationAccess.Rationale
        // Denied and Android no longer shows its dialog: "don't ask again" (or denied twice).
        !granted && deniedOnce && !rationale -> LocationAccess.Blocked
        !granted -> LocationAccess.NeedsPermission
        !on -> LocationAccess.LocationOff
        else -> LocationAccess.Ready
    }
    val request = { permission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)) }
    val turnOn: () -> Unit = {
        scope.launch {
            val resolution = locationSettingsResolution(context)
            if (resolution != null) turnOnLauncher.launch(resolution)
            else runCatching { context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }
        }
    }
    val openSettings = {
        runCatching { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))) }
        Unit
    }
    LaunchedEffect(Unit) { if (askOnStart && !granted && !asked) request() }
    // Ready: last known position at once, then a fresh fix, so the map centres on the driver.
    LaunchedEffect(access == LocationAccess.Ready) { if (access == LocationAccess.Ready) DriverStore.locate() }
    // Permission just granted but Location is off: offer the switch straight away (rider app does the same).
    LaunchedEffect(granted) { if (askOnStart && granted && !on) turnOn() }
    return LocationGate(access, onFix = { scope.launch { DriverStore.locate() } }, requestPermission = request, turnOn = turnOn, openSettings = openSettings)
}

/** Card that says what's missing and fixes it in one tap. Nothing when location is ready. */
@Composable
fun LocationBanner(gate: LocationGate, modifier: Modifier = Modifier) {
    if (gate.ready) return
    val c = MaterialTheme.colorScheme
    val (title, body, action) = when (gate.access) {
        LocationAccess.LocationOff -> Triple("Location is off", "Turn on your phone's location to go online and get trips.", "Turn on location")
        LocationAccess.Blocked -> Triple("Location access is blocked", "Nova needs your location to send you nearby trips and guide you to riders. Allow it in Settings › Permissions › Location.", "Open settings")
        LocationAccess.Rationale -> Triple("Nova needs your location", "Riders see where you are, trips are matched to your position, and you get directions to the pickup.", "Allow location")
        else -> Triple("Allow location", "Nova uses your location to match trips near you and guide you to riders.", "Allow location")
    }
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.errorContainer).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(NovaIcons.LocationOff, null, tint = c.onErrorContainer)
            Text(title, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, color = c.onErrorContainer)
        }
        Text(body, fontSize = 14.sp, lineHeight = 20.sp, color = c.onErrorContainer)
        NovaButton(action, onClick = gate::fix, height = 52.dp)
    }
}

/**
 * Before the first time going online: Uber-style "Allow all the time" so location keeps reaching
 * dispatch when the driver switches to Maps or a call. Android 11+ only grants it from the
 * permission's settings page, which the system request opens. Asked once; going online works
 * either way. [onDone] continues to going online.
 */
@Composable
fun BackgroundLocationPrompt(show: Boolean, onDone: () -> Unit) {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { onDone() }
    if (!show) return
    AlertDialog(
        onDismissRequest = { markBackgroundAsked(context); onDone() },
        icon = { Icon(NovaIcons.Pin, null) },
        title = { Text("Keep trips coming while you use other apps") },
        text = {
            Text("Choose \"Allow all the time\" so riders and dispatch keep seeing your position when you switch to Google Maps, Waze or a call. Nova only uses it while you're online or on a trip.")
        },
        confirmButton = {
            TextButton(onClick = {
                markBackgroundAsked(context)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) launcher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION) else onDone()
            }) { Text("Continue") }
        },
        dismissButton = { TextButton(onClick = { markBackgroundAsked(context); onDone() }) { Text("Not now") } },
    )
}

/** True when the background prompt should show before going online. */
fun needsBackgroundPrompt(context: Context): Boolean =
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_BACKGROUND_LOCATION) != PackageManager.PERMISSION_GRANTED &&
        !context.getSharedPreferences("nova_driver_prefs", Context.MODE_PRIVATE).getBoolean("bg_location_asked", false)

private fun markBackgroundAsked(context: Context) =
    context.getSharedPreferences("nova_driver_prefs", Context.MODE_PRIVATE).edit().putBoolean("bg_location_asked", true).apply()

fun hasLocationPermission(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

fun isLocationOn(context: Context): Boolean =
    context.getSystemService(LocationManager::class.java)?.let { LocationManagerCompat.isLocationEnabled(it) } ?: false

/** Play services' one-tap "Turn on location" dialog, or null when location is already on. */
suspend fun locationSettingsResolution(context: Context): IntentSenderRequest? {
    val request = LocationSettingsRequest.Builder()
        .addLocationRequest(LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 5_000).build())
        .setAlwaysShow(true)
        .build()
    return try {
        LocationServices.getSettingsClient(context).checkLocationSettings(request).await()
        null
    } catch (e: ResolvableApiException) {
        IntentSenderRequest.Builder(e.resolution).build()
    } catch (e: Exception) {
        null
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
