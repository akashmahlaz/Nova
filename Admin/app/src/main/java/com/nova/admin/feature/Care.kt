@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.nova.admin.feature

import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nova.admin.data.*
import com.nova.admin.navigation.*
import com.nova.admin.platform.DeskWatcher
import com.nova.admin.platform.Notifier
import com.nova.admin.platform.Phone
import com.nova.admin.ui.components.ConfirmDialog
import com.nova.admin.ui.components.rememberRunner
import com.nova.admin.ui.nd.*

// ---------------------------------------------------------------------------------------------
// The care and settings screens (Lost and found, Feedback, Tell drivers, Queues, Settings,
// Live Updates, Book from text), each copied from the Nova Desk canvas.

/** The plain note under a page (13 / 600, line 18). */
@Composable
private fun CareNote(text: String, modifier: Modifier = Modifier) = T(text, nd(13, 600, Nd.inkSoft, 18), modifier)

/** A list group item with a shape badge: 15 / 900 title, 13 / 600 line, any trailing. */
@Composable
private fun BadgeRow(index: Int, count: Int, title: String, sub: String?, minHeight: Dp, leading: @Composable () -> Unit, trailing: (@Composable () -> Unit)? = null, onClick: (() -> Unit)? = null) =
    NdGroupRow(index, count, title, sub, minHeight = minHeight, leading = leading, trailing = trailing, onClick = onClick)

// ---------------------------------------------------------------------------------------------
// 45 Lost and found

data class LostHero(val kicker: String, val title: String, val body: String, val primary: String, val secondary: String?, val icon: NdIconData = NdIcons.car)

data class LostLine(
    val id: String,
    val title: String,
    val sub: String,
    val tag: String,
    val tagBg: Color,
    val tagInk: Color,
    val shape: NdPolygon,
    val fill: Color,
    val ink: Color,
    val rideId: String = "",
)

data class LostView(val sub: String, val hero: LostHero?, val lines: List<LostLine>, val loading: Boolean = false)

class LostActions(
    val back: () -> Unit = {},
    val primary: () -> Unit = {},
    val secondary: () -> Unit = {},
    val open: (LostLine) -> Unit = {},
)

private fun lostLook(status: String): Triple<String, Color, Color> = when (status) {
    "reported" -> Triple("Lost", Nd.redSoft, Nd.redInk)
    "contacted" -> Triple("Driver asked", Nd.voltSoft, Nd.voltSoftInk)
    "returned" -> Triple("Returned", Nd.greenSoft, Nd.greenInk)
    else -> Triple("Closed", Nd.chip, Nd.ink)
}

@Composable
fun LostPropertyScreen() {
    val nav = LocalNavigator.current
    val run = rememberRunner()
    val items = rememberLoad(pollMs = 60_000) { Api.lostItems() }
    var menu by remember { mutableStateOf<LostLine?>(null) }
    val list = items.data.orEmpty()
    val first = list.firstOrNull { it.status == "reported" } ?: list.firstOrNull { it.status == "contacted" }
    val lines = list.map { i ->
        val (tag, bg, ink) = lostLook(i.status)
        val (fill, fInk) = when (i.status) {
            "contacted" -> Nd.voltSoft to Nd.voltSoftInk
            "returned" -> Nd.greenSoft to Nd.greenInk
            else -> Nd.chip to Nd.ink
        }
        LostLine(
            i.id, i.description.ifBlank { i.itemKind.replaceFirstChar { it.uppercase() } },
            listOfNotNull(i.driverName?.let { "${Fmt.firstName(it)}'s car" }, "${Fmt.firstName(i.reporterName)} asked ${Fmt.ago(i.createdAt)}").joinToString(" · "),
            tag, bg, ink, shapeFor(i.id), fill, fInk, i.rideId,
        )
    }
    val open = list.count { it.status in listOf("reported", "contacted") }
    LostPropertyContent(
        LostView(
            sub = if (items.data == null) "Loading" else "${list.size} item${if (list.size == 1) "" else "s"} · $open open",
            hero = first?.let { i ->
                val what = i.description.ifBlank { i.itemKind }.replaceFirstChar { it.lowercase() }
                LostHero(
                    if (i.status == "reported") "Needs a check" else "Driver asked",
                    "${Fmt.firstName(i.reporterName)} lost $what",
                    listOfNotNull(i.driverName?.let { "In ${Fmt.firstName(it)}'s car" }, "reported ${Fmt.ago(i.createdAt)}.").joinToString(", "),
                    "Open the trip",
                    if (i.status == "reported") "Mark driver asked" else "Mark returned",
                )
            },
            lines = lines,
            loading = items.data == null,
        ),
        LostActions(
            back = nav::back,
            primary = { first?.let { nav.go(TripDetail(it.rideId)) } },
            secondary = {
                first?.let { i ->
                    val next = if (i.status == "reported") "contacted" else "returned"
                    run.run("Marked ${lostLook(next).first.lowercase()}") { Api.setLostItemStatus(i.id, next); items.refresh() }
                }
            },
            open = { menu = it },
        ),
    )
    menu?.let { l ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { menu = null },
            containerColor = Nd.bg,
            shape = RoundedCornerShape(28.dp),
            title = { T(l.title, nd(22, 1000, Nd.ink, 28)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("reported", "contacted", "returned", "closed").forEach { s ->
                        val (label, bg, ink) = lostLook(s)
                        NdPill(label, if (label == l.tag) bg else Nd.field, if (label == l.tag) ink else Nd.ink, {
                            menu = null
                            run.run("Marked ${label.lowercase()}") { Api.setLostItemStatus(l.id, s); items.refresh() }
                        }, Modifier.fillMaxWidth(), icon = if (label == l.tag) NdIcons.check else null)
                    }
                    if (l.rideId.isNotBlank()) NdPill("Open the trip", Nd.dark, Nd.chipSoft, { menu = null; nav.go(TripDetail(l.rideId)) }, Modifier.fillMaxWidth(), icon = NdIcons.car)
                }
            },
            confirmButton = { TextButton(onClick = { menu = null }) { Text("Close") } },
        )
    }
}

