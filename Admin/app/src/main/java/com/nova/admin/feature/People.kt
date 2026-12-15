@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.nova.admin.feature

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.nova.admin.data.*
import com.nova.admin.navigation.*
import com.nova.admin.platform.ContactPicker
import com.nova.admin.platform.Phone
import com.nova.admin.ui.components.*
import com.nova.admin.ui.icons.NovaIcons
import com.nova.admin.ui.theme.Brand
import com.nova.admin.ui.theme.scheme
import com.nova.admin.ui.theme.type
import kotlinx.coroutines.launch

/** Drivers joined with who is online right now. */
internal data class DriverBoard(val drivers: List<AdminDriver>, val live: Map<String, DispatchDriver>)

private fun AdminDriver.liveLabel(live: DispatchDriver?): Pair<String, Tone> = when {
    status == "pending" -> "To check" to Tone.Warn
    status == "suspended" -> "Suspended" to Tone.Bad
    live == null -> "Off" to Tone.Neutral
    live.onTrip -> "On a trip" to Tone.Info
    live.deciding -> "Deciding" to Tone.Warn
    else -> "Free" + (live.distanceMeters?.let { " · ${Fmt.km(it)}" } ?: "") to Tone.Good
}

// 23 Drivers
@Composable
fun DriversScreen() {
    val nav = LocalNavigator.current
    val board = rememberLoad(pollMs = 15_000) { DriverBoard(Api.drivers(), Api.dispatchDrivers(null, null).associateBy { it.id }) }
    var filter by rememberSaveable { mutableIntStateOf(0) }
    val b = board.data
    val approved = b?.drivers.orEmpty().filter { it.status == "approved" }
    val online = approved.filter { b?.live?.containsKey(it.userId) == true }
    val free = online.filter { b?.live?.get(it.userId)?.free == true }
    val onTrip = online.filter { b?.live?.get(it.userId)?.onTrip == true }
    val pending = b?.drivers.orEmpty().filter { it.status == "pending" }
    DeskPage(
        "Drivers", subtitle = b?.let { "${it.drivers.size} signed up · ${online.size} on shift" }, back = false,
        actions = { IconButton(onClick = { nav.go(Search) }) { Icon(NovaIcons.Search, "Search") } },
    ) { padding ->
        LoadedContent(board, padding) { data ->
            val list = when (filter) { 0 -> online; 1 -> free; 2 -> onTrip; else -> data.drivers.filter { it.userId !in data.live } }
            PageList(padding) {
                item { Segmented(listOf("All ${online.size}", "Free ${free.size}", "On trip ${onTrip.size}", "Off ${data.drivers.size - online.size}"), filter, { filter = it }) }
                if (pending.isNotEmpty()) item {
                    RowCard(
                        "${pending.size} new driver${if (pending.size == 1) "" else "s"} to check", "Licence, endorsement and car papers",
                        leading = { ShapeIcon(NovaIcons.ShieldCheck, Brand.colors.cautionContainer, scheme.onSurface, 40) },
                        trailing = { Icon(NovaIcons.Chev, null) },
                        container = Brand.colors.cautionContainer, onClick = { nav.go(Approvals) },
                    )
                }
                if (list.isEmpty()) item { EmptyState("No drivers here", null, NovaIcons.Car) }
                items(list, key = { it.userId }) { d ->
                    val live = data.live[d.userId]
                    val (label, tone) = d.liveLabel(live)
                    RowCard(
                        d.name, listOfNotNull(d.vehicle, live?.plate).joinToString(" · ").ifBlank { null },
                        leading = { Avatar(d.name, 40, scheme.secondaryContainer, scheme.onSecondaryContainer) },
                        trailing = { Pill(label, tone) },
                        onClick = { nav.go(DriverProfile(d.userId)) },
                    )
                }
            }
        }
    }
}

