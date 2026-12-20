@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.nova.admin.feature

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.nova.admin.data.*
import com.nova.admin.navigation.*
import com.nova.admin.platform.AdminLive
import com.nova.admin.platform.Phone
import com.nova.admin.ui.AdminTripMap
import com.nova.admin.ui.components.WidthClass
import com.nova.admin.ui.components.currentWidthClass
import com.nova.admin.ui.components.rememberRunner
import com.nova.admin.ui.nd.*
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

/** A rider waiting at the pickup for this long counts as a problem. */
private const val WAIT_PROBLEM_MIN = 3L

internal fun AdminRide.waitingAtPickup(): Boolean = status == "arriving" && arrivedAt != null && Fmt.minutesSince(arrivedAt) >= WAIT_PROBLEM_MIN
internal fun AdminRide.needsYou(): Boolean = failed() || (needsDriver() && Fmt.minutesSince(createdAt) >= 2) || waitingAtPickup()

private val deviceLocale = Locale.getDefault()
private val hm = DateTimeFormatter.ofPattern("h:mm", deviceLocale)
private val longDay = DateTimeFormatter.ofPattern("EEEE d MMM", deviceLocale)
private val shortDay = DateTimeFormatter.ofPattern("EEE d MMM", deviceLocale)

/** "10:41": the canvas' list times, with no AM / PM. */
internal fun shortTime(iso: String?): String = Fmt.instant(iso)?.atZone(ZoneId.systemDefault())?.format(hm) ?: ""

private fun productName(p: String) = p.replaceFirstChar { it.uppercase() }.ifBlank { "Ride" }
private fun payWord(m: String) = when (m) { "card" -> "card"; "account", "invoice" -> "account"; else -> "cash" }

// ---------------------------------------------------------------------------------------------
// Shared pieces of the trip screens

/** The tab pages' header: 30 / 34 / 1000 title, 13 / 18 line, then round buttons. */
@Composable
internal fun NdBigHeader(title: String, sub: String, actions: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            T(title, nd(30, 1000, Nd.ink, 34, -.4))
            T(sub, nd(13, 600, Nd.inkSoft, 18), ellipsis = true)
        }
        actions()
    }
}

/** The canvas' connected tabs: 44 dp, 3 dp apart; the chosen one coral and a little wider. */
@Composable
internal fun NdTabs(labels: List<String>, selected: Int, onSelect: (Int) -> Unit, check: Boolean = false, on: Color = Nd.coral, onInk: Color = Nd.white) {
    Row(Modifier.fillMaxWidth().height(44.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        labels.forEachIndexed { i, label ->
            val first = i == 0
            val last = i == labels.lastIndex
            val shape = RoundedCornerShape(
                topStart = if (first) 22.dp else 8.dp, topEnd = if (last) 22.dp else 8.dp,
                bottomEnd = if (last) 22.dp else 8.dp, bottomStart = if (first) 22.dp else 8.dp,
            )
            val sel = i == selected
            Row(
                Modifier.weight(if (sel) 1.25f else 1f).fillMaxHeight().clip(shape).background(if (sel) on else Nd.field)
                    .clickable(role = Role.Tab) { onSelect(i) },
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (sel && check) NdIcon(NdIcons.check, 16.dp, onInk, 3f)
                T(label, nd(14, if (sel) 900 else 800, if (sel) onInk else Nd.ink), ellipsis = true)
            }
        }
    }
}

/** One trip in a list, as the canvas draws it. */
data class TripLine(
    val id: String,
    val time: String,
    val tag: String,
    val tagBg: Color,
    val tagInk: Color,
    val name: String,
    val route: String,
    val meta: String,
    val driver: String? = null,
    val action: String? = null,
    val actionTonal: Boolean = true,
)

/** Small square tag under a list time: 20 dp, 6 dp corners, 10 / 900. */
@Composable
private fun SmallTag(text: String, bg: Color, ink: Color, modifier: Modifier = Modifier) {
    Box(
        modifier.wrapContentWidth(Alignment.Start, unbounded = true).height(20.dp).clip(RoundedCornerShape(6.dp)).background(bg).padding(horizontal = 6.dp),
        contentAlignment = Alignment.CenterStart,
    ) { T(text, nd(10, 900, ink), maxLines = 1) }
}

/**
 * One trip in a list. A trip with a job to do (Re-send, Sort it, Assign) shows its button as a
 * full-width pill under the row, the way the canvas draws it.
 */
@Composable
internal fun TripLineRow(l: TripLine, index: Int, count: Int, onClick: () -> Unit, onAction: () -> Unit) {
    Column(Modifier.fillMaxWidth().clip(groupShape(index == 0, index == count - 1)).background(Nd.card)) {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 14.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.width(52.dp)) {
                T(l.time, nd(18, 1000, Nd.ink, 22, wide = true), maxLines = 1)
                SmallTag(l.tag, l.tagBg, l.tagInk, Modifier.padding(top = 4.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                T(l.name, nd(15, 900, Nd.ink), ellipsis = true)
                T(l.route, nd(13, 700, Nd.ink), ellipsis = true)
                T(l.meta, nd(12, 600, Nd.inkSoft), ellipsis = true)
                if (l.driver != null) Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    NdIcon(NdIcons.car, 16.dp, Nd.olive)
                    T(l.driver, nd(13, 800, Nd.olive), ellipsis = true)
                }
            }
            if (l.action == null) NdIcon(NdIcons.chevronRight, 20.dp, Nd.inkSoft)
        }
        if (l.action != null) NdPill(
            l.action, if (l.actionTonal) Nd.coralSoft else Nd.field, if (l.actionTonal) Nd.coralInk else Nd.ink, onAction,
            Modifier.fillMaxWidth(), height = 40.dp, hPad = 14.dp, fontSize = 13,
        )
    }
}

/** A list of trips joined into one group, or a calm row when there are none. */
@Composable
private fun TripGroup(lines: List<TripLine>, empty: String?, open: (TripLine) -> Unit, act: (TripLine) -> Unit) {
    NdGroup {
        if (lines.isEmpty() && empty != null) NdGroupRow(0, 1, empty, null, minHeight = 64.dp, leading = { NdSquareIcon(NdIcons.check, Nd.greenSoft, Nd.greenInk) })
        lines.forEachIndexed { i, l -> TripLineRow(l, i, lines.size, { open(l) }, { act(l) }) }
    }
}

internal fun AdminRide.line(): TripLine {
    val name = riderName ?: "Rider"
    val route = "$pickupName → $dropoffName"
    val driver = driverName?.let { Fmt.firstName(it) }
    val money = "${Fmt.money(fareCents, currency)} ${payWord(paymentMethod)}"
    val product = productName(productId)
    val ts = scheduledAt ?: createdAt
    val t = shortTime(ts)
    val dayPrefix = if (isToday(ts)) "" else Fmt.instant(ts)?.atZone(ZoneId.systemDefault())?.format(shortDay)?.let { "$it · " } ?: ""
    return when {
        waitingAtPickup() -> TripLine(id, t, "WAITING", Nd.indigoSoft, Nd.indigoInk, name, route, "Driver waiting ${Fmt.minutesSince(arrivedAt)} min, rider not out", null, "Sort it", false)
        failed() -> TripLine(id, t, "NO DRIVER", Nd.redSoft, Nd.redInk, name, route, "$dayPrefix$product · ${payWord(paymentMethod)} · nobody took it", null, if (scheduledAt != null) "Assign" else "Re-send")
        status == "requested" -> TripLine(
            id, t, "FINDING", Nd.chip, Nd.ink, name, route, "$dayPrefix$product · $money",
            "Asking drivers · ${Fmt.minutesSince(createdAt)} min", if (needsYou()) "Re-send" else null,
        )
        status == "accepted" -> TripLine(id, t, "ON THE WAY", Nd.voltSoft, Nd.voltSoftInk, name, route, "$dayPrefix$product · $money", driver?.let { "$it · on the way" })
        status == "arriving" -> TripLine(id, t, "OUTSIDE", Nd.voltSoft, Nd.voltSoftInk, name, route, "$dayPrefix$product · $money", driver?.let { "$it · at the pickup" })
        status == "in_progress" -> TripLine(id, t, "IN CAR", Nd.voltSoft, Nd.voltSoftInk, name, route, "$dayPrefix$product · $money", driver?.let { "$it · in the car" })
        status == "scheduled" -> TripLine(id, t, "LATER", Nd.chip, Nd.ink, name, route, "$dayPrefix$product · ${payWord(paymentMethod)}", driver?.let { "$it asked · said yes" })
        status == "completed" -> TripLine(id, t, "DONE", Nd.greenSoft, Nd.greenInk, name, route, "$dayPrefix$product · $money", driver?.let { "$it drove" })
        status == "cancelled" -> TripLine(id, t, "CANCELLED", Nd.chip, Nd.ink, name, route, "$dayPrefix$product · $money")
        else -> TripLine(id, t, Fmt.status(status).uppercase(), Nd.chip, Nd.ink, name, route, "$dayPrefix$product · $money")
    }
}

/** Where a tap on a trip goes. */
private fun Navigator.openTrip(r: AdminRide) = when {
    r.waitingAtPickup() -> go(Problem(r.id))
    r.failed() -> go(Reassign(r.id))
    r.status == "completed" || r.status == "cancelled" -> go(TripDetail(r.id))
    else -> go(TripLive(r.id))
}

/** What a trip's own button does (Re-send, Sort it, Assign). */
private fun Navigator.actOnTrip(r: AdminRide) = if (r.waitingAtPickup()) go(Problem(r.id)) else go(Reassign(r.id))

