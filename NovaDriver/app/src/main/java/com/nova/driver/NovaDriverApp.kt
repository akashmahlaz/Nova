package com.nova.driver

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import android.content.pm.PackageManager
import android.os.Build
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.nova.driver.data.DriverStore
import com.nova.driver.data.auth.AuthStore
import androidx.compose.ui.unit.IntOffset
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import com.nova.driver.feature.account.*
import com.nova.driver.feature.edge.*
import com.nova.driver.feature.onboard.*
import com.nova.driver.feature.shift.*
import com.nova.driver.navigation.*

private const val LOCAL_NETWORK_PERMISSION = "android.permission.ACCESS_LOCAL_NETWORK"

/** Debug builds reach the dev API on the Mac's LAN address; targetSdk 37 needs this runtime grant. */
@Composable
private fun ensureLocalNetworkAccess(): Boolean {
    if (!BuildConfig.DEBUG) return true
    val context = LocalContext.current
    var granted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, LOCAL_NETWORK_PERMISSION) == PackageManager.PERMISSION_GRANTED)
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    LaunchedEffect(Unit) {
        if (!granted) launcher.launch(LOCAL_NETWORK_PERMISSION)
    }
    return granted
}

private const val NOTIFICATION_PERMISSION = "android.permission.POST_NOTIFICATIONS"