@Composable
fun LostPropertyContent(v: LostView, a: LostActions) {
    NdPage(top = 44.dp, gap = 10.dp, bottomSpace = 40.dp) {
        NdBackHeader("Lost and found", v.sub, a.back)
        v.hero?.let { h ->
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Nd.coral)) {
                BackBlob(NdShapes.cookie, 170.dp, Nd.white, Alignment.TopEnd, 40.dp, (-50).dp, .16f)
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    T(h.kicker.uppercase(), nd(12, 900, Nd.white, 16, .8), Modifier.alpha(.9f))
                    T(h.title, nd(19, 1000, Nd.white, 23))
                    T(h.body, nd(13, 700, Nd.white, 18))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        NdPill(h.primary, Nd.dark, Nd.chipSoft, a.primary, icon = h.icon, iconStroke = 2.4f)
                        if (h.secondary != null) NdPill(h.secondary, Nd.field, Nd.ink, a.secondary)
                    }
                }
            }
        }
        NdGroup {
            if (v.lines.isEmpty()) EmptyRow(if (v.loading) "Loading lost items" else "Nothing lost. Riders report items from their trip in the app.", NdIcons.box)
            v.lines.forEachIndexed { i, l ->
                BadgeRow(i, v.lines.size, l.title, l.sub, 70.dp,
                    leading = { BlobIcon(l.shape, 48.dp, l.fill, NdIcons.box, 24.dp, l.ink) },
                    trailing = { NdTag(l.tag, l.tagBg, l.tagInk) },
                    onClick = { a.open(l) })
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// 46 Feedback

data class FeedbackTile(val figure: String, val label: String, val note: String?, val bg: Color, val ink: Color)

data class FeedbackCard(
    val ticketId: String,
    val initials: String,
    val shape: NdPolygon,
    val title: String,
    val meta: String,
    val tag: String,
    val quote: String,
    val note: String?,
    val call: String?,
    val rideId: String?,
    val primary: String = "Write back",
    val tripLabel: String = "The trip",
)

data class FeedbackLine(val ticketId: String, val initials: String, val shape: NdPolygon, val title: String, val sub: String)

data class FeedbackView(
    val sub: String,
    val tiles: List<FeedbackTile>,
    val card: FeedbackCard?,
    val label: String,
    val lines: List<FeedbackLine>,
    val loading: Boolean = false,
)

class FeedbackActions(
    val back: () -> Unit = {},
    val reply: (String) -> Unit = {},
    val call: (String) -> Unit = {},
    val trip: (String) -> Unit = {},
    val open: (String) -> Unit = {},
)

@Composable
fun FeedbackScreen() {
    val nav = LocalNavigator.current
    val context = LocalContext.current
    val tickets = rememberLoad(pollMs = 30_000) { Api.tickets() }
    LaunchedEffect(Unit) {
        com.nova.admin.platform.AdminLive.events.collect { ev ->
            if (ev is com.nova.admin.platform.AdminWsEvent.SupportTicket ||
                ev is com.nova.admin.platform.AdminWsEvent.SupportMessage ||
                ev is com.nova.admin.platform.AdminWsEvent.SupportStatus
            ) {
                tickets.refresh()
            }
        }
    }
    val all = tickets.data.orEmpty()
    val open = all.filter { it.status == "open" }.sortedBy { it.updatedAt }
    val done = all.filter { it.status != "open" }.sortedByDescending { it.updatedAt }
    val top = open.firstOrNull()
    val rest = if (open.size > 1) open.drop(1) else done.take(6)
    val phoneLike = Regex("""^\+?[0-9 ()-]{6,}$""")
    FeedbackContent(
        FeedbackView(
            sub = "Complaints and help requests",
            tiles = listOf(
                FeedbackTile("${done.count { inLastWeek(it.updatedAt) }}", "Answered", "in the last 7 days", Nd.voltSoft, Nd.voltSoftInk),
                FeedbackTile("${open.size}", if (open.size == 1) "Complaint open" else "Complaints open", top?.let { "Oldest ${Fmt.ago(it.updatedAt)}" }, Nd.redSoft, Nd.redInk),
            ),
            card = top?.let { t ->
                FeedbackCard(
                    t.id, initialsOf(t.userName.ifBlank { "Rider" }), shapeFor(t.userId.ifBlank { t.id }),
                    t.userName.ifBlank { "Rider" },
                    listOf(t.category.replaceFirstChar { it.uppercase() }.ifBlank { "Help" }, Fmt.ago(t.updatedAt), "${t.messageCount} message${if (t.messageCount == 1L) "" else "s"}").joinToString(" · "),
                    "Open",
                    "“${(t.lastMessage ?: t.subject).trim().take(200)}”",
                    t.subject.takeIf { it.isNotBlank() && t.lastMessage != null },
                    t.userContact.takeIf { phoneLike.matches(it.trim()) },
                    t.rideId,
                )
            },
            label = if (open.size > 1) "Also open · ${open.size - 1}" else "Answered lately",
            lines = rest.map { t ->
                FeedbackLine(t.id, initialsOf(t.userName.ifBlank { "Rider" }), shapeFor(t.userId.ifBlank { t.id }),
                    "${t.userName.ifBlank { "Rider" }} · ${t.category.ifBlank { "help" }}",
                    (t.lastMessage ?: t.subject).let { "“${it.trim()}”" })
            },
            loading = tickets.data == null,
        ),
        FeedbackActions(
            back = nav::back,
            reply = { nav.go(FeedbackThread(it)) },
            call = { Phone.dial(context, it) },
            trip = { nav.go(TripDetail(it)) },
            open = { nav.go(FeedbackThread(it)) },
        ),
    )
}

private fun inLastWeek(iso: String?): Boolean =
    Fmt.instant(iso)?.let { java.time.Duration.between(it, java.time.Instant.now()).toDays() < 7 } ?: false

@Composable
fun FeedbackContent(v: FeedbackView, a: FeedbackActions) {
    NdPage(top = 44.dp, gap = 10.dp, bottomSpace = 40.dp) {
        NdBackHeader("Feedback", v.sub, a.back)
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            v.tiles.forEach { t ->
                Column(
                    Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(24.dp)).background(t.bg).padding(start = 14.dp, end = 14.dp, top = 7.dp, bottom = 13.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    T(t.figure, nd(32, 1000, t.ink, 34, -1, wide = true), maxLines = 1)
                    T(t.label, nd(13, 800, t.ink, 17))
                    if (t.note != null) T(t.note, nd(12, 800, t.ink.copy(alpha = .8f), 13), ellipsis = true)
                }
            }
        }
        v.card?.let { c ->
            NdSection(radius = 28.dp, pad = PaddingValues(16.dp), gap = 10.dp) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    BlobText(c.shape, 40.dp, Nd.indigoSoft, Nd.indigoInk, c.initials)
                    Column(Modifier.weight(1f)) {
                        T(c.title, nd(15, 900, Nd.ink), ellipsis = true)
                        T(c.meta, nd(12, 700, Nd.inkSoft))
                    }
                    NdTag(c.tag, Nd.redSoft, Nd.redInk)
                }
                T(c.quote, nd(15, 700, Nd.ink, 21))
                if (c.note != null) Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    NdIcon(NdIcons.map, 14.dp, Nd.inkSoft)
                    T(c.note, nd(12, 800, Nd.inkSoft), ellipsis = true)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    NdPill(c.primary, Nd.coralSoft, Nd.coralInk, { a.reply(c.ticketId) }, hPad = 14.dp, fontSize = 13)
                    if (c.call != null) NdPill("Call ${Fmt.firstName(c.title)}", Nd.field, Nd.ink, { a.call(c.call) }, hPad = 14.dp, fontSize = 13)
                    if (c.rideId != null) NdPill(c.tripLabel, Nd.field, Nd.ink, { a.trip(c.rideId) }, hPad = 14.dp, fontSize = 13)
                }
            }
        }
        NdLabel(v.label, modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 2.dp))
        NdGroup {
            if (v.lines.isEmpty()) EmptyRow(if (v.loading) "Loading feedback" else "Nothing else here yet", NdIcons.message)
            v.lines.forEachIndexed { i, l ->
                BadgeRow(i, v.lines.size, l.title, l.sub, 62.dp,
                    leading = { BlobText(l.shape, 40.dp, Nd.indigoSoft, Nd.indigoInk, l.initials) },
                    trailing = { NdIcon(NdIcons.chevronRight, 20.dp, Nd.inkSoft) },
                    onClick = { a.open(l.ticketId) })
            }
        }
    }
}

