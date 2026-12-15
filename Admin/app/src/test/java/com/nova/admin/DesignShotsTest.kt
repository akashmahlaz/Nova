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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.nova.admin.navigation.DeskTab
import com.nova.admin.ui.nd.Nd
import com.nova.admin.ui.nd.NdIcons
import java.time.Instant
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit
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

    // Batch 2 ------------------------------------------------------------------------------

    @Test fun onboard1() = shot("Onboard1") { Onboard1Content("app", {}, {}) }
    @Test fun onboard2() = shot("Onboard2") {
        Onboard2Content(SetupPermissions(calls = true, answer = true, alerts = true, record = false), {}, {}, {}, {}, {}, {})
    }
    @Test fun onboard3() = shot("Onboard3") {
        Onboard3Content(
            "Nova Taxis, Aroha speaking", {}, listOf("Wellington", "Hutt Valley", "Porirua", "Kāpiti"), false,
            listOf("Wellington", "Hutt Valley"), {}, "07:00", "15:00", {}, true, {}, {}, {},
        )
    }
    @Test fun onboard4() = shot("Onboard4") { Onboard4Content(2, {}, {}, {}) }

    @Test fun main() = shot("Main") {
        Box(Modifier.fillMaxSize()) {
            DeskHomeContent(
                HomeView(
                    area = "Wellington", date = "Mon 14 Dec", initials = "AR", alerts = 3,
                    hero = HomeHero.Ringing("Mere Tane", "MT", "Regular · usually Home → Hospital", 6),
                    callsToday = 2, lastCall = "0:48", missed = 3, waiting = 2, longest = 3, live = 7, free = 12,
                    needs = listOf(
                        NeedRow("a", NdIcons.close, Nd.redSoft, Nd.redInk, "Rawiri said no", "Kelburn → Airport · 2 min ago", "Re-send", Nd.coralSoft, Nd.coralInk, {}, {}),
                        NeedRow("b", NdIcons.hand, Nd.indigoSoft, Nd.indigoInk, "Rider not at pickup", "Sione waiting 5 min · Kilbirnie", "Sort it", Nd.field, Nd.ink, {}, {}),
                    ),
                    offline = false,
                ),
                HomeActions(),
            )
            NdTabBar(DeskTab.Desk, {}, {}, Modifier.align(Alignment.BottomCenter))
        }
    }

    private val tuesday = Instant.now().minus(1, ChronoUnit.DAYS).toString()

    @Test fun incoming() = shot("Incoming") {
        IncomingKnownContent(
            "Mere Tane", "+64 21 555 0142", "Rider since Mar 2025 · 14 trips · pays cash", 7,
            listOf(UsualTrip("Home", "Wellington Hospital", 8, tuesday, 1700, "NZD"), UsualTrip("Hospital", "Home", 5, tuesday, 1700, "NZD")),
            {}, {}, {}, {},
        )
    }
    @Test fun incomingNew() = shot("IncomingNew") { IncomingNewContent("+6443852290", false, {}, {}, {}) }
    @Test fun lockCall() = shot("LockCall") {
        LockCallContent(
            LockCaller("Mere Tane", "+6421448920", UsualTrip("Home", "Wellington Hospital", 8, tuesday, 1700, "NZD"), 142),
            7, LocalDateTime.of(2026, 12, 15, 12, 18), true, {}, {}, {},
        )
    }
}
