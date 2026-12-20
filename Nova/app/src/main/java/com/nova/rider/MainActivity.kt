package com.nova.rider

import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.WindowCompat
import com.nova.designsystem.theme.NovaTheme
import com.nova.rider.data.settings.SettingsStore

class MainActivity : ComponentActivity() {
    private var trackToken by mutableStateOf<String?>(null)
    private var pushEvent by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        enableEdgeToEdge()
        com.nova.rider.push.PushChannels.ensure(this)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }
        super.onCreate(savedInstanceState)
        SettingsStore.init(this)
        trackToken = extractTrackToken(intent)
        pushEvent = extractPushEvent(intent)
        setContent {
            val dark = SettingsStore.darkTheme
            SideEffect {
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }
            NovaTheme(darkTheme = dark) {
                val activeRide = com.nova.rider.data.trip.TripStore.ride
                androidx.compose.runtime.LaunchedEffect(
                    activeRide?.id,
                    activeRide?.status,
                    activeRide?.driver?.firstName,
                    activeRide?.tripPin,
                ) {
                    com.nova.rider.push.TripLiveNotifier.sync(applicationContext, activeRide)
                }
                NovaRiderApp(
                    trackToken = trackToken,
                    onTrackTokenHandled = { trackToken = null },
                    pushEvent = pushEvent,
                    onPushEventHandled = { pushEvent = null },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        com.nova.rider.push.PushChannels.appVisible = true
    }

    override fun onPause() {
        com.nova.rider.push.PushChannels.appVisible = false
        super.onPause()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        extractTrackToken(intent)?.let { trackToken = it }
        extractPushEvent(intent)?.let { pushEvent = it }
    }

    private fun extractPushEvent(intent: Intent?): String? =
        intent?.getStringExtra("push_event")?.takeIf { it.isNotBlank() }
            ?: intent?.getStringExtra("event")?.takeIf { it.isNotBlank() }

    private fun extractTrackToken(intent: Intent?): String? {
        if (intent?.action != Intent.ACTION_VIEW) return null
        val uri = intent.data ?: return null
        val segments = uri.pathSegments
        if (segments.size >= 2 && segments[0] == "track") {
            return segments[1].takeIf { it.isNotBlank() }
        }
        return null
    }
}
