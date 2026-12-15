@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.nova.admin.feature

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.nova.admin.data.*
import com.nova.admin.data.Broadcast as SentBroadcast
import com.nova.admin.navigation.*
import com.nova.admin.navigation.Broadcast
import com.nova.admin.platform.DeskWatcher
import com.nova.admin.platform.Notifier
import com.nova.admin.platform.Phone
import com.nova.admin.ui.components.*
import com.nova.admin.ui.icons.NovaIcons
import com.nova.admin.ui.theme.Brand
import com.nova.admin.ui.theme.scheme
import com.nova.admin.ui.theme.type
import java.time.ZoneId

internal fun signOutAndLeave(nav: Navigator) {
    CallLog.launch { Api.signOut() }
    DeskWatcher.stop()
    CallDraft.reset()
    nav.reset(Welcome)
}

// 45 Lost and found
@Composable
fun LostPropertyScreen() {
    val nav = LocalNavigator.current
    val run = rememberRunner()
    val items = rememberLoad { Api.lostItems() }
    var menu by remember { mutableStateOf<String?>(null) }
    val labels = mapOf("reported" to "Lost", "contacted" to "Driver asked", "returned" to "Returned", "closed" to "Closed")
    DeskPage("Lost and found", subtitle = items.data?.let { "${it.count { i -> i.status in listOf("reported", "contacted") }} open" }) { padding ->
        LoadedContent(items, padding) { list ->
            PageList(padding) {
                if (list.isEmpty()) item { EmptyState("Nothing lost", "Riders report lost items from their trip in the app.", NovaIcons.Box) }
                items(list, key = { it.id }) { i ->
                    RowCard(
                        i.description.ifBlank { i.itemKind }, listOfNotNull("Reported by ${i.reporterName}", i.driverName?.let { "in ${Fmt.firstName(it)}'s car" }, Fmt.ago(i.createdAt)).joinToString(" · "),
                        overline = i.itemKind.uppercase(),
                        trailing = {
                            Box {
                                Pill(labels[i.status] ?: i.status, when (i.status) { "returned", "closed" -> Tone.Good; "contacted" -> Tone.Info; else -> Tone.Warn })
                                DropdownMenu(menu == i.id, { menu = null }) {
                                    labels.forEach { (k, v) -> DropdownMenuItem(text = { Text(v) }, onClick = { menu = null; run.run("Marked $v") { Api.setLostItemStatus(i.id, k); items.refresh() } }) }
                                    DropdownMenuItem(text = { Text("Open the trip") }, onClick = { menu = null; nav.go(TripLive(i.rideId)) })
                                }
                            }
                        },
                        onClick = { menu = i.id },
                    )
                }
            }
        }
    }
}

