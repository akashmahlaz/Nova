package com.nova.driver.feature.shift

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledIconToggleButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.nova.designsystem.components.CookieAvatar
import com.nova.designsystem.components.NovaOutlinedButton
import com.nova.designsystem.icons.NovaIcons
import com.nova.designsystem.theme.NovaTheme
import com.nova.driver.data.CallManager
import com.nova.driver.data.CallState
import com.nova.driver.data.DriverStore
import com.nova.driver.feature.common.AdaptiveScreen
import com.nova.driver.feature.common.dial
import com.nova.driver.navigation.Call
import com.nova.driver.navigation.Navigator
import kotlinx.coroutines.delay

/**
 * Starts an in-app call with the current trip's rider, asking for the microphone the first time.
 * Returns the click handler for a Call button.
 */
@Composable
fun rememberCallRider(nav: Navigator, onDenied: (String) -> Unit = {}): () -> Unit {
    val context = LocalContext.current
    val start = {
        val ride = DriverStore.state.ride
        if (ride != null) {
            CallManager.start(ride.id, ride.riderName.substringBefore(' ').ifBlank { "Your rider" })
            nav.go(Call)
        }
    }
    val mic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) start() else onDenied("Nova needs the microphone for calls. You can still call their phone.")
    }
    return {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) start()
        else mic.launch(Manifest.permission.RECORD_AUDIO)
    }
}

@Composable
fun CallScreen(nav: Navigator) {
    val c = MaterialTheme.colorScheme
    val context = LocalContext.current
    val state = CallManager.state
    val ride = DriverStore.state.ride
    var micDenied by remember { mutableStateOf(false) }
    val mic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) CallManager.accept() else micDenied = true
    }
    // Back to the trip once the call is over (after its end reason has shown).
    LaunchedEffect(state) { if (state is CallState.Idle) nav.back() }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(state is CallState.Active) { while (CallManager.state is CallState.Active) { now = System.currentTimeMillis(); delay(1_000) } }
    val status = when (state) {
        CallState.Outgoing -> "Calling…"
        CallState.Incoming -> "Nova call from your rider"
        CallState.Connecting -> "Connecting…"
        is CallState.Active -> ((now - state.since) / 1000).let { "%d:%02d".format(it / 60, it % 60) }
        is CallState.Ended -> when (state.reason) {
            "declined" -> "Call declined"
            "missed" -> "No answer"
            "busy" -> "On another call"
            "unavailable" -> "Their app isn't open. Try their phone."
            "failed" -> "Call couldn't connect"
            else -> "Call ended"
        }
        CallState.Idle -> ""
    }
    AdaptiveScreen(
        Modifier.background(c.surfaceContainer).statusBarsPadding().navigationBarsPadding(),
        contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 48.dp, bottom = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        CookieAvatar(ride?.riderInitials ?: "", c.secondaryContainer, c.onSecondaryContainer, size = 120.dp)
        Text(CallManager.peerName.ifBlank { "Your rider" }, style = MaterialTheme.typography.headlineMedium.copy(fontSize = 32.sp, lineHeight = 36.sp), textAlign = TextAlign.Center)
        Text(status, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = if (state is CallState.Active) c.primary else c.onSurfaceVariant, textAlign = TextAlign.Center)
        if (micDenied) Text("Allow the microphone to answer, or call back on their phone.", fontSize = 14.sp, color = c.error, textAlign = TextAlign.Center)
        Spacer(Modifier.weight(1f))
        when (state) {
            CallState.Incoming -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                RoundAction(NovaIcons.Endcall, "Decline", c.error, c.onError) { CallManager.decline() }
                RoundAction(NovaIcons.Phone, "Accept", NovaTheme.colors.cta, NovaTheme.colors.onCta) {
                    if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) CallManager.accept()
                    else mic.launch(Manifest.permission.RECORD_AUDIO)
                }
            }
            CallState.Outgoing, CallState.Connecting, is CallState.Active -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.Bottom) {
                ToggleAction(if (CallManager.muted) NovaIcons.Micoff else NovaIcons.Mic, if (CallManager.muted) "Unmute" else "Mute", CallManager.muted) { CallManager.toggleMute() }
                RoundAction(NovaIcons.Endcall, "End", c.error, c.onError) { CallManager.hangUp() }
                ToggleAction(NovaIcons.Speaker, "Speaker", CallManager.speaker) { CallManager.toggleSpeaker() }
            }
            is CallState.Ended -> if (state.reason in setOf("unavailable", "failed", "missed") && ride?.riderPhone != null) {
                NovaOutlinedButton("Call their phone", onClick = { dial(context, ride.riderPhone) }, leadingIcon = NovaIcons.Phone, modifier = Modifier.fillMaxWidth())
            }
            CallState.Idle -> Unit
        }
    }
}

@Composable
private fun RoundAction(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, bg: androidx.compose.ui.graphics.Color, fg: androidx.compose.ui.graphics.Color, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FilledIconButton(onClick = onClick, shape = CircleShape, colors = IconButtonDefaults.filledIconButtonColors(containerColor = bg, contentColor = fg), modifier = Modifier.size(80.dp)) {
            Icon(icon, label, Modifier.size(34.dp))
        }
        Text(label, fontSize = 14.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun ToggleAction(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, checked: Boolean, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FilledIconToggleButton(
            checked = checked, onCheckedChange = { onClick() },
            colors = IconButtonDefaults.filledIconToggleButtonColors(containerColor = c.surfaceContainerHighest, contentColor = c.onSurface, checkedContainerColor = c.primary, checkedContentColor = c.onPrimary),
            modifier = Modifier.size(64.dp),
        ) { Icon(icon, label, Modifier.size(26.dp)) }
        Text(label, fontSize = 14.sp, fontWeight = FontWeight.Bold)
    }
}