// 24 Driver profile
@Composable
fun DriverProfileScreen(key: DriverProfile) {
    val context = LocalContext.current
    val run = rememberRunner()
    val detail = rememberLoad(key.driverId) { Api.driver(key.driverId) }
    val trips = rememberLoad(key.driverId) { Api.rides().filter { it.driverId == key.driverId } }
    val live = rememberLoad(key.driverId, pollMs = 15_000) { Api.dispatchDrivers(null, null).firstOrNull { it.id == key.driverId } }
    var asking by remember { mutableStateOf<String?>(null) }
    DeskPage(
        detail.data?.driver?.name ?: "Driver",
        subtitle = detail.data?.vehicle?.let { v -> listOf("${v.make} ${v.model}".trim(), v.color, v.plate).filter { it.isNotBlank() }.joinToString(" · ") },
        bottomBar = {
            val p = detail.data?.driver?.phone
            BottomAction("Call ${detail.data?.driver?.name?.let { Fmt.firstName(it) } ?: ""}", enabled = p != null, secondary = "Message", onSecondary = { Phone.text(context, p) }) { Phone.dial(context, p) }
        },
    ) { padding ->
        LoadedContent(detail, padding) { d ->
            val today = trips.data.orEmpty().filter { isToday(it.createdAt) && it.status == "completed" }
            val cash = today.filter { it.paymentMethod != "card" }
            PageList(padding) {
                item {
                    val (label, tone) = AdminDriver(d.driver.userId, status = d.driver.status).liveLabel(live.data)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Pill(label, tone); Pill(Fmt.status(d.driver.status), if (d.driver.status == "approved") Tone.Good else Tone.Warn) }
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        StatTile("${today.size}", "trips today", Modifier.weight(1f))
                        StatTile(Fmt.money(today.sumOf { it.fareCents }), "fares today", Modifier.weight(1f))
                        StatTile("${d.completedTrips}", "trips in all", Modifier.weight(1f))
                    }
                }
                if (cash.isNotEmpty()) item {
                    RowCard("Cash ${Fmt.firstName(d.driver.name)} took today", "${Fmt.money(cash.sumOf { it.fareCents })} from ${cash.size} cash trips",
                        leading = { ShapeIcon(NovaIcons.Wallet, scheme.secondaryContainer, scheme.onSecondaryContainer, 40) })
                }
                item { SectionTitle("PAPERS") }
                d.driver.licenceExpiry?.let { item { InfoLine("Licence valid to", Fmt.day(it + "T00:00:00Z").ifBlank { it }) } }
                items(d.documents, key = { it.category }) { doc -> DocRow(doc, run) { asking = it } }
                item { SectionTitle("ACCOUNT") }
                item {
                    when (d.driver.status) {
                        "approved" -> OutlinedButton(onClick = { asking = "suspend" }, colors = ButtonDefaults.outlinedButtonColors(contentColor = scheme.error), modifier = Modifier.fillMaxWidth()) { Text("Suspend driver") }
                        "suspended" -> Button(onClick = { run.run("Driver back on") { Api.setDriverStatus(d.driver.userId, "approved", null); detail.refresh() } }, modifier = Modifier.fillMaxWidth()) { Text("Let them drive again") }
                        else -> Button(enabled = d.readyForApproval && !run.busy, onClick = { run.run("Driver approved") { Api.setDriverStatus(d.driver.userId, "approved", null); detail.refresh() } }, modifier = Modifier.fillMaxWidth()) {
                            Text(if (d.readyForApproval) "Approve driver" else "Papers not all checked yet")
                        }
                    }
                }
                d.driver.reviewNote?.let { item { Text("Last note: $it", style = type.bodySmall, color = scheme.onSurfaceVariant) } }
            }
            when (val a = asking) {
                null -> {}
                "suspend" -> ReasonDialog("Suspend ${Fmt.firstName(d.driver.name)}?", "Suspend", destructive = true, minLength = 3, onDismiss = { asking = null }) { why ->
                    asking = null; run.run("Driver suspended") { Api.setDriverStatus(d.driver.userId, "suspended", why); detail.refresh() }
                }
                else -> ReasonDialog("Ask for a new photo", "Send back", hint = "What's wrong with it", minLength = 3, onDismiss = { asking = null }) { why ->
                    asking = null; run.run("Sent back to the driver") { Api.reviewMedia(a, false, why); detail.refresh() }
                }
            }
        }
    }
}

