@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.nova.admin.feature

import android.Manifest
import android.content.pm.PackageManager
import android.telecom.TelecomManager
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
import androidx.core.content.ContextCompat
import com.nova.admin.data.*
import com.nova.admin.navigation.*
import com.nova.admin.platform.Net
import com.nova.admin.platform.Notifier
import com.nova.admin.platform.Phone
import com.nova.admin.ui.components.*
import com.nova.admin.ui.icons.NovaIcons
import com.nova.admin.ui.theme.Brand
import com.nova.admin.ui.theme.scheme
import com.nova.admin.ui.theme.type
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.launch

/** Rides in the dispatcher's area (all areas when none is picked). */
internal fun List<AdminRide>.inMyArea(): List<AdminRide> =
    if (DeskPrefs.areaName.isBlank()) this else filter { it.serviceAreaName.isBlank() || it.serviceAreaName == DeskPrefs.areaName }

internal fun AdminRide.isLive() = status in listOf("accepted", "arriving", "in_progress")
internal fun AdminRide.needsDriver() = status == "requested"
internal fun AdminRide.failed() = status in listOf("no_drivers", "expired")
internal fun isToday(iso: String?): Boolean =
    Fmt.instant(iso)?.atZone(ZoneId.systemDefault())?.toLocalDate() == LocalDate.now()

/** Everything the switchboard shows, loaded together. */
internal data class DeskBoard(
    val rides: List<AdminRide>,
    val freeDrivers: Int,
    val onlineDrivers: Int,
    val sos: List<SosIncident>,
    val calls: List<DeskCall>,
    val pendingDrivers: Int,
    val openTickets: Int,
)

internal suspend fun loadBoard(): DeskBoard {
    val rides = Api.rides().inMyArea()
    val drivers = runCatching { Api.dispatchDrivers(null, null) }.getOrDefault(emptyList())
    val sos = runCatching { Api.sos() }.getOrDefault(emptyList())
    val calls = runCatching { Api.calls(limit = 100) }.getOrDefault(emptyList())
    val pending = runCatching { Api.drivers().count { it.status == "pending" } }.getOrDefault(0)
    val tickets = runCatching { Api.tickets().count { it.status == "open" } }.getOrDefault(0)
    return DeskBoard(rides, drivers.count { it.free }, drivers.size, sos, calls, pending, tickets)
}

/** Missed calls nobody has called back yet (no later outbound call to that number). */
internal fun List<DeskCall>.unansweredMissed(): List<DeskCall> {
    val sorted = sortedBy { it.startedAt }
    return sorted.filter { c ->
        c.outcome == "missed" && c.direction == "in" && isToday(c.startedAt) &&
            sorted.none { o -> o.phone == c.phone && o.startedAt > c.startedAt && (o.direction == "out" || o.outcome != "missed") }
    }.distinctBy { it.phone }
}

