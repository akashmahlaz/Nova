package com.nova.admin

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import com.nova.admin.data.CallDraft
import com.nova.admin.data.DeskPrefs
import com.nova.admin.data.SessionStore
import com.nova.admin.feature.*
import com.nova.admin.navigation.*
import com.nova.admin.platform.DeskWatcher
import com.nova.admin.platform.Net
import com.nova.admin.platform.Notifier
import com.nova.admin.ui.components.LocalSnack
import com.nova.admin.ui.components.WidthClass
import com.nova.admin.ui.components.currentWidthClass
import com.nova.admin.ui.icons.NovaIcons
import com.nova.admin.ui.theme.DeskTheme
import com.nova.admin.ui.theme.type
import java.time.LocalTime
import kotlinx.coroutines.delay

/** Where a notification, a shared text or the bubble asked the app to go. */
object PendingRoute {
    var route by mutableStateOf<Route?>(null)

    fun from(intent: Intent?): Route? {
        intent ?: return null
        if (intent.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            val text = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim().orEmpty()
            if (text.isNotEmpty()) return AssistantBooking(text.take(500))
        }
        val id = intent.getStringExtra(Notifier.EXTRA_ID)
        val phone = intent.getStringExtra(Notifier.EXTRA_PHONE)
        // A tapped push from the server (app was closed): its data arrives as extras.
        when (intent.getStringExtra("event")) {
            "sos" -> return Sos(intent.getStringExtra("incident_id"))
            "no_drivers" -> return intent.getStringExtra("ride_id")?.let { TripLive(it) }
            "driver_submitted" -> return intent.getStringExtra("driver_id")?.takeIf { it.isNotBlank() }?.let { DriverProfile(it) } ?: Approvals
            "support_ticket" -> return Inbox
            "lost_item" -> return LostProperty
        }
        return when (intent.getStringExtra(Notifier.EXTRA_ROUTE)) {
            "incoming" -> phone?.let { Incoming(it) }
            "trip" -> id?.let { TripLive(it) }
            "sos" -> Sos(id)
            "driver" -> id?.takeIf { it.isNotBlank() }?.let { DriverProfile(it) } ?: Approvals
            "calls" -> Calls
            "approvals" -> Approvals
            "feedback" -> Feedback
            "inbox" -> Inbox
            "lost_property" -> LostProperty
            "draft" -> if (CallDraft.active) CallSheet else Desk
            else -> null
        }
    }
}

/** Tab screens rebuilt on the canvas: they leave room for the floating bar themselves. */
private val rebuiltTabs = setOf<Route>(Desk, Trips, Later, Calls, Drivers, Riders, More)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        SessionStore.init(applicationContext)
        DeskPrefs.init(applicationContext)
        Net.init(applicationContext)
        Notifier.createChannels(applicationContext)
        if (savedInstanceState == null) PendingRoute.route = PendingRoute.from(intent)
        setContent {
            val density = LocalDensity.current
            val scaled = if (DeskPrefs.biggerText) Density(density.density, density.fontScale * 1.15f) else density
            CompositionLocalProvider(LocalDensity provides scaled) {
                DeskTheme { DeskApp() }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        PendingRoute.from(intent)?.let { PendingRoute.route = it }
    }
}

@Composable
private fun ensureLocalNetworkAccess(): Boolean {
    if (!BuildConfig.DEBUG) return true
    val context = androidx.compose.ui.platform.LocalContext.current
    var granted by remember {
        mutableStateOf(
            androidx.core.content.ContextCompat.checkSelfPermission(context, "android.permission.ACCESS_LOCAL_NETWORK") ==
                android.content.pm.PackageManager.PERMISSION_GRANTED,
        )
    }
    val launcher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
    ) { granted = it }
    LaunchedEffect(Unit) {
        if (!granted) launcher.launch("android.permission.ACCESS_LOCAL_NETWORK")
    }
    return granted
}