/** Starts a booking the way the tab bar's New button does. */
private fun Navigator.newBooking() {
    if (CallDraft.active) go(CallSheet) else { CallDraft.reset(); go(StartBooking) }
}

/** A plain page while a trip loads, or when it can't. */
@Composable
internal fun LoadingPage(failed: Boolean, onBack: () -> Unit, what: String = "this trip", retry: () -> Unit) {
    NdPage(top = 44.dp, gap = 16.dp) {
        Row(Modifier.heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) { NdIconButton(NdIcons.back, "Back", onBack) }
        if (!failed) Box(Modifier.fillMaxWidth().padding(top = 80.dp), contentAlignment = Alignment.Center) { LoadingIndicator(color = Nd.coral) }
        else {
            T("Couldn't load $what", nd(18, 1000, Nd.ink, 24))
            NdButton("Try again", retry, kind = Btn.Tonal, height = 48.dp, fontSize = 15)
        }
    }
}

// ---------------------------------------------------------------------------------------------
// 20 Trips

data class TripsView(
    val sub: String,
    val tabs: List<String>,
    val tab: Int,
    val groups: List<Pair<String?, List<TripLine>>>,
    val empty: String?,
    val filters: List<String> = listOf("All trips", "Phone bookings", "App bookings"),
    val filter: Int = 0,
    val error: String? = null,
)

class TripsActions(
    val tab: (Int) -> Unit = {},
    val filter: (Int) -> Unit = {},
    val search: () -> Unit = {},
    val open: (TripLine) -> Unit = {},
    val act: (TripLine) -> Unit = {},
    val retry: () -> Unit = {},
)

@Composable
fun TripsScreen() {
    val nav = LocalNavigator.current
    val rides = rememberLoad(pollMs = 10_000) { Api.rides() }
    LaunchedEffect(Unit) { AdminLive.events.collectLatest { rides.refresh() } }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var filter by rememberSaveable { mutableIntStateOf(0) }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    val wide = currentWidthClass() == WidthClass.Expanded
    val all = rides.data.orEmpty().filter { when (filter) { 1 -> it.dispatched; 2 -> !it.dispatched; else -> true } }
    val byId = all.associateBy { it.id }
    val needs = all.filter { it.needsYou() }.sortedBy { it.createdAt }
    val needIds = needs.map { it.id }.toSet()
    val live = all.filter { (it.isLive() || it.needsDriver()) && it.id !in needIds }.sortedByDescending { it.createdAt }
    val later = all.filter { it.status == "scheduled" }.sortedBy { it.scheduledAt }
    val done = all.filter { it.status == "completed" || it.status == "cancelled" }.sortedByDescending { it.createdAt }
    val recentDone = done.take(10)
    val today = all.count { isToday(it.createdAt) }
    val loading = rides.data == null && rides.error == null
    val groups = when (tab) {
        0 -> listOf<Pair<String?, List<TripLine>>>(
            null to needs.map { it.line() },
            "Live now · ${live.size}" to live.map { it.line() },
            "Recent finished · ${recentDone.size}" to recentDone.map { it.line() },
        )
        1 -> listOf(null to live.map { it.line() })
        2 -> listOf(null to later.map { it.line() })
        else -> listOf(null to done.map { it.line() })
    }
    val view = TripsView(
        sub = "${LocalDate.now().format(longDay)} · $today today · ${all.size} total",
        tabs = listOf("Needs you ${needs.size}", "Live ${live.size}", "Later ${later.size}", "Done ${done.size}"),
        tab = tab, groups = groups,
        empty = when {
            loading -> "Loading trips…"
            tab == 0 -> "Nothing needs you"
            tab == 1 -> "No live trips"
            tab == 2 -> "Nothing booked for later"
            else -> "No finished trips yet"
        },
        filter = filter,
        error = if (rides.data == null) rides.error?.friendly() else null,
    )
    val actions = TripsActions(
        tab = { tab = it }, filter = { filter = it }, search = { nav.go(Search) },
        open = { l -> byId[l.id]?.let { r -> if (wide && r.status != "completed" && r.status != "cancelled") selected = r.id else nav.openTrip(r) } },
        act = { l -> byId[l.id]?.let { nav.actOnTrip(it) } },
        retry = { rides.refresh() },
    )
    if (!wide) TripsContent(view, actions)
    else Row(Modifier.fillMaxSize().background(Nd.bg)) {
        Box(Modifier.weight(1f)) { TripsContent(view, actions) }
        Box(Modifier.weight(1.1f)) {
            val id = selected
            if (id == null) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { T("Pick a trip to see it here", nd(15, 800, Nd.inkSoft)) }
            else TripLivePane(id, onBack = { selected = null })
        }
    }
}

@Composable
fun TripsContent(v: TripsView, a: TripsActions) {
    NdPage(top = 44.dp, gap = 10.dp, bottomSpace = 120.dp) {
        NdBigHeader("Trips", v.sub) {
            Box {
                var menu by remember { mutableStateOf(false) }
                NdIconButton(NdIcons.filter, "Filter trips", { menu = true }, bg = if (v.filter != 0) Nd.coralSoft else Nd.field)
                DropdownMenu(menu, { menu = false }) {
                    v.filters.forEachIndexed { i, f ->
                        DropdownMenuItem(
                            text = { Text(f) }, onClick = { menu = false; a.filter(i) },
                            trailingIcon = { if (i == v.filter) NdIcon(NdIcons.check, 18.dp, Nd.ink) },
                        )
                    }
                }
            }
            NdIconButton(NdIcons.search, "Search trips", a.search)
        }
        NdTabs(v.tabs, v.tab, a.tab)
        if (v.error != null) NdGroup {
            NdGroupRow(
                0, 1, "Couldn't load trips", v.error, minHeight = 64.dp, bg = Nd.redSoft,
                leading = { NdSquareIcon(NdIcons.warning, Nd.red, Nd.white) },
                trailing = { NdPill("Try again", Nd.white, Nd.redInk, a.retry) },
            )
        } else v.groups.forEachIndexed { i, (label, lines) ->
            if (label != null && lines.isNotEmpty()) NdLabel(label, modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 6.dp))
            if (i == 0 || lines.isNotEmpty()) TripGroup(lines, if (i == 0) v.empty else null, a.open, a.act)
        }
    }
}

// ---------------------------------------------------------------------------------------------
// 21 Later bookings

data class LaterDay(val dow: String, val date: String)
data class RepeatBooking(val title: String, val line: String)

data class LaterView(
    val sub: String,
    val days: List<LaterDay>,
    val day: Int,
    val repeat: RepeatBooking?,
    val lines: List<TripLine>,
    val empty: String,
    val error: String? = null,
)

class LaterActions(
    val back: () -> Unit = {},
    val new: () -> Unit = {},
    val day: (Int) -> Unit = {},
    val open: (TripLine) -> Unit = {},
    val act: (TripLine) -> Unit = {},
    val retry: () -> Unit = {},
)

@Composable
fun LaterScreen() {
    val nav = LocalNavigator.current
    val zone = ZoneId.systemDefault()
    val rides = rememberLoad(pollMs = 30_000) { Api.rides().filter { it.scheduledAt != null && it.status != "cancelled" } }
    val today = LocalDate.now(zone)
    var day by rememberSaveable { mutableIntStateOf(0) }
    val list = rides.data.orEmpty()
    val byId = list.associateBy { it.id }
    fun dateOf(r: AdminRide) = Fmt.instant(r.scheduledAt)?.atZone(zone)?.toLocalDate()
    val days = (0..6).map { today.plusDays(it.toLong()) }
    val chosen = days[day]
    val onDay = list.filter { dateOf(it) == chosen && (it.status == "scheduled" || it.failed()) }.sortedBy { it.scheduledAt }
    val todayCount = list.count { it.status == "scheduled" && dateOf(it) == today }
    LaterContent(
        LaterView(
            sub = "$todayCount booked for today",
            days = days.map { LaterDay(it.dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT, Locale.getDefault()), "${it.dayOfMonth}") },
            day = day,
            // Nova books each trip on its own for now, so there is no repeat booking to show.
            repeat = null,
            lines = onDay.map { it.line() },
            empty = if (rides.data == null && rides.error == null) "Loading bookings…" else "Nothing booked for ${chosen.format(shortDay)}",
            error = if (rides.data == null) rides.error?.friendly() else null,
        ),
        LaterActions(
            back = { nav.back() },
            new = { nav.newBooking() },
            day = { day = it },
            open = { l -> byId[l.id]?.let { nav.go(if (it.failed()) Reassign(it.id) else TripLive(it.id)) } },
            act = { l -> byId[l.id]?.let { nav.go(Reassign(it.id)) } },
            retry = { rides.refresh() },
        ),
    )
}

@Composable
fun LaterContent(v: LaterView, a: LaterActions) {
    NdPage(top = 44.dp, gap = 12.dp, bottomSpace = 120.dp) {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            NdIconButton(NdIcons.back, "Back", a.back)
            Column(Modifier.weight(1f)) {
                T("Later", nd(22, 1000, Nd.ink, 26, -.4))
                T(v.sub, nd(13, 600, Nd.inkSoft, 18), ellipsis = true)
            }
            NdPill("New", Nd.coralSoft, Nd.coralInk, a.new, height = 48.dp, hPad = 16.dp, icon = NdIcons.plus, iconStroke = 2.4f)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            v.days.forEachIndexed { i, d ->
                val on = i == v.day
                val ink = if (on) Nd.white else Nd.ink
                Column(
                    Modifier.weight(1f).height(68.dp).clip(RoundedCornerShape(if (on) 20.dp else 16.dp)).background(if (on) Nd.coral else Nd.card)
                        .clickable(role = Role.Tab) { a.day(i) },
                    verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    T(d.dow, nd(12, 800, ink), Modifier.alpha(.8f))
                    T(d.date, nd(20, 1000, ink, wide = true))
                }
            }
        }
        v.repeat?.let { RepeatCard(it) }
        if (v.error != null) NdGroup {
            NdGroupRow(
                0, 1, "Couldn't load bookings", v.error, minHeight = 64.dp, bg = Nd.redSoft,
                leading = { NdSquareIcon(NdIcons.warning, Nd.red, Nd.white) },
                trailing = { NdPill("Try again", Nd.white, Nd.redInk, a.retry) },
            )
        } else TripGroup(v.lines, v.empty, a.open, a.act)
    }
}

