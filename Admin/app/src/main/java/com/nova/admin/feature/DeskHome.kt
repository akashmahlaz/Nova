package com.nova.admin.feature

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nova.admin.data.*
import com.nova.admin.navigation.*
import com.nova.admin.platform.Net
import com.nova.admin.platform.Notifier
import com.nova.admin.platform.Ringing
import com.nova.admin.ui.nd.*
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

// 11 Desk home -------------------------------------------------------------------------------

/** What the big coral card at the top of the desk shows. */
sealed interface HomeHero {
    /** The Nova line is ringing. */
    data class Ringing(val name: String, val initials: String, val line: String, val seconds: Long, val pulse: Boolean = true) : HomeHero
    /** A booking is open (on the call, or saved after the call dropped). */
    data class OnCall(val name: String, val initials: String, val line: String, val dropped: Boolean, val filled: Int) : HomeHero
    /** Nothing ringing. */
    data object Idle : HomeHero
}

/** One "Needs you" row. */
class NeedRow(
    val key: String,
    val icon: NdIconData,
    val bg: Color,
    val ink: Color,
    val title: String,
    val supporting: String,
    val action: String,
    val actionBg: Color,
    val actionInk: Color,
    val onClick: () -> Unit,
    val onAction: () -> Unit,
)

/** Everything the desk home draws, so the screen and its preview share one layout. */
class HomeView(
    val area: String,
    val date: String,
    val initials: String,
    val alerts: Int,
    val hero: HomeHero,
    val callsToday: Int,
    val lastCall: String?,
    val missed: Int,
    val waiting: Int,
    val longest: Long?,
    val live: Int,
    val free: Int,
    val needs: List<NeedRow>,
    val offline: Boolean,
    val loading: Boolean = false,
    val error: String? = null,
)

class HomeActions(
    val search: () -> Unit = {},
    val inbox: () -> Unit = {},
    val more: () -> Unit = {},
    val openHero: () -> Unit = {},
    val answer: () -> Unit = {},
    val second: () -> Unit = {},
    val calls: () -> Unit = {},
    val trips: () -> Unit = {},
    val drivers: () -> Unit = {},
    val offline: () -> Unit = {},
    val retry: () -> Unit = {},
)

private val homeDate = DateTimeFormatter.ofPattern("EEE d MMM", Locale.getDefault())