// 11 Switchboard
@Composable
fun SwitchboardScreen() {
    val nav = LocalNavigator.current
    val context = LocalContext.current
    val board = rememberLoad(pollMs = 10_000) { loadBoard() }
    var newCall by remember { mutableStateOf(false) }
    Scaffold(
        containerColor = scheme.surface,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = scheme.surface),
                title = {
                    Column {
                        Text("Nova Desk", style = type.titleLargeEmphasized)
                        Text(
                            listOf(DeskPrefs.areaName.ifBlank { "All areas" }, Fmt.day(java.time.Instant.now().toString())).joinToString(" · "),
                            style = type.bodySmall, color = scheme.onSurfaceVariant,
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { nav.go(Search) }) { Icon(NovaIcons.Search, "Search") }
                    BadgedBox(badge = {
                        val n = board.data?.let { it.sos.size + it.rides.count { r -> r.needsDriver() || r.failed() && isToday(r.createdAt) } } ?: 0
                        if (n > 0) Badge { Text("$n") }
                    }) { IconButton(onClick = { nav.go(Inbox) }) { Icon(NovaIcons.Bell, "Alerts") } }
                    IconButton(onClick = { nav.go(More) }) { Icon(NovaIcons.Menu, "More") }
                },
            )
        },
    ) { padding ->
        LoadedContent(board, padding) { b ->
            val waiting = b.rides.filter { it.needsDriver() }
            val live = b.rides.filter { it.isLive() }
            val failed = b.rides.filter { it.failed() && Fmt.minutesSince(it.createdAt) < 60 }
            val missed = b.calls.unansweredMissed()
            PageList(padding) {
                if (!Net.online) item { OfflineBanner { nav.go(Offline) } }
                b.sos.forEach { s ->
                    item(key = "sos" + s.id) {
                        RowCard(
                            "${if (s.role == "driver") "Driver" else "Rider"} SOS: ${s.userName.ifBlank { "unknown" }}",
                            "Pressed ${Fmt.ago(s.createdAt)} · tap to help",
                            container = scheme.errorContainer,
                            leading = { ShapeIcon(NovaIcons.Warning, scheme.error, scheme.onError) },
                            onClick = { nav.go(Sos(s.id)) },
                        )
                    }
                }
                if (CallDraft.active) item {
                    val d = CallDraft
                    RowCard(
                        d.callerName.ifBlank { Fmt.phone(d.callerPhone).ifBlank { "Booking in progress" } },
                        if (d.dropped) "Call dropped · draft saved, ${d.filled} of 4" else "On a call · ${d.filled} of 4 done",
                        overline = if (d.dropped) "NOT FINISHED" else "ON CALL",
                        container = scheme.primaryContainer,
                        leading = { Avatar(d.callerName.ifBlank { "?" }, container = scheme.primary, content = scheme.onPrimary) },
                        trailing = { FilledTonalButton(onClick = { nav.go(if (d.dropped) CallDropped else CallSheet) }) { Text(if (d.dropped) "Finish" else "Open") } },
                    )
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        StatTile("${missed.size}", "missed, need a call back", Modifier.weight(1f), if (missed.isEmpty()) Tone.Neutral else Tone.Bad) { nav.go(Calls) }
                        StatTile("${waiting.size}", if (waiting.isEmpty()) "waiting for a driver" else "waiting · longest ${waiting.maxOf { Fmt.minutesSince(it.createdAt) }} min", Modifier.weight(1f), if (waiting.isEmpty()) Tone.Neutral else Tone.Warn) { nav.go(Trips) }
                    }
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        StatTile("${live.size}", "live trips", Modifier.weight(1f), Tone.Info) { nav.go(Trips) }
                        StatTile("${b.freeDrivers}", "drivers free of ${b.onlineDrivers} online", Modifier.weight(1f), Tone.Good) { nav.go(Drivers) }
                    }
                }
                val needs = failed + waiting.filter { Fmt.minutesSince(it.createdAt) >= 2 }
                if (needs.isNotEmpty() || b.pendingDrivers > 0 || b.openTickets > 0) item { SectionTitle("Needs you", "${needs.size + (if (b.pendingDrivers > 0) 1 else 0) + (if (b.openTickets > 0) 1 else 0)}") }
                items(needs, key = { "n" + it.id }) { r ->
                    RowCard(
                        if (r.failed()) "No driver took ${Fmt.firstName(r.riderName ?: "the")}'s trip" else "${Fmt.firstName(r.riderName ?: "A rider")} is waiting for a driver",
                        "${r.pickupName} → ${r.dropoffName} · ${Fmt.ago(r.createdAt)}",
                        leading = { ShapeIcon(NovaIcons.Car, Brand.colors.cautionContainer, Brand.colors.caution) },
                        trailing = { FilledTonalButton(onClick = { nav.go(Reassign(r.id)) }) { Text(if (r.failed()) "Re-send" else "Assign") } },
                        onClick = { nav.go(TripDetail(r.id)) },
                    )
                }
                if (b.pendingDrivers > 0) item {
                    RowCard("${b.pendingDrivers} new driver${if (b.pendingDrivers == 1) "" else "s"} to check", "Licence, endorsement and car papers",
                        leading = { ShapeIcon(NovaIcons.People, scheme.secondaryContainer, scheme.onSecondaryContainer) }, onClick = { nav.go(Approvals) })
                }
                if (b.openTickets > 0) item {
                    RowCard("${b.openTickets} open complaint${if (b.openTickets == 1) "" else "s"}", "Riders and drivers waiting for an answer",
                        leading = { ShapeIcon(NovaIcons.Msg, scheme.secondaryContainer, scheme.onSecondaryContainer) }, onClick = { nav.go(Feedback) })
                }
                if (needs.isEmpty() && b.sos.isEmpty() && missed.isEmpty()) item { EmptyState("All calm", "Nothing needs you right now.") }
                item { SectionTitle("Live now", "${live.size}") }
                items(live.take(6), key = { "l" + it.id }) { r -> RideRow(r) { nav.go(TripLive(r.id)) } }
                item {
                    OutlinedButton(onClick = { newCall = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                        Icon(NovaIcons.PhoneIn, null); Spacer(Modifier.width(8.dp)); Text("Caller on the line? Start a booking")
                    }
                }
            }
        }
    }
    if (newCall) NewCallDialog(onDismiss = { newCall = false }) { phone, name ->
        newCall = false
        Notifier.clearIncomingCall(context)
        nav.go(Incoming(phone, name))
    }
}