@Composable
private fun RepeatCard(r: RepeatBooking) {
    var same by remember { mutableStateOf(true) }
    var pause by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Nd.indigoSoft)) {
        BackBlob(NdShapes.gem, 150.dp, Nd.indigo, Alignment.TopEnd, 30.dp, (-40).dp, alpha = .25f)
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                NdIcon(NdIcons.repeat, 18.dp, Nd.indigoInk)
                T("REPEAT BOOKING", nd(13, 900, Nd.indigoInk, tracking = .8))
            }
            T(r.title, nd(20, 1000, Nd.indigoInk, 24))
            T(r.line, nd(14, 700, Nd.indigoInk))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ToggleChip("Same driver if free", same, Nd.indigoSoft, Nd.indigoInk) { same = !same }
                ToggleChip("Pause a week", pause, Nd.indigoSoft, Nd.indigoInk) { pause = !pause }
            }
        }
    }
}

/** A filter chip in any colour: on = [bg] with a check and 12 dp corners, off = 1 dp outline. */
@Composable
private fun ToggleChip(text: String, on: Boolean, bg: Color, ink: Color, onClick: () -> Unit) {
    val shape = RoundedCornerShape(if (on) 12.dp else 8.dp)
    Row(
        Modifier.height(36.dp).clip(shape).then(if (on) Modifier.background(bg) else Modifier.border(1.dp, Nd.line, shape))
            .clickable(role = Role.Checkbox, onClick = onClick).padding(horizontal = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (on) NdIcon(NdIcons.check, 16.dp, ink, 2.6f)
        T(text, nd(14, 800, if (on) ink else Nd.ink), ellipsis = true)
    }
}

// ---------------------------------------------------------------------------------------------
// 18 Live trip

data class TripStep(val text: String, val time: String?, val state: Int) // 0 done, 1 now, 2 still to come

data class TripLiveView(
    val title: String,
    val tag: String,
    val tagBg: Color,
    val tagInk: Color,
    val headline: String,
    val progress: Float,
    val pickup: String,
    val steps: List<TripStep>,
    val rider: String,
    val driver: String?,
    val fare: String,
    val note: String?,
    val open: Boolean,
    val canCancel: Boolean,
    val canReassign: Boolean,
    val car: Boolean,
    val pickupLat: Double = 0.0,
    val pickupLng: Double = 0.0,
    val dropoffLat: Double = 0.0,
    val dropoffLng: Double = 0.0,
    val polyline: String = "",
    val driverLat: Double? = null,
    val driverLng: Double? = null,
    val mapStatus: String? = null,
)

class TripLiveActions(
    val back: () -> Unit = {},
    val reassign: () -> Unit = {},
    val callRider: () -> Unit = {},
    val callDriver: () -> Unit = {},
    val message: () -> Unit = {},
    val cancel: () -> Unit = {},
    val detail: () -> Unit = {},
)

@Composable
fun TripLiveScreen(key: TripLive) {
    val nav = LocalNavigator.current
    TripLivePane(key.rideId, onBack = { nav.back() })
}

@Composable
internal fun TripLivePane(rideId: String, onBack: () -> Unit) {
    val nav = LocalNavigator.current
    val context = LocalContext.current
    val ride = rememberLoad(rideId, pollMs = 5_000) { Api.ride(rideId) }
    val r = ride.data
    if (r == null) { LoadingPage(ride.error != null, onBack) { ride.refresh() }; return }
    TripLiveContent(
        tripLiveView(r),
        TripLiveActions(
            back = onBack,
            reassign = { nav.go(Reassign(r.id)) },
            callRider = { Phone.dial(context, r.callerPhone) },
            callDriver = { Phone.dial(context, r.driverPhone) },
            message = { Phone.text(context, r.driverPhone ?: r.callerPhone) },
            cancel = { nav.go(if (r.status == "arriving" && r.arrivedAt != null) Problem(r.id) else CancelTrip(r.id)) },
            detail = { nav.go(TripDetail(r.id)) },
        ),
    )
}

private fun tripLiveView(r: AdminRideDetail): TripLiveView {
    val driver = r.driverName?.let { Fmt.firstName(it) }
    val rider = Fmt.firstName(r.callerName)
    val open = r.status in listOf("scheduled", "requested", "accepted", "arriving", "in_progress")
    val (tag, bg, ink) = when (r.status) {
        "scheduled" -> Triple("BOOKED FOR LATER", Nd.chip, Nd.ink)
        "requested" -> Triple("FINDING A DRIVER", Nd.coralSoft, Nd.coralInk)
        "accepted" -> Triple("DRIVER ON THE WAY", Nd.voltSoft, Nd.voltSoftInk)
        "arriving" -> Triple("DRIVER OUTSIDE", Nd.voltSoft, Nd.voltSoftInk)
        "in_progress" -> Triple("IN THE CAR", Nd.voltSoft, Nd.voltSoftInk)
        "completed" -> Triple("DONE", Nd.greenSoft, Nd.greenInk)
        "cancelled" -> Triple("CANCELLED", Nd.chip, Nd.ink)
        else -> Triple("NO DRIVER", Nd.redSoft, Nd.redInk)
    }
    val headline = when (r.status) {
        "scheduled" -> "Pickup ${Fmt.dayTime(r.scheduledAt)}"
        "requested" -> r.assignedDriverName?.let { "Asking ${Fmt.firstName(it)}" } ?: "Asking nearby drivers"
        "accepted" -> "$driver is on the way"
        "arriving" -> "$driver is outside" + (r.arrivedAt?.let { " · ${Fmt.minutesSince(it)} min" } ?: "")
        "in_progress" -> "$driver is driving $rider"
        "completed" -> "Dropped off ${Fmt.time(r.completedAt)}"
        "cancelled" -> "Cancelled" + (r.cancelReason?.let { " · ${it.replace('_', ' ')}" } ?: "")
        else -> "Nobody took it"
    }
    val progress = when (r.status) { "requested" -> .1f; "accepted" -> .33f; "arriving" -> .5f; "in_progress" -> .75f; "completed" -> 1f; else -> 0f }
    fun at(iso: String?) = shortTime(iso).ifBlank { null }
    val raw = buildList {
        add(Triple(if (r.isDispatched) "Booked by ${Fmt.firstName(r.dispatchedByName ?: "you")} on the call" else "Booked in the app", at(r.createdAt), true))
        add(Triple(driver?.let { "$it said yes" } ?: "Finding a driver", at(r.acceptedAt), r.acceptedAt != null))
        add(Triple("Driving to ${r.pickupName}", at(r.arrivedAt), r.arrivedAt != null))
        add(Triple("Picks up $rider", at(r.startedAt), r.startedAt != null))
        if (r.status == "cancelled") add(Triple("Cancelled", at(r.endedAt), true))
        else add(Triple("Drops off at ${r.dropoffName}", at(r.completedAt), r.completedAt != null))
    }
    val now = if (open && r.status != "scheduled") raw.indexOfFirst { !it.third } else -1
    val steps = raw.mapIndexed { i, (text, time, done) -> TripStep(text, time, if (done) 0 else if (i == now) 1 else 2) }
    val distLabel = r.driverDistanceRemainingM?.let { Fmt.km(it.toLong()) }
    val etaLabel = r.driverEtaSeconds?.let { Fmt.mins(it.toLong()) }
    val mapStatus = when {
        r.status == "in_progress" && (distLabel != null || etaLabel != null) ->
            listOfNotNull(distLabel?.let { "$it to drop-off" }, etaLabel?.let { "~$it" }).joinToString(" · ")
        r.status == "accepted" && (distLabel != null || etaLabel != null) ->
            listOfNotNull(distLabel?.let { "$it to pickup" }, etaLabel?.let { "~$it" }).joinToString(" · ")
        r.status == "arriving" -> "Driver at ${r.pickupName}"
        else -> "${r.pickupName} → ${r.dropoffName}"
    }
    return TripLiveView(
        title = "Trip for ${r.callerName}", tag = tag, tagBg = bg, tagInk = ink, headline = headline, progress = progress,
        pickup = r.pickupName, steps = steps, rider = rider, driver = driver,
        fare = "${Fmt.money(r.fareCents, r.currency)} ${payWord(r.paymentMethod)} · ${productName(r.productId)}.",
        note = r.dispatchNote?.takeIf { it.isNotBlank() },
        open = open, canCancel = open && r.isDispatched && r.status != "in_progress",
        canReassign = (open || r.status in listOf("no_drivers", "expired")) && r.isDispatched && r.status != "in_progress",
        car = r.status in listOf("accepted", "arriving", "in_progress"),
        pickupLat = r.pickupLat,
        pickupLng = r.pickupLng,
        dropoffLat = r.dropoffLat,
        dropoffLng = r.dropoffLng,
        polyline = r.polyline,
        driverLat = r.driverLat,
        driverLng = r.driverLng,
        mapStatus = mapStatus,
    )
}

@Composable
fun TripLiveContent(v: TripLiveView, a: TripLiveActions) {
    NdPage(
        top = 48.dp, gap = 0.dp, bottomSpace = 76.dp,
        overlay = {
            val show = !v.open || v.canCancel
            if (show) Row(
                Modifier.align(Alignment.BottomStart).padding(start = 16.dp, bottom = ndBottomInset() - 4.dp).height(44.dp).clip(CircleShape)
                    .clickable(role = Role.Button) { if (v.open) a.cancel() else a.detail() }.padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (v.open) { NdIcon(NdIcons.close, 18.dp, Nd.red, 2.4f); T("Cancel trip", nd(15, 900, Nd.red)) }
                else { NdIcon(NdIcons.doc, 18.dp, Nd.coral, 2.4f); T("Fare and receipt", nd(15, 900, Nd.coral)) }
            }
        },
    ) {
        Row(Modifier.bleed(4.dp).height(52.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = a.back).semantics { contentDescription = "Back" },
                contentAlignment = Alignment.Center,
            ) { NdIcon(NdIcons.back, 24.dp, Nd.ink, 2.4f) }
            T(v.title, nd(22, 1000, Nd.ink, 28), Modifier.weight(1f), ellipsis = true)
            if (v.canReassign) Box(
                Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = a.reassign)
                    .semantics { contentDescription = "Give to another driver" },
                contentAlignment = Alignment.Center,
            ) { NdIcon(NdIcons.swap, 22.dp, Nd.ink) }
        }
        VSpace(8.dp)
        AdminTripMap(
            pickupLat = v.pickupLat,
            pickupLng = v.pickupLng,
            dropoffLat = v.dropoffLat,
            dropoffLng = v.dropoffLng,
            polyline = v.polyline,
            driverLat = v.driverLat,
            driverLng = v.driverLng,
            driverName = v.driver,
            statusLabel = v.mapStatus ?: v.pickup,
            height = 220.dp,
        )
        VSpace(16.dp)
        Column(Modifier.padding(horizontal = 4.dp)) {
            Box(Modifier.height(26.dp).clip(CircleShape).background(v.tagBg).padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
                T(v.tag, nd(12, 900, v.tagInk, tracking = .4), maxLines = 1)
            }
            VSpace(8.dp)
            T(v.headline, nd(30, 1000, Nd.ink, 34, -.5))
            VSpace(12.dp)
            ProgressWave(v.progress)
        }
        VSpace(30.dp)
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Nd.card).padding(horizontal = 16.dp, vertical = 12.dp)) {
            v.steps.forEach { TimelineRow(it) }
        }
        if (!v.open && v.canReassign) {
            VSpace(12.dp)
            NdButton("Re-send to a driver", a.reassign, Modifier.fillMaxWidth(), kind = Btn.Filled, height = 56.dp, fontSize = 16, icon = NdIcons.send)
        }
        VSpace(12.dp)
        Row(Modifier.fillMaxWidth().height(64.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            BigCall("Call ${v.rider}", Nd.indigoSoft, Nd.indigoInk, RoundedCornerShape(22.dp, 8.dp, 8.dp, 22.dp), true, a.callRider)
            BigCall(v.driver?.let { "Call $it" } ?: "No driver yet", Nd.volt, Nd.voltInk, RoundedCornerShape(8.dp), v.driver != null, a.callDriver)
            Box(
                Modifier.width(64.dp).fillMaxHeight().clip(RoundedCornerShape(8.dp, 22.dp, 22.dp, 8.dp)).background(Nd.field)
                    .clickable(role = Role.Button, onClick = a.message).semantics { contentDescription = "Send a text" },
                contentAlignment = Alignment.Center,
            ) { NdIcon(NdIcons.message, 22.dp, Nd.ink) }
        }
        VSpace(12.dp)
        T(
            buildAnnotatedString {
                withStyle(SpanStyle(color = Nd.ink, fontWeight = FontWeight(800))) { append(v.fare) }
                v.note?.let { append(" Note to driver: $it") }
            },
            nd(13, 600, Nd.inkSoft, 18), Modifier.padding(horizontal = 4.dp),
        )
    }
}