@Composable
fun FeedbackThreadScreen(key: FeedbackThread) {
    val nav = LocalNavigator.current
    val run = rememberRunner()
    val ticket = rememberLoad(key.ticketId) { Api.tickets().firstOrNull { it.id == key.ticketId } }
    val msgs = rememberLoad(key.ticketId, pollMs = 15_000) { Api.ticketMessages(key.ticketId) }
    var reply by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(key.ticketId) {
        com.nova.admin.platform.AdminLive.events.collect { ev ->
            when (ev) {
                is com.nova.admin.platform.AdminWsEvent.SupportMessage -> if (ev.ticketId == key.ticketId) msgs.refresh()
                is com.nova.admin.platform.AdminWsEvent.SupportStatus -> if (ev.ticketId == key.ticketId) ticket.refresh()
                else -> Unit
            }
        }
    }
    val t = ticket.data
    NdPage(top = 44.dp, gap = 10.dp, bottomSpace = 40.dp, bottomBar = {
        NdBottomBar {
            Row(
                Modifier.weight(1f).heightIn(min = 52.dp).clip(RoundedCornerShape(26.dp)).background(Nd.field).padding(horizontal = 18.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1f)) {
                    if (reply.isEmpty()) T("Write back", nd(15, 700, Nd.inkSoft, 20))
                    BasicTextField(reply, { reply = it.take(2000) }, Modifier.fillMaxWidth(), textStyle = nd(15, 700, Nd.ink, 20), cursorBrush = SolidColor(Nd.coral), maxLines = 5)
                }
            }
            NdRoundButton(NdIcons.send, "Send", if (reply.isNotBlank()) Nd.coral else Nd.chip, if (reply.isNotBlank()) Nd.white else Nd.inkMute, 52.dp, 52.dp, 26.dp, 22.dp, 2.4f, onClick = {
                if (reply.isNotBlank() && !run.busy) run.run { Api.replyTicket(key.ticketId, reply.trim()); reply = ""; msgs.refresh() }
            })
        }
    }) {
        NdBackHeader(t?.subject?.ifBlank { null } ?: "Feedback", t?.let { listOf(it.userName, it.userContact).filter(String::isNotBlank).joinToString(" · ") }, nav::back) {
            if (t != null) {
                if (t.status == "open") NdPill("Done", Nd.coralSoft, Nd.coralInk, { run.run("Marked done") { Api.setTicketStatus(t.id, "resolved"); nav.back() } }, height = 48.dp, fontSize = 14, icon = NdIcons.check, iconStroke = 2.4f)
                else NdPill("Reopen", Nd.field, Nd.ink, { run.run("Opened again") { Api.setTicketStatus(t.id, "open"); ticket.refresh() } }, height = 48.dp, fontSize = 14)
            }
        }
        t?.rideId?.let { rid ->
            NdGroup { BadgeRow(0, 1, "The trip", Fmt.shortId(rid), 62.dp, leading = { NdSquareIcon(NdIcons.car, Nd.chip, Nd.ink) }, trailing = { NdIcon(NdIcons.chevronRight, 20.dp, Nd.inkSoft) }, onClick = { nav.go(TripDetail(rid)) }) }
        }
        val list = msgs.data
        if (list == null) CareNote("Loading the messages")
        else if (list.isEmpty()) CareNote("No messages yet.")
        list.orEmpty().forEach { m ->
            val mine = m.senderRole == "support" || m.senderRole == "admin"
            Row(Modifier.fillMaxWidth(), horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start) {
                Column(
                    Modifier.widthIn(max = 300.dp)
                        .clip(if (mine) RoundedCornerShape(22.dp, 22.dp, 6.dp, 22.dp) else RoundedCornerShape(22.dp, 22.dp, 22.dp, 6.dp))
                        .background(if (mine) Nd.coralSoft else Nd.card).padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    T(m.body, nd(15, 700, if (mine) Nd.coralInk else Nd.ink, 20))
                    T(Fmt.dayTime(m.createdAt), nd(12, 700, if (mine) Nd.coralInk.copy(alpha = .7f) else Nd.inkSoft))
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// 47 Tell drivers

data class SentLine(val id: String, val title: String, val sub: String)

data class BroadcastView(
    val audiences: List<String>,
    val audience: Int,
    val message: String,
    val preset: String?,
    val count: Int?,
    val busy: Boolean = false,
    val sent: List<SentLine> = emptyList(),
    val caret: Boolean = true,
)

class BroadcastActions(
    val back: () -> Unit = {},
    val audience: (Int) -> Unit = {},
    val message: (String) -> Unit = {},
    val preset: (String) -> Unit = {},
    val send: () -> Unit = {},
)

private val presets = listOf("Busy area" to NdIcons.pin, "Road closed" to NdIcons.flag, "Bad weather" to NdIcons.warning)

@Composable
fun BroadcastScreen() {
    val nav = LocalNavigator.current
    val run = rememberRunner()
    val history = rememberLoad { Api.broadcasts() }
    val online = rememberLoad(pollMs = 30_000) { Api.dispatchDrivers(null, null) }
    val approved = rememberLoad { Api.drivers().count { it.status == "approved" } }
    var audience by rememberSaveable { mutableIntStateOf(0) }
    var preset by rememberSaveable { mutableStateOf<String?>(null) }
    var body by rememberSaveable { mutableStateOf("") }
    var confirm by remember { mutableStateOf(false) }
    val count = if (audience == 0) online.data?.size else approved.data
    BroadcastContent(
        BroadcastView(
            audiences = listOf("Online · ${online.data?.size ?: "…"}", "Every driver · ${approved.data ?: "…"}"),
            audience = audience, message = body, preset = preset, count = count, busy = run.busy,
            sent = history.data.orEmpty().map { b ->
                SentLine(b.id, b.body.ifBlank { b.title }, "${Fmt.dayTime(b.createdAt)} · ${b.adminName.ifBlank { "Nova Desk" }} · ${b.recipients} driver${if (b.recipients == 1) "" else "s"}")
            },
            caret = false,
        ),
        BroadcastActions(
            back = nav::back,
            audience = { audience = it },
            message = { body = it.take(160) },
            preset = { preset = if (preset == it) null else it },
            send = { if (body.isNotBlank() && (count ?: 0) > 0) confirm = true },
        ),
    )
    if (confirm) ConfirmDialog("Send to ${count ?: 0} drivers?", "They get a notification now. You can't take it back.", "Send", onDismiss = { confirm = false }) {
        confirm = false
        run.run("Sent") { Api.broadcast(preset ?: "Nova Desk", body.trim(), if (audience == 0) "online" else "approved"); body = ""; preset = null; history.refresh() }
    }
}

@Composable
fun BroadcastContent(v: BroadcastView, a: BroadcastActions) {
    val n = v.count
    NdPage(top = 44.dp, gap = 10.dp, bottomSpace = 10.dp, bottomBar = {
        NdBottomBar {
            val ready = v.message.isNotBlank() && (n ?: 0) > 0 && !v.busy
            NdPill(
                if (v.busy) "Sending" else if (n == null) "Send" else "Send to $n driver${if (n == 1) "" else "s"}",
                Nd.volt, Nd.voltInk, { if (ready) a.send() }, Modifier.weight(1f).alpha(if (ready) 1f else .6f),
                height = 56.dp, hPad = 20.dp, fontSize = 16, icon = NdIcons.send, iconStroke = 2.4f,
            )
        }
    }) {
        NdBackHeader("Tell drivers", "Shows on their phone right away", a.back)
        NdLabel("Send to", modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 2.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            v.audiences.forEachIndexed { i, t -> NdChip(t, i == v.audience, { a.audience(i) }, selBg = Nd.voltSoft, selInk = Nd.voltSoftInk) }
        }
        val shape = RoundedCornerShape(28.dp)
        Column(
            Modifier.fillMaxWidth().heightIn(min = 162.dp).clip(shape).background(Nd.field).border(2.dp, Nd.coral, shape).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            T("Message", nd(12, 900, Nd.coral))
            Box {
                if (v.message.isEmpty()) T("Where should drivers go, and why?", nd(17, 700, Nd.inkSoft, 24))
                BasicTextField(
                    v.message, a.message, Modifier.fillMaxWidth(),
                    textStyle = nd(17, 700, Nd.ink, 24), cursorBrush = SolidColor(Nd.coral),
                )
            }
            T("${v.message.length} / 160", nd(12, 800, Nd.inkSoft, wide = true), Modifier.align(Alignment.End))
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            presets.forEach { (t, icon) -> NdChip(t, v.preset == t, { a.preset(t) }, icon = icon) }
        }
        NdLabel("How it looks", modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 2.dp))
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Nd.dark).padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BlobIcon(NdShapes.gem, 40.dp, Nd.volt, NdIcons.megaphone, 20.dp, Nd.voltInk)
            Column(Modifier.weight(1f)) {
                T(listOfNotNull("Nova Desk", v.preset, "now").joinToString(" · "), nd(13, 900, Nd.chipSoft))
                T(v.message.ifBlank { "Your message shows here." }, nd(13, 600, Nd.chipSoft.copy(alpha = .85f)), maxLines = 1, ellipsis = true)
            }
        }
        if (v.sent.isNotEmpty()) {
            NdLabel("Sent", modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 8.dp))
            NdGroup {
                v.sent.forEachIndexed { i, s ->
                    BadgeRow(i, v.sent.size, s.title, s.sub, 62.dp, leading = { NdSquareIcon(NdIcons.megaphone, Nd.chip, Nd.ink) })
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// 48 Queues

data class QueueRow(val id: String, val name: String, val note: String)

data class QueueCard(val icon: NdIconData, val title: String, val sub: String, val rows: List<QueueRow>, val foot: String?, val zoneId: String? = null)

data class RankLine(val id: String, val title: String, val sub: String, val count: Int, val shape: NdPolygon)

data class QueuesView(val cards: List<QueueCard>, val freeCard: QueueCard?, val note: String?, val loading: Boolean = false)

class QueuesActions(
    val back: () -> Unit = {},
    val open: (String) -> Unit = {},
    val addZone: () -> Unit = {},
    val deleteZone: (String, String) -> Unit = { _, _ -> },
)

private fun waitLabel(seconds: Long): String = when {
    seconds < 60 -> "${seconds}s"
    seconds < 3600 -> "${seconds / 60}m"
    else -> "${seconds / 3600}h ${(seconds % 3600) / 60}m"
}

@Composable
fun QueuesScreen() {
    val nav = LocalNavigator.current
    val run = rememberRunner()
    val state = rememberLoad(pollMs = 15_000) {
        coroutineScope {
            val z = async { runCatching { Api.queues() }.getOrElse { emptyList() } }
            val d = async { Api.dispatchDrivers(null, null) }
            z.await() to d.await()
        }
    }
    var showAdd by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<Pair<String, String>?>(null) }

    val zones = state.data?.first.orEmpty()
    val list = state.data?.second.orEmpty()
    val free = list.filter { it.free }

    val zoneCards = zones.map { z ->
        val kindLabel = when (z.kind) {
            "airport" -> "Airport"
            "station" -> "Station"
            "event" -> "Event"
            else -> "Taxi rank"
        }
        QueueCard(
            icon = if (z.kind == "airport") NdIcons.flag else NdIcons.pin,
            title = z.name,
            sub = "$kindLabel · ${z.radiusM} m · ${z.drivers.size} waiting",
            rows = z.drivers.map { d ->
                QueueRow(
                    id = d.driverId,
                    name = d.name,
                    note = listOfNotNull(d.plate, waitLabel(d.waitSeconds)).joinToString(" · "),
                )
            },
            foot = if (z.drivers.isEmpty()) "No online drivers inside this zone right now" else "FIFO order · tap a driver to view profile",
            zoneId = z.id,
        )
    }

    val freeCard = if (state.data == null) null else QueueCard(
        NdIcons.car, "Free now",
        "${free.size} of ${list.size} online · ready for the next call",
        free.take(5).map { d -> QueueRow(d.id, d.name.ifBlank { "Driver" }, listOfNotNull(d.plate, d.distanceMeters?.let(Fmt::km)).joinToString(" · ").ifBlank { d.vehicle ?: "free" }) },
        when {
            free.size > 5 -> "+ ${free.size - 5} more · tap a driver to see their trips"
            free.isEmpty() -> "Nobody is free right now"
            else -> "Tap a driver to see their trips"
        },
    )

    QueuesContent(
        QueuesView(
            cards = zoneCards,
            freeCard = freeCard,
            note = if (zones.isEmpty() && state.data != null) {
                "No airport or taxi-rank zones set up yet. Tap + Add rank to create a geofenced FIFO queue."
            } else {
                "Drivers automatically join a rank queue when online and idle inside its geofence, and leave when they accept a trip or drive away."
            },
            loading = state.data == null,
        ),
        QueuesActions(
            back = nav::back,
            open = { nav.go(DriverProfile(it)) },
            addZone = { showAdd = true },
            deleteZone = { id, name -> deleting = id to name },
        ),
    )

    if (showAdd) {
        AddQueueZoneDialog(
            busy = run.busy,
            onDismiss = { showAdd = false },
            onSave = { name, kind, lat, lng, radiusM ->
                run.run("Added $name") {
                    Api.createQueue(name, kind, lat, lng, radiusM)
                    showAdd = false
                    state.refresh()
                }
            },
        )
    }

    deleting?.let { (id, name) ->
        ConfirmDialog(
            title = "Remove \"$name\"?",
            body = "Drivers inside this zone will leave the queue.",
            confirm = "Remove",
            destructive = true,
            onDismiss = { deleting = null },
        ) {
            deleting = null
            run.run("Removed $name") {
                Api.deleteQueue(id)
                state.refresh()
            }
        }
    }
}

@Composable
private fun AddQueueZoneDialog(
    busy: Boolean,
    onDismiss: () -> Unit,
    onSave: (name: String, kind: String, lat: Double, lng: Double, radiusM: Int) -> Unit,
) {
    var name by rememberSaveable { mutableStateOf("") }
    var kind by rememberSaveable { mutableStateOf("airport") }
    var latText by rememberSaveable { mutableStateOf("") }
    var lngText by rememberSaveable { mutableStateOf("") }
    var radiusText by rememberSaveable { mutableStateOf("300") }

    val lat = latText.trim().toDoubleOrNull()
    val lng = lngText.trim().toDoubleOrNull()
    val radius = radiusText.trim().toIntOrNull()?.coerceIn(50, 5000)
    val valid = name.trim().isNotEmpty() && lat != null && lng != null && radius != null && lat in -85.0..85.0 && lng in -180.0..180.0

    androidx.compose.material3.AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        containerColor = Nd.bg,
        shape = RoundedCornerShape(28.dp),
        title = { T("New queue zone", nd(20, 1000, Nd.ink, 26)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                    listOf("airport" to "Airport", "rank" to "Taxi rank", "station" to "Station", "event" to "Event").forEach { (k, label) ->
                        NdChip(label, kind == k, { kind = k }, selBg = Nd.voltSoft, selInk = Nd.voltSoftInk)
                    }
                }
                QueueField("Zone name", name, { name = it.take(80) }, "e.g. Auckland Airport Rank")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    QueueField("Latitude", latText, { latText = it.take(20) }, "-37.0082", Modifier.weight(1f))
                    QueueField("Longitude", lngText, { lngText = it.take(20) }, "174.7850", Modifier.weight(1f))
                }
                QueueField("Radius (metres, 50–5000)", radiusText, { radiusText = it.filter(Char::isDigit).take(4) }, "300")
            }
        },
        confirmButton = {
            TextButton(enabled = valid && !busy, onClick = {
                if (valid && lat != null && lng != null && radius != null) onSave(name.trim(), kind, lat, lng, radius)
            }) { Text(if (busy) "Saving…" else "Create") }
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
private fun QueueField(label: String, value: String, onValue: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        T(label, nd(12, 800, Nd.inkSoft))
        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Nd.field).padding(horizontal = 12.dp, vertical = 10.dp)) {
            if (value.isEmpty()) T(placeholder, nd(14, 600, Nd.inkMute))
            BasicTextField(value, onValue, Modifier.fillMaxWidth(), textStyle = nd(14, 700, Nd.ink), cursorBrush = SolidColor(Nd.coral), singleLine = true)
        }
    }
}

@Composable
fun QueuesContent(v: QueuesView, a: QueuesActions) {
    NdPage(top = 44.dp, gap = 10.dp, bottomSpace = 40.dp) {
        NdBackHeader("Queues", "Airport and taxi ranks", a.back) {
            NdPill("Add rank", Nd.volt, Nd.voltInk, a.addZone, height = 42.dp, hPad = 14.dp, fontSize = 13)
        }
        if (v.freeCard == null && v.loading) NdGroup { EmptyRow("Loading queues", NdIcons.car) }
        v.cards.forEach { c ->
            QueueCardBlock(c, a.open, onDelete = c.zoneId?.let { id -> { a.deleteZone(id, c.title) } })
        }
        v.freeCard?.let { c ->
            QueueCardBlock(c, a.open, onDelete = null)
        }
        if (v.note != null) CareNote(v.note, Modifier.padding(horizontal = 4.dp))
    }
}

@Composable
private fun QueueCardBlock(c: QueueCard, onOpen: (String) -> Unit, onDelete: (() -> Unit)?) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(32.dp)).background(Nd.voltSoft).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(Modifier.padding(start = 4.dp, end = 4.dp, top = 2.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            BlobIcon(NdShapes.cookie, 44.dp, Nd.olive, c.icon, 22.dp, Nd.bg)
            Column(Modifier.weight(1f)) {
                T(c.title, nd(17, 1000, Nd.voltSoftInk), ellipsis = true)
                T(c.sub, nd(12, 800, Nd.voltSoftInk), ellipsis = true)
            }
            if (onDelete != null) {
                NdPill("Remove", Nd.bg, Nd.red, onDelete, height = 34.dp, hPad = 12.dp, fontSize = 12)
            }
        }
        if (c.rows.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            c.rows.forEachIndexed { i, r ->
                val firstRow = i == 0
                val ink = if (firstRow) Nd.voltInk else Nd.ink
                Row(
                    Modifier.fillMaxWidth().height(52.dp).clip(RoundedCornerShape(if (firstRow) 20.dp else 12.dp))
                        .background(if (firstRow) Nd.volt else Nd.bg).clickable(role = Role.Button) { onOpen(r.id) }.padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    T("${i + 1}", nd(18, 1000, ink, wide = true), Modifier.width(28.dp))
                    BlobText(NdShapes.puffy, 32.dp, if (firstRow) Nd.bg else Nd.voltSoft, if (firstRow) Nd.ink else Nd.voltSoftInk, initialsOf(r.name))
                    T(r.name, nd(14, 900, ink), Modifier.weight(1f), ellipsis = true)
                    T(r.note, nd(12, 800, ink, wide = true), ellipsis = true)
                }
            }
        }
        if (c.foot != null) T(c.foot, nd(12, 800, Nd.voltSoftInk), Modifier.padding(horizontal = 4.dp))
    }
}