@Composable
internal fun OfflineBanner(onClick: () -> Unit) {
    RowCard("No internet on this phone", "Bookings are saved and sent when you're back", container = scheme.errorContainer,
        leading = { ShapeIcon(NovaIcons.WifiOff, scheme.error, scheme.onError) }, onClick = onClick)
}

@Composable
internal fun RideRow(r: AdminRide, onClick: () -> Unit) {
    RowCard(
        r.riderName ?: "Rider",
        "${r.pickupName} → ${r.dropoffName}" + (r.driverName?.let { " · ${Fmt.firstName(it)}" } ?: ""),
        overline = "${Fmt.time(r.createdAt)} · ${Fmt.status(r.status).uppercase()}",
        trailing = { Text(Fmt.money(r.fareCents, r.currency), style = type.titleSmallEmphasized) },
        leading = { Avatar(r.riderName ?: "?", size = 40, container = toneColors(rideTone(r.status)).first, content = toneColors(rideTone(r.status)).second) },
        onClick = onClick,
    )
}

/** Type or pick the caller's number to start a booking by hand. */
@Composable
fun NewCallDialog(onDismiss: () -> Unit, onStart: (String, String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var phone by rememberSaveable { mutableStateOf("") }
    var name by rememberSaveable { mutableStateOf("") }
    val picker = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) { res ->
        val uri = res.data?.data ?: return@rememberLauncherForActivityResult
        scope.launchPick(context, uri) { n, p -> name = n; phone = p }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New booking") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(phone, { phone = it.take(20) }, label = { Text("Caller's number") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone))
                OutlinedTextField(name, { name = it.take(60) }, label = { Text("Name (optional)") }, singleLine = true)
                TextButton(onClick = { picker.launch(com.nova.admin.platform.ContactPicker.intent()) }) { Text("Pick from contacts") }
            }
        },
        confirmButton = { TextButton(enabled = phone.count { it.isDigit() } >= 7, onClick = { onStart(Fmt.toE164(phone), name.trim()) }) { Text("Start") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

internal fun kotlinx.coroutines.CoroutineScope.launchPick(context: android.content.Context, uri: android.net.Uri, onPicked: (String, String) -> Unit) {
    launch { com.nova.admin.platform.ContactPicker.read(context, uri)?.let { onPicked(it.name, it.phone) } }
}

// 12 Incoming call (known caller) and 13 New caller
@Composable
fun IncomingScreen(key: Incoming) {
    val nav = LocalNavigator.current
    val context = LocalContext.current
    val caller = rememberLoad(key.phone) { Api.caller(key.phone) }
    var name by rememberSaveable { mutableStateOf(key.name) }
    fun answer(then: Route, seedPickup: String = "", seedDropoff: String = "") {
        Notifier.clearIncomingCall(context)
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.ANSWER_PHONE_CALLS) == PackageManager.PERMISSION_GRANTED
        if (granted) runCatching {
            @Suppress("DEPRECATION")
            context.getSystemService(TelecomManager::class.java)?.acceptRingingCall()
        }
        val info = caller.data
        if (CallDraft.callerPhone != (info?.phone ?: key.phone) || !CallDraft.active) CallDraft.startCall(info?.phone ?: key.phone)
        CallDraft.callerName = info?.account?.name?.takeIf { it.isNotBlank() } ?: name.trim()
        CallDraft.caller = info
        CallDraft.seedPickup = seedPickup
        CallDraft.seedDropoff = seedDropoff
        nav.replaceTop(then)
    }
    DeskPage("Nova line", subtitle = "Ringing") { padding ->
        LoadedContent(caller, padding) { c ->
            val known = c.known
            PageList(padding) {
                item {
                    Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Avatar(c.account?.name ?: name.ifBlank { "?" }, size = 96)
                        Text(c.account?.name ?: if (known) "Caller" else "New caller", style = type.headlineSmallEmphasized)
                        Text(Fmt.phone(c.phone) + if (Fmt.isLandline(c.phone)) " · landline" else " · mobile", style = type.bodyLarge, color = scheme.onSurfaceVariant)
                        Text(
                            if (known) listOfNotNull("${c.tripsCount} trips", c.callsCount.takeIf { it > 0 }?.let { "$it calls" }, c.lastCall?.let { "last called ${Fmt.ago(it.startedAt)}" }).joinToString(" · ")
                            else "Never called before",
                            style = type.bodyMedium, color = scheme.onSurfaceVariant,
                        )
                        if (c.account?.deactivated == true) Pill("Account blocked", Tone.Bad)
                        if (c.openSos) Pill("Has an open SOS", Tone.Bad)
                    }
                }
                if (known && c.recentTrips.isNotEmpty()) {
                    item { SectionTitle("Answer and book their usual") }
                    items(c.recentTrips.distinctBy { it.pickupName to it.dropoffName }.take(3), key = { it.rideId }) { t ->
                        RowCard(
                            "${t.pickupName} → ${t.dropoffName}",
                            "Last ${Fmt.dayTime(t.createdAt)} · ${Fmt.money(t.fareCents, t.currency)}",
                            leading = { ShapeIcon(NovaIcons.Route, scheme.secondaryContainer, scheme.onSecondaryContainer) },
                            onClick = { answer(Pickup("pickup"), t.pickupName, t.dropoffName) },
                        )
                    }
                }
                if (!known) item {
                    Panel {
                        Text("Nova Desk will handle this caller", style = type.titleSmallEmphasized)
                        if (Fmt.isLandline(c.phone)) Text("Landlines can't get texts. Call them back when the driver is outside and read out the plate.", style = type.bodySmall, color = scheme.onSurfaceVariant)
                        Text("Ask their name first. It goes on the booking.", style = type.bodySmall, color = scheme.onSurfaceVariant)
                    }
                }
                if (c.account == null) item {
                    OutlinedTextField(name, { name = it.take(60) }, label = { Text("Caller's name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(onClick = {
                            Notifier.clearIncomingCall(context)
                            caller.data?.let { info ->
                                CallLog.launchLog(LogCallRequest(phone = info.phone, callerName = name.ifBlank { null }, direction = "in", outcome = "missed"))
                            }
                            nav.back()
                        }, modifier = Modifier.weight(1f).heightIn(min = 56.dp)) { Text("Missed it") }
                        Button(onClick = { answer(Pickup("pickup")) }, modifier = Modifier.weight(1f).heightIn(min = 56.dp)) { Text("Answer", style = type.labelLargeEmphasized) }
                    }
                }
                if (c.account != null) item {
                    TextButton(onClick = { nav.go(RiderProfile(c.account.userId, c.phone)) }) { Text("Open ${Fmt.firstName(c.account.name)}'s profile") }
                }
            }
        }
    }
}

