package com.nova.driver

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.WindowCompat
import com.nova.designsystem.theme.NovaTheme
import com.nova.driver.data.ThemeMode
import com.nova.driver.data.ThemePrefs

class MainActivity : ComponentActivity() {
    private var pushEvent by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        enableEdgeToEdge()
        com.nova.driver.push.PushChannels.ensure(this)
        super.onCreate(savedInstanceState)
        ThemePrefs.init(this)
        pushEvent = extractPushEvent(intent)
        setContent {
            val dark = when (ThemePrefs.mode) {
                ThemeMode.Auto -> isSystemInDarkTheme()
                ThemeMode.Light -> false
                ThemeMode.Dark -> true
            }
            // The driver's theme can differ from the phone's, so the system bar icons follow the app
            // theme, not the system setting. Screens with a fixed dark or red background override it
            // while they are open (SystemBarIcons in feature/common).
            SideEffect {
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }
            NovaTheme(darkTheme = dark) {
                NovaDriverApp(
                    pushEvent = pushEvent,
                    onPushEventHandled = { pushEvent = null },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        extractPushEvent(intent)?.let { pushEvent = it }
    }

    private fun extractPushEvent(intent: Intent?): String? =
        intent?.getStringExtra("push_event")?.takeIf { it.isNotBlank() }
            ?: intent?.getStringExtra("event")?.takeIf { it.isNotBlank() }

    // A trip request push isn't shown while the request screen is already in front of the driver.
    override fun onResume() {
        super.onResume()
        com.nova.driver.push.PushChannels.appVisible = true
        com.nova.driver.data.DriverStore.ensureShiftNotice()
    }
    override fun onPause() { com.nova.driver.push.PushChannels.appVisible = false; super.onPause() }
}