@Composable
fun SwitchboardScreen() {
    val nav = LocalNavigator.current
    val context = LocalContext.current
    val board = rememberLoad(pollMs = 15_000) { loadBoard() }
    LaunchedEffect(Unit) {
        com.nova.admin.platform.AdminLive.events.collectLatest { ev ->
            when (ev) {
                is com.nova.admin.platform.AdminWsEvent.Sos,
                is com.nova.admin.platform.AdminWsEvent.SosSafe,
                is com.nova.admin.platform.AdminWsEvent.SupportTicket,
                is com.nova.admin.platform.AdminWsEvent.SupportMessage,
                is com.nova.admin.platform.AdminWsEvent.SupportStatus -> board.refresh()
            }
        }
    }
    var newCall by remember { mutableStateOf(false) }
    val ringPhone = Ringing.phone
    val ringInfo = Ringing.info
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(ringPhone) { while (ringPhone != null) { now = System.currentTimeMillis(); delay(1000) } }
    val caller = rememberLoad(ringPhone) { ringPhone?.let { ringInfo ?: Api.caller(it) } }
    val ringing = ringPhone != null && Ringing.active(now)

    val b = board.data
    val me = SessionStore.user?.name.orEmpty()
    val hero: HomeHero = when {
        ringing -> callerHero(ringPhone!!, caller.data ?: ringInfo, Ringing.seconds(now))
        CallDraft.active -> {
            val d = CallDraft
            val who = d.callerName.ifBlank { Fmt.phone(d.callerPhone).ifBlank { "Booking in progress" } }
            HomeHero.OnCall(
                who, Fmt.initials(d.callerName.ifBlank { "?" }),
                listOfNotNull(d.pickup?.name, d.dropoff?.name).joinToString(" → ").ifBlank { "Pickup not set yet" },
                d.dropped, d.filled,
            )
        }
        else -> HomeHero.Idle
    }
    val view = if (b == null) emptyHome(me, hero, loading = board.error == null, error = board.error?.friendly()) else homeView(b, me, hero, nav)
    DeskHomeContent(
        view,
        HomeActions(
            search = { nav.go(Search) },
            inbox = { nav.go(Inbox) },
            more = { nav.go(More) },
            openHero = {
                when (hero) {
                    is HomeHero.Ringing -> ringPhone?.let { nav.go(Incoming(it)) }
                    is HomeHero.OnCall -> nav.go(if (hero.dropped) CallDropped else CallSheet)
                    HomeHero.Idle -> nav.go(Calls)
                }
            },
            answer = {
                when (hero) {
                    is HomeHero.Ringing -> ringPhone?.let { p -> answerCall(context, p, caller.data ?: ringInfo, "") { nav.go(it) } }
                    is HomeHero.OnCall -> nav.go(if (hero.dropped) CallDropped else CallSheet)
                    HomeHero.Idle -> newCall = true
                }
            },
            second = {
                when (hero) {
                    is HomeHero.Ringing -> ringPhone?.let { p -> missedCall(context, p, (caller.data ?: ringInfo)?.account?.name) }
                    else -> nav.go(Calls)
                }
            },
            calls = { nav.go(Calls) },
            trips = { nav.go(Trips) },
            drivers = { nav.go(Drivers) },
            offline = { nav.go(Offline) },
            retry = { board.refresh() },
        ),
    )
    if (newCall) NewCallDialog(onDismiss = { newCall = false }) { phone, name ->
        newCall = false
        Notifier.clearIncomingCall(context)
        nav.go(Incoming(phone, name))
    }
}

/** The hero for a ringing call, from what Nova knows about the number. */
internal fun callerHero(phone: String, info: CallerInfo?, seconds: Long): HomeHero.Ringing {
    val name = info?.account?.name?.takeIf { it.isNotBlank() }
    val usual = info?.recentTrips?.firstOrNull()?.let { "usually ${it.pickupName} → ${it.dropoffName}" }
    val line = when {
        info == null || !info.known -> listOf(if (Fmt.isLandline(phone)) "Landline" else "Mobile", "never called before").joinToString(" · ")
        else -> listOfNotNull(if (info.tripsCount >= 3) "Regular" else "Rider", usual ?: "${info.tripsCount} trips").joinToString(" · ")
    }
    return HomeHero.Ringing(name ?: Fmt.phone(phone), name?.let { Fmt.initials(it) } ?: "?", line, seconds)
}

private fun areaLine(): String = "Nova Taxis"

private fun emptyHome(me: String, hero: HomeHero, loading: Boolean, error: String? = null) = HomeView(
    areaLine(), LocalDate.now().format(homeDate), Fmt.initials(me), 0, hero,
    0, null, 0, 0, null, 0, 0, emptyList(), !Net.online, loading, error,
)

