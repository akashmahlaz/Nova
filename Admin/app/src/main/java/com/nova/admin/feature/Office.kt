package com.nova.admin.feature

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.nova.admin.data.*
import com.nova.admin.navigation.*
import com.nova.admin.navigation.Broadcast
import com.nova.admin.platform.Notifier
import com.nova.admin.platform.Phone
import com.nova.admin.ui.components.LocalSnack
import com.nova.admin.ui.components.ReasonDialog
import com.nova.admin.ui.components.rememberRunner
import com.nova.admin.ui.nd.*
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import kotlinx.coroutines.launch

// ---------------------------------------------------------------------------------------------
// Pieces shared by the office screens (More, Today, Money, Fares, Team, SOS, Voice, Accounts,
// Activity), each copied from the Nova Desk canvas.

/** The canvas' figure tile (`flex: 1`, 24 dp corners, 12/14 padding): big figure, label, note. */
@Composable
private fun RowScope.FigureTile(figure: String, label: String, bg: Color, ink: Color, size: Int, note: String? = null, weight: Float = 1f) {
    Column(
        Modifier.weight(weight).fillMaxHeight().clip(RoundedCornerShape(24.dp)).background(bg).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        T(figure, nd(size, 1000, ink, size + 2, -1, wide = true), maxLines = 1)
        T(label, nd(13, 800, ink, 17))
        if (note != null) T(note, nd(12, 800, ink.copy(alpha = .8f)), ellipsis = true)
    }
}

/** A row of [FigureTile]s, all as tall as the tallest. */
@Composable
private fun FigureRow(content: @Composable RowScope.() -> Unit) =
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp), content = content)

/** A shape with an icon on it, the canvas' 40 / 44 dp badges. */
@Composable
private fun Badge(poly: NdPolygon, size: Dp, fill: Color, icon: NdIconData, ink: Color, iconSize: Dp = 20.dp) =
    BlobIcon(poly, size, fill, icon, iconSize, ink)

/** The plain note under a page (13 / 600, line 18). */
@Composable
private fun PageNote(text: String) = T(text, nd(13, 600, Nd.inkSoft, 18))

/** A muted dialog in the page colours with a coral Save. */
@Composable
internal fun NdDialog(title: String, confirm: String, enabled: Boolean, busy: Boolean, onDismiss: () -> Unit, onConfirm: () -> Unit, content: @Composable ColumnScope.() -> Unit) =
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Nd.bg,
        shape = RoundedCornerShape(28.dp),
        title = { T(title, nd(22, 1000, Nd.ink, 28)) },
        text = { Column(verticalArrangement = Arrangement.spacedBy(10.dp), content = content) },
        confirmButton = { NdButton(confirm, onConfirm, height = 48.dp, fontSize = 15, enabled = enabled, busy = busy) },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )

private val clock12 = DateTimeFormatter.ofPattern("h:mm", Locale.ENGLISH)

/** "7 AM", "3 PM", "7:30 AM" from a saved "07:00". */
internal fun shiftLabel(hhmm: String): String = runCatching {
    val t = LocalTime.parse(hhmm)
    val h = if (t.hour % 12 == 0) 12 else t.hour % 12
    (if (t.minute == 0) "$h" else "$h:%02d".format(t.minute)) + if (t.hour < 12) " AM" else " PM"
}.getOrDefault(hhmm)

private fun startOfWeek(zone: ZoneId): Instant =
    LocalDate.now(zone).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).atStartOfDay(zone).toInstant()

private fun inThisWeek(iso: String?, zone: ZoneId = ZoneId.systemDefault()): Boolean =
    Fmt.instant(iso)?.let { !it.isBefore(startOfWeek(zone)) } ?: false

// ---------------------------------------------------------------------------------------------
// 28 More

data class MoreTile(val title: String, val sub: String, val icon: NdIconData, val shape: NdPolygon, val bg: Color, val ink: Color, val go: Route)

data class MoreView(
    val name: String,
    val role: String,
    val shift: String,
    val tiles: List<MoreTile>,
    val badges: Map<String, Int> = emptyMap(),
)

class MoreActions(
    val back: () -> Unit = {},
    val settings: () -> Unit = {},
    val endShift: () -> Unit = {},
    val go: (Route) -> Unit = {},
)

private data class MoreCounts(
    val tripsToday: Int, val cashCents: Long, val fromCents: Long?, val team: Int, val laterToday: Int, val sos: Int,
    val feedback: Int, val callsToday: Int,
)

@Composable
fun MoreScreen() {
    val nav = LocalNavigator.current
    val me = SessionStore.session?.user
    val load = rememberLoad(pollMs = 30_000) {
        val rides = Api.rides()
        val calls = runCatching { Api.calls(limit = 300) }.getOrDefault(emptyList())
        val areas = runCatching { Api.serviceAreas() }.getOrDefault(emptyList())
        val from = areas.firstOrNull { it.active }?.let { a -> runCatching { Api.areaPricing(a.id).rates.minOfOrNull { it.baseCents } }.getOrNull() }
        MoreCounts(
            rides.count { isToday(it.createdAt) },
            rides.filter { inThisWeek(it.createdAt) && it.status == "completed" && it.paymentMethod != "card" }.sumOf { it.fareCents },
            from,
            Api.users().count { it.role == "admin" && it.active },
            rides.count { it.status == "scheduled" && isToday(it.scheduledAt) },
            Api.sos().size,
            Api.tickets().count { it.status == "open" },
            calls.count { isToday(it.startedAt) && it.adminId == me?.id },
        )
    }
    var ending by remember { mutableStateOf(false) }
    val c = load.data
    val name = listOfNotNull(me?.firstName, me?.lastName).joinToString(" ").ifBlank { me?.email ?: "Dispatcher" }
    val zone = ZoneId.systemDefault()
    val left = runCatching { Duration.between(LocalTime.now(zone), LocalTime.parse(DeskPrefs.shiftEnd)) }.getOrNull()
    val shift = listOfNotNull(
        left?.takeIf { !it.isNegative }?.let { "%d:%02d left".format(it.toHours(), it.toMinutesPart()) },
        c?.let { "${it.callsToday} calls taken" },
    ).joinToString(" · ").ifBlank { "Shift ${shiftLabel(DeskPrefs.shiftStart)} to ${shiftLabel(DeskPrefs.shiftEnd)}" }
    val dash = "…"
    MoreContent(
        MoreView(
            name = name,
            role = "Dispatcher · ${shiftLabel(DeskPrefs.shiftStart)} to ${shiftLabel(DeskPrefs.shiftEnd)}",
            shift = shift,
            tiles = moreTiles(
                today = c?.let { "${it.tripsToday} trips" } ?: dash,
                money = c?.let { "${Fmt.money(it.cashCents)} cash out" } ?: dash,
                fares = c?.fromCents?.let { "From ${Fmt.money(it)}" } ?: "Prices by area",
                team = c?.let { "${it.team} on the team" } ?: dash,
                later = c?.let { "${it.laterToday} today" } ?: dash,
                sos = c?.let { if (it.sos == 0) "All calm" else "${it.sos} alert${if (it.sos == 1) "" else "s"}" } ?: dash,
                sosOn = (c?.sos ?: 0) > 0,
            ),
            badges = mapOf("Feedback" to (c?.feedback ?: 0)),
        ),
        MoreActions(back = { nav.tab(DeskTab.Desk) }, settings = { nav.go(Settings) }, endShift = { ending = true }, go = { nav.go(it) }),
    )
    if (ending) androidx.compose.material3.AlertDialog(
        onDismissRequest = { ending = false },
        containerColor = Nd.bg,
        title = { T("End your shift?", nd(22, 1000, Nd.ink, 28)) },
        text = { T("You'll be signed out of Nova Desk on this phone.", nd(15, 600, Nd.inkSoft, 20)) },
        confirmButton = { NdButton("End shift", { ending = false; signOutAndLeave(nav) }, height = 48.dp, fontSize = 15) },
        dismissButton = { TextButton(onClick = { ending = false }) { Text("Cancel") } },
    )
}

