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

/** Counts for the More page. */
internal data class MoreCounts(val tripsToday: Int, val later: Int, val sos: Int, val feedback: Int, val admins: Int)

// 28 More
@Composable
fun MoreScreen() {
    val nav = LocalNavigator.current
    val me = SessionStore.session?.user
    val counts = rememberLoad(pollMs = 30_000) {
        val rides = Api.rides()
        MoreCounts(
            rides.count { isToday(it.createdAt) }, rides.count { it.status == "scheduled" },
            Api.sos().size, Api.tickets().count { it.status == "open" }, Api.users().count { it.role == "admin" && it.active },
        )
    }
    var ending by remember { mutableStateOf(false) }
    val c = counts.data
    DeskPage("More", back = false, actions = { IconButton(onClick = { nav.go(Settings) }) { Icon(NovaIcons.Sliders, "Settings") } }) { padding ->
        PageList(padding) {
            item {
                Panel(container = scheme.primaryContainer) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Avatar(listOfNotNull(me?.firstName, me?.lastName).joinToString(" ").ifBlank { "Me" }, 48, scheme.primary, scheme.onPrimary)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(listOfNotNull(me?.firstName, me?.lastName).joinToString(" ").ifBlank { me?.email ?: "Dispatcher" }, style = type.titleMediumEmphasized, color = scheme.onPrimaryContainer)
                            Text("Shift ${DeskPrefs.shiftStart} to ${DeskPrefs.shiftEnd}", style = type.bodySmall, color = scheme.onPrimaryContainer)
                        }
                        FilledTonalButton(onClick = { ending = true }) { Text("End shift") }
                    }
                }
            }
            item {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp), maxItemsInEachRow = 2) {
                    val m = Modifier.weight(1f)
                    StatTile(c?.let { "${it.tripsToday}" } ?: "…", "Today", m) { nav.go(Reports) }
                    StatTile("Money", "Cards and payouts", m) { nav.go(Money) }
                    StatTile("Fares", "Prices by area", m) { nav.go(Fares) }
                    StatTile(c?.let { "${it.admins}" } ?: "…", "Team", m) { nav.go(Team) }
                    StatTile(c?.let { "${it.later}" } ?: "…", "Later", m) { nav.go(Later) }
                    StatTile(c?.let { "${it.sos}" } ?: "…", "Safety", m, if ((c?.sos ?: 0) > 0) Tone.Bad else Tone.Neutral) { nav.go(Sos()) }
                }
            }
            val links = listOf(
                Triple("Accounts", "Businesses that pay by invoice", Accounts),
                Triple("Activity", "Who did what", Activity),
                Triple("Lost items", "Found in cars", LostProperty),
                Triple("Feedback", c?.let { "${it.feedback} open" } ?: "Complaints and help", Feedback),
                Triple("Tell drivers", "Send a message to drivers", Broadcast),
                Triple("Queues", "Airport and ranks", Queues),
                Triple("Live Updates", "Trips on your status bar", LiveUpdates),
                Triple("Nova Voice", "AI that answers calls with you · later", Voice),
            )
            items(links, key = { it.first }) { (t, s, r) -> RowCard(t, s, trailing = { Icon(NovaIcons.Chev, null) }, onClick = { nav.go(r) }) }
        }
    }
    if (ending) ConfirmDialog("End your shift?", "You'll be signed out of Nova Desk on this phone.", "End shift", onDismiss = { ending = false }) {
        ending = false; signOutAndLeave(nav)
    }
}

internal fun signOutAndLeave(nav: Navigator) {
    CallLog.launch { Api.signOut() }
    DeskWatcher.stop()
    CallDraft.reset()
    nav.reset(Welcome)
}