/** Fire-and-forget call logging that outlives the screen. */
internal object CallLog {
    private val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main)
    fun launchLog(req: LogCallRequest) { scope.launch { runCatching { Api.logCall(req) } } }
    /** Fire-and-forget work that must outlive the screen that started it. */
    fun launch(block: suspend () -> Unit) { scope.launch { runCatching { block() } } }
}

// 19 Calls
@Composable
fun CallsScreen() {
    val nav = LocalNavigator.current
    val context = LocalContext.current
    val run = rememberRunner()
    val calls = rememberLoad(pollMs = 20_000) { Api.calls(limit = 200) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var logging by remember { mutableStateOf(false) }
    DeskPage("Calls", subtitle = calls.data?.let { l -> "Today · ${l.count { isToday(it.startedAt) }} logged" }, actions = {
        IconButton(onClick = { logging = true }) { Icon(NovaIcons.Plus, "Log a call") }
    }) { padding ->
        LoadedContent(calls, padding) { list ->
            val missed = list.unansweredMissed()
            PageList(padding) {
                item { Segmented(listOf("Missed ${missed.size}", "All"), tab, { tab = it }) }
                if (tab == 0) {
                    if (missed.isEmpty()) item { EmptyState("No one to call back", "Missed calls show here until someone calls them back.") }
                    else item {
                        Panel(container = scheme.primaryContainer) {
                            Text("Call them back in turn", style = type.titleSmallEmphasized, color = scheme.onPrimaryContainer)
                            Text("Oldest first. Starts with ${Fmt.phone(missed.first().phone)}.", style = type.bodySmall, color = scheme.onPrimaryContainer)
                            Button(onClick = {
                                val first = missed.first()
                                Phone.dial(context, first.phone)
                                CallLog.launchLog(LogCallRequest(phone = first.phone, callerName = first.callerName, direction = "out", outcome = "other", note = "Call back"))
                            }) { Text("Start") }
                        }
                    }
                    items(missed, key = { it.id }) { c -> CallRow(c, callBack = true) }
                } else {
                    if (list.isEmpty()) item { EmptyState("No calls logged yet") }
                    items(list, key = { it.id }) { c -> CallRow(c, callBack = c.outcome == "missed") }
                }
            }
        }
    }
    if (logging) LogCallDialog(onDismiss = { logging = false }) { req ->
        logging = false
        run.run("Call logged") { Api.logCall(req); calls.refresh() }
    }
}

@Composable
private fun CallRow(c: DeskCall, callBack: Boolean) {
    val nav = LocalNavigator.current
    val context = LocalContext.current
    val outcome = when (c.outcome) { "booked" -> "Booked"; "info" -> "Asked a question"; "missed" -> "Missed"; "dropped" -> "Dropped"; else -> "Other" }
    RowCard(
        c.callerName ?: Fmt.phone(c.phone),
        listOfNotNull(
            "${if (c.direction == "out") "Called them" else outcome} · ${Fmt.dayTime(c.startedAt)}",
            c.durationSeconds?.let { Fmt.clock(it.toLong()) },
            c.adminName.takeIf { it.isNotBlank() }?.let { Fmt.firstName(it) },
            c.note,
        ).joinToString(" · "),
        leading = { ShapeIcon(if (c.direction == "out") NovaIcons.Phone else NovaIcons.PhoneIn, if (c.outcome == "missed") scheme.errorContainer else scheme.surfaceContainerHighest, if (c.outcome == "missed") scheme.onErrorContainer else scheme.onSurfaceVariant) },
        trailing = {
            if (callBack) FilledTonalButton(onClick = {
                Phone.dial(context, c.phone)
                CallLog.launchLog(LogCallRequest(phone = c.phone, callerName = c.callerName, direction = "out", outcome = "other", note = "Call back"))
            }) { Text("Call back") }
            else if (c.rideId != null) Pill("Trip", Tone.Good)
        },
        onClick = { if (c.rideId != null) nav.go(TripDetail(c.rideId)) else nav.go(RiderProfile(phone = c.phone)) },
    )
}

@Composable
fun LogCallDialog(onDismiss: () -> Unit, onLog: (LogCallRequest) -> Unit) {
    var phone by rememberSaveable { mutableStateOf("") }
    var name by rememberSaveable { mutableStateOf("") }
    var outcome by rememberSaveable { mutableIntStateOf(0) }
    var note by rememberSaveable { mutableStateOf("") }
    val outcomes = listOf("missed" to "Missed", "info" to "Question", "booked" to "Booked", "other" to "Other")
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Log a call") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(phone, { phone = it.take(20) }, label = { Text("Number") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone))
                OutlinedTextField(name, { name = it.take(60) }, label = { Text("Name (optional)") }, singleLine = true)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    outcomes.forEachIndexed { i, (_, label) -> FilterChip(selected = outcome == i, onClick = { outcome = i }, label = { Text(label) }) }
                }
                OutlinedTextField(note, { note = it.take(200) }, label = { Text("Note (optional)") })
            }
        },
        confirmButton = {
            TextButton(enabled = phone.count { it.isDigit() } >= 7, onClick = {
                onLog(LogCallRequest(phone = Fmt.toE164(phone), callerName = name.trim().ifBlank { null }, direction = "in", outcome = outcomes[outcome].first, note = note.trim().ifBlank { null }))
            }) { Text("Log it") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

// 42 Inbox / alerts
@Composable
fun InboxScreen() {
    val nav = LocalNavigator.current
    val board = rememberLoad(pollMs = 15_000) { loadBoard() }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    DeskPage("Alerts", actions = { IconButton(onClick = { nav.go(Settings) }) { Icon(NovaIcons.Sliders, "Settings") } }) { padding ->
        LoadedContent(board, padding) { b ->
            data class Alert(val key: String, val title: String, val body: String, val time: String, val urgent: Boolean, val icon: androidx.compose.ui.graphics.vector.ImageVector, val go: Route)
            val alerts = buildList {
                b.sos.forEach { add(Alert("s" + it.id, "${if (it.role == "driver") "Driver" else "Rider"} SOS: ${it.userName}", "Pressed SOS", it.createdAt, true, NovaIcons.Warning, Sos(it.id))) }
                b.rides.filter { it.needsDriver() && Fmt.minutesSince(it.createdAt) >= 2 }.forEach {
                    add(Alert("w" + it.id, "${Fmt.firstName(it.riderName ?: "A rider")}'s trip needs a driver", "${it.pickupName} → ${it.dropoffName}", it.createdAt, true, NovaIcons.Car, Reassign(it.id)))
                }
                b.rides.filter { it.failed() && isToday(it.createdAt) }.forEach {
                    add(Alert("f" + it.id, "No driver took ${Fmt.firstName(it.riderName ?: "a")}'s trip", "${it.pickupName} → ${it.dropoffName}", it.createdAt, true, NovaIcons.Car, Reassign(it.id)))
                }
                if (CallDraft.dropped) add(Alert("draft", "Call dropped while booking", "${CallDraft.callerName.ifBlank { Fmt.phone(CallDraft.callerPhone) }} · draft saved", java.time.Instant.ofEpochMilli(CallDraft.droppedAt).toString(), true, NovaIcons.Phone, CallDropped))
                b.calls.unansweredMissed().forEach { add(Alert("m" + it.id, "Missed call · ${it.callerName ?: Fmt.phone(it.phone)}", "Needs a call back", it.startedAt, true, NovaIcons.PhoneIn, Calls)) }
                if (b.pendingDrivers > 0) add(Alert("drivers", "New drivers want to join", "${b.pendingDrivers} waiting for checks", "", false, NovaIcons.People, Approvals))
                if (b.openTickets > 0) add(Alert("tickets", "Open complaints", "${b.openTickets} waiting for an answer", "", false, NovaIcons.Msg, Feedback))
            }
            val shown = if (tab == 0) alerts.filter { it.urgent } else alerts
            PageList(padding) {
                item { Segmented(listOf("Needs you ${alerts.count { it.urgent }}", "All"), tab, { tab = it }) }
                if (shown.isEmpty()) item { EmptyState("Nothing needs you", "New alerts land here first.") }
                items(shown, key = { it.key }) { a ->
                    RowCard(a.title, a.body, overline = a.time.takeIf { it.isNotBlank() }?.let { Fmt.time(it) },
                        leading = { ShapeIcon(a.icon, if (a.urgent) scheme.errorContainer else scheme.secondaryContainer, if (a.urgent) scheme.onErrorContainer else scheme.onSecondaryContainer) },
                        onClick = { nav.go(a.go) })
                }
            }
        }
    }
}

// 41 Search
@Composable
fun SearchScreen() {
    val nav = LocalNavigator.current
    var q by rememberSaveable { mutableStateOf("") }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val data = rememberLoad { Triple(Api.users(), Api.drivers(), Api.rides()) }
    DeskPage("Search") { padding ->
        LoadedContent(data, padding) { (users, drivers, rides) ->
            val needle = q.trim().lowercase()
            val digits = needle.filter { it.isDigit() }
            fun phoneMatch(p: String?) = digits.length >= 3 && p != null && (p.filter { it.isDigit() }.contains(digits) || Fmt.phone(p).filter { it.isDigit() }.contains(digits))
            val riders = if (needle.length < 2) emptyList() else users.filter { it.role == "rider" && (it.name.lowercase().contains(needle) || phoneMatch(it.phone) || it.email?.lowercase()?.contains(needle) == true) }
            val ds = if (needle.length < 2) emptyList() else drivers.filter { it.name.lowercase().contains(needle) || phoneMatch(it.phone) || it.vehicle?.lowercase()?.contains(needle) == true }
            val ts = if (needle.length < 2) emptyList() else rides.filter {
                (it.riderName ?: "").lowercase().contains(needle) || it.pickupName.lowercase().contains(needle) ||
                    it.dropoffName.lowercase().contains(needle) || Fmt.shortId(it.id).lowercase().contains(needle)
            }
            PageList(padding) {
                item {
                    OutlinedTextField(q, { q = it.take(60) }, placeholder = { Text("Name, phone number, place or trip") }, singleLine = true,
                        leadingIcon = { Icon(NovaIcons.Search, null) }, modifier = Modifier.fillMaxWidth())
                }
                item { Segmented(listOf("All", "Riders ${riders.size}", "Trips ${ts.size}", "Drivers ${ds.size}"), tab, { tab = it }) }
                if (tab == 0 || tab == 1) items(riders.take(30), key = { "u" + it.id }) { u ->
                    RowCard(u.name, "${Fmt.phone(u.phone)} · ${u.ridesCount} trips", leading = { Avatar(u.name, 40) }, onClick = { nav.go(RiderProfile(u.id, u.phone)) })
                }
                if (tab == 0 || tab == 2) items(ts.take(30), key = { "r" + it.id }) { r -> RideRow(r) { nav.go(TripDetail(r.id)) } }
                if (tab == 0 || tab == 3) items(ds.take(30), key = { "d" + it.userId }) { d ->
                    RowCard(d.name, listOfNotNull(d.vehicle, Fmt.phone(d.phone)).joinToString(" · "), leading = { Avatar(d.name, 40, scheme.secondaryContainer, scheme.onSecondaryContainer) }, onClick = { nav.go(DriverProfile(d.userId)) })
                }
                if (needle.length >= 2 && riders.isEmpty() && ds.isEmpty() && ts.isEmpty()) item { EmptyState("Nothing matches “$q”", "Try a phone number or part of a name.", NovaIcons.Search) }
            }
        }
    }
}

// 35 Offline
@Composable
fun OfflineScreen() {
    val nav = LocalNavigator.current
    val run = rememberRunner()
    var saved by remember { mutableStateOf(DeskPrefs.savedBookings()) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(1000); now = System.currentTimeMillis() } }
    fun sendAll() = run.run(onError = { saved = DeskPrefs.savedBookings() }) {
        val sent = sendSavedBookings()
        saved = DeskPrefs.savedBookings()
        run.say(if (sent > 0) "Sent $sent saved booking${if (sent == 1) "" else "s"}" else if (Net.online) "You're back online" else "Still offline")
    }
    LaunchedEffect(Net.online) { if (Net.online && saved.isNotEmpty()) sendAll() }
    DeskPage(if (Net.online) "Back online" else "Offline", subtitle = if (Net.online) "Connected" else "No internet on this phone",
        bottomBar = { BottomAction("Try again", busy = run.busy, secondary = "Call a driver", onSecondary = { nav.go(Drivers) }) { sendAll() } }) { padding ->
        PageList(padding) {
            if (!Net.online) item {
                Panel(container = scheme.errorContainer) {
                    Text("Lost it ${Fmt.clock(((now - Net.lostAt).coerceAtLeast(0)) / 1000)} ago", style = type.titleSmallEmphasized, color = scheme.onErrorContainer)
                    Text("Nova Desk tries again by itself as soon as the phone is back online.", style = type.bodySmall, color = scheme.onErrorContainer)
                }
            }
            item { SectionTitle("What still works") }
            item { RowCard("Calls still ring", "Phone network, not internet", trailing = { Pill("Working", Tone.Good) }) }
            item { RowCard("Bookings are saved", "They send when you're back", trailing = { Pill("${saved.size} saved", Tone.Info) }) }
            item { RowCard("Drivers can't see new trips", "Call one yourself if urgent", trailing = { Pill("Wait", Tone.Warn) }) }
            if (saved.isNotEmpty()) item { SectionTitle("Saved on this phone", "${saved.size}") }
            items(saved, key = { it.id }) { b ->
                RowCard(b.callerName.ifBlank { Fmt.phone(b.callerPhone) }, "${b.pickup.name} → ${b.dropoff.name} · ${b.productName}",
                    overline = Fmt.time(java.time.Instant.ofEpochMilli(b.savedAt).toString()),
                    trailing = { Pill("Waiting to send", Tone.Warn) })
            }
        }
    }
}

/** Sends every saved booking (fresh price, then dispatch). Returns how many went. */
internal suspend fun sendSavedBookings(): Int {
    var sent = 0
    for (b in DeskPrefs.savedBookings()) {
        val q = Api.quote(LatLng(b.pickup.lat, b.pickup.lng), LatLng(b.dropoff.lat, b.dropoff.lng))
        val product = q.options.firstOrNull { it.productId == b.productId } ?: q.options.firstOrNull() ?: continue
        val res = Api.dispatch(
            DispatchRequest(
                quoteId = q.quoteId, productId = product.productId,
                pickupName = b.pickup.name, pickupAddress = b.pickup.address,
                dropoffName = b.dropoff.name, dropoffAddress = b.dropoff.address,
                passengerName = b.callerName.ifBlank { "Caller" }, passengerPhone = b.callerPhone,
                note = b.note, wheelchair = b.wheelchair,
            ),
        )
        com.nova.admin.platform.DeskWatcher.watchTrip(res.rideId)
        DeskPrefs.putSavedBookings(DeskPrefs.savedBookings().filterNot { it.id == b.id })
        sent++
    }
    return sent
}

// 36 Call dropped
@Composable
fun CallDroppedScreen() {
    val nav = LocalNavigator.current
    val context = LocalContext.current
    val d = CallDraft
    val first = Fmt.firstName(d.callerName.ifBlank { "the caller" })
    DeskPage("Booking not finished", subtitle = "Saved as a draft${if (d.droppedAt > 0) " · " + Fmt.time(java.time.Instant.ofEpochMilli(d.droppedAt).toString()) else ""}",
        bottomBar = {
            BottomAction("Call $first back", secondary = "Text them", onSecondary = {
                Phone.text(context, d.callerPhone, "Kia ora, it's Nova Taxis. Sorry we got cut off. Reply with your pickup and time, or call us back.")
            }) {
                Phone.dial(context, d.callerPhone)
                d.dropped = false
                nav.replaceTop(CallSheet)
            }
        }) { padding ->
        PageList(padding) {
            item {
                Panel {
                    Text("$first hung up before booking", style = type.titleMediumEmphasized)
                    Text("Nothing is lost. What you had is saved below, so the call back takes seconds.", style = type.bodyMedium, color = scheme.onSurfaceVariant)
                }
            }
            item { SectionTitle("Saved so far", "${d.filled} of 4") }
            item { DraftLine("Caller", listOf(d.callerName, Fmt.phone(d.callerPhone)).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { null }) }
            item { DraftLine("Pickup", d.pickup?.let { "${it.name}, ${it.address}" }) }
            item { DraftLine("Drop-off", d.dropoff?.let { "${it.name}, ${it.address}" }) }
            item { DraftLine("Ride and time", d.option?.let { "${it.name} · ${Fmt.money(it.fareCents)}" + (d.scheduledAt?.let { t -> " · later " + t.toLocalTime() } ?: "") }) }
            if (Fmt.isLandline(d.callerPhone)) item { Text("This is a landline, so texts won't reach it.", style = type.bodySmall, color = scheme.onSurfaceVariant) }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = { d.dropped = false; nav.replaceTop(CallSheet) }, modifier = Modifier.weight(1f)) { Text("Finish booking") }
                    TextButton(onClick = {
                        CallLog.launchLog(LogCallRequest(phone = d.callerPhone, callerName = d.callerName.ifBlank { null }, direction = "in", outcome = "dropped",
                            durationSeconds = if (d.callStartedAt > 0) ((d.droppedAt - d.callStartedAt) / 1000).toInt() else null))
                        d.reset(); nav.reset(Desk)
                    }, modifier = Modifier.weight(1f)) { Text("Discard draft") }
                }
            }
        }
    }
}

@Composable
private fun DraftLine(label: String, value: String?) {
    RowCard(label.uppercase(), value ?: "Not picked yet",
        leading = { ShapeIcon(if (value != null) NovaIcons.Check else NovaIcons.Clock, if (value != null) Brand.colors.successContainer else scheme.surfaceContainerHighest, if (value != null) Brand.colors.onSuccessContainer else scheme.onSurfaceVariant, 36) })
}
