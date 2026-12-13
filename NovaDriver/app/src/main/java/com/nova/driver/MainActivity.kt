package com.nova.driver

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import com.nova.designsystem.theme.NovaTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        enableEdgeToEdge()
        com.nova.driver.push.PushChannels.ensure(this)
        super.onCreate(savedInstanceState)
        setContent {
            NovaTheme {
                NovaDriverApp()
            }
        }
    }
}