internal fun moreTiles(today: String, money: String, fares: String, team: String, later: String, sos: String, sosOn: Boolean) = listOf(
    MoreTile("Today", today, NdIcons.chart, NdShapes.cookie, Nd.indigoSoft, Nd.indigoInk, Reports),
    MoreTile("Money", money, NdIcons.wallet, NdShapes.gem, Nd.voltSoft, Nd.voltSoftInk, Money),
    MoreTile("Fares", fares, NdIcons.tag, NdShapes.puffy, Nd.card, Nd.ink, Fares),
    MoreTile("Team", team, NdIcons.people, NdShapes.flower, Nd.card, Nd.ink, Team),
    MoreTile("Later", later, NdIcons.calendar, NdShapes.gem, Nd.card, Nd.ink, Later),
    MoreTile("Safety", sos, NdIcons.info, NdShapes.burst, if (sosOn) Nd.redSoft else Nd.card, if (sosOn) Nd.redInk else Nd.ink, Sos()),
)

private val smallTiles = listOf(
    Triple("Accounts", NdIcons.building, Accounts as Route),
    Triple("Activity", NdIcons.history, Activity),
    Triple("Lost items", NdIcons.box, LostProperty),
    Triple("Feedback", NdIcons.star, Feedback),
    Triple("Tell drivers", NdIcons.megaphone, Broadcast),
    Triple("Queues", NdIcons.plane, Queues),
)

@Composable
fun MoreContent(v: MoreView, a: MoreActions) {
    NdPage(top = 44.dp, gap = 10.dp, bottomSpace = 110.dp) {
        NdBackHeader("More", null, a.back) { NdIconButton(NdIcons.sun, "Settings", a.settings) }
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(32.dp)).background(Nd.coralSoft).padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BlobText(NdShapes.gem, 60.dp, Nd.coral, Nd.white, initialsOf(v.name))
            Column(Modifier.weight(1f)) {
                T(v.name, nd(20, 1000, Nd.coralInk, 24), ellipsis = true)
                T(v.role, nd(13, 700, Nd.coralInk))
                T(v.shift, nd(13, 700, Nd.coralInk, wide = true), Modifier.padding(top = 2.dp), ellipsis = true)
            }
            NdPill("End shift", Nd.coral, Nd.white, a.endShift, height = 44.dp, hPad = 14.dp, fontSize = 13)
        }
        v.tiles.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { t ->
                    Row(
                        Modifier.weight(1f).height(76.dp).clip(RoundedCornerShape(24.dp)).background(t.bg)
                            .clickable(role = Role.Button) { a.go(t.go) }.padding(horizontal = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Badge(t.shape, 40.dp, Nd.bg, t.icon, t.ink)
                        Column(Modifier.weight(1f)) {
                            T(t.title, nd(15, 900, t.ink, 19), ellipsis = true)
                            T(t.sub, nd(12, 700, t.ink.copy(alpha = .8f), 16), ellipsis = true)
                        }
                    }
                }
            }
        }
        smallTiles.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { (title, icon, route) ->
                    Box(Modifier.weight(1f).height(70.dp).clip(RoundedCornerShape(20.dp)).background(Nd.card).clickable(role = Role.Button) { a.go(route) }) {
                        Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            NdIcon(icon, 22.dp, Nd.ink)
                            T(title, nd(12, 900, Nd.ink), maxLines = 1)
                        }
                        val n = v.badges[title] ?: 0
                        if (n > 0) Box(
                            Modifier.align(Alignment.TopEnd).padding(8.dp).heightIn(min = 18.dp).widthIn(min = 18.dp).clip(CircleShape).background(Nd.red).padding(horizontal = 5.dp),
                            contentAlignment = Alignment.Center,
                        ) { T("$n", nd(11, 900, Nd.white)) }
                    }
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().height(64.dp).clip(RoundedCornerShape(24.dp)).background(Nd.dark)
                .clickable(role = Role.Button) { a.go(Voice) }.padding(horizontal = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Badge(NdShapes.flower, 40.dp, Nd.volt, NdIcons.sparkle, Nd.voltInk)
            Column(Modifier.weight(1f)) {
                T("Nova Voice", nd(15, 900, Nd.chipSoft))
                T("AI that answers calls with you · later", nd(12, 700, Nd.chipSoft.copy(alpha = .8f)), ellipsis = true)
            }
            NdIcon(NdIcons.chevronRight, 20.dp, Nd.chipSoft)
        }
    }
}

// ---------------------------------------------------------------------------------------------
// 29 Today

data class HourBar(val label: String, val height: Float, val peak: Boolean, val busy: Boolean)

data class ReportsView(
    val sub: String,
    val fares: String,
    val faresNote: String,
    val answer: Pair<String, String>,
    val answerNote: String,
    val pickup: Pair<String, String>,
    val pickupNote: String,
    val busiest: String,
    val bars: List<HourBar>,
    val small: List<Pair<String, String>>,
    val loading: Boolean = false,
)

@Composable
fun ReportsScreen() {
    val nav = LocalNavigator.current
    val zone = ZoneId.systemDefault()
    val data = rememberLoad(pollMs = 60_000) { val all = Api.rides(); Triple(all.filter { isToday(it.createdAt) }, Api.calls(limit = 300).filter { isToday(it.startedAt) }, all) }
    val now = java.time.ZonedDateTime.now(zone)
    val d = data.data
    val view = if (d == null) ReportsView(
        sub = Fmt.day(Instant.now().toString()), fares = "…", faresNote = if (data.error != null) "Couldn't load today" else "Loading today",
        answer = "–" to "average call", answerNote = "", pickup = "–" to "to pickup", pickupNote = "", busiest = "", bars = emptyList(),
        small = emptyList(), loading = true,
    ) else {
        val (rides, calls, all) = d
        val done = rides.filter { it.status == "completed" }
        // Same weekday last week, up to the same time of day.
        val lastWeekStart = now.minusWeeks(1).toLocalDate().atStartOfDay(zone).toInstant()
        val lastWeekNow = now.minusWeeks(1).toInstant()
        val lastWeek = all.filter { r -> Fmt.instant(r.createdAt)?.let { !it.isBefore(lastWeekStart) && it.isBefore(lastWeekNow) } == true && r.status == "completed" }
        val change = if (lastWeek.isEmpty()) null else Math.round((done.sumOf { it.fareCents } - lastWeek.sumOf { it.fareCents }) * 100.0 / lastWeek.sumOf { it.fareCents }.coerceAtLeast(1))
        val dayName = now.dayOfWeek.getDisplayName(java.time.format.TextStyle.FULL, Locale.ENGLISH)
        val talked = calls.mapNotNull { it.durationSeconds }.filter { it > 0 }
        val avgCall = if (talked.isEmpty()) "–" else talked.average().toLong().let { if (it < 60) "$it s" else "${(it + 30) / 60} min" }
        val waits = rides.filter { it.scheduledAt == null }.mapNotNull { r ->
            val a = Fmt.instant(r.createdAt); val b = Fmt.instant(r.arrivedAt)
            if (a != null && b != null && b.isAfter(a)) Duration.between(a, b).toMinutes() else null
        }
        val toPickup = if (waits.isEmpty()) "–" else "${Math.round(waits.average())} min"
        val start = runCatching { LocalTime.parse(DeskPrefs.shiftStart).hour }.getOrDefault(7)
        val byHour = calls.groupBy { Fmt.instant(it.startedAt)?.atZone(zone)?.hour ?: -1 }
        val hours = (start until start + 8).map { it % 24 to (byHour[it % 24]?.size ?: 0) }
        val max = hours.maxOf { it.second }.coerceAtLeast(1)
        val peak = hours.maxByOrNull { it.second }?.takeIf { it.second > 0 }
        fun h12(h: Int) = if (h % 12 == 0) 12 else h % 12
        fun ampm(h: Int) = if (h < 12) "AM" else "PM"
        ReportsView(
            sub = "${now.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH))} · up to ${Fmt.time(Instant.now().toString())}",
            fares = Fmt.money(done.sumOf { it.fareCents }),
            faresNote = "${done.size} trips" + (change?.let { " · ${if (it >= 0) "up" else "down"} ${kotlin.math.abs(it)}% on last $dayName" } ?: ""),
            answer = avgCall to "average call", answerNote = "${calls.size} calls today",
            pickup = toPickup to "to pickup", pickupNote = "Goal: under 8 min",
            busiest = peak?.let { "Busiest ${h12(it.first)}–${h12(it.first + 1)} ${ampm(it.first + 1)} · ${it.second}" } ?: "No calls yet",
            bars = hours.map { (h, n) -> HourBar("${h12(h)}", n.toFloat() / max, peak?.first == h, n * 2 >= max && n > 0) },
            small = listOf(
                "${calls.count { it.outcome == "missed" }}" to "calls missed",
                "${rides.count { it.status == "cancelled" }}" to "trips cancelled",
                "${rides.count { it.dispatched }}" to "phone bookings",
            ),
        )
    }
    ReportsContent(view) { nav.back() }
}