// ---------------------------------------------------------------------------------------------
// 49 Settings

/** The canvas' record icon: a ring with a filled dot. */
internal val recordIcon = NdIconData(P("M3.5 12a8.5 8.5 0 1 0 17 0a8.5 8.5 0 1 0 -17 0z"), P("M8.5 12a3.5 3.5 0 1 0 7 0a3.5 3.5 0 1 0 -7 0z", fill = true))

data class SettingRow(
    val icon: NdIconData,
    val title: String,
    val sub: String?,
    val on: Boolean? = null,
    val enabled: Boolean = true,
    val tap: () -> Unit = {},
)

data class SettingGroup(val label: String, val rows: List<SettingRow>)

data class SettingsView(val sub: String, val groups: List<SettingGroup>)

class SettingsActions(val back: () -> Unit = {}, val signOut: () -> Unit = {})

@Composable
fun SettingsScreen() {
    val nav = LocalNavigator.current
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) tick++ }
        owner.lifecycle.addObserver(obs); onDispose { owner.lifecycle.removeObserver(obs) }
    }
    val me = SessionStore.session?.user
    var pickStart by remember { mutableStateOf(false) }
    var pickEnd by remember { mutableStateOf(false) }
    var signingOut by remember { mutableStateOf(false) }
    key(tick) {
        val fullScreen = Notifier.canFullScreen(context)
        val promote = Notifier.canPromote(context)
        SettingsContent(
            SettingsView(
                sub = listOfNotNull(listOfNotNull(me?.firstName, me?.lastName).joinToString(" ").ifBlank { me?.email }, "Dispatcher").joinToString(" · "),
                groups = listOf(
                    SettingGroup("Calls", listOf(
                        SettingRow(NdIcons.phone, "Show who's calling", "Looks up callers on this phone's calls", DeskPrefs.screenCalls) { DeskPrefs.saveScreenCalls(!DeskPrefs.screenCalls) },
                        SettingRow(NdIcons.lock, "Calls on the lock screen", if (fullScreen) "Full screen when the phone is locked" else "Tap to allow in Android settings", fullScreen) { Notifier.openFullScreenSettings(context) },
                        SettingRow(NdIcons.bell, "Loud sound for SOS", if (DeskPrefs.loudSos) "Loud for SOS, soft for the rest" else "Soft for everything", DeskPrefs.loudSos) { DeskPrefs.saveLoudSos(!DeskPrefs.loudSos) },
                    )),
                    SettingGroup("Shift", listOf(
                        SettingRow(NdIcons.clock, "Shift starts", shiftLabel(DeskPrefs.shiftStart)) { pickStart = true },
                        SettingRow(NdIcons.clock, "Shift ends", shiftLabel(DeskPrefs.shiftEnd)) { pickEnd = true },
                        SettingRow(NdIcons.logout, "Sign out when my shift ends", null, DeskPrefs.signOutAfterShift) { DeskPrefs.saveSignOutAfterShift(!DeskPrefs.signOutAfterShift) },
                        SettingRow(NdIcons.cash, "Take cash bookings", null, DeskPrefs.takeCash) { DeskPrefs.saveTakeCash(!DeskPrefs.takeCash) },
                    )),
                    SettingGroup("Screen", listOf(
                        SettingRow(NdIcons.eye, "Bigger text", "For long shifts", DeskPrefs.biggerText) { DeskPrefs.saveBiggerText(!DeskPrefs.biggerText) },
                        SettingRow(NdIcons.car, "Live Updates", if (promote) "Trips can show on the status bar" else "Tap to allow trips on the status bar") { nav.go(LiveUpdates) },
                        SettingRow(NdIcons.sparkle, "Book from Gemini", "Gemini fills a booking for you to check", DeskPrefs.appFunctions) { DeskPrefs.saveAppFunctions(!DeskPrefs.appFunctions) },
                    )),
                ),
            ),
            SettingsActions(back = nav::back, signOut = { signingOut = true }),
        )
    }
    if (pickStart) { val (h, m) = DeskPrefs.shiftStart.split(":").map { it.toInt() }; TimeDialog(h, m, { pickStart = false }) { hh, mm -> pickStart = false; DeskPrefs.setShift("%02d:%02d".format(hh, mm), DeskPrefs.shiftEnd); tick++ } }
    if (pickEnd) { val (h, m) = DeskPrefs.shiftEnd.split(":").map { it.toInt() }; TimeDialog(h, m, { pickEnd = false }) { hh, mm -> pickEnd = false; DeskPrefs.setShift(DeskPrefs.shiftStart, "%02d:%02d".format(hh, mm)); tick++ } }
    if (signingOut) ConfirmDialog("Sign out of Nova Desk?", "You'll need a new code to sign in again.", "Sign out", destructive = true, onDismiss = { signingOut = false }) {
        signingOut = false; signOutAndLeave(nav)
    }
}