@Composable
private fun RowScope.BigCall(text: String, bg: Color, ink: Color, shape: RoundedCornerShape, enabled: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.weight(1f).fillMaxHeight().clip(shape).background(bg).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .alpha(if (enabled) 1f else .6f).padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NdIcon(NdIcons.phone, 20.dp, ink)
        T(text, nd(16, 900, ink), ellipsis = true)
    }
}

@Composable
private fun TimelineRow(s: TripStep) {
    Row(Modifier.fillMaxWidth().height(34.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        when (s.state) {
            0 -> Box(Modifier.size(22.dp).clip(CircleShape).background(Nd.green), contentAlignment = Alignment.Center) { NdIcon(NdIcons.check, 14.dp, Nd.bg, 3f) }
            1 -> Box(Modifier.size(22.dp).drawBehind { drawCircle(Nd.coralSoft, size.minDimension / 2 + 4.dp.toPx()); drawCircle(Nd.coral) })
            else -> Box(Modifier.size(22.dp).border(2.dp, Nd.line, CircleShape))
        }
        val now = s.state == 1
        T(s.text, if (now) nd(15, 900, Nd.ink) else nd(14, 600, Nd.inkSoft), Modifier.weight(1f), ellipsis = true)
        if (s.time != null) T(s.time, if (now) nd(15, 900, Nd.ink) else nd(14, 700, Nd.inkSoft))
    }
}

/** The trip's progress: a coral wave as far as it has got, then a coral-soft track to a dot. */
@Composable
private fun ProgressWave(progress: Float) {
    val halves = (progress.coerceIn(0f, 1f) * 24f).toInt()
    Canvas(Modifier.size(350.dp, 16.dp).semantics { contentDescription = "Trip progress" }) {
        val end = 2f + 14f * halves
        if (halves > 0) {
            val d = buildString { append("M2 8 q 7 -7 14 0"); repeat(halves - 1) { append(" t 14 0") } }
            svgPath(d, Nd.coral, 5f, round = true)
        }
        val from = if (halves > 0) end + 10f else 2f
        if (from < 348f) svgPath("M$from 8 H348", Nd.coralSoft, 5f, round = true)
        drawCircle(Nd.coral, 3.dp.toPx(), Offset(348.dp.toPx(), 8.dp.toPx()))
    }
}

/** The canvas' sketch map of the trip: the car on its way to the pickup pin. */
@Composable
private fun LiveMap(pickup: String, car: Boolean) {
    Box(Modifier.fillMaxWidth().height(200.dp).clip(RoundedCornerShape(32.dp)).background(Nd.mapLand).semantics { contentDescription = "Map of the trip to $pickup" }) {
        Stage(358.dp, 200.dp) {
            Art {
                svgPath("M-10 170 C 80 140 160 200 250 170 S 360 130 380 126 L380 220 L-10 220Z", Nd.mapWater)
                listOf("M-10 70 L370 90", "M90 -10 L110 210", "M270 -10 L255 210").forEach { svgPath(it, Nd.white, 9f, round = true) }
                if (car) svgPath("M290 40 C 260 60 250 84 200 84 S 120 80 104 120", Nd.olive, 6f, round = true)
            }
            if (car) {
                val sq = RoundedCornerShape(14.dp)
                Box(Modifier.at(272.dp, 22.dp).size(40.dp).ndShadow(sq, 4.dp, 12.dp, .14f).clip(sq).background(Nd.volt), contentAlignment = Alignment.Center) {
                    NdIcon(NdIcons.car, 22.dp, Nd.voltInk, 2.4f)
                }
            }
            Box(Modifier.at(80.dp, 98.dp).size(48.dp).clip(CircleShape).background(Nd.indigoSoft), contentAlignment = Alignment.Center) {
                Box(Modifier.size(36.dp).clip(CircleShape).background(Nd.indigo), contentAlignment = Alignment.Center) { NdIcon(NdIcons.pin, 18.dp, Nd.white, 2.4f) }
            }
        }
        Row(
            Modifier.align(Alignment.BottomStart).padding(start = 12.dp, bottom = 12.dp, end = 12.dp).height(32.dp).clip(CircleShape).background(Nd.bg).padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            NdIcon(NdIcons.pin, 14.dp, Nd.ink)
            T(pickup, nd(13, 800, Nd.ink), ellipsis = true)
        }
    }
}

// ---------------------------------------------------------------------------------------------
// 38 Trip detail

data class PersonLine(val initials: String, val name: String, val sub: String)

data class TripDetailView(
    val title: String,
    val sub: String,
    val route: String,
    val distance: String,
    val fare: String,
    val lines: List<Pair<String, String>>,
    val paid: String,
    val settled: Boolean,
    val rider: PersonLine,
    val driver: PersonLine?,
    val second: String,
    val pickupLat: Double = 0.0,
    val pickupLng: Double = 0.0,
    val dropoffLat: Double = 0.0,
    val dropoffLng: Double = 0.0,
    val polyline: String = "",
    val driverLat: Double? = null,
    val driverLng: Double? = null,
    val driverName: String? = null,
)

class TripDetailActions(
    val back: () -> Unit = {},
    val copy: () -> Unit = {},
    val rider: () -> Unit = {},
    val driver: () -> Unit = {},
    val activity: () -> Unit = {},
    val second: () -> Unit = {},
    val receipt: () -> Unit = {},
    /** Card trips only: opens the refund / lower-the-fare dialog. */
    val refund: (() -> Unit)? = null,
)

@Composable
fun TripDetailScreen(key: TripDetail) {
    val nav = LocalNavigator.current
    val context = LocalContext.current
    val run = rememberRunner()
    val ride = rememberLoad(key.rideId) { Api.ride(key.rideId) }
    val r = ride.data
    if (r == null) { LoadingPage(ride.error != null, { nav.back() }) { ride.refresh() }; return }
    val driver = r.driverName?.let { Fmt.firstName(it) }
    val card = r.paymentMethod == "card"
    val retry = card && r.status == "completed"
    val lines = buildList {
        r.upfrontFareCents?.takeIf { it != r.fareCents }?.let { add("Price quoted" to Fmt.money(it, r.currency)) }
        r.fareChangeReason?.let { add("Why it changed" to it.replace('_', ' ')) }
        if (r.waitFeeCents > 0) add("Wait fee" to Fmt.money(r.waitFeeCents, r.currency))
        if (r.cancelFeeCents > 0) add("Cancel fee" to Fmt.money(r.cancelFeeCents, r.currency))
        r.serviceFeeCents?.let { add("Nova's fee" to Fmt.money(it, r.currency)) }
        r.driverEarningsCents?.let { add("${driver ?: "Driver"} gets" to Fmt.money(it, r.currency)) }
    }
    val day = Fmt.instant(r.createdAt)?.atZone(ZoneId.systemDefault())?.format(shortDay) ?: ""
    var refunding by remember { mutableStateOf(false) }
    if (refunding) RefundDialog(r, run.busy, { refunding = false }) { cents, lowerFare, note, fromDriver ->
        run.run {
            val out = if (lowerFare) Api.correctFare(r.id, cents, note) else Api.refund(r.id, cents, note, fromDriver)
            refunding = false
            ride.refresh()
            run.say(refundSaid(out))
        }
    }
    val v = TripDetailView(
        title = "Trip ${Fmt.shortId(r.id)}",
        sub = "${Fmt.status(r.status)} · $day · ${shortTime(r.startedAt ?: r.createdAt)} → ${shortTime(r.completedAt ?: r.endedAt).ifBlank { "…" }}",
        route = "${r.pickupName} → ${r.dropoffName}",
        distance = "${Fmt.km(r.distanceMeters)} · ${Fmt.mins(r.durationSeconds)}",
        fare = Fmt.money(r.fareCents, r.currency),
        lines = lines,
        paid = when {
            r.status == "cancelled" -> if (r.cancelFeeCents > 0) "Cancel fee charged" else "Not charged"
            card -> "Card payment"
            r.paymentMethod == "account" || r.paymentMethod == "invoice" -> "On the account"
            else -> "Cash to ${driver ?: "the driver"}"
        },
        settled = r.status == "completed" && !card,
        rider = PersonLine(Fmt.initials(r.callerName), r.callerName, "Rider" + (r.startedAt?.let { " · picked up ${Fmt.time(it)}" } ?: "")),
        driver = r.driverId?.let { PersonLine(Fmt.initials(r.driverName ?: "D"), r.driverName ?: "Driver", listOfNotNull("Driver", r.vehicle).joinToString(" · ")) },
        second = if (retry) "Retry card" else "Call ${Fmt.firstName(r.callerName)}",
        pickupLat = r.pickupLat,
        pickupLng = r.pickupLng,
        dropoffLat = r.dropoffLat,
        dropoffLng = r.dropoffLng,
        polyline = r.polyline,
        driverLat = r.driverLat,
        driverLng = r.driverLng,
        driverName = r.driverName,
    )
    TripDetailContent(
        v,
        TripDetailActions(
            back = { nav.back() },
            copy = {
                context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Trip", Fmt.shortId(r.id)))
                run.say("Trip number copied")
            },
            rider = { nav.go(RiderProfile(userId = r.riderId.takeIf { !r.isDispatched }, phone = r.callerPhone)) },
            driver = { r.driverId?.let { nav.go(DriverProfile(it)) } },
            activity = { nav.go(Activity) },
            second = { if (retry) run.run("Card payment sent again") { Api.retryPayment(r.id) } else Phone.dial(context, r.callerPhone) },
            refund = if (card && r.status in listOf("completed", "cancelled")) ({ refunding = true }) else null,
            receipt = {
                val text = buildString {
                    appendLine("Nova Taxis receipt")
                    appendLine("${v.title} · $day")
                    appendLine("${r.pickupName} → ${r.dropoffName}")
                    appendLine(v.distance)
                    appendLine("Fare ${v.fare} · ${v.paid}")
                    r.driverName?.let { appendLine("Driver $it" + (r.vehicle?.let { car -> " · $car" } ?: "")) }
                }
                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
                runCatching { context.startActivity(Intent.createChooser(send, "Send the receipt")) }
            },
        ),
    )
}

private fun refundSaid(o: RefundOutcome): String {
    val back = o.refundedCents + o.pendingCents
    return when {
        o.failedCents > 0 && back == 0L -> "Stripe didn't take the refund. Try again."
        o.failedCents > 0 -> "${Fmt.money(back, o.currency)} refunded; ${Fmt.money(o.failedCents, o.currency)} didn't go through."
        back == 0L -> "Fare lowered. Nothing was paid above it, so no refund."
        o.driverCents > 0 -> "${Fmt.money(back, o.currency)} back to the rider, ${Fmt.money(o.driverCents, o.currency)} of it from the driver."
        else -> "${Fmt.money(back, o.currency)} back to the rider's card."
    }
}

/** Refund part or all of a card trip, or lower its fare (the difference goes back to the rider). */
@Composable
private fun RefundDialog(r: AdminRideDetail, busy: Boolean, onDismiss: () -> Unit, onSend: (cents: Long, lowerFare: Boolean, note: String, fromDriver: Boolean) -> Unit) {
    val canLower = r.status == "completed"
    var lowerFare by remember { mutableStateOf(false) }
    var amount by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var fromDriver by remember { mutableStateOf(false) }
    val cents = amount.replace("$", "").trim().toDoubleOrNull()?.let { Math.round(it * 100) }
    val ok = cents != null && (if (lowerFare) cents in 0 until r.fareCents else cents > 0) && note.trim().length >= 3
    NdDialog(if (lowerFare) "Lower the fare" else "Refund the rider", if (lowerFare) "Lower fare" else "Refund", ok, busy, onDismiss, {
        onSend(cents!!, lowerFare, note.trim(), fromDriver)
    }) {
        if (canLower) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NdButton("Refund", { lowerFare = false }, Modifier.weight(1f), kind = if (lowerFare) Btn.Field else Btn.Tonal, height = 44.dp, fontSize = 14)
            NdButton("New fare", { lowerFare = true }, Modifier.weight(1f), kind = if (lowerFare) Btn.Tonal else Btn.Field, height = 44.dp, fontSize = 14)
        }
        T(
            if (lowerFare) "Fare now ${Fmt.money(r.fareCents, r.currency)}. The rider gets back what they paid above the new fare, and the driver gives back their share of it."
            else "Goes back to the rider's card. Banks can take 5 to 10 days to show it.",
            nd(13, 600, Nd.inkSoft, 18),
        )
        NdInputField(if (lowerFare) "New fare" else "Amount", amount, { amount = it.take(10) }, "0.00", NdIcons.cash, type = KeyboardType.Decimal)
        if (!lowerFare && r.driverId != null) Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(fromDriver, { fromDriver = it })
            T("Take the driver's share back too", nd(14, 700, Nd.ink), Modifier.weight(1f))
        }
        NdInputField("Why (rider sees nothing; goes in the activity log)", note, { note = it.take(200) }, "Driver took a long way", NdIcons.edit)
    }
}