@Composable
fun ReportsContent(v: ReportsView, back: () -> Unit) {
    NdPage(top = 44.dp, gap = 10.dp, bottomSpace = 40.dp) {
        NdBackHeader("Today", v.sub, back) { NdChip("Today", true, {}) }
        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(32.dp)).background(Nd.coral)) {
            BackBlob(NdShapes.burst, 220.dp, Nd.white, Alignment.TopEnd, 60.dp, (-70).dp, .14f)
            Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                T("FARES SO FAR", nd(12, 900, Nd.white.copy(alpha = .85f), 16, .8))
                T(v.fares, nd(56, 1000, Nd.white, 58, -2, wide = true), maxLines = 1)
                T(v.faresNote, nd(14, 700, Nd.white), ellipsis = true)
            }
        }
        FigureRow {
            FigureTile(v.answer.first, v.answer.second, Nd.indigoSoft, Nd.indigoInk, 32, v.answerNote)
            FigureTile(v.pickup.first, v.pickup.second, Nd.voltSoft, Nd.voltSoftInk, 32, v.pickupNote)
        }
        NdSection(radius = 28.dp, gap = 10.dp) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
                T("Calls by hour", nd(15, 900, Nd.ink))
                T(v.busiest, nd(12, 800, Nd.inkSoft))
            }
            Row(
                Modifier.fillMaxWidth().height(116.dp).semantics { contentDescription = "Calls by hour. ${v.busiest}" },
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                v.bars.forEach { b ->
                    Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.Bottom)) {
                        val hot = b.peak || b.busy
                        Box(
                            Modifier.fillMaxWidth().height((96f * b.height).dp.coerceAtLeast(4.dp)).clip(RoundedCornerShape(if (hot) 12.dp else 8.dp))
                                .background(if (b.peak) Nd.coral else if (b.busy) Nd.coralSoft else Nd.chip),
                        )
                        T(b.label, nd(11, 800, Nd.inkSoft))
                    }
                }
            }
        }
        if (v.small.isNotEmpty()) FigureRow {
            v.small.forEachIndexed { i, (n, label) ->
                val warn = i == 0 && n != "0"
                FigureTile(n, label, if (warn) Nd.redSoft else Nd.card, if (warn) Nd.redInk else Nd.ink, 28)
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// 30 Money

data class CashLine(val driverId: String, val initials: String, val shape: NdPolygon, val name: String, val sub: String, val amount: String, val owed: CashDriver? = null)
data class FailedCard(val rideId: String, val rider: String, val sub: String)

data class MoneyView(
    val cash: String,
    val cashNote: String,
    val card: String,
    val payout: String,
    val payoutNote: String,
    val lines: List<CashLine>,
    val failed: List<FailedCard> = emptyList(),
    val cardsOff: Boolean = false,
    val loading: Boolean = false,
)

class MoneyActions(
    val back: () -> Unit = {},
    val driver: (String) -> Unit = {},
    val trip: (String) -> Unit = {},
    val retry: (String) -> Unit = {},
    val settle: (CashDriver) -> Unit = {},
)

@Composable
fun MoneyScreen() {
    val nav = LocalNavigator.current
    val run = rememberRunner()
    val load = rememberLoad { Api.payments() to Api.rides() }
    val owedLoad = rememberLoad { Api.cash() }
    var settling by remember { mutableStateOf<CashDriver?>(null) }
    settling?.let { who ->
        SettleCashDialog(who, run.busy, { settling = null }) { kind, cents, note ->
            run.run {
                val out = Api.settleCash(who.driverId, kind, cents, who.currency, note)
                settling = null
                owedLoad.refresh()
                run.say(if (out.balanceCents > 0) "${Fmt.firstName(who.name)} still owes ${Fmt.money(out.balanceCents, out.currency)}" else "${Fmt.firstName(who.name)} is settled")
            }
        }
    }
    val owed = owedLoad.data?.drivers.orEmpty().filter { it.balanceCents > 0 }
    val d = load.data
    val view = if (d == null) MoneyView("…", if (load.error != null) "Couldn't load money" else "Loading", "…", "Friday payout", "", emptyList(), loading = true)
    else {
        val (p, rides) = d
        val t = p.totals.firstOrNull()
        val cash = rides.filter { inThisWeek(it.createdAt) && it.status == "completed" && it.paymentMethod != "card" }
        val waiting = p.drivers.filter { it.waitingCents > 0 }
        MoneyView(
            cash = Fmt.money(cash.sumOf { it.fareCents }),
            cashNote = "From ${cash.size} cash trip${if (cash.size == 1) "" else "s"}",
            card = Fmt.money(t?.chargedCents ?: 0L, t?.currency ?: "NZD"),
            payout = "Friday payout",
            payoutNote = "${Fmt.money(waiting.sumOf { it.waitingCents })} to ${waiting.size} driver${if (waiting.size == 1) "" else "s"}, less their cash",
            lines = owed.map { o ->
                val name = o.name.ifBlank { "Driver" }
                CashLine(
                    o.driverId, initialsOf(name), shapeFor(o.driverId), name,
                    "${o.trips} cash trip${if (o.trips == 1) "" else "s"} · " + if (o.payoutsEnabled) "comes off card payouts" else "no payout setup yet",
                    Fmt.money(o.balanceCents, o.currency), o,
                )
            },
            failed = p.trips.filter { it.riderState == "failed" }.map {
                FailedCard(it.rideId, it.riderName, "${it.dropoffName} · ${Fmt.money(it.fareCents, it.currency)}" + (it.failureCode?.let { c -> " · ${c.replace('_', ' ')}" } ?: ""))
            },
            cardsOff = !p.stripeEnabled,
        )
    }
    MoneyContent(view, MoneyActions(
        back = { nav.back() }, driver = { nav.go(DriverProfile(it)) }, trip = { nav.go(TripDetail(it)) },
        retry = { id -> run.run("Tried the card again") { Api.retryPayment(id); load.refresh() } },
        settle = { settling = it },
    ))
}

@Composable
fun MoneyContent(v: MoneyView, a: MoneyActions) {
    NdPage(top = 44.dp, gap = 10.dp, bottomSpace = 40.dp) {
        NdBackHeader("Money", "This week · pays out Friday", a.back)
        if (v.cardsOff) NdSection(bg = Nd.amberSoft, pad = PaddingValues(horizontal = 14.dp, vertical = 12.dp)) {
            T("Card payments aren't switched on for Nova yet.", nd(13, 800, Nd.amber, 18))
        }
        FigureRow {
            FigureTile(v.cash, "Cash with drivers", Nd.coralSoft, Nd.coralInk, 30, v.cashNote)
            FigureTile(v.card, "Card and accounts", Nd.indigoSoft, Nd.indigoInk, 30, "Paid to Nova")
        }
        NdSection(pad = PaddingValues(horizontal = 14.dp, vertical = 12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Badge(NdShapes.gem, 40.dp, Nd.bg, NdIcons.wallet, Nd.coral)
                Column(Modifier.weight(1f)) {
                    T(v.payout, nd(15, 900, Nd.ink))
                    T(v.payoutNote, nd(13, 600, Nd.ink))
                }
                T("Owner approves", nd(13, 900, Nd.inkSoft))
            }
        }
        if (v.failed.isNotEmpty()) {
            NdLabel("Card didn't go through", modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 2.dp))
            NdGroup {
                v.failed.forEachIndexed { i, f ->
                    PersonRow(i, v.failed.size, f.rider, f.sub, 68.dp, leading = { Badge(NdShapes.burst, 44.dp, Nd.redSoft, NdIcons.warning, Nd.redInk, 22.dp) },
                        trailing = { NdPill("Retry", Nd.coralSoft, Nd.coralInk, { a.retry(f.rideId) }, height = 40.dp, hPad = 14.dp, fontSize = 13) },
                        onClick = { a.trip(f.rideId) })
                }
            }
        }
        NdLabel("Cash owed to Nova", modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 2.dp))
        NdGroup {
            if (v.lines.isEmpty()) EmptyRow(if (v.loading) "Loading cash owed" else "No driver owes cash", NdIcons.cash)
            v.lines.forEachIndexed { i, l ->
                PersonRow(i, v.lines.size, l.name, l.sub, 68.dp,
                    leading = { BlobText(l.shape, 44.dp, Nd.voltSoft, Nd.voltSoftInk, l.initials) },
                    trailing = {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            T(l.amount, nd(17, 1000, Nd.ink, wide = true))
                            l.owed?.let { o -> NdPill("Settle", Nd.coralSoft, Nd.coralInk, { a.settle(o) }, height = 40.dp, hPad = 14.dp, fontSize = 13) }
                        }
                    },
                    onClick = { a.driver(l.driverId) })
            }
        }
        PageNote("Nova's fees on cash trips come off each driver's next card payout by itself. Use Settle when a driver pays Nova directly or you let it go. Refunds and fare changes are on each card trip, under the three dots.")
    }
}