/** Android 13+: ask for notification permission once the driver is signed in (never on Splash). */
@Composable
private fun EnsureNotificationPermission(signedIn: Boolean) {
    if (!signedIn || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(signedIn) {
        if (ContextCompat.checkSelfPermission(context, NOTIFICATION_PERMISSION) != PackageManager.PERMISSION_GRANTED) {
            launcher.launch(NOTIFICATION_PERMISSION)
        }
    }
}

/** Root of the driver app: one Navigation 3 back stack and one entry per screen. */
@Composable
fun NovaDriverApp(
    pushEvent: String? = null,
    onPushEventHandled: () -> Unit = {},
) {
    val context = LocalContext.current
    remember(context) {
        AuthStore.init(context)
        DriverStore.init(context)
    }
    val localNetReady = ensureLocalNetworkAccess()
    EnsureNotificationPermission(signedIn = AuthStore.session != null)
    // Public settings (support line, legal pages) once per launch; ops changes don't ship a release.
    LaunchedEffect(localNetReady) { if (localNetReady) com.nova.driver.data.AppConfigStore.loadIfNeeded() }
    // Register the FCM token once both a session and local network permission are ready.
    LaunchedEffect(AuthStore.session, localNetReady) {
        if (localNetReady) com.nova.driver.data.push.PushRegistrar.registerCurrentToken()
    }
    val backStack = rememberNavBackStack(Splash)
    val nav = remember(backStack) { Navigator(backStack) }
    // The rider cancelled the trip in progress: tell the driver wherever they are.
    LaunchedEffect(DriverStore.cancelledRider) {
        if (DriverStore.cancelledRider != null) nav.reset(RiderCancelled)
    }
    // The rider is calling: full-screen ring over whatever screen is open.
    LaunchedEffect(com.nova.driver.data.CallManager.state) {
        if (com.nova.driver.data.CallManager.state is com.nova.driver.data.CallState.Incoming && backStack.lastOrNull() != Call) nav.go(Call)
    }
    // Connection lost during an active trip: show ConnectionLostScreen (which closes itself when online again).
    var hasNetwork by remember { mutableStateOf(true) }
    DisposableEffect(context) {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val check = {
            val caps = cm?.activeNetwork?.let { cm.getNetworkCapabilities(it) }
            hasNetwork = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
        }
        check()
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = check()
            override fun onLost(network: Network) = check()
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) = check()
        }
        cm?.registerDefaultNetworkCallback(cb)
        onDispose { cm?.unregisterNetworkCallback(cb) }
    }
    LaunchedEffect(hasNetwork, DriverStore.state.ride?.id) {
        if (!hasNetwork && DriverStore.state.ride != null && backStack.lastOrNull() != ConnectionLost) {
            nav.go(ConnectionLost)
        }
    }
    // Signed out (refresh token revoked or expired): back to the start.
    LaunchedEffect(AuthStore.session == null) {
        if (AuthStore.session == null && backStack.lastOrNull() !in setOf(Splash, Welcome, SignUp, Login, Otp, Help)) nav.reset(Welcome)
    }
    // Any incoming trip offer opens Request immediately from any signed-in screen (never racing Splash).
    LaunchedEffect(DriverStore.state.offer?.offerId, backStack.lastOrNull()) {
        val top = backStack.lastOrNull()
        if (DriverStore.state.offer != null && DriverStore.state.ride == null &&
            top != null &&
            top !in setOf(Splash, Welcome, SignUp, Login, Otp, Vehicle, Documents, Bank, Pending, Request, Call) &&
            top !is Scan
        ) {
            nav.go(Request)
        }
    }
    LaunchedEffect(pushEvent, AuthStore.session != null, backStack.lastOrNull() == Splash) {
        val event = pushEvent ?: return@LaunchedEffect
        if (AuthStore.session == null) return@LaunchedEffect
        // Wait for Splash to finish routing so it never wipes the destination pushed from a notification tap.
        if (backStack.lastOrNull() == Splash) return@LaunchedEffect
        when (event) {
            "offer" -> {
                runCatching { DriverStore.refreshState() }
                if (DriverStore.state.offer != null && backStack.lastOrNull() != Request) nav.go(Request)
            }
            "chat_message", "incoming_call", "missed_call" -> {
                if (DriverStore.state.ride != null && backStack.lastOrNull() != Chat) nav.go(Chat)
            }
            "document_rejected" -> if (backStack.lastOrNull() != DocExpired) nav.go(DocExpired)
            else -> if (backStack.lastOrNull() != Inbox) nav.go(Inbox)
        }
        onPushEventHandled()
    }
    val spatial = MaterialTheme.motionScheme.defaultSpatialSpec<IntOffset>()
    val effects = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    NavDisplay(
        backStack = backStack,
        onBack = { nav.back() },
        entryDecorators = listOf(
            rememberSaveableStateHolderNavEntryDecorator(),
            rememberViewModelStoreNavEntryDecorator(),
        ),
        transitionSpec = {
            ContentTransform(
                slideInHorizontally(spatial) { it / 4 } + fadeIn(effects),
                slideOutHorizontally(spatial) { -it / 4 } + fadeOut(tween(90)),
            )
        },
        popTransitionSpec = {
            (slideInHorizontally(spatial) { -it / 4 } + fadeIn(effects)) togetherWith
                (slideOutHorizontally(spatial) { it / 4 } + fadeOut(tween(90)))
        },
        predictivePopTransitionSpec = {
            (slideInHorizontally(spatial) { -it / 4 } + fadeIn(effects)) togetherWith
                (slideOutHorizontally(spatial) { it / 4 } + fadeOut(tween(90)))
        },
        entryProvider = entryProvider {
            entry<Splash> { SplashScreen(nav) }
            entry<Welcome> { WelcomeScreen(nav) }
            entry<SignUp> { SignUpScreen(nav) }
            entry<Login> { LoginScreen(nav) }
            entry<Otp> { OtpScreen(nav) }
            entry<Vehicle> { VehicleScreen(nav) }
            entry<Documents> { DocumentsScreen(nav) }
            entry<Scan> { ScanScreen(nav, it) }
            entry<Bank> { BankScreen(nav) }
            entry<Pending> { PendingScreen(nav) }
            entry<SafetyTraining> { SafetyTrainingScreen(nav) }
            entry<Home> { HomeScreen(nav) }
            entry<Online> { OnlineScreen(nav) }
            entry<Request> { RequestScreen(nav) }
            entry<ToPickup> { ToPickupScreen(nav) }
            entry<Chat> { ChatScreen(nav) }
            entry<CancelTrip> { CancelTripScreen(nav) }
            entry<Arrived> { ArrivedScreen(nav) }
            entry<OnTrip> { OnTripScreen(nav) }
            entry<Complete> { CompleteScreen(nav) }
            entry<Call> { CallScreen(nav) }
            entry<Earnings> { EarningsScreen(nav) }
            entry<Trips> { TripsScreen(nav) }
            entry<Quests> { QuestsScreen(nav) }
            entry<Payouts> { PayoutsScreen(nav) }
            entry<Inbox> { InboxScreen(nav) }
            entry<Profile> { ProfileScreen(nav) }
            entry<Prefs> { PrefsScreen(nav) }
            entry<Settings> { SettingsScreen(nav) }
            entry<PrivacyPolicy> { PrivacyPolicyScreen(nav) }
            entry<TermsOfService> { TermsOfServiceScreen(nav) }
            entry<DataExport> { DataExportScreen(nav) }
            entry<Help> { HelpScreen(nav) }
            entry<Support> { DriverSupportScreen(nav) }
            entry<NoShow> { NoShowScreen(nav) }
            entry<RiderCancelled> { RiderCancelledScreen(nav) }
            entry<ConnectionLost> { ConnectionLostScreen(nav) }
            entry<DocExpired> { DocExpiredScreen(nav) }
            entry<SosActive> { SosActiveScreen(nav) }
        },
    )
}