@Composable
fun SettingsContent(v: SettingsView, a: SettingsActions) {
    NdPage(top = 44.dp, gap = 10.dp, bottomSpace = 40.dp) {
        NdBackHeader("Settings", v.sub, a.back)
        v.groups.forEach { g ->
            NdLabel(g.label, modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 2.dp))
            NdGroup {
                g.rows.forEachIndexed { i, r ->
                    Box(Modifier.alpha(if (r.enabled) 1f else .6f)) {
                        BadgeRow(i, g.rows.size, r.title, r.sub, 64.dp,
                            leading = { NdSquareIcon(r.icon, Nd.chip, Nd.ink) },
                            trailing = { if (r.on != null) NdSwitch(r.on) else NdIcon(NdIcons.chevronRight, 20.dp, Nd.inkSoft) },
                            onClick = if (r.enabled) r.tap else null)
                    }
                }
            }
        }
        val shape = CircleShape
        Row(
            Modifier.fillMaxWidth().height(56.dp).clip(shape).border(1.5.dp, Nd.red, shape)
                .clickable(role = Role.Button, onClick = a.signOut).padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            NdIcon(NdIcons.logout, 20.dp, Nd.red, 2.4f)
            T("Sign out", nd(16, 900, Nd.red))
        }
    }
}