@Composable
private fun SettleCashDialog(o: CashDriver, busy: Boolean, onDismiss: () -> Unit, onSend: (kind: String, cents: Long, note: String) -> Unit) {
    var waive by remember { mutableStateOf(false) }
    var amount by remember { mutableStateOf("%.2f".format(Locale.ENGLISH, o.balanceCents / 100.0)) }
    var note by remember { mutableStateOf("") }
    val cents = amount.replace("$", "").trim().toDoubleOrNull()?.let { Math.round(it * 100) }
    val ok = cents != null && cents in 1..o.balanceCents && note.trim().length >= 3
    NdDialog(if (waive) "Waive cash owed" else "Record cash paid", if (waive) "Waive" else "Record", ok, busy, onDismiss, {
        onSend(if (waive) "waived" else "paid", cents!!, note.trim())
    }) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NdButton("Paid", { waive = false }, Modifier.weight(1f), kind = if (waive) Btn.Field else Btn.Tonal, height = 44.dp, fontSize = 14)
            NdButton("Waive", { waive = true }, Modifier.weight(1f), kind = if (waive) Btn.Tonal else Btn.Field, height = 44.dp, fontSize = 14)
        }
        T(
            "${o.name.ifBlank { "This driver" }} owes ${Fmt.money(o.balanceCents, o.currency)}. " +
                if (waive) "Nova lets this amount go, and it won't come off their payouts." else "Use this when they've paid Nova directly, so it won't come off their payouts too.",
            nd(13, 600, Nd.inkSoft, 18),
        )
        NdInputField("Amount", amount, { amount = it.take(10) }, "0.00", NdIcons.cash, type = KeyboardType.Decimal)
        NdInputField("Note (goes in the activity log)", note, { note = it.take(200) }, if (waive) "Goodwill after a bad week" else "Paid at the office", NdIcons.edit)
    }
}

// ---------------------------------------------------------------------------------------------
// 31 Fares and areas

data class FareLine(val product: RateCard, val title: String, val sub: String, val icon: NdIconData, val hot: Boolean)

data class FaresView(
    val areas: List<AdminServiceArea>,
    val area: AdminServiceArea?,
    val lines: List<FareLine>,
    val busy: Boolean,
    val busySub: String,
    val loading: Boolean = false,
)

class FaresActions(
    val back: () -> Unit = {},
    val pick: (String) -> Unit = {},
    val edit: (RateCard) -> Unit = {},
    val toggleArea: () -> Unit = {},
)

private fun productIcon(id: String, name: String): Pair<NdIconData, Boolean> {
    val k = (id + " " + name).lowercase()
    return when {
        "electric" in k || "ev" == id.lowercase() -> NdIcons.sparkle to true
        "comfort" in k || "premium" in k -> NdIcons.star to false
        "xl" in k || "van" in k || "6" in k -> NdIcons.people to false
        "access" in k || "wheel" in k -> NdIcons.wheelchair to false
        else -> NdIcons.car to false
    }
}

@Composable
fun FaresScreen() {
    val nav = LocalNavigator.current
    val run = rememberRunner()
    val areas = rememberLoad { Api.serviceAreas() }
    var picked by rememberSaveable { mutableStateOf<String?>(null) }
    val area = areas.data?.let { list -> list.firstOrNull { it.id == picked } ?: list.firstOrNull { it.active } ?: list.firstOrNull() }
    val pricing = rememberLoad(area?.id) { area?.let { Api.areaPricing(it.id) } }
    var editing by remember { mutableStateOf<RateCard?>(null) }
    var toggling by remember { mutableStateOf(false) }
    val pr = pricing.data
    val view = FaresView(
        areas = areas.data.orEmpty(),
        area = area,
        lines = pr?.rates.orEmpty().map { rc ->
            val (icon, hot) = productIcon(rc.productId, rc.productName)
            val cur = pr!!.currency
            FareLine(rc, rc.productName.ifBlank { rc.productId }, "${Fmt.money(rc.baseCents, cur)} + ${Fmt.money(rc.perKmCents, cur)}/km · min ${Fmt.money(rc.minimumCents, cur)}", icon, hot)
        },
        busy = (pr?.rules?.maxSurge ?: 1.0) > 1.0,
        busySub = pr?.rules?.maxSurge?.let { if (it <= 1.0) "Off · callers always get the normal fare" else "Up to ×${"%.1f".format(it)} when it's busy" } ?: "",
        loading = pr == null && pricing.error == null,
    )
    FaresContent(view, FaresActions(back = { nav.back() }, pick = { picked = it }, edit = { editing = it }, toggleArea = { toggling = true }))
    editing?.let { rc ->
        RateCardDialog(rc, run.busy, onDismiss = { editing = null }) { card, why ->
            val id = area?.id ?: return@RateCardDialog
            run.run("Fare saved") { Api.updateRateCard(id, card, why); pricing.refresh(); editing = null }
        }
    }
    if (toggling && area != null) ReasonDialog(
        if (area.active) "Stop taking trips in ${area.name}?" else "Start taking trips in ${area.name}?",
        if (area.active) "Stop" else "Start", hint = if (area.active) "Riders there won't be able to book. Why?" else "Why now?",
        destructive = area.active, minLength = 0, onDismiss = { toggling = false },
    ) { _ ->
        toggling = false
        run.run("Saved") { Api.setAreaActive(area.id, !area.active); areas.refresh() }
    }
}