@Composable
fun TripDetailContent(v: TripDetailView, a: TripDetailActions) {
    NdPage(
        top = 44.dp, gap = 10.dp,
        bottomBar = {
            NdBottomBar {
                NdButton("Activity", a.activity, Modifier.weight(1f), kind = Btn.Field, height = 56.dp, fontSize = 16)
                NdButton(v.second, a.second, Modifier.weight(1f), kind = Btn.Field, height = 56.dp, fontSize = 16)
                NdButton("Receipt", a.receipt, Modifier.weight(1f), kind = Btn.Tonal, height = 56.dp, fontSize = 16)
            }
        },
    ) {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            NdIconButton(NdIcons.back, "Back", a.back)
            Column(Modifier.weight(1f)) {
                T(v.title, nd(22, 1000, Nd.ink, 26, -.4))
                T(v.sub, nd(13, 600, Nd.inkSoft, 18), ellipsis = true)
            }
            Box {
                var menu by remember { mutableStateOf(false) }
                NdIconButton(NdIcons.moreVert, "More options", { menu = true })
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem(text = { Text("Copy trip number") }, onClick = { menu = false; a.copy() })
                    DropdownMenuItem(text = { Text("Activity log") }, onClick = { menu = false; a.activity() })
                    a.refund?.let { open -> DropdownMenuItem(text = { Text("Refund or lower the fare") }, onClick = { menu = false; open() }) }
                }
            }
        }
        AdminTripMap(
            pickupLat = v.pickupLat,
            pickupLng = v.pickupLng,
            dropoffLat = v.dropoffLat,
            dropoffLng = v.dropoffLng,
            polyline = v.polyline,
            driverLat = v.driverLat,
            driverLng = v.driverLng,
            driverName = v.driverName,
            statusLabel = v.distance,
            height = 180.dp,
        )
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Nd.card).padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            NdLabel("Route")
            T(v.route, nd(15, 800, Nd.ink, 20))
        }
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Nd.card).padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                T("Fare", nd(15, 900, Nd.ink), Modifier.weight(1f).padding(bottom = 4.dp))
                T(v.fare, nd(32, 1000, Nd.ink, 34, wide = true))
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                v.lines.forEach { (label, value) ->
                    Row(Modifier.fillMaxWidth()) {
                        T(label, nd(13, 700, Nd.inkSoft), Modifier.weight(1f), ellipsis = true)
                        T(value, nd(13, 700, Nd.inkSoft, wide = true))
                    }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    T(v.paid, nd(13, 700, Nd.ink), Modifier.weight(1f), ellipsis = true)
                    if (v.settled) NdTag("Settled", Nd.greenSoft, Nd.greenInk, NdIcons.check)
                }
            }
        }
        NdGroup {
            val n = if (v.driver != null) 2 else 1
            NdGroupRow(
                0, n, v.rider.name, v.rider.sub,
                leading = { BlobText(NdShapes.puffy, 40.dp, Nd.indigoSoft, Nd.indigoInk, v.rider.initials) },
                trailing = { NdIcon(NdIcons.chevronRight, 20.dp, Nd.inkSoft) }, onClick = a.rider,
            )
            v.driver?.let { d ->
                NdGroupRow(
                    1, n, d.name, d.sub,
                    leading = { BlobText(NdShapes.cookie, 40.dp, Nd.voltSoft, Nd.voltSoftInk, d.initials) },
                    trailing = { NdIcon(NdIcons.chevronRight, 20.dp, Nd.inkSoft) }, onClick = a.driver,
                )
            }
        }
    }
}

