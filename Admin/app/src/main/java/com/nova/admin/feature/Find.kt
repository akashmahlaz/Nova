package com.nova.admin.feature

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nova.admin.data.*
import com.nova.admin.navigation.*
import com.nova.admin.ui.nd.*
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

// ---------------------------------------------------------------------------------------------
// 41 Search

/** One search hit. [badge] is initials for a person, or null for a trip (board icon). */
data class FindLine(
    val key: String,
    val title: String,
    val sub: AnnotatedString,
    val shape: NdPolygon,
    val badge: String?,
    val fill: Color,
    val ink: Color,
)

data class SearchView(
    val query: String,
    val chip: Int,
    val sections: List<Pair<String, List<FindLine>>>,
    val hint: String? = null,
    val loading: Boolean = false,
)

class SearchActions(
    val back: () -> Unit = {},
    val query: (String) -> Unit = {},
    val clear: () -> Unit = {},
    val chip: (Int) -> Unit = {},
    val open: (FindLine) -> Unit = {},
)

private val searchChips = listOf("All" to null, "Riders" to NdIcons.people, "Trips" to NdIcons.board, "Drivers" to NdIcons.car)

/**
 * [text] with the part that matches [needle] in bold: plain text first, then the same digits with
 * spaces between them ("021 44" finds "021 448 920").
 */
internal fun highlight(text: String, needle: String): AnnotatedString = buildAnnotatedString {
    val n = needle.trim()
    var start = -1
    var end = -1
    if (n.isNotEmpty()) {
        val i = text.lowercase().indexOf(n.lowercase())
        if (i >= 0) { start = i; end = i + n.length }
        else {
            val digits = n.filter { it.isDigit() }
            if (digits.length >= 3) {
                outer@ for (s in text.indices) {
                    if (!text[s].isDigit()) continue
                    var k = 0
                    var j = s
                    while (j < text.length && k < digits.length) {
                        val ch = text[j]
                        if (ch.isDigit()) { if (ch != digits[k]) continue@outer; k++ } else if (ch != ' ') continue@outer
                        j++
                    }
                    if (k == digits.length) { start = s; end = j; break }
                }
            }
        }
    }
    if (start < 0) { append(text); return@buildAnnotatedString }
    append(text.substring(0, start))
    withStyle(SpanStyle(fontWeight = FontWeight.Black, color = Nd.ink)) { append(text.substring(start, end)) }
    append(text.substring(end))
}