@Composable
private fun DocRow(doc: AdminDriverDoc, run: Runner, onReject: (String) -> Unit) {
    val context = LocalContext.current
    val (label, tone) = when (doc.status) {
        null -> "Missing" to if (doc.required) Tone.Bad else Tone.Neutral
        "verified" -> "Checked" to Tone.Good
        "rejected" -> "Sent back" to Tone.Bad
        else -> "To check" to Tone.Warn
    }
    Panel(container = scheme.surfaceContainerLow) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(doc.name.ifBlank { doc.category }, style = type.titleSmallEmphasized)
                Text(listOfNotNull(doc.rejectionReason ?: doc.description.ifBlank { null }, doc.uploadedAt?.let { "Uploaded ${Fmt.ago(it)}" }).joinToString(" · "), style = type.bodySmall, color = scheme.onSurfaceVariant)
            }
            Pill(label, tone)
        }
        val media = doc.mediaId
        if (media != null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            doc.viewUrl?.let { url -> TextButton(onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri())) } }) { Text("Open") } }
            if (doc.status != "verified") FilledTonalButton(enabled = !run.busy, onClick = { run.run("Marked as checked") { Api.reviewMedia(media, true, null) } }) { Text("Looks right") }
            if (doc.status != "rejected") TextButton(onClick = { onReject(media) }) { Text("Request photo") }
        }
    }
}

// 25 New drivers
@Composable
fun ApprovalsScreen() {
    val nav = LocalNavigator.current
    val pending = rememberLoad { Api.drivers().filter { it.status == "pending" }.sortedBy { it.submittedAt ?: it.createdAt } }
    DeskPage("New drivers", subtitle = pending.data?.let { l -> "${l.size} waiting" + (l.firstOrNull()?.let { " · oldest ${Fmt.ago(it.submittedAt ?: it.createdAt)}" } ?: "") }) { padding ->
        LoadedContent(pending, padding) { list ->
            PageList(padding) {
                if (list.isEmpty()) item { EmptyState("No new drivers to check", "New sign-ups show here once they send their papers.", NovaIcons.ShieldCheck) }
                items(list, key = { it.userId }) { d ->
                    RowCard(
                        d.name, listOfNotNull(d.vehicle, "${d.docsReady} of ${d.docsRequired} papers in").joinToString(" · "),
                        leading = { Avatar(d.name, 44) },
                        trailing = { Pill(if (d.docsRequired > 0 && d.docsReady >= d.docsRequired) "Ready" else "Waiting", if (d.docsReady >= d.docsRequired) Tone.Good else Tone.Warn) },
                        onClick = { nav.go(DriverProfile(d.userId)) },
                    )
                }
            }
        }
    }
}