// 29 Today
@Composable
fun ReportsScreen() {
    val zone = ZoneId.systemDefault()
    val data = rememberLoad(pollMs = 60_000) { Triple(Api.rides().filter { isToday(it.createdAt) }, Api.calls(limit = 300).filter { isToday(it.startedAt) }, Api.overview(7)) }
    DeskPage("Today", subtitle = Fmt.day(java.time.Instant.now().toString())) { padding ->
        LoadedContent(data, padding) { (rides, calls, overview) ->
            val done = rides.filter { it.status == "completed" }
            val lastWeek = overview.dailyRides.firstOrNull()
            val byHour = calls.groupBy { Fmt.instant(it.startedAt)?.atZone(zone)?.hour ?: 0 }
            val hours = (6..22).map { it to (byHour[it]?.size ?: 0) }
            val peak = hours.maxByOrNull { it.second }
            PageList(padding) {
                item {
                    Panel(container = scheme.primaryContainer) {
                        Text("Fares so far", style = type.labelLargeEmphasized, color = scheme.onPrimaryContainer)
                        Text(Fmt.money(done.sumOf { it.fareCents }), style = type.displaySmallEmphasized, color = scheme.onPrimaryContainer)
                        Text("${done.size} trips done · ${rides.size} booked" + (lastWeek?.let { " · ${it.completed} on ${it.day.ifBlank { it.date }}" } ?: ""), style = type.bodySmall, color = scheme.onPrimaryContainer)
                    }
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        StatTile("${calls.size}", "calls", Modifier.weight(1f))
                        StatTile("${calls.count { it.outcome == "missed" }}", "missed", Modifier.weight(1f), if (calls.any { it.outcome == "missed" }) Tone.Warn else Tone.Neutral)
                        StatTile("${rides.count { it.status == "cancelled" }}", "cancelled", Modifier.weight(1f))
                    }
                }
                item {
                    val talked = calls.mapNotNull { it.durationSeconds }.filter { it > 0 }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        StatTile(if (talked.isEmpty()) "–" else Fmt.clock(talked.average().toLong()), "average call", Modifier.weight(1f))
                        StatTile("${rides.count { it.dispatched }}", "phone bookings", Modifier.weight(1f))
                        StatTile("${overview.onlineDrivers}", "drivers online", Modifier.weight(1f))
                    }
                }
                item { SectionTitle("CALLS BY HOUR", peak?.takeIf { it.second > 0 }?.let { "Busiest ${it.first}:00 · ${it.second}" }) }
                item {
                    val max = (hours.maxOfOrNull { it.second } ?: 0).coerceAtLeast(1)
                    Row(Modifier.fillMaxWidth().height(140.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.Bottom) {
                        hours.forEach { (h, n) ->
                            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                                Box(Modifier.fillMaxWidth().height((110f * n / max).dp.coerceAtLeast(2.dp)).clip(RoundedCornerShape(6.dp))
                                    .background(if (h == peak?.first && n > 0) scheme.primary else scheme.secondaryContainer))
                                if (h % 3 == 0) Text("${if (h > 12) h - 12 else h}", style = type.labelSmall, color = scheme.onSurfaceVariant)
                            }
                        }
                    }
                }
                item { SectionTitle("LAST 7 DAYS") }
                items(overview.dailyRides.reversed(), key = { it.date }) { d -> InfoLine(d.day.ifBlank { d.date }, "${d.completed} trips · ${Fmt.money(d.fareCents)}") }
            }
        }
    }
}

// 30 Money
@Composable
fun MoneyScreen() {
    val nav = LocalNavigator.current
    val run = rememberRunner()
    val pay = rememberLoad { Api.payments() }
    val cash = rememberLoad { Api.rides().filter { isToday(it.createdAt) && it.status == "completed" && it.paymentMethod != "card" } }
    DeskPage("Money", subtitle = "Cards, cash and driver payouts") { padding ->
        LoadedContent(pay, padding) { p ->
            val t = p.totals.firstOrNull()
            val failed = p.trips.filter { it.riderState == "failed" }
            PageList(padding) {
                if (!p.stripeEnabled) item { Panel(container = Brand.colors.cautionContainer) { Text("Card payments aren't switched on for Nova yet.", style = type.bodyMedium) } }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        StatTile(Fmt.money(cash.data.orEmpty().sumOf { it.fareCents }), "cash with drivers today", Modifier.weight(1f))
                        StatTile(Fmt.money(t?.chargedCents ?: 0, t?.currency ?: "NZD"), "paid by card", Modifier.weight(1f))
                    }
                }
                t?.let { item {
                    Panel {
                        InfoLine("Nova's fees", Fmt.money(it.serviceFeeCents, it.currency))
                        InfoLine("Sent to drivers", Fmt.money(it.sentToDriversCents, it.currency))
                        InfoLine("Waiting on driver setup", Fmt.money(it.waitingSetupCents, it.currency))
                        InfoLine("Riders still owe", Fmt.money(it.owedByRidersCents, it.currency))
                        InfoLine("Tips", Fmt.money(it.tipsCents, it.currency))
                    }
                } }
                if (failed.isNotEmpty()) item { SectionTitle("CARD DIDN'T GO THROUGH", "${failed.size}") }
                items(failed, key = { it.rideId }) { tr ->
                    RowCard(tr.riderName, "${tr.dropoffName} · ${Fmt.money(tr.fareCents, tr.currency)}" + (tr.failureCode?.let { " · ${it.replace('_', ' ')}" } ?: ""),
                        trailing = { FilledTonalButton(enabled = !run.busy, onClick = { run.run("Tried the card again") { Api.retryPayment(tr.rideId); pay.refresh() } }) { Text("Retry") } },
                        onClick = { nav.go(TripDetail(tr.rideId)) })
                }
                item { SectionTitle("DRIVER PAYOUTS") }
                items(p.drivers.sortedByDescending { it.waitingCents }, key = { it.driverId }) { d ->
                    RowCard(d.name, when { d.payoutsEnabled -> "Paid out automatically"; d.setupStarted -> "Bank setup started"; else -> "Hasn't set up payouts" },
                        trailing = { Column(horizontalAlignment = Alignment.End) { Text(Fmt.money(d.waitingCents, d.currency), style = type.titleSmallEmphasized); Text("waiting", style = type.bodySmall) } },
                        onClick = { nav.go(DriverProfile(d.driverId)) })
                }
                item { Text("Only Bhavya changes or refunds a fare. Cash settling with drivers isn't tracked in Nova yet.", style = type.bodySmall, color = scheme.onSurfaceVariant) }
            }
        }
    }
}