@Composable
fun FaresContent(v: FaresView, a: FaresActions) {
    NdPage(top = 44.dp, gap = 10.dp, bottomSpace = 40.dp) {
        NdBackHeader("Fares and areas", "Changes need Bhavya's OK", a.back)
        if (v.areas.size > 1) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            v.areas.forEach { ar -> NdChip(ar.name, ar.id == v.area?.id, { a.pick(ar.id) }) }
        }
        Box(Modifier.fillMaxWidth().height(148.dp).clip(RoundedCornerShape(28.dp)).background(Nd.mapWater).semantics { contentDescription = "Map of ${v.area?.name ?: "Nova's areas"}" }) {
            Stage(358.dp, 148.dp) {
                Art {
                    svgPath("M0 40 C60 20 90 60 140 50 S220 10 260 30 S330 70 358 50 V148 H0z", Nd.mapLand)
                    svgPath("M40 70 C80 50 140 80 170 70 S250 55 300 90 L280 140 H60z", Nd.coral, alpha = .18f)
                    svgPath("M40 70 C80 50 140 80 170 70 S250 55 300 90 L280 140 H60z", Nd.coral, 2f, dash = floatArrayOf(6f, 6f), alpha = .18f)
                    svgPath("M220 100 l40 -10 l20 30 l-50 12z", Nd.indigo, alpha = .25f)
                    svgPath("M220 100 l40 -10 l20 30 l-50 12z", Nd.indigo, 2f, alpha = .25f)
                }
            }
            Box(Modifier.padding(start = 14.dp, top = 12.dp).height(28.dp).clip(CircleShape).background(Nd.bg).padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
                T(v.area?.name ?: "Loading areas", nd(12, 900, Nd.ink), maxLines = 1)
            }
            v.area?.let { ar ->
                Row(
                    Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = 12.dp).height(28.dp).clip(CircleShape)
                        .background(if (ar.active) Nd.indigo else Nd.red).clickable(role = Role.Switch, onClick = a.toggleArea).padding(horizontal = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    NdIcon(if (ar.active) NdIcons.flag else NdIcons.close, 14.dp, Nd.white)
                    T(if (ar.active) "Taking trips" else "Not taking trips", nd(12, 900, Nd.white), maxLines = 1)
                }
            }
        }
        NdGroup {
            if (v.lines.isEmpty()) EmptyRow(if (v.loading) "Loading fares" else "No fares set for this area", NdIcons.tag)
            v.lines.forEachIndexed { i, l ->
                PersonRow(i, v.lines.size, l.title, l.sub, 64.dp,
                    leading = { Badge(NdShapes.gem, 44.dp, if (l.hot) Nd.voltSoft else Nd.chip, l.icon, if (l.hot) Nd.voltSoftInk else Nd.ink, 22.dp) },
                    trailing = { NdIcon(NdIcons.edit, 20.dp, Nd.inkSoft) },
                    onClick = { a.edit(l.product) })
            }
        }
        NdGroup {
            PersonRow(0, 1, "Busy-time prices", v.busySub, 64.dp,
                leading = { Badge(NdShapes.gem, 40.dp, Nd.coralSoft, NdIcons.chart, Nd.coralInk) },
                trailing = { NdSwitch(v.busy) })
        }
    }
}

@Composable
private fun RateCardDialog(rc: RateCard, busy: Boolean, onDismiss: () -> Unit, onSave: (RateCard, String) -> Unit) {
    fun d(c: Long) = "%.2f".format(c / 100.0)
    var base by remember { mutableStateOf(d(rc.baseCents)) }
    var km by remember { mutableStateOf(d(rc.perKmCents)) }
    var min by remember { mutableStateOf(d(rc.perMinCents)) }
    var minimum by remember { mutableStateOf(d(rc.minimumCents)) }
    var booking by remember { mutableStateOf(d(rc.bookingFeeCents)) }
    var why by remember { mutableStateOf("") }
    fun c(s: String) = s.replace("$", "").trim().toDoubleOrNull()?.let { Math.round(it * 100) }
    val ok = listOf(base, km, min, minimum, booking).all { (c(it) ?: -1) >= 0 } && why.trim().length >= 3
    NdDialog(rc.productName.ifBlank { rc.productId }, "Save", ok, busy, onDismiss, {
        onSave(rc.copy(baseCents = c(base)!!, perKmCents = c(km)!!, perMinCents = c(min)!!, minimumCents = c(minimum)!!, bookingFeeCents = c(booking)!!), why.trim())
    }) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NdInputField("Start", base, { base = it }, "0.00", NdIcons.flag, Modifier.weight(1f), KeyboardType.Decimal)
            NdInputField("Per km", km, { km = it }, "0.00", NdIcons.map, Modifier.weight(1f), KeyboardType.Decimal)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NdInputField("Per minute", min, { min = it }, "0.00", NdIcons.timer, Modifier.weight(1f), KeyboardType.Decimal)
            NdInputField("Lowest", minimum, { minimum = it }, "0.00", NdIcons.tag, Modifier.weight(1f), KeyboardType.Decimal)
        }
        NdInputField("Booking fee", booking, { booking = it }, "0.00", NdIcons.cash, type = KeyboardType.Decimal)
        NdInputField("Why (goes in the activity log)", why, { why = it.take(200) }, "Bhavya's OK on the phone", NdIcons.edit)
    }
}

// ---------------------------------------------------------------------------------------------
// 32 Team

data class TeamLine(val id: String, val initials: String, val shape: NdPolygon, val fill: Color, val ink: Color, val name: String, val sub: String, val on: Boolean, val status: String)

data class TeamView(val lines: List<TeamLine>, val can: List<Pair<String, Boolean>>, val loading: Boolean = false)

class TeamActions(val back: () -> Unit = {}, val invite: () -> Unit = {}, val open: (TeamLine) -> Unit = {})

internal val teamCan = listOf(
    "Answer calls, book and send trips" to true,
    "Call riders and drivers" to true,
    "Change fares and approve drivers" to true,
    "Refund card trips and lower fares" to true,
    "Payouts to drivers (Bhavya, in Stripe)" to false,
)

@Composable
fun TeamScreen() {
    val nav = LocalNavigator.current
    val run = rememberRunner()
    val me = SessionStore.session?.user?.id
    val team = rememberLoad { Api.users().filter { it.role == "admin" } }
    var inviting by remember { mutableStateOf(false) }
    var managing by remember { mutableStateOf<AdminUser?>(null) }
    val fills = listOf(Nd.coralSoft to Nd.coralInk, Nd.indigoSoft to Nd.indigoInk, Nd.chip to Nd.ink, Nd.voltSoft to Nd.voltSoftInk)
    val list = team.data.orEmpty().sortedWith(compareByDescending<AdminUser> { it.id == me }.thenByDescending { it.active }.thenBy { it.name })
    val view = TeamView(
        lines = list.mapIndexed { i, u ->
            val (f, ink) = if (u.id == me) Nd.coral to Nd.white else fills[i % fills.size]
            TeamLine(
                u.id, initialsOf(u.name), shapeFor(u.id), f, ink, u.name.ifBlank { u.email ?: "Admin" },
                listOfNotNull("Admin", if (u.id == me) "you" else u.email ?: Fmt.phone(u.phone).ifBlank { null }).joinToString(" · "),
                u.active, if (u.active) "Can sign in" else "Off",
            )
        },
        can = teamCan,
        loading = team.data == null && team.error == null,
    )
    TeamContent(view, TeamActions(back = { nav.back() }, invite = { inviting = true }, open = { l -> if (l.id != me) managing = list.firstOrNull { it.id == l.id } }))
    if (inviting) InviteDialog(run.busy, onDismiss = { inviting = false }) { first, last, email ->
        run.run("$first can sign in with $email") {
            Api.createUser(Api.NewUser(firstName = first, lastName = last, email = email, role = "admin")); team.refresh(); inviting = false
        }
    }
    managing?.let { u ->
        ReasonDialog(
            if (u.active) "Stop ${Fmt.firstName(u.name)} signing in?" else "Let ${Fmt.firstName(u.name)} sign in again?",
            if (u.active) "Stop" else "Allow", hint = "Why", destructive = u.active, minLength = 3, onDismiss = { managing = null },
        ) { why ->
            managing = null
            run.run("Saved") { if (u.active) Api.deactivateUser(u.id, why) else Api.reactivateUser(u.id, why); team.refresh() }
        }
    }
}