/** The finished trip's route: pickup (indigo) to drop-off (coral) over a sketch of the city. */
@Composable
private fun RouteMap(distance: String) {
    Box(Modifier.fillMaxWidth().height(132.dp).clip(RoundedCornerShape(28.dp)).background(Nd.mapLand).semantics { contentDescription = "Route, $distance" }) {
        Stage(358.dp, 132.dp) {
            Art {
                svgPath("M0 100 C60 90 80 120 150 110 S260 70 358 90 V132 H0z", Nd.mapWater)
                val route = "M40 36 C90 30 110 70 170 62 S260 40 310 84"
                svgPath(route, Nd.white, 12f, round = true)
                svgPath(route, Nd.coral, 4f, round = true)
                val s = density
                listOf(Offset(40f, 36f) to Nd.indigo, Offset(310f, 84f) to Nd.coral).forEach { (c, color) ->
                    val at = Offset(c.x * s, c.y * s)
                    drawCircle(color, 8f * s, at)
                    drawCircle(Nd.bg, 8f * s, at, style = Stroke(3f * s))
                }
            }
        }
        Row(
            Modifier.align(Alignment.BottomStart).padding(start = 14.dp, bottom = 12.dp).height(26.dp).clip(CircleShape).background(Nd.bg).padding(horizontal = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            NdIcon(NdIcons.car, 14.dp, Nd.ink)
            T(distance, nd(12, 900, Nd.ink))
        }
    }
}

// ---------------------------------------------------------------------------------------------
// 22 Rider not at pickup

data class ProblemView(
    val sub: String,
    val here: String,
    val waited: String,
    val rider: String,
    val riderLine: String,
    val driver: String,
    val canText: Boolean,
    val canCancel: Boolean,
)

class ProblemActions(
    val back: () -> Unit = {},
    val callRider: () -> Unit = {},
    val askDriver: () -> Unit = {},
    val textRider: () -> Unit = {},
    val cancel: () -> Unit = {},
)

@Composable
fun ProblemScreen(key: Problem) {
    val nav = LocalNavigator.current
    val context = LocalContext.current
    val ride = rememberLoad(key.rideId, pollMs = 5_000) { Api.ride(key.rideId) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(1000); now = System.currentTimeMillis() } }
    val r = ride.data
    if (r == null) { LoadingPage(ride.error != null, { nav.back() }) { ride.refresh() }; return }
    val driver = r.driverName?.let { Fmt.firstName(it) } ?: "The driver"
    val rider = Fmt.firstName(r.callerName)
    val waited = Fmt.instant(r.arrivedAt)?.let { ((now - it.toEpochMilli()) / 1000).coerceAtLeast(0) } ?: 0
    ProblemContent(
        ProblemView(
            sub = "${r.callerName} · ${r.pickupName} → ${r.dropoffName}",
            here = if (r.status == "arriving") "$driver is here" else Fmt.status(r.status),
            waited = Fmt.clock(waited), rider = rider,
            riderLine = Fmt.phone(r.callerPhone).ifBlank { "No number on the booking" },
            driver = driver,
            canText = r.callerPhone != null && !Fmt.isLandline(r.callerPhone),
            canCancel = r.isDispatched && (r.status == "accepted" || r.status == "arriving"),
        ),
        ProblemActions(
            back = { nav.back() },
            callRider = { Phone.dial(context, r.callerPhone) },
            askDriver = { Phone.dial(context, r.driverPhone) },
            textRider = { Phone.text(context, r.callerPhone, "Nova Taxis: your driver $driver is waiting at ${r.pickupName}.") },
            cancel = { nav.go(CancelTrip(r.id)) },
        ),
    )
}