@Composable
private fun EnsureNotificationPermission(signedIn: Boolean) {
    if (!signedIn || android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU) return
    val context = androidx.compose.ui.platform.LocalContext.current
    val launcher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
    ) {}
    LaunchedEffect(signedIn) {
        if (androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            launcher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}

@Composable
fun DeskApp() {
    val backStack = rememberNavBackStack(Splash)
    val nav = remember(backStack) { Navigator(backStack) }
    val snack = remember { SnackbarHostState() }
    val context = androidx.compose.ui.platform.LocalContext.current
    val signedIn = SessionStore.session != null
    val localNetReady = ensureLocalNetworkAccess()
    EnsureNotificationPermission(signedIn)

    // Signed out anywhere (expired refresh, sign-out, shift end): back to Welcome.
    LaunchedEffect(signedIn, localNetReady) {
        if (signedIn) {
            DeskWatcher.start(context.applicationContext)
            if (localNetReady) com.nova.admin.platform.DeskPush.registerCurrentToken()
        } else {
            DeskWatcher.stop()
            val c = nav.current
            if (c != null && c !is Splash) nav.reset(Welcome)
        }
    }
    // Deep links from notifications, the bubble and shared text, once signed in and set up.
    val pending = PendingRoute.route
    LaunchedEffect(pending, signedIn, DeskPrefs.onboarded) {
        val r = pending ?: return@LaunchedEffect
        if (!signedIn || !DeskPrefs.onboarded) return@LaunchedEffect
        if (nav.current is Splash) nav.reset(Desk)
        if (r == Desk) nav.reset(Desk) else nav.go(r)
        PendingRoute.route = null
    }
    // "Sign out when my shift ends": checked once a minute, only when the end time is crossed.
    LaunchedEffect(signedIn) {
        if (!signedIn) return@LaunchedEffect
        var last = LocalTime.now()
        while (true) {
            delay(60_000)
            val now = LocalTime.now()
            val end = runCatching { LocalTime.parse(DeskPrefs.shiftEnd) }.getOrNull()
            if (DeskPrefs.signOutAfterShift && end != null && last.isBefore(end) && !now.isBefore(end)) { signOutAndLeave(nav); break }
            last = now
        }
    }

    val current = nav.current
    val tab = current?.tab()
    val width = currentWidthClass()
    CompositionLocalProvider(LocalNavigator provides nav, LocalSnack provides snack) {
        Scaffold(
            snackbarHost = { SnackbarHost(snack) },
            contentWindowInsets = WindowInsets(0),
        ) { padding ->
            Row(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)) {
                if (tab != null && width != WidthClass.Compact) {
                    NavigationRail(header = { NewTripFab(nav, expanded = width == WidthClass.Expanded) }, modifier = Modifier.fillMaxHeight()) {
                        Spacer(Modifier.height(8.dp))
                        DeskTab.entries.forEach { t ->
                            NavigationRailItem(selected = tab == t, onClick = { nav.tab(t) }, icon = { Icon(t.icon(), null) }, label = { Text(t.label) })
                        }
                    }
                }
                val floating = tab != null && width == WidthClass.Compact
                Box(Modifier.weight(1f)) {
                    // Screens not yet rebuilt on the canvas keep clear of the floating bar.
                    val clear = if (floating && current !in rebuiltTabs) Modifier.padding(bottom = 96.dp).navigationBarsPadding() else Modifier
                    DeskNav(backStack, nav, Modifier.fillMaxSize().then(clear))
                    if (floating) NdTabBar(
                        tab!!, onTab = { nav.tab(it) },
                        onNew = { if (CallDraft.active) nav.go(CallSheet) else { CallDraft.reset(); CallDraft.callStartedAt = System.currentTimeMillis(); nav.go(CallSheet) } },
                        modifier = Modifier.align(Alignment.BottomCenter),
                    )
                }
            }
        }
    }
}

private fun DeskTab.icon() = when (this) {
    DeskTab.Desk -> NovaIcons.Phone
    DeskTab.Trips -> NovaIcons.Route
    DeskTab.Drivers -> NovaIcons.Car
    DeskTab.Riders -> NovaIcons.People
}

