package com.nova.admin

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziComposeOptions
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.RoborazziTaskType
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.size
import com.nova.admin.data.DeskPrefs
import com.nova.admin.feature.*
import com.nova.admin.navigation.LocalNavigator
import com.nova.admin.navigation.Navigator
import com.nova.admin.navigation.Verify
import com.nova.admin.navigation.Welcome
import com.nova.admin.ui.components.LocalSnack
import com.nova.admin.ui.nd.LocalNdPreview
import com.nova.admin.ui.theme.DeskTheme
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Renders each screen at the canvas' 390 x 844 phone size (2x) with the canvas' sample data,
 * for the side-by-side check against the design (.github/workflows/admin-screens.yml).
 * Run: ./gradlew :app:testDebugUnitTest --tests 'com.nova.admin.DesignShotsTest' (pictures in app/build/shots)
 */
@OptIn(ExperimentalRoborazziApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "xhdpi")
class DesignShotsTest {

    @Before fun setUp() {
        DeskPrefs.init(ApplicationProvider.getApplicationContext())
    }

    private fun shot(name: String, content: @Composable () -> Unit) = captureRoboImage(
        filePath = "build/shots/$name.png",
        roborazziOptions = RoborazziOptions(taskType = RoborazziTaskType.Record),
        roborazziComposeOptions = RoborazziComposeOptions { size(widthDp = 390, heightDp = 844) },
    ) {
        DeskTheme {
            CompositionLocalProvider(
                LocalNdPreview provides true,
                LocalNavigator provides Navigator(NavBackStack<NavKey>(Welcome)),
                LocalSnack provides SnackbarHostState(),
            ) { content() }
        }
    }

    @Test fun appIcon() = captureRoboImage(
        filePath = "build/shots/AppIcon.png",
        roborazziOptions = RoborazziOptions(taskType = RoborazziTaskType.Record),
        roborazziComposeOptions = RoborazziComposeOptions { size(widthDp = 108, heightDp = 108) },
    ) {
        androidx.compose.foundation.Image(
            androidx.compose.ui.res.painterResource(R.drawable.ic_launcher_foreground), null,
            androidx.compose.ui.Modifier.size(108.dp).clip(CircleShape).background(Color(0xFFA33B12)),
        )
    }

    @Test fun welcome() = shot("Welcome") { WelcomeScreen() }
    @Test fun intro2() = shot("Intro2") { Intro2Screen() }
    @Test fun intro3() = shot("Intro3") { Intro3Screen() }
    @Test fun signIn() {
        SignInDraft.email = "aroha@novataxis.co.nz"
        shot("SignIn") { SignInScreen() }
    }
    @Test fun invite() {
        SignInDraft.email = "aroha@novataxis.co.nz"
        shot("Invite") { InviteScreen() }
    }
    @Test fun verify() {
        DeskPrefs.saveSignOutAfterShift(true)
        shot("Verify") { VerifyScreen(Verify("email", "aroha@novataxis.co.nz"), startCode = "4812", startWait = 24) }
    }
}