// ---------------------------------------------------------------------------------------------
// 51 Live Updates: the trips this phone pins to the status bar, drawn like the shade's cards.

data class LiveCard(
    val rideId: String,
    val head: String,
    val tag: String,
    val late: Boolean,
    val title: String,
    val sub: String,
    val step: Float,
    val pinned: Boolean = false,
)

data class LiveView(val allowed: Boolean, val cards: List<LiveCard>, val loading: Boolean = false)

class LiveActions(val back: () -> Unit = {}, val allow: () -> Unit = {}, val pin: (String) -> Unit = {}, val open: (String) -> Unit = {})

@Composable
fun LiveUpdatesScreen() {
    val nav = LocalNavigator.current
    val context = LocalContext.current
    val live = rememberLoad(pollMs = 10_000) { Api.rides().filter { it.isLive() || it.needsDriver() } }
    var pinned by remember { mutableStateOf(setOf<String>()) }
    LiveUpdatesContent(
        LiveView(
            allowed = Notifier.canPromote(context),
            cards = live.data.orEmpty().map { r ->
                val rider = Fmt.firstName(r.riderName ?: "the rider")
                val driver = r.driverName?.let(Fmt::firstName)
                val waiting = r.needsDriver()
                LiveCard(
                    r.id, "Nova Desk · trip ${Fmt.shortId(r.id)}",
                    if (waiting) "Needs a driver" else Fmt.status(r.status), waiting && Fmt.minutesSince(r.createdAt) >= 2,
                    when {
                        waiting -> "$rider is waiting for a driver"
                        r.status == "in_progress" -> "$driver is driving $rider"
                        r.status == "arriving" -> "$driver is at the pickup for $rider"
                        else -> "$driver is on the way to $rider"
                    },
                    "${r.pickupName} → ${r.dropoffName}",
                    when (r.status) { "requested" -> .15f; "accepted" -> 1.5f; "arriving" -> 2f; "in_progress" -> 2.5f; else -> 0f },
                    r.id in pinned,
                )
            },
            loading = live.data == null,
        ),
        LiveActions(
            back = nav::back,
            allow = { Notifier.openLiveUpdateSettings(context) },
            pin = { id ->
                pinned = pinned + id
                DeskWatcher.watchTrip(id)
                CallLog.launch { Notifier.showTrip(context, Api.ride(id)) }
            },
            open = { nav.go(TripLive(it)) },
        ),
    )
}