// 31 Fares and areas
@Composable
fun FaresScreen() {
    val run = rememberRunner()
    val areas = rememberLoad { Api.serviceAreas() }
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf<Pair<String, RateCard>?>(null) }
    var toggling by remember { mutableStateOf<AdminServiceArea?>(null) }
    val pricing = rememberLoad(open) { open?.let { Api.areaPricing(it) } }
    DeskPage("Fares and areas", subtitle = "Changes go in the activity log") { padding ->
        LoadedContent(areas, padding) { list ->
            PageList(padding) {
                items(list, key = { it.id }) { a ->
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        RowCard(a.name, "${a.rateCount} ride types · ${a.rideCount} trips",
                            trailing = { Switch(a.active, { toggling = a }) },
                            onClick = { open = if (open == a.id) null else a.id })
                        if (open == a.id) {
                            val pr = pricing.data
                            if (pr == null) LoadingIndicator()
                            else pr.rates.forEach { rc ->
                                RowCard(rc.productName.ifBlank { rc.productId },
                                    "${Fmt.money(rc.baseCents, pr.currency)} + ${Fmt.money(rc.perKmCents, pr.currency)}/km + ${Fmt.money(rc.perMinCents, pr.currency)}/min · min ${Fmt.money(rc.minimumCents, pr.currency)}",
                                    trailing = { Icon(NovaIcons.Edit, "Change") }, container = scheme.surfaceContainer,
                                    onClick = { editing = pr.id to rc })
                            }
                            pr?.let { Text(if (it.rules.maxSurge <= 1.0) "Busy-time prices: off" else "Busy-time prices up to ×${it.rules.maxSurge}", style = type.bodySmall, color = scheme.onSurfaceVariant) }
                        }
                    }
                }
            }
        }
    }
    toggling?.let { a ->
        ConfirmDialog(if (a.active) "Stop taking trips in ${a.name}?" else "Start taking trips in ${a.name}?",
            if (a.active) "Riders there won't be able to book." else "Riders there can book straight away.", if (a.active) "Stop" else "Start", destructive = a.active,
            onDismiss = { toggling = null }) {
            toggling = null; run.run("Saved") { Api.setAreaActive(a.id, !a.active); areas.refresh() }
        }
    }
    editing?.let { (areaId, rc) ->
        RateCardDialog(rc, onDismiss = { editing = null }) { card, why ->
            editing = null; run.run("Fare saved") { Api.updateRateCard(areaId, card, why); pricing.refresh() }
        }
    }
}