@Composable
private fun NewTripFab(nav: Navigator, expanded: Boolean) {
    ExtendedFloatingActionButton(
        onClick = { if (CallDraft.active) nav.go(CallSheet) else { CallDraft.reset(); CallDraft.callStartedAt = System.currentTimeMillis(); nav.go(CallSheet) } },
        expanded = expanded,
        icon = { Icon(NovaIcons.Plus, null) },
        text = { Text(if (CallDraft.active) "Back to booking" else "New trip") },
    )
}

@Composable
private fun DeskNav(backStack: androidx.navigation3.runtime.NavBackStack<androidx.navigation3.runtime.NavKey>, nav: Navigator, modifier: Modifier) {
    val spatial = MaterialTheme.motionScheme.defaultSpatialSpec<IntOffset>()
    val effects = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    NavDisplay(
        backStack = backStack,
        onBack = { nav.back() },
        modifier = modifier,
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
            entry<Splash> { SplashScreen() }
            // Sign in and set up
            entry<Welcome> { WelcomeScreen() }
            entry<Intro2> { Intro2Screen() }
            entry<Intro3> { Intro3Screen() }
            entry<SignIn> { SignInScreen() }
            entry<Invite> { InviteScreen() }
            entry<Verify> { key -> VerifyScreen(key) }
            entry<Onboard1> { Onboard1Screen() }
            entry<Onboard2> { Onboard2Screen() }
            entry<Onboard3> { Onboard3Screen() }
            entry<Onboard4> { Onboard4Screen() }
            // Desk and booking
            entry<Desk> { SwitchboardScreen() }
            entry<Incoming> { key -> IncomingScreen(key) }
            entry<Pickup> { key -> PickupScreen(key) }
            entry<CallSheet> { CallSheetScreen() }
            entry<Dispatch> { DispatchScreen() }
            entry<Confirm> { key -> ConfirmScreen(key) }
            entry<NoDrivers> { NoDriversScreen() }
            entry<Calls> { CallsScreen() }
            entry<Inbox> { InboxScreen() }
            entry<Search> { SearchScreen() }
            entry<Offline> { OfflineScreen() }
            entry<CallDropped> { CallDroppedScreen() }
            entry<AssistantBooking> { key -> AssistantBookingScreen(key) }
            // Trips
            entry<Trips> { TripsScreen() }
            entry<Later> { LaterScreen() }
            entry<TripLive> { key -> TripLiveScreen(key) }
            entry<TripDetail> { key -> TripDetailScreen(key) }
            entry<CancelTrip> { key -> CancelTripScreen(key) }
            entry<Reassign> { key -> ReassignScreen(key) }
            entry<Problem> { key -> ProblemScreen(key) }
            // People
            entry<Drivers> { DriversScreen() }
            entry<DriverProfile> { key -> DriverProfileScreen(key) }
            entry<Approvals> { ApprovalsScreen() }
            entry<Riders> { RidersScreen() }
            entry<RiderProfile> { key -> RiderProfileScreen(key) }
            entry<AddRider> { AddRiderScreen() }
            // Office
            entry<More> { MoreScreen() }
            entry<Reports> { ReportsScreen() }
            entry<Money> { MoneyScreen() }
            entry<Team> { TeamScreen() }
            entry<Sos> { key -> SosScreen(key) }
            entry<Voice> { VoiceScreen() }
            entry<Accounts> { AccountsScreen() }
            entry<Activity> { ActivityScreen() }
            entry<LostProperty> { LostPropertyScreen() }
            entry<Feedback> { FeedbackScreen() }
            entry<FeedbackThread> { key -> FeedbackThreadScreen(key) }
            entry<Broadcast> { BroadcastScreen() }
            entry<Queues> { QueuesScreen() }
            entry<Settings> { SettingsScreen() }
            entry<LiveUpdates> { LiveUpdatesScreen() }
        },
    )
}

@Composable
private fun SplashScreen() {
    val nav = LocalNavigator.current
    LaunchedEffect(Unit) {
        nav.reset(
            when {
                SessionStore.session == null -> Welcome
                !DeskPrefs.onboarded -> Onboard1
                else -> Desk
            },
        )
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            LoadingIndicator()
            Text("Nova Desk", style = type.titleLargeEmphasized)
        }
    }
}