// 46 Feedback
@Composable
fun FeedbackScreen() {
    val nav = LocalNavigator.current
    val tickets = rememberLoad(pollMs = 30_000) { Api.tickets() }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    DeskPage("Feedback", subtitle = "Complaints and help requests") { padding ->
        LoadedContent(tickets, padding) { all ->
            val list = if (tab == 0) all.filter { it.status == "open" } else all.filter { it.status != "open" }
            PageList(padding) {
                item { Segmented(listOf("Open ${all.count { it.status == "open" }}", "Done"), tab, { tab = it }) }
                if (list.isEmpty()) item { EmptyState(if (tab == 0) "Nothing open" else "Nothing yet", null, NovaIcons.Inbox) }
                items(list, key = { it.id }) { t ->
                    RowCard(t.subject.ifBlank { t.category }, listOfNotNull(t.userName, t.lastMessage?.take(80)).joinToString(" · "),
                        overline = "${t.category.uppercase()} · ${Fmt.ago(t.updatedAt)}",
                        trailing = { Pill("${t.messageCount}", Tone.Neutral) }, onClick = { nav.go(FeedbackThread(t.id)) })
                }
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
    DeskPage(ticket.data?.subject ?: "Feedback", subtitle = ticket.data?.let { "${it.userName} · ${it.userContact}" },
        actions = {
            ticket.data?.let { t ->
                if (t.status == "open") TextButton(onClick = { run.run("Marked done") { Api.setTicketStatus(t.id, "resolved"); nav.back() } }) { Text("Done") }
                else TextButton(onClick = { run.run("Opened again") { Api.setTicketStatus(t.id, "open"); ticket.refresh() } }) { Text("Reopen") }
            }
        },
        bottomBar = {
            Row(Modifier.fillMaxWidth().padding(12.dp).imePadding(), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(reply, { reply = it.take(2000) }, placeholder = { Text("Write back") }, modifier = Modifier.weight(1f))
                IconButton(enabled = reply.isNotBlank() && !run.busy, onClick = { run.run { Api.replyTicket(key.ticketId, reply.trim()); reply = ""; msgs.refresh() } }) { Icon(NovaIcons.Send, "Send") }
            }
        }) { padding ->
        LoadedContent(msgs, padding) { list ->
            PageList(padding) {
                ticket.data?.rideId?.let { rid -> item { RowCard("The trip", Fmt.shortId(rid), trailing = { Icon(NovaIcons.Chev, null) }, onClick = { nav.go(TripDetail(rid)) }) } }
                items(list, key = { it.id }) { m ->
                    val mine = m.senderRole == "admin"
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start) {
                        Column(Modifier.widthIn(max = 320.dp).clip(RoundedCornerShape(20.dp)).background(if (mine) scheme.primaryContainer else scheme.surfaceContainerHigh).padding(12.dp)) {
                            Text(m.body, style = type.bodyMedium)
                            Text(Fmt.dayTime(m.createdAt), style = type.labelSmall, color = scheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

// 47 Tell drivers
@Composable
fun BroadcastScreen() {
    val run = rememberRunner()
    val history = rememberLoad { Api.broadcasts() }
    val online = rememberLoad { Api.dispatchDrivers(null, null) }
    val approved = rememberLoad { Api.drivers().count { it.status == "approved" } }
    var audience by rememberSaveable { mutableIntStateOf(0) }
    var title by rememberSaveable { mutableStateOf("") }
    var body by rememberSaveable { mutableStateOf("") }
    var confirm by remember { mutableStateOf(false) }
    val count = if (audience == 0) online.data?.size else approved.data
    DeskPage("Tell drivers", subtitle = "Shows on their phone right away",
        bottomBar = { BottomAction("Send to ${count ?: "…"} drivers", enabled = title.isNotBlank() && body.isNotBlank() && (count ?: 0) > 0, busy = run.busy) { confirm = true } }) { padding ->
        PageList(padding) {
            item { Segmented(listOf("Online · ${online.data?.size ?: "…"}", "Every driver · ${approved.data ?: "…"}"), audience, { audience = it }) }
            item {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Busy area", "Road closed", "Bad weather").forEach { t -> AssistChip(onClick = { title = t }, label = { Text(t) }) }
                }
            }
            item { OutlinedTextField(title, { title = it.take(60) }, label = { Text("Title") }, singleLine = true, modifier = Modifier.fillMaxWidth()) }
            item {
                OutlinedTextField(body, { body = it.take(160) }, label = { Text("Message") }, supportingText = { Text("${body.length} / 160") }, minLines = 3, modifier = Modifier.fillMaxWidth())
            }
            if (title.isNotBlank() || body.isNotBlank()) item {
                Panel {
                    Text("How it looks", style = type.labelMediumEmphasized, color = scheme.onSurfaceVariant)
                    Text(title.ifBlank { "Nova" }, style = type.titleSmallEmphasized)
                    Text(body, style = type.bodyMedium, maxLines = 2)
                }
            }
            val sent: List<SentBroadcast> = history.data.orEmpty()
            if (sent.isNotEmpty()) item { SectionTitle("SENT") }
            items(sent, key = { it.id }) { b ->
                RowCard(b.title, b.body, overline = "${Fmt.dayTime(b.createdAt)} · ${b.adminName} · ${b.recipients} drivers")
            }
        }
    }
    if (confirm) ConfirmDialog("Send to ${count ?: 0} drivers?", "They get a notification now. You can't take it back.", "Send", onDismiss = { confirm = false }) {
        confirm = false
        run.run("Sent") { Api.broadcast(title.trim(), body.trim(), if (audience == 0) "online" else "approved"); title = ""; body = ""; history.refresh() }
    }
}

// 48 Queues
@Composable
fun QueuesScreen() {
    val nav = LocalNavigator.current
    val drivers = rememberLoad(pollMs = 15_000) { Api.dispatchDrivers(null, null) }
    DeskPage("Queues", subtitle = "Airport and taxi ranks") { padding ->
        LoadedContent(drivers, padding) { list ->
            val free = list.filter { it.free }
            PageList(padding) {
                item {
                    Panel(container = scheme.secondaryContainer) {
                        Text("Rank queues aren't tracked yet", style = type.titleSmallEmphasized, color = scheme.onSecondaryContainer)
                        Text("Nova doesn't know when a driver joins the airport or a rank. Until it does, here's everyone who is free now.", style = type.bodySmall, color = scheme.onSecondaryContainer)
                    }
                }
                item { SectionTitle("FREE NOW", "${free.size} of ${list.size} online") }
                items(free, key = { it.id }) { d ->
                    RowCard(d.name, listOfNotNull(d.vehicle, d.plate).joinToString(" · ").ifBlank { null }, leading = { Avatar(d.name, 36) }, onClick = { nav.go(DriverProfile(d.id)) })
                }
            }
        }
    }
}

// 49 Settings
@Composable
fun SettingsScreen() {
    val nav = LocalNavigator.current
    val context = LocalContext.current
    var lifecycleTick by remember { mutableIntStateOf(0) }
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) lifecycleTick++ }
        owner.lifecycle.addObserver(obs); onDispose { owner.lifecycle.removeObserver(obs) }
    }
    val me = SessionStore.session?.user
    var pickStart by remember { mutableStateOf(false) }
    var pickEnd by remember { mutableStateOf(false) }
    var signingOut by remember { mutableStateOf(false) }
    DeskPage("Settings", subtitle = listOfNotNull(me?.firstName, me?.email).joinToString(" · ")) { padding ->
        key(lifecycleTick) {
            PageList(padding) {
                item { SectionTitle("CALLS") }
                item { SwitchRow("Show who's calling", "Nova Desk looks up callers on this phone's calls", DeskPrefs.screenCalls) { DeskPrefs.saveScreenCalls(it) } }
                item { SwitchRow("Full-screen calls on the lock screen", if (Notifier.canFullScreen(context)) "Allowed" else "Tap to allow in Android settings", Notifier.canFullScreen(context)) { Notifier.openFullScreenSettings(context) } }
                item { SwitchRow("Record calls", "Off until Bhavya decides; callers would hear a notice first", DeskPrefs.recordCalls, enabled = false) {} }
                item { SwitchRow("Loud sound for SOS", "Soft for everything else", DeskPrefs.loudSos) { DeskPrefs.saveLoudSos(it) } }
                item { SectionTitle("SHIFT") }
                item { RowCard("Starts", DeskPrefs.shiftStart, onClick = { pickStart = true }) }
                item { RowCard("Ends", DeskPrefs.shiftEnd, onClick = { pickEnd = true }) }
                item { SwitchRow("Sign out when my shift ends", null, DeskPrefs.signOutAfterShift) { DeskPrefs.saveSignOutAfterShift(it) } }
                item { SwitchRow("Take cash bookings", null, DeskPrefs.takeCash) { DeskPrefs.saveTakeCash(it) } }
                item { SectionTitle("SCREEN") }
                item { SwitchRow("Bigger text", "For long shifts", DeskPrefs.biggerText) { DeskPrefs.saveBiggerText(it) } }
                item { RowCard("Live Updates", if (Notifier.canPromote(context)) "Trips can show on the status bar" else "Tap to allow trips on the status bar", onClick = { nav.go(LiveUpdates) }) }
                item { SwitchRow("Book from Gemini", "Lets Gemini fill a booking for you to check. Needs Android 17's app functions", DeskPrefs.appFunctions) { DeskPrefs.saveAppFunctions(it) } }
                item { SectionTitle("ACCOUNT") }
                item { TextButton(onClick = { signingOut = true }, colors = ButtonDefaults.textButtonColors(contentColor = scheme.error)) { Text("Sign out") } }
            }
        }
    }
    if (pickStart) { val (h, m) = DeskPrefs.shiftStart.split(":").map { it.toInt() }; TimeDialog(h, m, { pickStart = false }) { hh, mm -> pickStart = false; DeskPrefs.setShift("%02d:%02d".format(hh, mm), DeskPrefs.shiftEnd) } }
    if (pickEnd) { val (h, m) = DeskPrefs.shiftEnd.split(":").map { it.toInt() }; TimeDialog(h, m, { pickEnd = false }) { hh, mm -> pickEnd = false; DeskPrefs.setShift(DeskPrefs.shiftStart, "%02d:%02d".format(hh, mm)) } }
    if (signingOut) ConfirmDialog("Sign out of Nova Desk?", "You'll need a new code to sign in again.", "Sign out", destructive = true, onDismiss = { signingOut = false }) {
        signingOut = false; signOutAndLeave(nav)
    }
}

// 51 Live Updates
@Composable
fun LiveUpdatesScreen() {
    val context = LocalContext.current
    val live = rememberLoad(pollMs = 10_000) { Api.rides().filter { it.isLive() || it.needsDriver() } }
    DeskPage("Live Updates", subtitle = "Trips you're watching show on the status bar and lock screen") { padding ->
        PageList(padding) {
            item {
                Panel(container = if (Notifier.canPromote(context)) Brand.colors.successContainer else Brand.colors.cautionContainer) {
                    Text(if (Notifier.canPromote(context)) "Live Updates are on" else "Live Updates are off for Nova Desk", style = type.titleSmallEmphasized)
                    Text("On Android 16 and later, a watched trip stays pinned at the top with its progress. Older phones show a normal notification.", style = type.bodySmall)
                    TextButton(onClick = { Notifier.openLiveUpdateSettings(context) }) { Text("Open settings") }
                }
            }
            item { SectionTitle("LIVE TRIPS") }
            val list = live.data.orEmpty()
            if (live.data != null && list.isEmpty()) item { EmptyState("No live trips", null, NovaIcons.Route) }
            items(list, key = { it.id }) { r ->
                RowCard(r.riderName ?: "Rider", "${r.pickupName} → ${r.dropoffName}", trailing = {
                    FilledTonalButton(onClick = {
                        DeskWatcher.watchTrip(r.id)
                        CallLog.launch { Notifier.showTrip(context, Api.ride(r.id)) }
                    }) { Text("Pin") }
                })
            }
        }
    }
}

// 54 Book from Gemini / shared text
@Composable
fun AssistantBookingScreen(key: AssistantBooking) {
    val nav = LocalNavigator.current
    val text = key.text.trim()
    val phone = Regex("""(\+?64|0)[\s-]?\d{1,2}[\s-]?\d{3}[\s-]?\d{3,4}""").find(text)?.value
    val caller = rememberLoad(phone) { phone?.let { runCatching { Api.caller(Fmt.toE164(it)) }.getOrNull() } }
    val from = Regex("""(?i)\bfrom\s+(.+?)(?=\s+to\s+|[.,]|$)""").find(text)?.groupValues?.get(1)?.trim()
    val to = Regex("""(?i)\bto\s+(.+?)(?=\s+(at|for|on)\s+|[.,]|$)""").find(text)?.groupValues?.get(1)?.trim()
    DeskPage("New trip from text", subtitle = "Nothing is booked until you send it",
        bottomBar = {
            BottomAction("Check it and book", enabled = phone != null || from != null) {
                CallDraft.reset()
                CallDraft.startCall(phone?.let { Fmt.toE164(it) } ?: "", caller.data?.account?.name ?: "")
                CallDraft.caller = caller.data
                CallDraft.seedPickup = from ?: caller.data?.usualPickup ?: ""
                CallDraft.seedDropoff = to ?: ""
                nav.replaceTop(Pickup("pickup"))
            }
        }) { padding ->
        PageList(padding) {
            item { Panel { Text("“$text”", style = type.titleMedium) } }
            item { InfoLine("Caller", caller.data?.account?.name ?: phone?.let { Fmt.phone(Fmt.toE164(it)) } ?: "Not found in the text") }
            item { InfoLine("Pickup", from ?: caller.data?.usualPickup ?: "You'll pick it") }
            item { InfoLine("Drop-off", to ?: "You'll pick it") }
            item { Text("You check each place and the price before anything is sent to a driver.", style = type.bodySmall, color = scheme.onSurfaceVariant) }
        }
    }
}