@Composable
fun ProblemContent(v: ProblemView, a: ProblemActions) {
    NdPage(
        top = 44.dp, gap = 12.dp,
        bottomBar = {
            NdBottomBar {
                Row(
                    Modifier.weight(1f).height(56.dp).clip(CircleShape).border(1.5.dp, Nd.red, CircleShape)
                        .clickable(enabled = v.canCancel, role = Role.Button, onClick = a.cancel).alpha(if (v.canCancel) 1f else .6f),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    NdIcon(NdIcons.close, 20.dp, Nd.red, 2.4f)
                    T("Cancel as no-show", nd(15, 900, Nd.red))
                }
            }
        },
    ) {
        NdBackHeader("Rider not at pickup", v.sub, a.back)
        Box(Modifier.fillMaxWidth().height(168.dp).clip(RoundedCornerShape(32.dp)).background(Nd.mapLand).semantics { contentDescription = "${v.here}, waited ${v.waited}" }) {
            Stage(358.dp, 168.dp) {
                Art {
                    svgPath("M-10 120 C 80 100 140 140 220 110 S 330 60 380 70", Nd.white, 16f)
                    svgPath("M120 -10 L 150 180", Nd.white, 12f)
                    svgPath("M268 10 H322 A18 18 0 0 1 340 28 V48 A18 18 0 0 1 322 66 H268 A18 18 0 0 1 250 48 V28 A18 18 0 0 1 268 10 Z", Nd.mapPark)
                }
                BlobIcon(NdShapes.cookie, 48.dp, Nd.volt, NdIcons.car, 22.dp, Nd.voltInk, modifier = Modifier.at(112.dp, 64.dp))
                Box(Modifier.at(160.dp, 34.dp).height(30.dp).clip(CircleShape).background(Nd.dark).padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
                    T(v.here, nd(13, 900, Nd.chipSoft), maxLines = 1)
                }
            }
            Column(
                Modifier.align(Alignment.BottomEnd).padding(end = 14.dp, bottom = 14.dp).size(136.dp, 72.dp).clip(RoundedCornerShape(22.dp)).background(Nd.bg),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                T(v.waited, nd(30, 1000, Nd.red, 32, wide = true))
                T("waited so far", nd(12, 800, Nd.inkSoft))
            }
        }
        NdLabel("What next", modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 2.dp))
        NdGroup {
            NdGroupRow(
                0, 3, "Call ${v.rider}", v.riderLine, minHeight = 68.dp,
                leading = { BlobIcon(NdShapes.puffy, 44.dp, Nd.indigoSoft, NdIcons.phone, 22.dp, Nd.indigoInk) },
                trailing = { NdPill("Call", Nd.indigo, Nd.white, a.callRider, height = 40.dp, hPad = 16.dp, fontSize = 13) },
            )
            NdGroupRow(
                1, 3, "Ask ${v.driver} to wait a few more minutes", "Paid wait time starts after the free minutes", minHeight = 68.dp,
                leading = { BlobIcon(NdShapes.gem, 44.dp, Nd.voltSoft, NdIcons.timer, 22.dp, Nd.voltSoftInk) },
                trailing = { NdPill("Ask", Nd.field, Nd.ink, a.askDriver, height = 40.dp, hPad = 16.dp, fontSize = 13) },
            )
            NdGroupRow(
                2, 3, "Text ${v.rider} that ${v.driver} is outside", if (v.canText) "Opens Messages with the text ready" else "Their number can't get texts", minHeight = 68.dp,
                leading = { BlobIcon(NdShapes.gem, 44.dp, Nd.chip, NdIcons.message, 22.dp, Nd.ink) },
                trailing = { NdIcon(NdIcons.chevronRight, 20.dp, Nd.inkSoft) },
                onClick = if (v.canText) a.textRider else null,
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------
// 39 Cancel trip (a bottom sheet)

data class CancelView(
    val title: String,
    val sub: String,
    val reasons: List<String>,
    val reason: Int,
    val rider: String,
    val driver: String?,
    val textRider: Boolean,
    val canText: Boolean,
    val textPreview: String,
    val canCancel: Boolean,
    val busy: Boolean,
)

class CancelActions(
    val keep: () -> Unit = {},
    val reason: (Int) -> Unit = {},
    val textRider: () -> Unit = {},
    val cancel: () -> Unit = {},
)

internal val cancelReasons = listOf("Rider didn't come out", "Rider changed mind", "Booked twice", "Driver can't get there", "Other")

@Composable
fun CancelTripScreen(key: CancelTrip) {
    val nav = LocalNavigator.current
    val context = LocalContext.current
    val run = rememberRunner()
    val ride = rememberLoad(key.rideId) { Api.ride(key.rideId) }
    var reason by rememberSaveable { mutableIntStateOf(0) }
    var textRider by rememberSaveable { mutableStateOf(true) }
    val r = ride.data
    if (r == null) { LoadingPage(ride.error != null, { nav.back() }) { ride.refresh() }; return }
    val canText = r.callerPhone != null && !Fmt.isLandline(r.callerPhone)
    val why = cancelReasons[reason]
    val message = "Nova Taxis: your trip from ${r.pickupName} to ${r.dropoffName} is cancelled (${why.lowercase()}). Call us to rebook."
    val driver = r.driverName?.let { Fmt.firstName(it) }
    CancelTripContent(
        CancelView(
            title = "Cancel ${Fmt.firstName(r.callerName)}'s trip?",
            sub = if (!r.isDispatched) "Booked in the rider app, so the rider or driver cancels it there"
            else "${r.pickupName} → ${r.dropoffName}" + (if (r.arrivedAt != null && driver != null) " · $driver waited ${Fmt.minutesSince(r.arrivedAt)} min" else ""),
            reasons = cancelReasons, reason = reason, rider = Fmt.firstName(r.callerName), driver = driver,
            textRider = textRider && canText, canText = canText, textPreview = "“${message.removePrefix("Nova Taxis: ")}”",
            canCancel = r.isDispatched && r.status in listOf("scheduled", "requested", "accepted", "arriving", "no_drivers", "expired"),
            busy = run.busy,
        ),
        CancelActions(
            keep = { nav.back() },
            reason = { reason = it },
            textRider = { textRider = !textRider },
            cancel = {
                run.run("Trip cancelled") {
                    Api.cancelDispatch(key.rideId, why)
                    if (textRider && canText) Phone.text(context, r.callerPhone, message)
                    nav.reset(Desk); nav.go(Trips)
                }
            },
        ),
    )
}

@Composable
fun CancelTripContent(v: CancelView, a: CancelActions) {
    Box(Modifier.fillMaxSize().background(Nd.card)) {
        Box(Modifier.fillMaxSize().clickable(onClickLabel = "Keep trip", onClick = a.keep))
        if (LocalNdPreview.current) NdStatusBar()
        Column(
            Modifier.align(Alignment.BottomCenter).widthIn(max = 560.dp).fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 36.dp, topEnd = 36.dp)).background(Nd.bg)
                .padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = ndBottomInset()),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(Modifier.align(Alignment.CenterHorizontally).size(36.dp, 4.dp).clip(CircleShape).background(Nd.line))
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                T(v.title, nd(24, 1000, Nd.ink, 28))
                T(v.sub, nd(14, 600, Nd.inkSoft))
            }
            NdLabel("Why")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                v.reasons.forEachIndexed { i, r -> NdChip(r, i == v.reason, { a.reason(i) }) }
            }
            NdGroup {
                NdGroupRow(
                    0, 3, "No-show fee", "Drivers charge it from the driver app", minHeight = 64.dp,
                    leading = { BlobIcon(NdShapes.gem, 40.dp, Nd.coralSoft, NdIcons.cash, 20.dp, Nd.coralInk) },
                    trailing = { NdTag("Driver app", Nd.chip, Nd.ink) },
                )
                NdGroupRow(
                    1, 3, "Text ${v.rider} why", if (v.canText) v.textPreview else "Their number can't get texts", minHeight = 64.dp,
                    leading = { BlobIcon(NdShapes.puffy, 40.dp, Nd.indigoSoft, NdIcons.message, 20.dp, Nd.indigoInk) },
                    trailing = { NdSwitch(v.textRider, Modifier.alpha(if (v.canText) 1f else .6f), on = Nd.indigo) },
                    onClick = if (v.canText) a.textRider else null,
                )
                NdGroupRow(
                    2, 3, v.driver?.let { "Frees $it for the next trip" } ?: "No driver assigned", "Happens automatically on cancel", minHeight = 64.dp,
                    leading = { BlobIcon(NdShapes.cookie, 40.dp, Nd.voltSoft, NdIcons.car, 20.dp, Nd.voltSoftInk) },
                    trailing = { NdTag(if (v.driver != null) "Automatic" else "None", Nd.voltSoft, Nd.voltSoftInk) },
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NdButton("Keep trip", a.keep, Modifier.weight(1f), kind = Btn.Field, height = 56.dp, fontSize = 16)
                Row(
                    Modifier.weight(1.3f).height(56.dp).clip(CircleShape).background(Nd.red)
                        .clickable(enabled = v.canCancel && !v.busy, role = Role.Button, onClick = a.cancel).alpha(if (v.canCancel) 1f else .6f),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (v.busy) LoadingIndicator(Modifier.size(28.dp), color = Nd.white)
                    else { NdIcon(NdIcons.close, 20.dp, Nd.white, 2.4f); T("Cancel trip", nd(16, 900, Nd.white)) }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// 40 Give to another driver

data class FreeDriver(val id: String, val initials: String, val name: String, val sub: String, val eta: String?)

data class ReassignView(
    val sub: String,
    val title: String,
    val line: String,
    val drivers: List<FreeDriver>,
    val loading: Boolean,
    val note: String,
    val canGive: Boolean,
    val busy: Boolean,
)

class ReassignActions(
    val back: () -> Unit = {},
    val give: (FreeDriver) -> Unit = {},
    val everyone: () -> Unit = {},
)

@Composable
fun ReassignScreen(key: Reassign) {
    val nav = LocalNavigator.current
    val run = rememberRunner()
    val ride = rememberLoad(key.rideId) { Api.ride(key.rideId) }
    val r = ride.data
    val drivers = rememberLoad(r?.id, r?.productId, pollMs = 10_000) {
        r?.let { Api.dispatchDrivers(LatLng(it.pickupLat, it.pickupLng), it.productId) }
    }
    if (r == null) { LoadingPage(ride.error != null, { nav.back() }) { ride.refresh() }; return }
    val current = r.driverName?.let { Fmt.firstName(it) }
    val free = drivers.data.orEmpty().filter { it.free && it.id != r.driverId }.sortedBy { it.distanceMeters ?: Long.MAX_VALUE }
    val pickup = r.scheduledAt?.let { "Pickup ${Fmt.dayTime(it)}" } ?: if (r.arrivedAt != null) "Driver was at the pickup" else "Pickup now"
    ReassignContent(
        ReassignView(
            sub = "${r.callerName} · ${r.pickupName} → ${r.dropoffName}",
            title = current?.let { "Taking it off $it" } ?: "No driver yet",
            line = "$pickup · ${productName(r.productId)} · ${Fmt.money(r.fareCents, r.currency)} ${payWord(r.paymentMethod)}",
            drivers = free.map { d ->
                FreeDriver(
                    d.id, Fmt.initials(d.name), d.name,
                    listOfNotNull(d.vehicle, d.plate).joinToString(" · ").ifBlank { d.products.joinToString(", ") { productName(it) } },
                    etaMinutes(d.distanceMeters)?.let { "$it min" },
                )
            },
            loading = drivers.data == null && drivers.error == null,
            note = if (r.isDispatched) "Phone bookings don't get an automatic text. Call ${Fmt.firstName(r.callerName)} with the new driver's car and plate."
            else "This trip was booked in the rider app, so Nova offers it again automatically. Manual reassignment is for phone bookings.",
            canGive = r.isDispatched, busy = run.busy,
        ),
        ReassignActions(
            back = { nav.back() },
            give = { d -> run.run("Given to ${Fmt.firstName(d.name)}") { Api.reassign(r.id, d.id, null); nav.back() } },
            everyone = { run.run("Offered to every driver") { Api.reassign(r.id, null, null); nav.back() } },
        ),
    )
}

@Composable
fun ReassignContent(v: ReassignView, a: ReassignActions) {
    NdPage(top = 44.dp, gap = 10.dp, bottomSpace = 40.dp) {
        NdBackHeader("Give to another driver", v.sub, a.back)
        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(32.dp)).background(Nd.coralSoft)) {
            BackBlob(NdShapes.puffy, 200.dp, Nd.coralInk, Alignment.TopEnd, 60.dp, (-60).dp, alpha = .16f)
            Row(Modifier.padding(18.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                BlobIcon(NdShapes.gem, 56.dp, Nd.coral, NdIcons.swap, 26.dp, Nd.white)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    T("NEEDS A NEW DRIVER", nd(12, 900, Nd.coralInk, 16, .8), Modifier.alpha(.85f))
                    T(v.title, nd(21, 1000, Nd.coralInk, 25))
                    T(v.line, nd(13, 700, Nd.coralInk, 18))
                }
            }
        }
        NdLabel("Free now, closest first", modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 2.dp))
        NdGroup {
            if (v.loading) NdGroupRow(0, 1, "Looking for free drivers…", null, minHeight = 70.dp)
            else if (v.drivers.isEmpty()) NdGroupRow(
                0, 1, "No free drivers for this ride", "Offer it to every driver instead", minHeight = 70.dp,
                leading = { BlobIcon(NdShapes.gem, 44.dp, Nd.chip, NdIcons.megaphone, 22.dp, Nd.ink) },
                trailing = { NdPill("Offer", Nd.volt, Nd.voltInk, { if (v.canGive && !v.busy) a.everyone() }, Modifier.alpha(if (v.canGive && !v.busy) 1f else .4f), height = 40.dp, hPad = 16.dp, fontSize = 13) },
            )
            val shapes = listOf(NdShapes.puffy, NdShapes.flower, NdShapes.gem, NdShapes.cookie)
            if (!v.loading) v.drivers.forEachIndexed { i, d ->
                val best = i == 0
                NdGroupRow(
                    i, v.drivers.size, d.name, d.sub, minHeight = 70.dp,
                    leading = { BlobText(shapes[i % shapes.size], 44.dp, if (best) Nd.voltSoft else Nd.chip, if (best) Nd.voltSoftInk else Nd.ink, d.initials) },
                    trailing = {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (d.eta != null) Column(Modifier.padding(end = 4.dp), horizontalAlignment = Alignment.End) {
                                T(d.eta, nd(18, 1000, Nd.ink, 20, wide = true))
                                T("away", nd(11, 800, Nd.inkSoft))
                            }
                            NdPill(
                                "Give", if (best) Nd.volt else Nd.field, if (best) Nd.voltInk else Nd.ink,
                                { if (v.canGive && !v.busy) a.give(d) }, Modifier.alpha(if (v.canGive && !v.busy) 1f else .4f), height = 40.dp, hPad = 16.dp, fontSize = 13,
                            )
                        }
                    },
                )
            }
        }
        if (v.canGive && v.drivers.isNotEmpty()) {
            NdButton(
                "Offer to every free driver",
                onClick = a.everyone,
                modifier = Modifier.fillMaxWidth(),
                kind = Btn.Tonal,
                height = 52.dp,
                fontSize = 15,
                icon = NdIcons.send,
                enabled = !v.busy,
                busy = v.busy,
            )
        }
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Nd.indigoSoft).padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BlobIcon(NdShapes.puffy, 36.dp, Nd.bg, NdIcons.message, 18.dp, Nd.indigo)
            T(v.note, nd(13, 700, Nd.indigoInk, 18), Modifier.weight(1f))
        }
    }
}