@Composable
private fun RateCardDialog(rc: RateCard, onDismiss: () -> Unit, onSave: (RateCard, String) -> Unit) {
    fun d(c: Long) = "%.2f".format(c / 100.0)
    var base by remember { mutableStateOf(d(rc.baseCents)) }
    var km by remember { mutableStateOf(d(rc.perKmCents)) }
    var min by remember { mutableStateOf(d(rc.perMinCents)) }
    var minimum by remember { mutableStateOf(d(rc.minimumCents)) }
    var booking by remember { mutableStateOf(d(rc.bookingFeeCents)) }
    var why by remember { mutableStateOf("") }
    fun c(s: String) = s.replace("$", "").trim().toDoubleOrNull()?.let { Math.round(it * 100) }
    val ok = listOf(base, km, min, minimum, booking).all { c(it) != null && c(it)!! >= 0 } && why.trim().length >= 3
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(rc.productName.ifBlank { rc.productId }) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                @Composable fun f(label: String, v: String, set: (String) -> Unit) =
                    OutlinedTextField(v, set, label = { Text(label) }, prefix = { Text("$") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
                f("Start", base) { base = it }; f("Per km", km) { km = it }; f("Per minute", min) { min = it }
                f("Lowest fare", minimum) { minimum = it }; f("Booking fee", booking) { booking = it }
                OutlinedTextField(why, { why = it.take(200) }, label = { Text("Why (for the log)") }, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = { TextButton(enabled = ok, onClick = {
            onSave(rc.copy(baseCents = c(base)!!, perKmCents = c(km)!!, perMinCents = c(min)!!, minimumCents = c(minimum)!!, bookingFeeCents = c(booking)!!), why.trim())
        }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

// 32 Team
@Composable
fun TeamScreen() {
    val run = rememberRunner()
    val me = SessionStore.session?.user?.id
    val team = rememberLoad { Api.users().filter { it.role == "admin" } }
    var inviting by remember { mutableStateOf(false) }
    DeskPage("Team", subtitle = "Who can use Nova Desk", actions = { FilledTonalButton(onClick = { inviting = true }) { Text("Invite") } }) { padding ->
        LoadedContent(team, padding) { list ->
            PageList(padding) {
                items(list, key = { it.id }) { u ->
                    RowCard(u.name, listOfNotNull(if (u.id == me) "You" else null, u.email ?: Fmt.phone(u.phone).ifBlank { null }).joinToString(" · "),
                        leading = { Avatar(u.name, 40) }, trailing = { if (!u.active) Pill("Off", Tone.Neutral) else Pill("Admin", Tone.Brand) })
                }
                item {
                    Panel(container = scheme.secondaryContainer) {
                        Text("What everyone on the team can do", style = type.titleSmallEmphasized, color = scheme.onSecondaryContainer)
                        Text("Answer calls, book and send trips, call riders and drivers, approve drivers, change fares. Nova has one admin role for now, so there's no separate dispatcher level.", style = type.bodySmall, color = scheme.onSecondaryContainer)
                    }
                }
            }
        }
    }
    if (inviting) InviteDialog(onDismiss = { inviting = false }) { first, last, email ->
        inviting = false
        run.run("$first can sign in with $email") { Api.createUser(Api.NewUser(firstName = first, lastName = last, email = email, role = "admin")); team.refresh() }
    }
}

@Composable
private fun InviteDialog(onDismiss: () -> Unit, onInvite: (String, String, String) -> Unit) {
    var first by remember { mutableStateOf("") }
    var last by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Invite to Nova Desk") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(first, { first = it }, label = { Text("First name") }, singleLine = true)
                OutlinedTextField(last, { last = it }, label = { Text("Last name") }, singleLine = true)
                OutlinedTextField(email, { email = it.trim() }, label = { Text("Work email") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email))
                Text("They sign in with a code sent to this email. Their account can only be used in Nova Desk.", style = type.bodySmall, color = scheme.onSurfaceVariant)
            }
        },
        confirmButton = { TextButton(enabled = first.isNotBlank() && email.contains('@'), onClick = { onInvite(first.trim(), last.trim(), email) }) { Text("Invite") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

// 33 SOS
@Composable
fun SosScreen(key: Sos) {
    val context = LocalContext.current
    val run = rememberRunner()
    val list = rememberLoad(pollMs = 5_000) { Api.sos() }
    var closing by remember { mutableStateOf<SosIncident?>(null) }
    DeskPage("Safety alerts", subtitle = list.data?.let { if (it.isEmpty()) "Nothing open" else "${it.size} open" }) { padding ->
        LoadedContent(list, padding) { all ->
            val sorted = all.sortedByDescending { it.id == key.incidentId }
            PageList(padding) {
                if (sorted.isEmpty()) item { EmptyState("No open alerts", "When a rider or driver presses SOS it shows here and rings loud.", NovaIcons.ShieldCheck) }
                items(sorted, key = { it.id }) { s ->
                    Panel(container = scheme.errorContainer) {
                        Text("${if (s.role == "driver") "Driver" else "Rider"} SOS · ${Fmt.ago(s.createdAt)}", style = type.labelLargeEmphasized, color = scheme.onErrorContainer)
                        Text("${Fmt.firstName(s.userName.ifBlank { "Someone" })} needs help", style = type.headlineSmallEmphasized, color = scheme.onErrorContainer)
                        if (s.lat != null && s.lng != null) TextButton(onClick = {
                            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, "geo:${s.lat},${s.lng}?q=${s.lat},${s.lng}".toUri())) }
                        }) { Icon(NovaIcons.Pin, null); Spacer(Modifier.width(6.dp)); Text("Show where on the map") }
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(onClick = { Phone.dial(context, s.userPhone) }, enabled = s.userPhone != null, modifier = Modifier.weight(1f)) { Text("Call ${Fmt.firstName(s.userName)}") }
                            Button(onClick = { Phone.emergency(context) }, colors = ButtonDefaults.buttonColors(containerColor = scheme.error), modifier = Modifier.weight(1f)) { Text("Call 111") }
                        }
                        OutlinedButton(onClick = { closing = s }, modifier = Modifier.fillMaxWidth()) { Text("It's sorted · close it") }
                    }
                }
                item { Text("Nova doesn't record audio from the car. Call 111 if anyone is in danger.", style = type.bodySmall, color = scheme.onSurfaceVariant) }
            }
        }
    }
    closing?.let { s ->
        ReasonDialog("Close this alert?", "Close", hint = "What happened", minLength = 3, onDismiss = { closing = null }) { note ->
            closing = null; run.run("Alert closed") { Api.closeSos(s.id, note); Notifier.clearSos(context, s.id); list.refresh() }
        }
    }
}

// 34 Nova Voice
@Composable
fun VoiceScreen() {
    DeskPage("Nova Voice", subtitle = "Coming later") { padding ->
        PageList(padding) {
            item { ShapeIcon(NovaIcons.Sparkle, scheme.tertiaryContainer, scheme.onTertiaryContainer, 96) }
            item { Text("An AI that answers the Nova line with you", style = type.headlineSmallEmphasized) }
            item { Text("It would pick up when you're busy, take the booking and hand it to you to send. It needs a phone line that Nova controls and Bhavya's OK on recording calls, so it's switched off for now.", style = type.bodyMedium) }
            item { SwitchRow("Try it when it's ready", "Saved on this phone only", DeskPrefs.voiceAi) { DeskPrefs.saveVoiceAi(it) } }
        }
    }
}

// 43 Accounts
@Composable
fun AccountsScreen() {
    DeskPage("Accounts", subtitle = "Businesses that pay by invoice") { padding ->
        PageList(padding) {
            item { EmptyState("No business accounts yet", "Nova doesn't send invoices yet. When it does, hospitals and offices that pay monthly show here with what they owe.", NovaIcons.Briefcase) }
            item {
                Panel(container = scheme.secondaryContainer) {
                    Text("Total Mobility", style = type.titleSmallEmphasized, color = scheme.onSecondaryContainer)
                    Text("Card holders pay part of the fare and the council pays the rest. This only works if Nova joins the scheme with the council.", style = type.bodySmall, color = scheme.onSecondaryContainer)
                    SwitchRow("Show the Total Mobility field on bookings", "Off until Bhavya confirms Nova is in the scheme", DeskPrefs.totalMobility, enabled = false) {}
                }
            }
        }
    }
}

// 44 Activity
@Composable
fun ActivityScreen() {
    val log = rememberLoad { Api.audit(limit = 200) }
    var filter by rememberSaveable { mutableIntStateOf(0) }
    DeskPage("Activity", subtitle = "Who did what") { padding ->
        LoadedContent(log, padding) { all ->
            val list = all.filter {
                when (filter) {
                    1 -> listOf("fare", "rate", "payment", "refund", "pricing").any { k -> it.action.contains(k) || it.targetType.contains(k) }
                    2 -> it.targetType == "ride"
                    3 -> it.targetType in listOf("driver", "media", "user")
                    else -> true
                }
            }
            PageList(padding) {
                item { Segmented(listOf("All", "Money", "Trips", "People"), filter, { filter = it }) }
                if (list.isEmpty()) item { EmptyState("Nothing here yet") }
                items(list, key = { it.id }) { e ->
                    RowCard("${e.adminName.ifBlank { "Someone" }.let { Fmt.firstName(it) }} ${e.summary.replaceFirstChar { it.lowercase() }}", e.reason?.let { "Reason: $it" },
                        overline = Fmt.dayTime(e.createdAt), leading = { Avatar(e.adminName.ifBlank { "?" }, 36) })
                }
            }
        }
    }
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