@Composable
fun SearchScreen() {
    val nav = LocalNavigator.current
    var q by rememberSaveable { mutableStateOf("") }
    var chip by rememberSaveable { mutableIntStateOf(0) }
    val data = rememberLoad {
        coroutineScope {
            val u = async { Api.users().filter { it.role == "rider" } }
            val d = async { Api.drivers() }
            val r = async { Api.rides() }
            Triple(u.await(), d.await(), r.await())
        }
    }
    val needle = q.trim().lowercase()
    val digits = needle.filter { it.isDigit() }
    val (users, drivers, rides) = data.data ?: Triple(emptyList(), emptyList(), emptyList())
    fun phoneMatch(p: String?) = digits.length >= 3 && p != null && (p.filter { it.isDigit() }.contains(digits) || Fmt.phone(p).filter { it.isDigit() }.contains(digits))
    val ready = needle.length >= 2
    val riders = if (!ready) emptyList() else users.filter { it.matches(needle) }.sortedByDescending { it.ridesCount }
    val ds = if (!ready) emptyList() else drivers.filter { it.name.lowercase().contains(needle) || phoneMatch(it.phone) || it.vehicle?.lowercase()?.contains(needle) == true }
    val riderIds = riders.map { it.id }.toSet()
    val ts = if (!ready) emptyList() else rides.filter {
        it.riderId in riderIds || (it.riderName ?: "").lowercase().contains(needle) || it.pickupName.lowercase().contains(needle) ||
            it.dropoffName.lowercase().contains(needle) || Fmt.shortId(it.id).lowercase().contains(needle)
    }.sortedByDescending { it.createdAt }
    val riderLines = riders.take(20).map { u ->
        FindLine("u:${u.id}:${u.phone ?: ""}", u.name, highlight("${Fmt.phone(u.phone).ifBlank { u.email ?: "No phone" }} · ${u.ridesCount} trips", q), shapeFor(u.id), initialsOf(u.name), Nd.indigoSoft, Nd.indigoInk)
    }
    val tripLines = ts.take(20).map { r ->
        FindLine(
            "t:${r.id}", "${Fmt.dayTime(r.scheduledAt ?: r.createdAt)} · ${r.riderName ?: "Rider"}",
            highlight("${r.pickupName} → ${r.dropoffName} · ${Fmt.money(r.fareCents, r.currency)}", q),
            NdShapes.gem, null, if (isToday(r.scheduledAt ?: r.createdAt)) Nd.coralSoft else Nd.chip, if (isToday(r.scheduledAt ?: r.createdAt)) Nd.coralInk else Nd.ink,
        )
    }
    val driverLines = ds.take(20).map { d ->
        FindLine("d:${d.userId}", d.name, highlight(listOfNotNull(d.vehicle, Fmt.phone(d.phone).ifBlank { null }).joinToString(" · ").ifBlank { "Driver" }, q), shapeFor(d.userId), initialsOf(d.name), Nd.voltSoft, Nd.voltSoftInk)
    }
    val sections = buildList {
        if ((chip == 0 || chip == 1) && riderLines.isNotEmpty()) add("Riders · ${riders.size}" to riderLines)
        if ((chip == 0 || chip == 2) && tripLines.isNotEmpty()) add("Trips · ${ts.size}" to tripLines)
        if ((chip == 0 || chip == 3) && driverLines.isNotEmpty()) add("Drivers · ${ds.size}" to driverLines)
    }
    SearchContent(
        SearchView(
            q, chip, sections,
            hint = when {
                data.error != null -> "Couldn't search just now"
                !ready -> "Type a name, a phone number, a place or a trip number"
                sections.isEmpty() -> "Nothing matches “$q”"
                else -> null
            },
            loading = ready && data.data == null && data.error == null,
        ),
        SearchActions(
            back = { nav.back() }, query = { q = it.take(60) }, clear = { q = "" }, chip = { chip = it },
            open = { l ->
                val parts = l.key.split(':')
                when (parts[0]) {
                    "u" -> nav.go(RiderProfile(userId = parts[1], phone = parts.getOrNull(2)?.ifBlank { null }))
                    "t" -> nav.go(TripDetail(parts[1]))
                    "d" -> nav.go(DriverProfile(parts[1]))
                }
            },
        ),
    )
}

@Composable
fun SearchContent(v: SearchView, a: SearchActions, focus: Boolean = true) {
    val requester = remember { FocusRequester() }
    if (focus && !LocalNdPreview.current) LaunchedEffect(Unit) { runCatching { requester.requestFocus() } }
    NdPage(top = 44.dp, gap = 10.dp, bottomSpace = 40.dp) {
        NdBackHeader("Search", null, a.back)
        val style = nd(17, 700, Nd.ink, 22, wide = true)
        Row(
            Modifier.fillMaxWidth().height(60.dp).clip(CircleShape).background(Nd.field).border(2.dp, Nd.coral, CircleShape)
                .padding(start = 18.dp, end = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            NdIcon(NdIcons.search, 22.dp, Nd.coral)
            BasicTextField(
                v.query, a.query, Modifier.weight(1f).focusRequester(requester),
                singleLine = true, textStyle = style, cursorBrush = SolidColor(Nd.coral),
                decorationBox = { inner ->
                    Box {
                        if (v.query.isEmpty()) T("Name, phone or place", style.copy(color = Nd.inkSoft), ellipsis = true)
                        inner()
                    }
                },
            )
            if (v.query.isNotEmpty()) NdIconButton(NdIcons.close, "Clear", a.clear, size = 44.dp, iconSize = 20.dp, bg = Nd.chip)
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            searchChips.forEachIndexed { i, (label, icon) -> NdChip(label, i == v.chip, { a.chip(i) }, icon) }
        }
        when {
            v.loading -> ListLoading()
            v.hint != null -> T(v.hint, nd(14, 700, Nd.inkSoft, 20), Modifier.padding(horizontal = 4.dp, vertical = 8.dp))
        }
        v.sections.forEach { (label, lines) ->
            NdLabel(label, modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 4.dp))
            NdGroup {
                lines.forEachIndexed { i, l -> FindRow(i, lines.size, l) { a.open(l) } }
            }
        }
    }
}