@Composable
fun LiveUpdatesContent(v: LiveView, a: LiveActions) {
    NdPage(top = 44.dp, gap = 10.dp, bottomSpace = 40.dp) {
        NdBackHeader("Live Updates", "Pinned trips stay at the top of the phone", a.back)
        if (!v.allowed) NdSection(bg = Nd.coralSoft, radius = 28.dp, gap = 8.dp) {
            T("Live Updates are off for Nova Desk", nd(16, 1000, Nd.coralInk, 20))
            T("Android 16 and later can keep a trip's progress on the status bar and lock screen. Older phones show a normal notification.", nd(13, 700, Nd.coralInk, 18))
            NdPill("Allow in settings", Nd.coral, Nd.white, a.allow, height = 40.dp, fontSize = 13)
        }
        NdLabel("Live now", modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 2.dp))
        if (v.cards.isEmpty()) NdGroup { EmptyRow(if (v.loading) "Loading live trips" else "No live trips right now", NdIcons.car) }
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            v.cards.forEachIndexed { i, c ->
                val first = i == 0
                val last = i == v.cards.lastIndex
                val shape = RoundedCornerShape(if (first) 28.dp else 8.dp, if (first) 28.dp else 8.dp, if (last) 28.dp else 8.dp, if (last) 28.dp else 8.dp)
                val tone = if (c.late) Nd.amber else Nd.green
                Column(
                    Modifier.fillMaxWidth().clip(shape).background(Nd.white).clickable(role = Role.Button) { a.open(c.rideId) }.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(Modifier.height(26.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(20.dp).clip(CircleShape).background(Nd.coral), contentAlignment = Alignment.Center) { NdIcon(NdIcons.headset, 12.dp, Nd.white, 2.4f) }
                        T(c.head, nd(12, 800, Nd.inkSoft), Modifier.weight(1f), ellipsis = true)
                        NdTag(c.tag, if (c.late) Nd.amberSoft else Nd.greenSoft, if (c.late) Nd.amber else Nd.greenInk, if (c.late) NdIcons.clock else NdIcons.check)
                    }
                    Column {
                        T(c.title, nd(16, 1000, Nd.ink, 20), ellipsis = true)
                        T(c.sub, nd(13, 700, Nd.inkSoft, 17), ellipsis = true)
                    }
                    TripProgress(c.step, tone, if (c.late) Nd.amberSoft else Nd.greenSoft)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        listOf("Waiting", "Driving", "Pickup", "Drop-off").forEach { T(it, nd(11, 800, Nd.inkSoft)) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        NdPill(if (c.pinned) "Pinned" else "Pin to status bar", Nd.field, Nd.ink, { a.pin(c.rideId) }, Modifier.weight(1f), height = 38.dp, fontSize = 13, icon = if (c.pinned) NdIcons.check else NdIcons.bell, iconSize = 16.dp, iconStroke = 2.4f, gap = 6.dp)
                        NdPill("Open", Nd.coralSoft, Nd.coralInk, { a.open(c.rideId) }, Modifier.weight(1f), height = 38.dp, fontSize = 13, icon = NdIcons.car, iconSize = 16.dp, iconStroke = 2.4f, gap = 6.dp)
                    }
                }
            }
        }
        CareNote("Pinning keeps the trip's progress at the top of this phone until it ends.", Modifier.padding(horizontal = 4.dp))
    }
}