@Composable
fun TeamContent(v: TeamView, a: TeamActions) {
    NdPage(top = 44.dp, gap = 10.dp, bottomSpace = 40.dp) {
        NdBackHeader("Team", "Who can use Nova Desk", a.back) {
            NdPill("Invite", Nd.coralSoft, Nd.coralInk, a.invite, height = 48.dp, hPad = 16.dp, fontSize = 14, icon = NdIcons.personAdd, iconStroke = 2.4f)
        }
        NdGroup {
            if (v.lines.isEmpty()) EmptyRow(if (v.loading) "Loading the team" else "Nobody on the team yet", NdIcons.people)
            v.lines.forEachIndexed { i, l ->
                PersonRow(i, v.lines.size, l.name, l.sub, 64.dp,
                    leading = { BlobText(l.shape, 44.dp, l.fill, l.ink, l.initials) },
                    trailing = {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            val c = if (l.on) Nd.green else Nd.inkSoft
                            Box(Modifier.size(8.dp).clip(CircleShape).background(if (l.on) Nd.green else Nd.inkMute))
                            T(l.status, nd(12, 800, c))
                        }
                    },
                    onClick = { a.open(l) })
            }
        }
        NdSection(gap = 8.dp) {
            NdLabel("What everyone on the team can do")
            v.can.forEach { (text, ok) ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    NdIcon(if (ok) NdIcons.check else NdIcons.close, 18.dp, if (ok) Nd.green else Nd.red, 2.6f)
                    T(text, nd(14, 700, Nd.ink))
                }
            }
        }
        PageNote("Nova has one admin role for now, so there's no separate dispatcher level. Tap someone to stop them signing in.")
    }
}

@Composable
private fun InviteDialog(busy: Boolean, onDismiss: () -> Unit, onInvite: (String, String, String) -> Unit) {
    var first by remember { mutableStateOf("") }
    var last by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    NdDialog("Invite to Nova Desk", "Invite", first.isNotBlank() && email.contains('@'), busy, onDismiss, { onInvite(first.trim(), last.trim(), email.trim()) }) {
        NdInputField("First name", first, { first = it.take(40) }, "Kiri", NdIcons.person)
        NdInputField("Last name", last, { last = it.take(40) }, "Toa", NdIcons.person)
        NdInputField("Work email", email, { email = it.trim().take(80) }, "name@novataxis.co.nz", NdIcons.mail, type = KeyboardType.Email)
        T("They sign in with a code sent to this email.", nd(13, 600, Nd.inkSoft, 18))
    }
}

// ---------------------------------------------------------------------------------------------
// 33 Driver SOS

data class SosView(
    val id: String,
    val kicker: String,
    val title: String,
    val where: String,
    val tripTitle: String?,
    val tripSub: String,
    val first: String,
    val canCall: Boolean,
    val more: Int = 0,
)

class SosActions(
    val call: () -> Unit = {},
    val emergency: () -> Unit = {},
    val map: () -> Unit = {},
    val close: () -> Unit = {},
    val next: () -> Unit = {},
    val back: () -> Unit = {},
)

@Composable
fun SosScreen(key: Sos) {
    val nav = LocalNavigator.current
    val context = LocalContext.current
    val run = rememberRunner()
    val list = rememberLoad(pollMs = 5_000) { Api.sos() }
    var index by rememberSaveable { mutableIntStateOf(0) }
    var closing by remember { mutableStateOf<SosIncident?>(null) }
    val all = list.data.orEmpty().sortedByDescending { it.id == key.incidentId }
    val s = all.getOrNull(index.coerceIn(0, (all.size - 1).coerceAtLeast(0)))
    val ride = rememberLoad(s?.rideId) { s?.rideId?.let { Api.ride(it) } }
    if (s == null) {
        NdPage(top = 44.dp, gap = 12.dp) {
            NdBackHeader("Safety", if (list.data == null) "Checking for alerts" else "Nothing open", { nav.back() })
            NdGroup { EmptyRow(if (list.error != null) "Couldn't check for alerts" else if (list.data == null) "Checking" else "No open alerts. When a rider or driver presses SOS it shows here and rings loud.", NdIcons.shield) }
        }
        return
    }
    val r = ride.data
    val first = Fmt.firstName(s.userName.ifBlank { "Someone" })
    SosContent(
        SosView(
            id = s.id,
            kicker = "${if (s.role == "driver") "Driver" else "Rider"} SOS · ${Fmt.ago(s.createdAt)}",
            title = "$first needs help",
            where = if (s.lat != null && s.lng != null) "Open where they are on the map" else "No location sent",
            tripTitle = r?.let { "${if (s.role == "driver") it.riderName else it.driverName ?: "No driver"} · ${it.pickupName} → ${it.dropoffName}" },
            tripSub = r?.let { listOfNotNull(it.vehicle, "Nova doesn't record audio from the car").joinToString(" · ") } ?: "Not on a trip",
            first = first,
            canCall = s.userPhone != null,
            more = all.size - 1,
        ),
        SosActions(
            call = { Phone.dial(context, s.userPhone) },
            emergency = { Phone.emergency(context) },
            map = { if (s.lat != null && s.lng != null) runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, "geo:${s.lat},${s.lng}?q=${s.lat},${s.lng}".toUri())) } },
            close = { closing = s },
            next = { index = (index + 1) % all.size.coerceAtLeast(1) },
            back = { nav.back() },
        ),
    )
    closing?.let { c ->
        ReasonDialog("Close this alert?", "Close", hint = "What happened", minLength = 3, onDismiss = { closing = null }) { note ->
            closing = null; run.run("Alert closed") { Api.closeSos(c.id, note); Notifier.clearSos(context, c.id); index = 0; list.refresh() }
        }
    }
}