@Composable
private fun FindRow(index: Int, count: Int, l: FindLine, minHeight: Dp = 60.dp, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(groupShape(index == 0, index == count - 1)).background(Nd.card)
            .clickable(onClick = onClick).heightIn(min = minHeight).padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (l.badge != null) BlobText(l.shape, 40.dp, l.fill, l.ink, l.badge)
        else BlobIcon(l.shape, 40.dp, l.fill, NdIcons.board, 20.dp, l.ink)
        Column(Modifier.weight(1f)) {
            T(l.title, nd(15, 900, Nd.ink, 20), ellipsis = true)
            T(l.sub, nd(13, 600, Nd.inkSoft, 17), ellipsis = true)
        }
        NdIcon(NdIcons.chevronRight, 20.dp, Nd.inkSoft)
    }
}

// ---------------------------------------------------------------------------------------------
// 42 Alerts

data class AlertLine(
    val key: String,
    val title: String,
    val body: String,
    /** Shown as is, like "10:41 AM". */
    val time: String,
    val urgent: Boolean,
    val shape: NdPolygon,
    val icon: NdIconData,
    val fill: Color,
    val ink: Color,
    val go: Route? = null,
    val at: String = "",
)

data class InboxView(
    val sub: String,
    val tab: Int,
    val needs: Int,
    val urgent: List<AlertLine>,
    val earlier: List<AlertLine>,
    val loading: Boolean = false,
    val error: String? = null,
)

class InboxActions(
    val back: () -> Unit = {},
    val settings: () -> Unit = {},
    val tab: (Int) -> Unit = {},
    val open: (AlertLine) -> Unit = {},
    val retry: () -> Unit = {},
)

internal fun DeskBoard.alerts(all: Boolean): Pair<List<AlertLine>, List<AlertLine>> {
    val urgent = buildList {
        sos.filter { it.status == "open" }.forEach {
            add(AlertLine("s" + it.id, "${if (it.role == "driver") "Driver" else "Rider"} SOS: ${it.userName.ifBlank { Fmt.phone(it.userPhone) }}", "Pressed SOS · tap to help", Fmt.time(it.createdAt), true, NdShapes.burst, NdIcons.info, Nd.redSoft, Nd.redInk, Sos(it.id), it.createdAt))
        }
        rides.filter { it.needsDriver() && Fmt.minutesSince(it.createdAt) >= 2 }.forEach {
            add(AlertLine("w" + it.id, "${Fmt.firstName(it.riderName ?: "A rider")}'s trip needs a driver", "${it.pickupName} → ${it.dropoffName}", Fmt.time(it.createdAt), true, NdShapes.gem, NdIcons.swap, Nd.coralSoft, Nd.coralInk, Reassign(it.id), it.createdAt))
        }
        rides.filter { it.failed() && isToday(it.createdAt) }.forEach {
            add(AlertLine("f" + it.id, "No driver took ${Fmt.firstName(it.riderName ?: "a rider")}'s trip", "${it.pickupName} → ${it.dropoffName}", Fmt.time(it.createdAt), true, NdShapes.gem, NdIcons.swap, Nd.coralSoft, Nd.coralInk, Reassign(it.id), it.createdAt))
        }
        if (CallDraft.dropped) add(
            AlertLine(
                "draft", "Call dropped while booking", "${CallDraft.callerName.ifBlank { Fmt.phone(CallDraft.callerPhone) }} · draft saved",
                Fmt.time(java.time.Instant.ofEpochMilli(CallDraft.droppedAt).toString()), true, NdShapes.puffy, NdIcons.hangup, Nd.indigoSoft, Nd.indigoInk, CallDropped,
                java.time.Instant.ofEpochMilli(CallDraft.droppedAt).toString(),
            ),
        )
        calls.unansweredMissed().forEach {
            add(AlertLine("m" + it.id, "Missed call from ${it.callerName ?: Fmt.phone(it.phone)}", "Nobody has called back yet", Fmt.time(it.startedAt), true, NdShapes.puffy, NdIcons.phone, Nd.indigoSoft, Nd.indigoInk, Calls, it.startedAt))
        }
    }.sortedByDescending { it.at }
    val earlier = buildList {
        if (pendingDrivers > 0) add(AlertLine("drivers", if (pendingDrivers == 1) "New driver wants to join" else "$pendingDrivers new drivers want to join", "Papers waiting for checks", "", false, NdShapes.flower, NdIcons.personAdd, Nd.chip, Nd.ink, Approvals))
        if (openTickets > 0) add(AlertLine("tickets", if (openTickets == 1) "Rider complaint" else "$openTickets rider complaints", "Waiting for an answer", "", false, NdShapes.cookie, NdIcons.star, Nd.chip, Nd.ink, Feedback))
        if (all) sos.filter { it.status != "open" && isToday(it.createdAt) }.forEach {
            add(AlertLine("h" + it.id, "SOS handled: ${it.userName.ifBlank { Fmt.phone(it.userPhone) }}", it.resolvedByName?.let { n -> "Closed by $n" } ?: "Closed", Fmt.time(it.createdAt), false, NdShapes.burst, NdIcons.check, Nd.chip, Nd.ink, Sos(it.id), it.createdAt))
        }
    }
    return urgent to earlier
}