private fun homeView(b: DeskBoard, me: String, hero: HomeHero, nav: Navigator): HomeView {
    val waiting = b.rides.filter { it.needsDriver() }
    val live = b.rides.filter { it.isLive() }
    val failed = b.rides.filter { it.failed() && Fmt.minutesSince(it.createdAt) < 60 }
    val missed = b.calls.unansweredMissed()
    val today = b.calls.filter { isToday(it.startedAt) }
    val needs = buildList {
        b.sos.forEach { s ->
            add(NeedRow(
                "sos" + s.id, NdIcons.warning, Nd.red, Nd.white,
                "${if (s.role == "driver") "Driver" else "Rider"} SOS: ${s.userName.ifBlank { "unknown" }}",
                "Pressed ${Fmt.ago(s.createdAt)}", "Help", Nd.red, Nd.white,
                { nav.go(Sos(s.id)) }, { nav.go(Sos(s.id)) },
            ))
        }
        failed.forEach { r ->
            add(NeedRow(
                "f" + r.id, NdIcons.close, Nd.redSoft, Nd.redInk,
                "No driver took ${Fmt.firstName(r.riderName ?: "the rider")}'s trip",
                "${r.pickupName} → ${r.dropoffName} · ${Fmt.ago(r.createdAt)}", "Re-send", Nd.coralSoft, Nd.coralInk,
                { nav.go(TripDetail(r.id)) }, { nav.go(Reassign(r.id)) },
            ))
        }
        waiting.filter { Fmt.minutesSince(it.createdAt) >= 2 }.forEach { r ->
            add(NeedRow(
                "w" + r.id, NdIcons.timer, Nd.coralSoft, Nd.coralInk,
                "${Fmt.firstName(r.riderName ?: "A rider")} is waiting for a driver",
                "${r.pickupName} · ${Fmt.minutesSince(r.createdAt)} min", "Assign", Nd.field, Nd.ink,
                { nav.go(TripDetail(r.id)) }, { nav.go(Reassign(r.id)) },
            ))
        }
        if (b.pendingDrivers > 0) add(NeedRow(
            "drivers", NdIcons.people, Nd.indigoSoft, Nd.indigoInk,
            "${b.pendingDrivers} new driver${if (b.pendingDrivers == 1) "" else "s"} to check",
            "Licence, endorsement and car papers", "Check", Nd.field, Nd.ink,
            { nav.go(Approvals) }, { nav.go(Approvals) },
        ))
        if (b.openTickets > 0) add(NeedRow(
            "tickets", NdIcons.message, Nd.indigoSoft, Nd.indigoInk,
            "${b.openTickets} open complaint${if (b.openTickets == 1) "" else "s"}",
            "Riders and drivers waiting for an answer", "Answer", Nd.field, Nd.ink,
            { nav.go(Feedback) }, { nav.go(Feedback) },
        ))
    }
    return HomeView(
        areaLine(), LocalDate.now().format(homeDate), Fmt.initials(me),
        b.sos.size + failed.size + waiting.size, hero,
        today.size, today.maxByOrNull { it.startedAt }?.let { Fmt.ago(it.startedAt) }, missed.size,
        waiting.size, waiting.maxOfOrNull { Fmt.minutesSince(it.createdAt) }, live.size, b.freeDrivers,
        needs, !Net.online,
    )
}