@Composable
fun SosContent(v: SosView, a: SosActions) {
    Box(Modifier.fillMaxSize().background(Nd.redSoft)) {
        BackBlob(NdShapes.burst, 560.dp, Nd.bg, Alignment.TopStart, (-85).dp, (-170).dp, .55f)
        if (LocalNdPreview.current) NdStatusBar()
        Column(Modifier.fillMaxSize().ndTop(4.dp).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(64.dp), contentAlignment = Alignment.Center) {
                    Box(Modifier.matchParentSize().ndPulse().clip(CircleShape).background(Nd.red.copy(alpha = .5f)))
                    BlobIcon(NdShapes.burst, 64.dp, Nd.red, NdIcons.info, 28.dp, Nd.white)
                }
                Column(Modifier.weight(1f)) {
                    T(v.kicker.uppercase(), nd(13, 900, Nd.redInk, tracking = .8))
                    T(v.title, nd(28, 1000, Nd.redInk, 32), ellipsis = true)
                }
                if (v.more > 0) NdPill("${v.more} more", Nd.bg, Nd.redInk, a.next, height = 36.dp, hPad = 12.dp, fontSize = 13)
            }
            Box(
                Modifier.fillMaxWidth().height(200.dp).clip(RoundedCornerShape(32.dp)).background(Nd.mapLand)
                    .clickable(role = Role.Button, onClickLabel = v.where, onClick = a.map),
            ) {
                Stage(358.dp, 200.dp) {
                    Art {
                        svgPath("M-10 140 C 80 120 150 160 230 130 S 340 70 380 80", Nd.white, 18f)
                        svgPath("M200 -10 L 180 210", Nd.white, 12f)
                        svgPath("M40 16 H110 A20 20 0 0 1 130 36 V66 A20 20 0 0 1 110 86 H40 A20 20 0 0 1 20 66 V36 A20 20 0 0 1 40 16Z", Nd.mapPark)
                    }
                    Box(Modifier.at(168.dp, 104.dp).size(56.dp).ndPulse().clip(CircleShape).background(Nd.red))
                    BlobIcon(NdShapes.cookie, 48.dp, Nd.red, NdIcons.car, 22.dp, Nd.white, modifier = Modifier.at(172.dp, 108.dp))
                }
                Row(
                    Modifier.align(Alignment.BottomCenter).padding(12.dp).fillMaxWidth().heightIn(min = 44.dp).clip(RoundedCornerShape(16.dp)).background(Nd.bg).padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    NdIcon(NdIcons.pin, 18.dp, Nd.ink)
                    T(v.where, nd(13, 800, Nd.ink), ellipsis = true)
                }
                // The 3 dp red ring drawn over the map's edge.
                Box(Modifier.matchParentSize().border3())
            }
            NdSection(bg = Nd.bg, gap = 4.dp) {
                NdLabel(if (v.tripTitle != null) "On a trip with" else "Trip")
                T(v.tripTitle ?: "Not on a trip right now", nd(16, 900, Nd.ink), ellipsis = true)
                T(v.tripSub, nd(13, 600, Nd.inkSoft))
            }
        }
        Column(
            Modifier.align(Alignment.BottomCenter).padding(start = 16.dp, end = 16.dp, bottom = ndBottomInset()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NdPill("Call ${v.first}", Nd.dark, Nd.chipSoft, a.call, Modifier.weight(1f).alpha(if (v.canCall) 1f else .5f), height = 60.dp, hPad = 20.dp, fontSize = 16, icon = NdIcons.phone, iconStroke = 2.4f)
                NdPill("Call 111", Nd.red, Nd.white, a.emergency, Modifier.weight(1f), height = 60.dp, hPad = 20.dp, fontSize = 17, icon = NdIcons.info, iconStroke = 2.4f)
            }
            Box(
                Modifier.fillMaxWidth().height(52.dp).clip(CircleShape).ndRing(Nd.redInk).clickable(role = Role.Button, onClick = a.close),
                contentAlignment = Alignment.Center,
            ) { T("It's sorted · close the alert", nd(16, 900, Nd.redInk)) }
        }
    }
}

private fun Modifier.border3() = this.then(Modifier.drawWithRing(Nd.red, 3.dp, 32.dp))
private fun Modifier.ndRing(color: Color) = this.then(Modifier.drawWithRing(color, 1.5.dp, 999.dp))

private fun Modifier.drawWithRing(color: Color, width: Dp, radius: Dp): Modifier =
    this.then(Modifier.border(width, color, RoundedCornerShape(radius)))

// ---------------------------------------------------------------------------------------------
// 34 Nova Voice (later)

@Composable
fun VoiceScreen() {
    val nav = LocalNavigator.current
    val snack = LocalSnack.current
    val scope = rememberCoroutineScope()
    VoiceContent(back = { nav.back() }) { scope.launch { snack.showSnackbar("Nova Voice isn't switched on yet. This is how it will look.") } }
}

@Composable
fun VoiceContent(back: () -> Unit = {}, soon: () -> Unit = {}) {
    Box(Modifier.fillMaxSize().background(Nd.bg)) {
        if (LocalNdPreview.current) NdStatusBar()
        Column(Modifier.fillMaxSize().ndTop(4.dp).padding(horizontal = 16.dp)) {
            Row(Modifier.fillMaxWidth().height(56.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                NdIconButton(NdIcons.back, "Back", back)
                T("Nova Voice", nd(26, 1000, Nd.ink, 30, -.4), Modifier.weight(1f))
                Box(Modifier.height(32.dp).clip(CircleShape).background(Nd.indigoSoft).padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
                    T("Coming later", nd(12, 900, Nd.indigoInk))
                }
            }
            VSpace(12.dp)
            Box(Modifier.fillMaxWidth().height(236.dp).clip(RoundedCornerShape(32.dp)).background(Nd.dark).semantics { contentDescription = "Example of a call that Nova Voice answers" }) {
                Blob(NdShapes.flower, 120.dp, Nd.volt, Modifier.align(Alignment.TopCenter).padding(top = 22.dp).ndSpin())
                Box(Modifier.align(Alignment.TopCenter).padding(top = 52.dp).size(60.dp), contentAlignment = Alignment.Center) { NdIcon(NdIcons.ear, 30.dp, Nd.dark) }
                T("Talking with +64 22 318 0907 · 0:41", nd(13, 800, Nd.chipSoft.copy(alpha = .75f), align = TextAlign.Center), Modifier.fillMaxWidth().padding(top = 152.dp))
                T("“Can I get a cab from the train station to Karori, about five?”", nd(17, 900, Nd.chipSoft, 22, align = TextAlign.Center), Modifier.fillMaxWidth().padding(top = 176.dp, start = 20.dp, end = 20.dp))
            }
            VSpace(12.dp)
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Nd.card).padding(horizontal = 18.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    NdIcon(NdIcons.sparkle, 18.dp, Nd.coral); T("Trip so far", nd(14, 900, Nd.coral))
                }
                listOf(NdIcons.pin to "Wellington Station, Bunny Street", NdIcons.flag to "Karori, street not given yet", NdIcons.clock to "Today at 5:00 PM · Go · about $24").forEach { (icon, text) ->
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        NdIcon(icon, 18.dp, Nd.ink); T(text, nd(15, 800, Nd.ink), ellipsis = true)
                    }
                }
                T("Still asking: street in Karori, and a name for the booking.", nd(12, 700, Nd.inkSoft, 16))
            }
            VSpace(30.dp)
            NdPill("Take over the call", Nd.coral, Nd.white, soon, Modifier.fillMaxWidth(), height = 64.dp, radius = 22.dp, fontSize = 17, weight = 1000, icon = NdIcons.headset, iconSize = 22.dp, gap = 10.dp)
            VSpace(8.dp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    Modifier.weight(1f).height(52.dp).clip(RoundedCornerShape(18.dp, 8.dp, 8.dp, 18.dp)).background(Nd.field).clickable(role = Role.Button, onClick = soon),
                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically,
                ) { NdIcon(NdIcons.ear, 18.dp, Nd.ink); T("Listen only", nd(14, 900, Nd.ink)) }
                Row(
                    Modifier.weight(1f).height(52.dp).clip(RoundedCornerShape(8.dp, 18.dp, 18.dp, 8.dp)).background(Nd.field).clickable(role = Role.Button, onClick = soon),
                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically,
                ) { NdIcon(NdIcons.check, 18.dp, Nd.ink); T("Approve trip", nd(14, 900, Nd.ink)) }
            }
            VSpace(8.dp)
            T("Nova Voice books nothing by itself. Every trip waits for your Approve. This is an example: it needs a phone line Nova controls and Bhavya's OK on recording calls.", nd(12, 700, Nd.inkSoft, 16), Modifier.padding(horizontal = 4.dp))
        }
    }
}

// ---------------------------------------------------------------------------------------------
// 43 Accounts