@Composable
fun InboxScreen() {
    val nav = LocalNavigator.current
    val board = rememberLoad(pollMs = 15_000) { loadBoard() }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val b = board.data
    val (urgent, earlier) = b?.alerts(tab == 1) ?: (emptyList<AlertLine>() to emptyList())
    InboxContent(
        InboxView(
            sub = when {
                b == null -> if (board.error != null) "Couldn't load alerts" else "Loading"
                urgent.isEmpty() -> "Nothing needs you"
                else -> "${urgent.size} need${if (urgent.size == 1) "s" else ""} you"
            },
            tab = tab, needs = urgent.size, urgent = urgent, earlier = earlier,
            loading = b == null && board.error == null,
            error = if (b == null) board.error?.friendly() else null,
        ),
        InboxActions(back = { nav.back() }, settings = { nav.go(Settings) }, tab = { tab = it }, open = { l -> l.go?.let { nav.go(it) } }, retry = { board.refresh() }),
    )
}

@Composable
fun InboxContent(v: InboxView, a: InboxActions) {
    NdPage(top = 44.dp, gap = 10.dp, bottomSpace = 40.dp) {
        NdBackHeader("Alerts", v.sub, a.back) { NdIconButton(NdIcons.sun, "Alert settings", a.settings) }
        NdTabs(listOf("Needs you ${v.needs}", "All"), v.tab, a.tab, check = true)
        if (v.loading) { ListLoading(); return@NdPage }
        NdGroup {
            if (v.error != null) NdGroupRow(
                0, 1, "Couldn't load alerts", v.error, minHeight = 64.dp, bg = Nd.redSoft,
                leading = { NdSquareIcon(NdIcons.warning, Nd.red, Nd.white) },
                trailing = { NdPill("Try again", Nd.white, Nd.redInk, a.retry) },
            ) else if (v.urgent.isEmpty()) EmptyRow("Nothing needs you right now", NdIcons.check)
            v.urgent.forEachIndexed { i, l -> AlertRow(i, v.urgent.size, l) { a.open(l) } }
        }
        if (v.earlier.isNotEmpty()) {
            NdLabel(if (v.tab == 1) "Earlier and other" else "Earlier today", modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 6.dp))
            NdGroup { v.earlier.forEachIndexed { i, l -> AlertRow(i, v.earlier.size, l) { a.open(l) } } }
        }
    }
}

@Composable
private fun AlertRow(index: Int, count: Int, l: AlertLine, onClick: () -> Unit) {
    PersonRow(
        index, count, l.title, l.body, 68.dp,
        leading = { BlobIcon(l.shape, 44.dp, l.fill, l.icon, 22.dp, l.ink) },
        trailing = if (l.time.isBlank() && !l.urgent) null else ({
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (l.time.isNotBlank()) T(l.time, nd(12, 800, Nd.inkSoft, 16, wide = true), maxLines = 1)
                if (l.urgent) Box(Modifier.size(10.dp).clip(CircleShape).background(Nd.coral))
            }
        }),
        onClick = onClick,
    )
}
