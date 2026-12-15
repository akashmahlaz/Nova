package com.nova.admin

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.telecom.TelecomManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.nova.admin.data.Fmt
import com.nova.admin.platform.Notifier
import com.nova.admin.platform.Phone
import com.nova.admin.ui.components.Avatar
import com.nova.admin.ui.icons.NovaIcons
import com.nova.admin.ui.theme.DeskTheme
import com.nova.admin.ui.theme.scheme
import com.nova.admin.ui.theme.type

/**
 * 50 · The caller card over the lock screen. Android shows it through the notification's
 * full-screen intent while the Nova line rings; it never unlocks the phone by itself.
 */
class LockCallActivity : ComponentActivity() {
    companion object {
        const val EXTRA_NAME = "desk_caller_name"
        const val EXTRA_USUAL = "desk_caller_usual"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
        enableEdgeToEdge()
        val phone = intent.getStringExtra(Notifier.EXTRA_PHONE).orEmpty()
        val name = intent.getStringExtra(EXTRA_NAME) ?: "New caller"
        val usual = intent.getStringExtra(EXTRA_USUAL).orEmpty()
        setContent {
            DeskTheme {
                LockCall(name, phone, usual,
                    onAnswer = { answer(phone) },
                    onDecline = { Notifier.clearIncomingCall(this); finish() },
                    onText = { Phone.text(this, phone, "Nova Taxis here. Sorry we missed you, we'll call you straight back."); finish() })
            }
        }
    }

    private fun answer(phone: String) {
        Notifier.clearIncomingCall(this)
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ANSWER_PHONE_CALLS) == PackageManager.PERMISSION_GRANTED) {
            runCatching {
                @Suppress("DEPRECATION")
                getSystemService(TelecomManager::class.java)?.acceptRingingCall()
            }
        }
        // Opening the booking needs the phone unlocked; Android asks for it first.
        startActivity(
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(Notifier.EXTRA_ROUTE, "incoming").putExtra(Notifier.EXTRA_PHONE, phone),
        )
        finish()
    }
}

@Composable
private fun LockCall(name: String, phone: String, usual: String, onAnswer: () -> Unit, onDecline: () -> Unit, onText: () -> Unit) {
    Surface(color = scheme.inverseSurface, contentColor = scheme.inverseOnSurface, modifier = Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 48.dp)) {
                Text("Nova line · ringing", style = type.labelLargeEmphasized)
                Avatar(name, 96, scheme.primary, scheme.onPrimary)
                Text(name, style = type.headlineLargeEmphasized, textAlign = TextAlign.Center)
                Text(Fmt.phone(phone), style = type.titleMedium)
                if (usual.isNotBlank()) Text(usual, style = type.bodyMedium, textAlign = TextAlign.Center)
            }
            Column(verticalArrangement = Arrangement.spacedBy(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                TextButton(onClick = onText, colors = ButtonDefaults.textButtonColors(contentColor = scheme.inverseOnSurface)) { Text("Text back: we'll call you") }
                Row(horizontalArrangement = Arrangement.spacedBy(48.dp)) {
                    LargeFloatingActionButton(onClick = onDecline, containerColor = scheme.error, contentColor = scheme.onError) { Icon(NovaIcons.Endcall, "Not now") }
                    LargeFloatingActionButton(onClick = onAnswer, containerColor = Color(0xFF1E8E3E), contentColor = Color.White) { Icon(NovaIcons.Phone, "Answer and book") }
                }
                Text("Answer opens the booking once the phone is unlocked", style = type.bodySmall)
            }
        }
    }
}