// 26 Riders
@Composable
fun RidersScreen() {
    val nav = LocalNavigator.current
    val users = rememberLoad { Api.users().filter { it.role == "rider" } }
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableIntStateOf(0) }
    DeskPage(
        "Riders", subtitle = users.data?.let { l -> "${l.size} people · ${l.count { it.ridesCount >= 5 }} regulars" }, back = false,
        actions = { IconButton(onClick = { nav.go(AddRider) }) { Icon(NovaIcons.Plus, "Add rider") } },
    ) { padding ->
        LoadedContent(users, padding) { all ->
            val q = query.trim().lowercase()
            val digits = q.filter { it.isDigit() }
            val list = all.filter {
                when (filter) { 1 -> it.ridesCount >= 5; 2 -> !it.active; else -> true }
            }.filter {
                q.isEmpty() || it.name.lowercase().contains(q) || (digits.length >= 3 && (it.phone?.contains(digits) == true || Fmt.phone(it.phone).filter { c -> c.isDigit() }.contains(digits)))
            }.sortedByDescending { it.ridesCount }
            PageList(padding) {
                item {
                    OutlinedTextField(query, { query = it }, placeholder = { Text("Name or phone number") }, leadingIcon = { Icon(NovaIcons.Search, null) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
                item { Segmented(listOf("Everyone", "Regulars", "Blocked"), filter, { filter = it }) }
                if (list.isEmpty()) item { EmptyState("Nobody matches", "Add them as a rider, or book for them from a call.", NovaIcons.People) }
                items(list.take(200), key = { it.id }) { u ->
                    RowCard(
                        u.name, listOfNotNull(Fmt.phone(u.phone).ifBlank { null }?.let { if (Fmt.isLandline(u.phone)) "$it · landline" else it }, "${u.ridesCount} trips").joinToString(" · "),
                        leading = { Avatar(u.name, 40) },
                        trailing = {
                            when {
                                !u.active -> Pill("Blocked", Tone.Bad)
                                Fmt.isLandline(u.phone) -> Pill("Landline", Tone.Info)
                                u.ridesCount >= 5 -> Pill("Regular", Tone.Brand)
                            }
                        },
                        onClick = { nav.go(RiderProfile(userId = u.id, phone = u.phone)) },
                    )
                }
            }
        }
    }
}

/** What the rider page knows: the account (if any) and the phone history. */
internal data class RiderView(val user: AdminUser?, val caller: CallerInfo?)

// 27 Rider profile
@Composable
fun RiderProfileScreen(key: RiderProfile) {
    val nav = LocalNavigator.current
    val context = LocalContext.current
    val run = rememberRunner()
    val view = rememberLoad(key.userId, key.phone) {
        val first = key.phone?.let { runCatching { Api.caller(it) }.getOrNull() }
        val id = key.userId ?: first?.account?.userId
        val user = id?.let { i -> Api.users().firstOrNull { it.id == i } }
        val caller = first ?: user?.phone?.let { runCatching { Api.caller(it) }.getOrNull() }
        RiderView(user, caller)
    }
    var asking by remember { mutableStateOf(false) }
    val name = view.data?.user?.name ?: view.data?.caller?.account?.name ?: Fmt.phone(key.phone)
    DeskPage(
        name.ifBlank { "Rider" },
        subtitle = (view.data?.user?.phone ?: key.phone)?.let { Fmt.phone(it) + if (Fmt.isLandline(it)) " · landline" else " · mobile" },
        bottomBar = {
            val phone = view.data?.user?.phone ?: key.phone
            BottomAction("Book for ${Fmt.firstName(name.ifBlank { "them" })}", enabled = phone != null, secondary = "Call", onSecondary = { Phone.dial(context, phone) }) {
                CallDraft.reset(); CallDraft.startCall(phone ?: "", name); CallDraft.caller = view.data?.caller; nav.go(Pickup("pickup"))
            }
        },
    ) { padding ->
        LoadedContent(view, padding) { v ->
            val u = v.user
            val c = v.caller
            PageList(padding) {
                item {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        u?.createdAt?.let { Pill("Rider since ${Fmt.day(it)}", Tone.Neutral) }
                        Pill("${c?.tripsCount ?: u?.ridesCount ?: 0} trips", Tone.Info)
                        if (c != null && c.callsCount > 0) Pill("${c.callsCount} calls", Tone.Neutral)
                        if (u != null && !u.active) Pill("Blocked", Tone.Bad)
                        if (u == null) Pill("No app account", Tone.Warn)
                    }
                }
                if (c?.openSos == true) item {
                    RowCard("Open SOS", "Look at it now", leading = { ShapeIcon(NovaIcons.Warning, scheme.errorContainer, scheme.onErrorContainer, 40) },
                        container = scheme.errorContainer, onClick = { nav.go(Sos()) })
                }
                c?.usualPickup?.let { item { InfoLine("Usual pickup", it) } }
                if (!c?.recentTrips.isNullOrEmpty()) item { SectionTitle("RECENT TRIPS") }
                items(c?.recentTrips.orEmpty(), key = { it.rideId }) { t ->
                    RowCard("${t.pickupName} → ${t.dropoffName}", "${Fmt.dayTime(t.createdAt)} · ${Fmt.money(t.fareCents, t.currency)}",
                        trailing = { Pill(Fmt.status(t.status), rideTone(t.status)) }, onClick = { nav.go(TripDetail(t.rideId)) })
                }
                c?.lastCall?.let { lc -> item { InfoLine("Last call", "${Fmt.dayTime(lc.startedAt)} · ${lc.outcome}") } }
                if (u != null) item {
                    if (u.active) TextButton(onClick = { asking = true }, colors = ButtonDefaults.textButtonColors(contentColor = scheme.error)) { Text("Block this rider") }
                    else TextButton(onClick = { asking = true }) { Text("Unblock") }
                }
            }
            if (asking && u != null) ReasonDialog(if (u.active) "Block ${Fmt.firstName(u.name)}?" else "Unblock ${Fmt.firstName(u.name)}?", if (u.active) "Block" else "Unblock",
                destructive = u.active, minLength = 3, onDismiss = { asking = false }) { why ->
                asking = false
                run.run(if (u.active) "Rider blocked" else "Rider unblocked") { if (u.active) Api.deactivateUser(u.id, why) else Api.reactivateUser(u.id, why); view.refresh() }
            }
        }
    }
}

// 53 Add a rider from the phone's contacts (Android 17 contact picker)
@Composable
fun AddRiderScreen() {
    val nav = LocalNavigator.current
    val context = LocalContext.current
    val run = rememberRunner()
    val scope = rememberCoroutineScope()
    var first by rememberSaveable { mutableStateOf("") }
    var last by rememberSaveable { mutableStateOf("") }
    var phone by rememberSaveable { mutableStateOf("") }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val uri = res.data?.data ?: return@rememberLauncherForActivityResult
        scope.launch {
            ContactPicker.read(context, uri)?.let { p ->
                first = p.name.substringBefore(' '); last = p.name.substringAfter(' ', ""); phone = p.phone
            }
        }
    }
    DeskPage("Add a rider", subtitle = "They can book by phone, and later in the app with the same number",
        bottomBar = {
            BottomAction("Add rider", enabled = first.isNotBlank() && phone.filter { it.isDigit() }.length >= 7, busy = run.busy) {
                run.run("Rider added") {
                    val u = Api.createUser(Api.NewUser(firstName = first.trim(), lastName = last.trim(), phone = Fmt.toE164(phone), role = "rider"))
                    nav.replaceTop(RiderProfile(userId = u.id, phone = u.phone))
                }
            }
        }) { padding ->
        PageList(padding) {
            item {
                RowCard("Pick from contacts", "Only the one contact you choose is shared with Nova Desk",
                    leading = { ShapeIcon(NovaIcons.People, scheme.primaryContainer, scheme.onPrimaryContainer, 40) },
                    onClick = { runCatching { pick.launch(ContactPicker.intent()) } })
            }
            item { OutlinedTextField(first, { first = it.take(40) }, label = { Text("First name") }, singleLine = true, modifier = Modifier.fillMaxWidth()) }
            item { OutlinedTextField(last, { last = it.take(40) }, label = { Text("Last name") }, singleLine = true, modifier = Modifier.fillMaxWidth()) }
            item {
                OutlinedTextField(phone, { phone = it.take(20) }, label = { Text("Phone number") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), modifier = Modifier.fillMaxWidth())
            }
        }
    }
}