@Composable
fun DeskHomeContent(v: HomeView, a: HomeActions) {
    NdPage(top = 44.dp, gap = 12.dp, bottomSpace = 120.dp) {
        HomeHeader(v, a)
        if (v.offline) NdGroup {
            NdGroupRow(
                0, 1, "No internet on this phone", "Bookings are saved and sent when you're back", minHeight = 64.dp, bg = Nd.redSoft,
                leading = { NdSquareIcon(NdIcons.wifiOff, Nd.red, Nd.white) }, onClick = a.offline,
            )
        }
        HeroCard(v.hero, a)
        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            HomeTile(
                "${v.callsToday}", "calls today", v.lastCall?.let { "last $it" } ?: "none yet",
                Nd.indigoSoft, Nd.indigoInk, RoundedCornerShape(22.dp, 8.dp, 8.dp, 22.dp), a.calls,
            )
            HomeTile(
                "${v.missed}", "missed, need", "a call back",
                Nd.redSoft, Nd.redInk, RoundedCornerShape(8.dp, 22.dp, 22.dp, 8.dp), a.calls,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NdStat("${v.waiting}", "Waiting for a driver", Nd.coralSoft, Nd.coralInk, 1.2f, v.longest?.let { "Longest $it min" }, a.trips)
            NdStat("${v.live}", "Live trips", Nd.card, Nd.ink, onClick = a.trips)
            NdStat("${v.free}", "Drivers free", Nd.voltSoft, Nd.voltSoftInk, onClick = a.drivers)
        }
        Row(Modifier.padding(start = 4.dp, end = 4.dp, top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            T("Needs you", nd(18, 1000, Nd.ink, 24))
            if (v.needs.isNotEmpty()) NdCount(v.needs.size)
        }
        NdGroup {
            if (v.error != null) NdGroupRow(
                0, 1, "Couldn't load the desk", v.error, minHeight = 64.dp, bg = Nd.redSoft,
                leading = { NdSquareIcon(NdIcons.warning, Nd.red, Nd.white) },
                trailing = { NdPill("Try again", Nd.white, Nd.redInk, a.retry) },
            ) else if (v.needs.isEmpty()) NdGroupRow(
                0, 1, if (v.loading) "Checking the desk…" else "All calm", if (v.loading) null else "Nothing needs you right now.", minHeight = 64.dp,
                leading = { NdSquareIcon(NdIcons.check, Nd.greenSoft, Nd.greenInk) },
            )
            v.needs.forEachIndexed { i, n ->
                NdGroupRow(
                    i, v.needs.size, n.title, n.supporting, minHeight = 64.dp,
                    leading = { NdSquareIcon(n.icon, n.bg, n.ink) },
                    trailing = { NdPill(n.action, n.actionBg, n.actionInk, n.onAction) },
                    onClick = n.onClick,
                )
            }
        }
    }
}

@Composable
private fun HomeHeader(v: HomeView, a: HomeActions) {
    Row(Modifier.heightIn(min = 56.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            T("Nova Desk", nd(22, 1000, Nd.ink, 26, -0.4))
            T("${v.area} · ${v.date}", nd(13, 600, Nd.inkSoft, 18), ellipsis = true)
        }
        NdRoundButton(NdIcons.search, "Search everything", Nd.field, Nd.ink, 48.dp, 48.dp, 999.dp, 22.dp, onClick = a.search)
        Box {
            NdRoundButton(
                NdIcons.bell, if (v.alerts > 0) "Alerts, ${v.alerts} new" else "Alerts", Nd.field, Nd.ink, 48.dp, 48.dp, 999.dp, 22.dp, onClick = a.inbox,
            )
            if (v.alerts > 0) NdBadgeDot(Nd.field, Modifier.align(Alignment.TopEnd).offset((-9).dp, 8.dp))
        }
        BlobText(
            NdShapes.gem, 48.dp, Nd.coralSoft, Nd.coralInk, v.initials,
            Modifier.clickable(role = Role.Button, onClick = a.more).semantics { contentDescription = "Your account and more" },
        )
    }
}

@Composable
private fun RowScope.HomeTile(figure: String, top: String, bottom: String, bg: Color, ink: Color, shape: RoundedCornerShape, onClick: () -> Unit) {
    Row(
        Modifier.weight(1f).height(60.dp).clip(shape).background(bg).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        T(figure, nd(26, 1000, ink, wide = true))
        Column {
            T(top, nd(13, 800, ink, 16), ellipsis = true)
            T(bottom, nd(13, 800, ink, 16), ellipsis = true)
        }
    }
}

@Composable
private fun HeroCard(h: HomeHero, a: HomeActions) {
    val shape = RoundedCornerShape(36.dp)
    val (label, name, line) = when (h) {
        is HomeHero.Ringing -> Triple("Ringing · ${Fmt.clock(h.seconds)}", h.name, h.line)
        is HomeHero.OnCall -> Triple(if (h.dropped) "Call dropped · draft saved" else "On a call · ${h.filled} of 4 done", h.name, h.line)
        HomeHero.Idle -> Triple("Nova line", "No calls ringing", "Calls show here with the caller's trips")
    }
    Box(
        Modifier.fillMaxWidth().height(170.dp).clip(shape).background(Nd.coral)
            .clickable(role = Role.Button, onClick = a.openHero),
    ) {
        BackBlob(NdShapes.cookie, 260.dp, Nd.white, Alignment.TopEnd, 70.dp, (-70).dp, .14f)
        Row(
            Modifier.padding(start = 18.dp, top = 18.dp, end = 18.dp).fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(60.dp)) {
                if (h is HomeHero.Ringing && h.pulse) {
                    Box(Modifier.fillMaxSize().ndPulse().clip(CircleShape).background(Nd.white))
                    Box(Modifier.fillMaxSize().ndPulse(second = true).clip(CircleShape).background(Nd.white))
                }
                when (h) {
                    is HomeHero.Ringing -> BlobText(NdShapes.puffy, 60.dp, Nd.indigoSoft, Nd.indigoInk, h.initials)
                    is HomeHero.OnCall -> BlobText(NdShapes.puffy, 60.dp, Nd.indigoSoft, Nd.indigoInk, h.initials)
                    HomeHero.Idle -> BlobIcon(NdShapes.puffy, 60.dp, Nd.indigoSoft, NdIcons.deskPhone, 28.dp, Nd.indigoInk)
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                T(label.uppercase(), nd(12, 900, Nd.white, tracking = .8), Modifier.alpha(.9f), ellipsis = true)
                T(name, nd(26, 1000, Nd.white, 30), ellipsis = true)
                T(line, nd(14, 600, Nd.white), ellipsis = true)
            }
        }
        Row(
            Modifier.align(Alignment.BottomStart).padding(start = 18.dp, end = 18.dp, bottom = 16.dp).fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val (main, mainIcon) = when (h) {
                is HomeHero.Ringing -> "Answer" to NdIcons.phone
                is HomeHero.OnCall -> (if (h.dropped) "Finish booking" else "Back to booking") to NdIcons.headset
                HomeHero.Idle -> "Start a booking" to NdIcons.plus
            }
            val (second, secondIcon) = when (h) {
                is HomeHero.Ringing -> "Missed it" to NdIcons.close
                else -> "Calls" to NdIcons.history
            }
            NdPill(main, Nd.white, Nd.coral, a.answer, Modifier.weight(1f), height = 52.dp, fontSize = 16, weight = 1000, icon = mainIcon, iconStroke = 2.4f)
            NdPill(second, Nd.white.copy(alpha = .18f), Nd.white, a.second, height = 52.dp, fontSize = 14, weight = 800, radius = 18.dp, icon = secondIcon, iconSize = 18.dp)
        }
    }
}

// The floating tab bar -------------------------------------------------------------------------

private fun DeskTab.ndIcon(): NdIconData = when (this) {
    DeskTab.Desk -> NdIcons.headset
    DeskTab.Trips -> NdIcons.board
    DeskTab.Drivers -> NdIcons.car
    DeskTab.Riders -> NdIcons.people
}

/** The canvas' dark floating tab bar with the coral "new trip" button beside it. */
@Composable
fun NdTabBar(selected: DeskTab, onTab: (DeskTab) -> Unit, onNew: () -> Unit, modifier: Modifier = Modifier, bottom: Dp = ndBottomInset()) {
    Box(modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = bottom)) {
        val pill = RoundedCornerShape(999.dp)
        Row(
            Modifier.align(Alignment.BottomStart).height(68.dp).ndShadow(pill, 10.dp, 30.dp, .14f).clip(pill).background(Nd.dark)
                .padding(horizontal = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DeskTab.entries.forEach { t ->
                if (t == selected) Row(
                    Modifier.height(56.dp).clip(pill).background(Nd.volt).clickable(role = Role.Tab) { onTab(t) }.padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    NdIcon(t.ndIcon(), 22.dp, Nd.voltInk)
                    T(t.label, nd(14, 900, Nd.voltInk))
                } else Box(
                    Modifier.size(50.dp, 56.dp).clip(pill).clickable(role = Role.Tab, onClickLabel = t.label) { onTab(t) }
                        .semantics { contentDescription = t.label },
                    contentAlignment = Alignment.Center,
                ) { NdIcon(t.ndIcon(), 22.dp, Nd.chipSoft) }
            }
        }
        val fab = RoundedCornerShape(22.dp)
        Box(
            Modifier.align(Alignment.BottomEnd).size(68.dp).ndShadow(fab, 10.dp, 30.dp, .14f).clip(fab).background(Nd.coral)
                .clickable(role = Role.Button, onClickLabel = "New trip", onClick = onNew).semantics { contentDescription = "New trip" },
            contentAlignment = Alignment.Center,
        ) { NdIcon(NdIcons.plus, 30.dp, Nd.white, 2.6f) }
    }
}
