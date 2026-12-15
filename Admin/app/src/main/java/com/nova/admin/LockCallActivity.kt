package com.nova.admin

import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.nova.admin.feature.LockCallContent
import com.nova.admin.feature.declineCall
import com.nova.admin.feature.headsetConnected
import com.nova.admin.feature.lockCaller
import com.nova.admin.platform.CallControl
import com.nova.admin.platform.Notifier
import com.nova.admin.platform.Phone
import com.nova.admin.platform.Ringing
import com.nova.admin.ui.theme.DeskTheme
import java.time.LocalDateTime
import kotlinx.coroutines.delay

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
        val info = Ringing.info?.takeIf { Ringing.phone == phone }
        val since = if (Ringing.phone == phone && Ringing.since > 0) Ringing.since else System.currentTimeMillis()
        setContent {
            DeskTheme {
                var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
                var headset by remember { mutableStateOf(headsetConnected(this)) }
                LaunchedEffect(Unit) {
                    while (true) {
                        delay(1000); now = System.currentTimeMillis(); headset = headsetConnected(this@LockCallActivity)
                        // The call ended or was answered elsewhere: nothing left to show.
                        if (Ringing.phone != phone && now - since > 2000) finish()
                    }
                }
                LockCallContent(
                    lockCaller(phone, name, info),
                    seconds = (now - since) / 1000,
                    now = LocalDateTime.now(),
                    headset = headset,
                    onAnswer = { answer(phone) },
                    onDecline = { declineCall(this, phone, info?.account?.name ?: name.takeIf { it != "New caller" }); finish() },
                    onText = { body -> Phone.text(this, phone, body); finish() },
                )
            }
        }
    }

    private fun answer(phone: String) {
        Notifier.clearIncomingCall(this)
        CallControl.pickUp(this)
        // Opening the booking needs the phone unlocked; Android asks for it first.
        startActivity(
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(Notifier.EXTRA_ROUTE, "incoming").putExtra(Notifier.EXTRA_PHONE, phone),
        )
        finish()
    }
}
