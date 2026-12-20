package com.nova.rider

import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.nova.rider.data.auth.AuthStore
import com.nova.rider.data.push.PushRegistrar
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import com.nova.rider.feature.account.*
import com.nova.rider.feature.auth.*
import com.nova.rider.feature.booking.*
import com.nova.rider.feature.edge.*
import com.nova.rider.feature.onboarding.*
import com.nova.rider.feature.support.*
import com.nova.rider.feature.trip.*
import com.nova.rider.navigation.*

private const val LOCAL_NETWORK_PERMISSION = "android.permission.ACCESS_LOCAL_NETWORK"

/**
 * Debug builds reach the dev API on the Mac's LAN address. On targetSdk 37 Android blocks that
 * traffic until the user grants ACCESS_LOCAL_NETWORK, so ask once at launch. Release builds skip this.
 */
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

/** Android 13+: ask for notification permission once the rider is signed in (never on Splash). */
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

/**
 * Root of the rider app: one Navigation 3 back stack (saved across process death because every
 * [Route] is @Serializable) and one entry per screen.
 */
@Composable
fun NovaRiderApp(
    trackToken: String? = null,
    onTrackTokenHandled: () -> Unit = {},
    pushEvent: String? = null,
    onPushEventHandled: () -> Unit = {},
) {
    val context = LocalContext.current
    remember(context) {
        AuthStore.init(context)
        // After AuthStore: the saved-places cache is only read for a signed-in rider.
        com.nova.rider.data.profile.ProfileStore.init(context)
    }
    val localNetReady = ensureLocalNetworkAccess()
    EnsureNotificationPermission(signedIn = AuthStore.session != null)
    // Public settings (support line, legal pages) once per launch; ops changes don't ship a release.
    LaunchedEffect(localNetReady) { if (localNetReady) com.nova.rider.data.AppConfigStore.loadIfNeeded() }
    // Register the FCM token once both a session and local network permission are ready.
    LaunchedEffect(AuthStore.session, localNetReady) {
        if (localNetReady) PushRegistrar.registerCurrentToken()
    }
    // Keep the live WebSocket open whenever signed in so ride updates, support replies, and
    // payment/fare alerts arrive in real time.
    val signedInSocket = AuthStore.session != null && localNetReady
    LaunchedEffect(signedInSocket) {
        if (signedInSocket) com.nova.rider.data.trip.LiveRide.follow()
    }
    val liveRide = AuthStore.session != null && com.nova.rider.data.trip.TripStore.ride?.isActive == true
    LaunchedEffect(liveRide) {
        if (!liveRide) com.nova.rider.data.safety.TripAudio.stop()
    }
    val backStack = rememberNavBackStack(Splash)
    val nav = remember(backStack) { Navigator(backStack) }
    // In-app calls: the driver's call rings full screen over whatever screen is open.
    remember(context) { com.nova.rider.data.calls.RideCall.init(context) }
    LaunchedEffect(com.nova.rider.data.calls.RideCall.phase) {
        if (com.nova.rider.data.calls.RideCall.phase == com.nova.rider.data.calls.RideCall.Phase.Incoming && backStack.lastOrNull() != com.nova.rider.navigation.Call) {
            nav.go(com.nova.rider.navigation.Call)
        }
    }
    // ---- edge states that take over the screen, from real signals ----
    remember(context) { com.nova.rider.data.Connectivity.init(context) }
    val signedIn = AuthStore.session != null
    val entryRoutes = setOf<Any>(Splash, Onboarding1, Onboarding2, Onboarding3, Welcome, SignUpPhone, Login)
    fun inApp() = signedIn && backStack.lastOrNull()?.let { it !in entryRoutes && it !is Otp } == true
    // No internet outside a trip: Offline, which closes itself when the connection is back.
    // During a trip the trip screens stay up (the socket reconnects on its own).
    LaunchedEffect(com.nova.rider.data.Connectivity.online) {
        if (!com.nova.rider.data.Connectivity.online && inApp() && com.nova.rider.data.trip.TripStore.ride?.isActive != true &&
            backStack.lastOrNull() != com.nova.rider.navigation.Offline
        ) nav.go(com.nova.rider.navigation.Offline)
    }
    // A declined card after a trip: look on sign-in and a few seconds after each trip ends
    // (settlement runs in the background), then show Payment failed once per unpaid trip.
    val payments = com.nova.rider.data.payments.Payments
    LaunchedEffect(signedIn) { if (signedIn) { payments.refreshIfNeeded(); payments.refreshDue() } }
    val currentRide = com.nova.rider.data.trip.TripStore.ride
    var lastEndedRideId by remember { mutableStateOf<String?>(null) }
    if (currentRide != null && (currentRide.status == "completed" || currentRide.status == "cancelled")) {
        lastEndedRideId = currentRide.id
    }
    LaunchedEffect(signedIn, lastEndedRideId) {
        if (signedIn && lastEndedRideId != null) { kotlinx.coroutines.delay(8_000); payments.refreshDue() }
    }
    LaunchedEffect(payments.due.firstOrNull()?.rideId) {
        if (payments.due.isNotEmpty() && inApp() && backStack.lastOrNull() != com.nova.rider.navigation.PaymentFailed) nav.go(com.nova.rider.navigation.PaymentFailed)
    }
    LaunchedEffect(com.nova.rider.data.trip.TripStore.bookError) {
        if (com.nova.rider.data.trip.TripStore.bookError == "payment_due") {
            payments.refreshDue()
            if (backStack.lastOrNull() != com.nova.rider.navigation.PaymentFailed) nav.go(com.nova.rider.navigation.PaymentFailed)
        }
    }
    // Pickup outside every service area: say so properly instead of a line of error text.
    LaunchedEffect(com.nova.rider.data.trip.TripStore.quoteError) {
        if (com.nova.rider.data.trip.TripStore.quoteError == "outside_service_area" && backStack.lastOrNull() == RideOptions) nav.go(com.nova.rider.navigation.NoService)
    }
    LaunchedEffect(trackToken) {
        if (!trackToken.isNullOrBlank()) {
            nav.go(TrackRide(trackToken))
            onTrackTokenHandled()
        }
    }
    LaunchedEffect(pushEvent, signedIn) {
        val event = pushEvent ?: return@LaunchedEffect
        if (!signedIn) return@LaunchedEffect
        when (event) {
            "chat_message" -> if (com.nova.rider.data.trip.TripStore.ride?.isActive == true && backStack.lastOrNull() != Chat) nav.go(Chat)
            "payment_failed" -> {
                payments.refreshDue()
                if (backStack.lastOrNull() != PaymentFailed) nav.go(PaymentFailed)
            }
            "incoming_call", "missed_call" -> {
                if (com.nova.rider.data.trip.TripStore.ride?.isActive == true && backStack.lastOrNull() != Chat) nav.go(Chat)
            }
            "support_reply" -> if (backStack.lastOrNull() != SupportChat) nav.go(SupportChat)
            else -> if (backStack.lastOrNull() != Notifications) nav.go(Notifications)
        }
        onPushEventHandled()
    }
    val spatial = MaterialTheme.motionScheme.defaultSpatialSpec<androidx.compose.ui.unit.IntOffset>()
    val effects = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    NavDisplay(
        backStack = backStack,
        onBack = { nav.back() },
        // Landscape: keep every screen's buttons and text clear of a side notch or punch-hole.
        modifier = Modifier.windowInsetsPadding(
            androidx.compose.foundation.layout.WindowInsets.displayCutout.only(androidx.compose.foundation.layout.WindowInsetsSides.Horizontal),
        ),
        entryDecorators = listOf(
            rememberSaveableStateHolderNavEntryDecorator(),
            rememberViewModelStoreNavEntryDecorator(),
        ),
        // Shared-axis style: forward slides in from the end, back slides from the start.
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
            entry<Onboarding1> { Onboarding1Screen(nav) }
            entry<Onboarding2> { Onboarding2Screen(nav) }
            entry<Onboarding3> { Onboarding3Screen(nav) }
            entry<Welcome> { WelcomeScreen(nav) }
            entry<SignUpPhone> { SignUpPhoneScreen(nav) }
            entry<Login> { LoginScreen(nav) }
            entry<Otp> { key -> OtpScreen(nav, key) }
            entry<LocationPermission> { LocationPermissionScreen(nav) }
            entry<ProfileSetup> { ProfileSetupScreen(nav) }
            entry<Home> { HomeScreen(nav) }
            entry<Search> { SearchScreen(nav) }
            entry<com.nova.rider.navigation.ChooseRider> { key -> com.nova.rider.feature.booking.ChooseRiderScreen(nav, key.then) }
            entry<RideOptions> { RideOptionsScreen(nav) }
            entry<Schedule> { ScheduleScreen(nav) }
            entry<FindingDriver> { FindingDriverScreen(nav) }
            entry<DriverEnRoute> { DriverEnRouteScreen(nav) }
            entry<Chat> { ChatScreen(nav) }
            entry<Call> { CallScreen(nav) }
            entry<ShareTrip> { ShareTripScreen(nav) }
            entry<CancelRide> { CancelRideScreen(nav) }
            entry<OnTrip> { OnTripScreen(nav) }
            entry<TripComplete> { TripCompleteScreen(nav) }
            entry<Activity> { ActivityScreen(nav) }
            entry<Receipt> { ReceiptScreen(nav, it.rideId) }
            entry<Wallet> { WalletScreen(nav) }
            entry<AddCard> { AddCardScreen(nav) }
            entry<Account> { AccountScreen(nav) }
            entry<EditProfile> { EditProfileScreen(nav) }
            entry<SetUpPlace> { key -> SavedPlacesScreen(nav, setupKind = key.kind) }
            entry<SavedPlaces> { SavedPlacesScreen(nav) }
            entry<Notifications> { NotificationsScreen(nav) }
            entry<Offers> { OffersScreen(nav) }
            entry<Settings> { SettingsScreen(nav) }
            entry<PrivacyPolicy> { PrivacyPolicyScreen(nav) }
            entry<TermsOfService> { TermsOfServiceScreen(nav) }
            entry<DataExport> { DataExportScreen(nav) }
            entry<Safety> { SafetyScreen(nav) }
            entry<Help> { HelpScreen(nav) }
            entry<HelpTopic> { key -> HelpTopicScreen(nav, key.topic) }
            entry<SupportChat> { SupportChatScreen(nav) }
            entry<SupportTopicChat> { key -> SupportChatScreen(nav, initialTopic = key.topic) }
            entry<LostItem> { LostItemScreen(nav) }
            entry<NoDrivers> { NoDriversScreen(nav) }
            entry<Surge> { SurgeScreen(nav) }
            entry<DriverCancelled> { DriverCancelledScreen(nav) }
            entry<PaymentFailed> { PaymentFailedScreen(nav) }
            entry<Offline> { OfflineScreen(nav) }
            entry<LocationDenied> { LocationDeniedScreen(nav) }
            entry<NoService> { NoServiceScreen(nav) }
            entry<EmptyActivity> { ActivityScreen(nav, empty = true) }
            entry<SosActive> { SosActiveScreen(nav) }
            entry<TrackRide> { key -> TrackRideScreen(nav, key.token) }
        },
    )
}