/** The shade's three-part trip bar (8 dp, 4 dp gaps) with a car dot where the trip is. */
@Composable
private fun TripProgress(step: Float, tone: Color, soft: Color) {
    BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = 9.dp).height(8.dp)) {
        val seg = (maxWidth - 8.dp) / 3
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            repeat(3) { k ->
                val part = (step - k).coerceIn(0f, 1f)
                Box(Modifier.weight(1f).fillMaxHeight().clip(CircleShape).background(Nd.chip)) {
                    if (part > 0f) Box(Modifier.fillMaxHeight().fillMaxWidth(part).background(tone))
                }
            }
        }
        val whole = step.toInt().coerceIn(0, 2)
        val x = (seg + 4.dp) * whole + seg * (step - whole).coerceIn(0f, 1f) - 13.dp
        Box(
            Modifier.offset(x = x.coerceAtLeast(0.dp), y = (-9).dp).size(26.dp).border(3.dp, Nd.white, CircleShape).padding(3.dp).clip(CircleShape).background(soft),
            contentAlignment = Alignment.Center,
        ) { NdIcon(NdIcons.car, 15.dp, tone, 2.4f) }
    }
}

// ---------------------------------------------------------------------------------------------
// 54 Book from Gemini / shared text: the trip card the assistant fills, checked before booking.

data class AskView(val text: String, val name: String?, val phone: String?, val pickup: String?, val dropoff: String?, val time: String?)

class AskActions(val back: () -> Unit = {}, val change: () -> Unit = {}, val book: () -> Unit = {})

@Composable
fun AssistantBookingScreen(key: AssistantBooking) {
    val nav = LocalNavigator.current
    val text = key.text.trim()
    val phone = Regex("""(\+?64|0)[\s-]?\d{1,2}[\s-]?\d{3}[\s-]?\d{3,4}""").find(text)?.value
    val caller = rememberLoad(phone) { phone?.let { runCatching { Api.caller(Fmt.toE164(it)) }.getOrNull() } }
    val from = Regex("""(?i)\bfrom\s+(.+?)(?=\s+to\s+|[.,]|$)""").find(text)?.groupValues?.get(1)?.trim()
    val to = Regex("""(?i)\bto\s+(.+?)(?=\s+(at|for|on|by)\s+|[.,]|$)""").find(text)?.groupValues?.get(1)?.trim()
    val time = Regex("""(?i)\b(?:at|for|by)\s+(\d{1,2}(?::\d{2})?\s*(?:am|pm))""").find(text)?.groupValues?.get(1)?.uppercase()
    val start: (String) -> Unit = { step ->
        CallDraft.reset()
        CallDraft.startCall(phone?.let { Fmt.toE164(it) } ?: "", caller.data?.account?.name ?: "")
        CallDraft.caller = caller.data
        CallDraft.seedPickup = from ?: caller.data?.usualPickup ?: ""
        CallDraft.seedDropoff = to ?: ""
        nav.replaceTop(Pickup(step))
    }
    AssistantBookingContent(
        AskView(text, caller.data?.account?.name, phone?.let { Fmt.phone(Fmt.toE164(it)) }, from ?: caller.data?.usualPickup, to, time),
        AskActions(back = nav::back, change = { start("pickup") }, book = { start("pickup") }),
    )
}

@Composable
fun AssistantBookingContent(v: AskView, a: AskActions) {
    NdPage(top = 44.dp, gap = 12.dp, bottomSpace = 40.dp) {
        NdBackHeader("Book from text", "From Gemini or a shared message", a.back)
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
            T(v.text, nd(15, 700, Nd.ink, 20),
                Modifier.widthIn(max = 280.dp).clip(RoundedCornerShape(22.dp, 22.dp, 6.dp, 22.dp)).background(Nd.field).padding(horizontal = 14.dp, vertical = 10.dp))
        }
        T("Here it is in Nova Desk. Check it, then book.", nd(14, 700, Nd.ink, 19))
        val shape = RoundedCornerShape(28.dp)
        Column(
            Modifier.fillMaxWidth().clip(shape).background(Nd.card).border(1.5.dp, Nd.coralSoft, shape).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(24.dp).clip(CircleShape).background(Nd.coral), contentAlignment = Alignment.Center) { NdIcon(NdIcons.headset, 14.dp, Nd.white, 2.4f) }
                NdLabel("Nova Desk · new trip")
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                val who = v.name ?: v.phone ?: "Caller"
                BlobText(NdShapes.puffy, 40.dp, Nd.indigoSoft, Nd.indigoInk, initialsOf(who))
                Column(Modifier.weight(1f)) {
                    T(v.name ?: "New caller", nd(16, 1000, Nd.ink, 20), ellipsis = true)
                    T(v.phone ?: "No number in the text", nd(13, 700, Nd.inkSoft, 17, wide = true), ellipsis = true)
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).clip(CircleShape).background(Nd.indigo))
                    T(v.pickup ?: "Pickup: you'll pick it", nd(14, 800, if (v.pickup != null) Nd.ink else Nd.inkSoft, 19), ellipsis = true)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).clip(RoundedCornerShape(3.dp)).background(Nd.coral))
                    T(v.dropoff ?: "Drop-off: you'll pick it", nd(14, 800, if (v.dropoff != null) Nd.ink else Nd.inkSoft, 19), ellipsis = true)
                }
            }
            if (v.time != null) NdTag("Today ${v.time}", Nd.coralSoft, Nd.coralInk, NdIcons.calendar)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NdButton("Change it", a.change, Modifier.weight(1f), kind = Btn.Field, height = 52.dp, fontSize = 16)
            NdButton("Check and book", a.book, Modifier.weight(1.4f), height = 52.dp, fontSize = 16, icon = NdIcons.check)
        }
        T("Nothing is booked until you send it to a driver.", nd(12, 700, Nd.inkSoft, 17, align = TextAlign.Center), Modifier.fillMaxWidth())
    }
}