@Composable
fun AccountsScreen() {
    val nav = LocalNavigator.current
    AccountsContent { nav.back() }
}

@Composable
fun AccountsContent(back: () -> Unit = {}) {
    NdPage(top = 44.dp, gap = 10.dp, bottomSpace = 40.dp) {
        NdBackHeader("Accounts", "Pay by invoice · sent on the 1st", back)
        FigureRow {
            FigureTile("$0", "To invoice", Nd.coralSoft, Nd.coralInk, 30, "No accounts yet")
            FigureTile("0", "Over limit", Nd.card, Nd.ink, 30, "Nothing to chase", weight = .7f)
        }
        NdGroup {
            NdGroupRow(0, 1, "No business accounts yet", "Nova doesn't send invoices yet. Hospitals and offices that pay monthly will show here.", minHeight = 66.dp,
                leading = { Badge(NdShapes.gem, 44.dp, Nd.coralSoft, NdIcons.building, Nd.coralInk) })
        }
        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Nd.indigoSoft)) {
            BackBlob(NdShapes.flower, 150.dp, Nd.indigo, Alignment.TopEnd, 40.dp, (-50).dp, .25f)
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Badge(NdShapes.puffy, 40.dp, Nd.indigo, NdIcons.hand, Nd.white)
                    Column {
                        T("Total Mobility riders", nd(17, 1000, Nd.indigoInk, 21))
                        T("Card holders pay part, the council pays the rest", nd(13, 700, Nd.indigoInk))
                    }
                }
                T("Type their card number on the booking. The fare splits by itself and the council's share goes on a monthly claim.", nd(13, 700, Nd.indigoInk, 18))
                Row(
                    Modifier.height(26.dp).clip(CircleShape).background(Nd.bg).padding(horizontal = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically,
                ) { NdIcon(NdIcons.warning, 14.dp, Nd.indigo); T("Only if Nova joins the scheme", nd(12, 900, Nd.indigo)) }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// 44 Activity

data class ActivityLine(val id: String, val time: String, val who: String, val initials: String, val what: String, val note: String?, val tag: String?, val shape: NdPolygon, val fill: Color, val ink: Color)

data class ActivityView(val chip: Int, val me: String, val lines: List<ActivityLine>, val loading: Boolean = false, val wider: String? = null)

class ActivityActions(val back: () -> Unit = {}, val chip: (Int) -> Unit = {}, val wider: (String?) -> Unit = {})

private val moneyActions = listOf("service_area.rate_card", "service_area.pricing_rules", "pricing.rule_saved", "pricing.rule_reset", "payment.retried")
private val peopleActions = listOf("user.created", "user.deactivated", "user.reactivated", "user.role_changed", "user.updated", "media.deleted")

private fun tagFor(action: String): String? = when (action) {
    "service_area.rate_card" -> "Fare change"
    "service_area.pricing_rules", "pricing.rule_saved", "pricing.rule_reset" -> "Price rules"
    "payment.retried" -> "Card retried"
    "user.deactivated" -> "Blocked"
    "user.role_changed" -> "Role change"
    else -> null
}

@Composable
fun ActivityScreen() {
    val nav = LocalNavigator.current
    val me = SessionStore.session?.user
    val log = rememberLoad { Api.audit(limit = 300) }
    var chip by rememberSaveable { mutableIntStateOf(0) }
    var wider by rememberSaveable { mutableStateOf<String?>(null) }
    val all = log.data.orEmpty()
    val list = all.filter { e ->
        val keep = when (chip) {
            0 -> isToday(e.createdAt)
            1 -> e.action in moneyActions
            2 -> e.action in peopleActions
            3 -> e.adminId == me?.id
            else -> true
        }
        keep && when (wider) {
            "Trips" -> e.targetType == "ride"
            "Drivers" -> e.action == "drivers.broadcast" || e.targetType in listOf("driver", "media")
            "Safety" -> e.action.startsWith("sos") || e.action.startsWith("support") || e.action.startsWith("lost_item")
            else -> true
        }
    }
    val zone = ZoneId.systemDefault()
    ActivityContent(
        ActivityView(
            chip = chip,
            me = me?.firstName?.ifBlank { null } ?: "Me",
            lines = list.map { e ->
                val who = Fmt.firstName(e.adminName.ifBlank { "Someone" })
                val mine = e.adminId == me?.id
                val tag = tagFor(e.action)
                ActivityLine(
                    e.id,
                    Fmt.instant(e.createdAt)?.atZone(zone)?.let { t -> if (chip == 0) t.format(clock12) else t.format(DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)) } ?: "",
                    who, initialsOf(e.adminName.ifBlank { who }), e.summary.replaceFirstChar { it.lowercase() }, e.reason?.let { "Reason: $it" }, tag,
                    shapeFor(e.adminId), if (tag != null && !mine) Nd.coral else if (mine) Nd.coralSoft else Nd.chip,
                    if (tag != null && !mine) Nd.white else if (mine) Nd.coralInk else Nd.ink,
                )
            },
            loading = log.data == null && log.error == null,
            wider = wider,
        ),
        ActivityActions(back = { nav.back() }, chip = { chip = if (chip == it) 4 else it }, wider = { wider = it }),
    )
}

@Composable
fun ActivityContent(v: ActivityView, a: ActivityActions) {
    var menu by remember { mutableStateOf(false) }
    NdPage(top = 44.dp, gap = 10.dp, bottomSpace = 40.dp) {
        NdBackHeader("Activity", "Who did what · kept for 2 years", a.back) {
            Box {
                NdIconButton(NdIcons.filter, "Filter activity", { menu = true }, bg = if (v.wider != null) Nd.coralSoft else Nd.field, ink = if (v.wider != null) Nd.coralInk else Nd.ink)
                DropdownMenu(menu, { menu = false }, containerColor = Nd.bg) {
                    listOf(null, "Trips", "Drivers", "Safety").forEach { w ->
                        DropdownMenuItem(text = { T(w ?: "Everything", nd(15, if (v.wider == w) 900 else 700, Nd.ink)) }, onClick = { menu = false; a.wider(w) })
                    }
                }
            }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NdChip("Today", v.chip == 0, { a.chip(0) })
            NdChip("Money", v.chip == 1, { a.chip(1) }, icon = NdIcons.cash)
            NdChip("People", v.chip == 2, { a.chip(2) }, icon = NdIcons.lock)
            NdChip(v.me, v.chip == 3, { a.chip(3) }, icon = NdIcons.person)
        }
        if (v.lines.isEmpty()) NdGroup { EmptyRow(if (v.loading) "Loading activity" else "Nothing here yet", NdIcons.history) }
        Column {
            v.lines.forEachIndexed { i, l ->
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    T(l.time, nd(12, 900, Nd.inkSoft, wide = true), Modifier.width(44.dp).padding(top = 10.dp), maxLines = 1)
                    Column(Modifier.fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                        BlobText(l.shape, 36.dp, l.fill, l.ink, l.initials)
                        if (i < v.lines.size - 1) Box(Modifier.padding(top = 4.dp).width(2.dp).weight(1f).background(Nd.line))
                    }
                    Column(Modifier.weight(1f).padding(top = 2.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        T(buildAnnotatedString {
                            withStyle(SpanStyle(fontWeight = FontWeight(1000))) { append(l.who) }
                            append(" "); append(l.what)
                        }, nd(14, 700, Nd.ink, 19))
                        if (l.note != null) T(l.note, nd(12, 700, Nd.inkSoft, 16))
                        if (l.tag != null) Box(Modifier.padding(top = 2.dp).height(26.dp).clip(CircleShape).background(Nd.redSoft).padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
                            T(l.tag, nd(12, 900, Nd.redInk))
                        }
                    }
                }
            }
        }
    }
}