// ---------------------------------------------------------------------------------------------
// 19 Calls

data class CallLine(
    val id: String,
    val title: String,
    val sub: String,
    val tag: String?,
    val tagBg: Color,
    val tagInk: Color,
    val initials: String,
    val named: Boolean,
    val callBack: Boolean,
)

data class CallsView(
    val sub: String,
    val tabs: List<String>,
    val tab: Int,
    val first: String?,
    val top: List<CallLine>,
    val earlierLabel: String?,
    val earlier: List<CallLine>,
    val empty: String,
    val error: String? = null,
)

class CallsActions(
    val tab: (Int) -> Unit = {},
    val search: () -> Unit = {},
    val log: () -> Unit = {},
    val start: () -> Unit = {},
    val callBack: (CallLine) -> Unit = {},
    val open: (CallLine) -> Unit = {},
    val retry: () -> Unit = {},
)

private fun DeskCall.line(callBack: Boolean, times: Int): CallLine {
    val named = !callerName.isNullOrBlank()
    val who = callerName?.takeIf { it.isNotBlank() } ?: Fmt.phone(phone)
    val (tag, bg, ink) = when {
        outcome == "missed" && times > 1 -> Triple("Called $times times", Nd.redSoft, Nd.redInk)
        outcome == "missed" -> Triple("Missed", Nd.redSoft, Nd.redInk)
        outcome == "booked" -> Triple("Booked", Nd.voltSoft, Nd.voltSoftInk)
        outcome == "info" -> Triple("Asked a question", Nd.chip, Nd.ink)
        outcome == "dropped" -> Triple("Dropped", Nd.redSoft, Nd.redInk)
        direction == "out" -> Triple("Called them", Nd.indigoSoft, Nd.indigoInk)
        else -> Triple("Other", Nd.chip, Nd.ink)
    }
    val sub = if (outcome == "missed") listOf("Missed", Fmt.ago(startedAt)).filter { it.isNotBlank() }.joinToString(" · ")
    else listOfNotNull(Fmt.time(startedAt).ifBlank { null }, durationSeconds?.let { Fmt.clock(it.toLong()) }, adminName.takeIf { it.isNotBlank() }?.let { Fmt.firstName(it) }).joinToString(" · ")
    val digits = Fmt.phone(phone).filter { it.isDigit() }
    return CallLine(id, who, sub, tag, bg, ink, if (named) Fmt.initials(who) else digits.take(2), named, callBack)
}

@Composable
fun CallsScreen() {
    val nav = LocalNavigator.current
    val context = LocalContext.current
    val run = rememberRunner()
    val calls = rememberLoad(pollMs = 20_000) { Api.calls(limit = 200) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var logging by remember { mutableStateOf(false) }
    val list = calls.data.orEmpty()
    val byId = list.associateBy { it.id }
    val missed = list.unansweredMissed()
    val missedIds = missed.map { it.id }.toSet()
    val times = list.filter { it.outcome == "missed" }.groupingBy { it.phone }.eachCount()
    val today = list.filter { isToday(it.startedAt) }
    fun lines(l: List<DeskCall>) = l.map { it.line(it.id in missedIds, times[it.phone] ?: 1) }
    val loading = calls.data == null && calls.error == null
    val err = if (calls.data == null) calls.error?.friendly() else null
    val answered = today.count { it.direction == "in" && it.outcome != "missed" }
    val booked = today.count { it.outcome == "booked" }
    val sub = "Today · $answered answered · $booked booked"
    val tabs = listOf("Missed ${missed.size}", "Today", "All")
    val view = when (tab) {
        0 -> CallsView(
            sub, tabs, 0, missed.firstOrNull()?.let { it.callerName?.takeIf { n -> n.isNotBlank() } ?: Fmt.phone(it.phone) }, lines(missed),
            "Earlier", lines(today.filter { it.id !in missedIds }.take(20)),
            if (loading) "Loading calls…" else "No one to call back", err,
        )
        1 -> CallsView(sub, tabs, 1, null, lines(today), null, emptyList(), if (loading) "Loading calls…" else "No calls today", err)
        else -> CallsView(sub, tabs, 2, null, lines(list), null, emptyList(), if (loading) "Loading calls…" else "No calls logged yet", err)
    }
    fun callBack(c: DeskCall) {
        Phone.dial(context, c.phone)
        CallLog.launchLog(LogCallRequest(phone = c.phone, callerName = c.callerName, direction = "out", outcome = "other", note = "Call back"))
    }
    CallsContent(
        view,
        CallsActions(
            tab = { tab = it },
            search = { nav.go(Search) },
            log = { logging = true },
            start = { missed.firstOrNull()?.let { callBack(it) } },
            callBack = { l -> byId[l.id]?.let { callBack(it) } },
            open = { l -> byId[l.id]?.let { c -> if (c.rideId != null) nav.go(TripDetail(c.rideId)) else nav.go(RiderProfile(phone = c.phone)) } },
            retry = { calls.refresh() },
        ),
    )
    if (logging) LogCallDialog(onDismiss = { logging = false }) { req ->
        logging = false
        run.run("Call logged") { Api.logCall(req); calls.refresh() }
    }
}

@Composable
fun CallsContent(v: CallsView, a: CallsActions) {
    NdPage(top = 44.dp, gap = 10.dp, bottomSpace = 120.dp) {
        NdBigHeader("Calls", v.sub) {
            NdIconButton(NdIcons.plus, "Log a call", a.log)
            NdIconButton(NdIcons.search, "Search calls", a.search)
        }
        NdTabs(v.tabs, v.tab, a.tab, check = true)
        if (v.error != null) NdGroup {
            NdGroupRow(
                0, 1, "Couldn't load calls", v.error, minHeight = 64.dp, bg = Nd.redSoft,
                leading = { NdSquareIcon(NdIcons.warning, Nd.red, Nd.white) },
                trailing = { NdPill("Try again", Nd.white, Nd.redInk, a.retry) },
            )
        } else {
            if (v.first != null) Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Nd.coralSoft).padding(start = 14.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BlobIcon(NdShapes.gem, 40.dp, Nd.bg, NdIcons.repeat, 20.dp, Nd.coral)
                Column(Modifier.weight(1f)) {
                    T("Call them back in turn", nd(15, 900, Nd.coralInk))
                    T("Oldest first. Starts with ${v.first}.", nd(13, 600, Nd.coralInk))
                }
                NdPill("Start", Nd.coral, Nd.white, a.start, height = 44.dp, hPad = 16.dp, fontSize = 14)
            }
            CallGroup(v.top, v.empty, a)
            if (v.earlierLabel != null && v.earlier.isNotEmpty()) {
                NdLabel(v.earlierLabel, modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 4.dp))
                CallGroup(v.earlier, null, a)
            }
        }
    }
}

@Composable
private fun CallGroup(lines: List<CallLine>, empty: String?, a: CallsActions) {
    NdGroup {
        if (lines.isEmpty() && empty != null) NdGroupRow(0, 1, empty, null, minHeight = 64.dp, leading = { NdSquareIcon(NdIcons.check, Nd.greenSoft, Nd.greenInk) })
        lines.forEachIndexed { i, l ->
            Row(
                Modifier.fillMaxWidth().clip(groupShape(i == 0, i == lines.lastIndex)).background(Nd.card).clickable { a.open(l) }
                    .heightIn(min = 76.dp).padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (l.named) BlobText(NdShapes.puffy, 44.dp, Nd.indigoSoft, Nd.indigoInk, l.initials)
                else BlobText(NdShapes.gem, 44.dp, Nd.chip, Nd.ink, l.initials)
                Column(Modifier.weight(1f)) {
                    T(l.title, nd(15, 900, Nd.ink), ellipsis = true)
                    T(l.sub, nd(13, 600, Nd.inkSoft), ellipsis = true)
                    if (l.tag != null) Box(
                        Modifier.padding(top = 3.dp).height(22.dp).clip(RoundedCornerShape(8.dp)).background(l.tagBg).padding(horizontal = 8.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) { T(l.tag, nd(11, 900, l.tagInk), maxLines = 1) }
                }
                if (l.callBack) NdPill("Call back", Nd.coralSoft, Nd.coralInk, { a.callBack(l) }, height = 44.dp, hPad = 14.dp, fontSize = 13, icon = NdIcons.phone, iconStroke = 2.4f)
                else NdIcon(NdIcons.chevronRight, 20.dp, Nd.inkSoft)
            }
        }
    }
}
