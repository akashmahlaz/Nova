package com.nova.admin.feature

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.nova.admin.data.*
import com.nova.admin.navigation.*
import com.nova.admin.platform.Phone
import com.nova.admin.ui.components.*
import com.nova.admin.ui.icons.NovaIcons
import com.nova.admin.ui.theme.Brand
import com.nova.admin.ui.theme.scheme
import com.nova.admin.ui.theme.type
import java.time.LocalDate
import java.time.ZoneId

/** A rider waiting at the pickup for this long counts as a problem. */
private const val WAIT_PROBLEM_MIN = 3L

internal fun AdminRide.waitingAtPickup(): Boolean = status == "arriving" && arrivedAt != null && Fmt.minutesSince(arrivedAt) >= WAIT_PROBLEM_MIN
internal fun AdminRide.needsYou(): Boolean = failed() || (needsDriver() && Fmt.minutesSince(createdAt) >= 2) || waitingAtPickup()

// 20 Trips
@Composable
fun TripsScreen() {
    val nav = LocalNavigator.current
    val rides = rememberLoad(pollMs = 10_000) { Api.rides() }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    val wide = currentWidthClass() == WidthClass.Expanded
    val all = rides.data.orEmpty()
    val needs = all.filter { it.needsYou() && isToday(it.createdAt) }
    val live = all.filter { it.isLive() || (it.needsDriver() && !it.needsYou()) }
    val later = all.filter { it.status == "scheduled" }.sortedBy { it.scheduledAt }
    val done = all.filter { it.status in listOf("completed", "cancelled") && isToday(it.createdAt) }
    val todayCount = all.count { isToday(it.createdAt) }
    LaunchedEffect(needs.isNotEmpty()) { if (needs.isEmpty() && tab == 0 && all.isNotEmpty()) tab = 1 }
    DeskPage(
        "Trips", subtitle = "${Fmt.day(java.time.Instant.now().toString())} · $todayCount today", back = false,
        actions = { IconButton(onClick = { nav.go(Search) }) { Icon(NovaIcons.Search, "Search") } },
    ) { padding ->
        Row(Modifier.fillMaxSize().padding(padding)) {
            Column(Modifier.weight(1f)) {
                Segmented(
                    listOf("Needs you ${needs.size}", "Live ${live.size}", "Later ${later.size}", "Done"), tab, { tab = it },
                    Modifier.padding(horizontal = 16.dp, vertical = 8.dp).readableWidth(),
                )
                LoadedContent(rides) { _ ->
                    val list = when (tab) { 0 -> needs; 1 -> live; 2 -> later; else -> done }
                    PageList(PaddingValues()) {
                        if (list.isEmpty()) item {
                            EmptyState(
                                when (tab) { 0 -> "Nothing needs you"; 1 -> "No live trips"; 2 -> "Nothing booked for later"; else -> "No finished trips today" },
                                if (tab == 0) "Trips with no driver or a long wait show here." else null,
                            )
                        }
                        items(list, key = { it.id }) { r ->
                            TripRow(r) {
                                when {
                                    wide -> selected = r.id
                                    r.waitingAtPickup() -> nav.go(Problem(r.id))
                                    r.failed() -> nav.go(Reassign(r.id))
                                    r.status in listOf("completed", "cancelled") -> nav.go(TripDetail(r.id))
                                    else -> nav.go(TripLive(r.id))
                                }
                            }
                        }
                        if (tab == 2) item { TextButton(onClick = { nav.go(Later) }) { Text("See the week") } }
                    }
                }
            }
            if (wide) {
                VerticalDivider()
                Box(Modifier.weight(1.2f).fillMaxHeight()) {
                    val id = selected
                    if (id == null) EmptyState("Pick a trip", "Its details show here.", NovaIcons.Route)
                    else TripBody(id, Modifier.fillMaxSize())
                }
            }
        }
    }
}

@Composable
internal fun TripRow(r: AdminRide, onClick: () -> Unit) {
    val tone = when { r.waitingAtPickup() -> Tone.Warn; else -> rideTone(r.status) }
    val label = when {
        r.waitingAtPickup() -> "WAITING"
        r.failed() -> "NO DRIVER"
        r.status == "requested" -> "FINDING"
        r.status == "accepted" -> "ON THE WAY"
        r.status == "arriving" -> "OUTSIDE"
        r.status == "in_progress" -> "IN CAR"
        r.status == "scheduled" -> "LATER"
        else -> Fmt.status(r.status).uppercase()
    }
    RowCard(
        r.riderName ?: "Rider",
        "${r.pickupName} → ${r.dropoffName}",
        overline = Fmt.time(r.scheduledAt ?: r.createdAt) + if (r.dispatched) " · PHONE" else "",
        leading = { Avatar(r.riderName ?: "?", 40) },
        trailing = {
            Column(horizontalAlignment = Alignment.End) {
                Pill(label, tone)
                Text(
                    listOfNotNull(r.driverName?.let { Fmt.firstName(it) }, Fmt.money(r.fareCents, r.currency)).joinToString(" · "),
                    style = type.bodySmall, color = scheme.onSurfaceVariant,
                )
            }
        },
        onClick = onClick,
    )
}

// 21 Later bookings
@Composable
fun LaterScreen() {
    val nav = LocalNavigator.current
    val zone = ZoneId.systemDefault()
    val rides = rememberLoad(pollMs = 30_000) { Api.rides().filter { it.status == "scheduled" || (it.scheduledAt != null && it.status != "cancelled") } }
    val today = LocalDate.now(zone)
    var day by rememberSaveable { mutableStateOf(today.toString()) }
    DeskPage(
        "Later", subtitle = "${rides.data.orEmpty().count { it.status == "scheduled" && Fmt.instant(it.scheduledAt)?.atZone(zone)?.toLocalDate() == today }} booked for today",
        actions = { FilledTonalButton(onClick = { CallDraft.reset(); nav.go(CallSheet) }) { Icon(NovaIcons.Plus, null); Text("New") } },
    ) { padding ->
        LoadedContent(rides, padding) { list ->
            val days = (0..6).map { today.plusDays(it.toLong()) }
            val chosen = LocalDate.parse(day)
            val onDay = list.filter { Fmt.instant(it.scheduledAt)?.atZone(zone)?.toLocalDate() == chosen }.sortedBy { it.scheduledAt }
            PageList(padding) {
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        days.forEach { d ->
                            val n = list.count { Fmt.instant(it.scheduledAt)?.atZone(zone)?.toLocalDate() == d }
                            FilterChip(
                                selected = d == chosen, onClick = { day = d.toString() },
                                label = {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text(d.dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.getDefault()), style = type.labelSmall)
                                        Text("${d.dayOfMonth}", style = type.titleSmallEmphasized)
                                        if (n > 0) Text("$n", style = type.labelSmall, color = scheme.primary)
                                    }
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
                if (onDay.isEmpty()) item { EmptyState("Nothing booked", "Bookings for later show here by day.", NovaIcons.Calendar) }
                items(onDay, key = { it.id }) { r -> TripRow(r) { nav.go(TripLive(r.id)) } }
                item {
                    Panel(container = scheme.secondaryContainer) {
                        Text("Repeat bookings", style = type.titleSmallEmphasized, color = scheme.onSecondaryContainer)
                        Text("Nova books each trip one at a time for now. Book the next one from the rider's page.", style = type.bodySmall, color = scheme.onSecondaryContainer)
                    }
                }
            }
        }
    }
}

// 18 Live trip
@Composable
fun TripLiveScreen(key: TripLive) {
    DeskPage("Trip", subtitle = Fmt.shortId(key.rideId)) { padding -> TripBody(key.rideId, Modifier.padding(padding)) }
}

/** The live view of one trip, used full screen on phones and as the detail pane on tablets. */
@Composable
internal fun TripBody(rideId: String, modifier: Modifier = Modifier) {
    val nav = LocalNavigator.current
    val context = LocalContext.current
    val ride = rememberLoad(rideId, pollMs = 5_000) { Api.ride(rideId) }
    Box(modifier) {
        LoadedContent(ride) { r ->
            val open = r.status in listOf("scheduled", "requested", "accepted", "arriving", "in_progress")
            PageList(PaddingValues()) {
                item {
                    Panel(container = when { r.status in listOf("no_drivers", "expired") -> scheme.errorContainer; r.status == "completed" -> Brand.colors.successContainer; else -> scheme.primaryContainer }) {
                        Text(tripHeadline(r), style = type.labelLargeEmphasized)
                        Text(tripStatusLine(r), style = type.headlineSmallEmphasized)
                        Text("${r.callerName} · ${r.pickupName} → ${r.dropoffName}", style = type.bodyMedium)
                        if (r.status == "requested") LinearWavyProgressIndicator(Modifier.fillMaxWidth())
                    }
                }
                item { SectionTitle("TIMELINE") }
                item {
                    Panel {
                        TimelineLine(Fmt.time(r.createdAt), if (r.isDispatched) "Booked by ${r.dispatchedByName} on the phone" else "Booked in the app", true)
                        r.scheduledAt?.let { TimelineLine(Fmt.dayTime(it), "Pickup time", true) }
                        TimelineLine(Fmt.time(r.acceptedAt), r.driverName?.let { "${Fmt.firstName(it)} said yes" } ?: "Waiting for a driver", r.acceptedAt != null)
                        TimelineLine(Fmt.time(r.arrivedAt), "At ${r.pickupName}", r.arrivedAt != null)
                        TimelineLine(Fmt.time(r.startedAt), "Picks up ${Fmt.firstName(r.callerName)}", r.startedAt != null)
                        TimelineLine(Fmt.time(r.completedAt ?: r.endedAt), if (r.status == "cancelled") "Cancelled" else "Drops off at ${r.dropoffName}", r.completedAt != null || r.endedAt != null)
                    }
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        FilledTonalButton(onClick = { Phone.dial(context, r.callerPhone) }, enabled = r.callerPhone != null, modifier = Modifier.weight(1f)) {
                            Icon(NovaIcons.Phone, null); Spacer(Modifier.width(6.dp)); Text("Call ${Fmt.firstName(r.callerName)}")
                        }
                        FilledTonalButton(onClick = { Phone.dial(context, r.driverPhone) }, enabled = r.driverPhone != null, modifier = Modifier.weight(1f)) {
                            Icon(NovaIcons.Car, null); Spacer(Modifier.width(6.dp)); Text(r.driverName?.let { "Call ${Fmt.firstName(it)}" } ?: "No driver yet")
                        }
                    }
                }
                item { Panel {
                    InfoLine("Fare", "${Fmt.money(r.fareCents, r.currency)} · ${if (r.paymentMethod == "card") "card" else "cash"}")
                    r.vehicle?.let { InfoLine("Car", it) }
                    InfoLine("Ride", r.productId.replaceFirstChar { it.uppercase() })
                    r.dispatchNote?.let { InfoLine("Note to driver", it) }
                    if (r.offersSent > 0) InfoLine("Offers", "${r.offersSent} sent · ${r.offersDeclined} said no")
                } }
                if (open) item {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (r.isDispatched && r.status != "in_progress") OutlinedButton(onClick = { nav.go(Reassign(r.id)) }, modifier = Modifier.weight(1f)) { Text("Another driver") }
                        if (r.status == "arriving") OutlinedButton(onClick = { nav.go(Problem(r.id)) }, modifier = Modifier.weight(1f)) { Text("Rider not out") }
                    }
                }
                if (open && r.isDispatched && r.status != "in_progress") item {
                    TextButton(onClick = { nav.go(CancelTrip(r.id)) }, colors = ButtonDefaults.textButtonColors(contentColor = scheme.error)) { Text("Cancel trip") }
                }
                if (!open) item { TextButton(onClick = { nav.go(TripDetail(r.id)) }) { Text("Fare and receipt") } }
            }
        }
    }
}

private fun tripHeadline(r: AdminRideDetail) = when (r.status) {
    "scheduled" -> "BOOKED FOR LATER"
    "requested" -> "FINDING A DRIVER"
    "accepted" -> "DRIVER ON THE WAY"
    "arriving" -> "DRIVER OUTSIDE"
    "in_progress" -> "IN THE CAR"
    "completed" -> "DONE"
    "cancelled" -> "CANCELLED"
    else -> "NO DRIVER"
}

private fun tripStatusLine(r: AdminRideDetail): String {
    val driver = r.driverName?.let { Fmt.firstName(it) }
    return when (r.status) {
        "scheduled" -> "Pickup ${Fmt.dayTime(r.scheduledAt)}"
        "requested" -> r.assignedDriverName?.let { "Asking ${Fmt.firstName(it)}" } ?: "Offering to nearby drivers"
        "accepted" -> "$driver is on the way"
        "arriving" -> "$driver is at ${r.pickupName}" + (r.arrivedAt?.let { " · ${Fmt.minutesSince(it)} min" } ?: "")
        "in_progress" -> "$driver is driving ${Fmt.firstName(r.callerName)}"
        "completed" -> "Dropped off ${Fmt.time(r.completedAt)}"
        "cancelled" -> "Cancelled" + (r.cancelReason?.let { " · ${it.replace('_', ' ')}" } ?: "")
        else -> "Nobody took it"
    }
}

@Composable
private fun TimelineLine(time: String, text: String, done: Boolean) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(time.ifBlank { "—" }, style = type.labelMedium, color = scheme.onSurfaceVariant, modifier = Modifier.width(72.dp))
        Icon(if (done) NovaIcons.Check else NovaIcons.Clock, null, tint = if (done) Brand.colors.success else scheme.outline, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(text, style = if (done) type.bodyMedium else type.bodyMedium.copy(color = scheme.onSurfaceVariant))
    }
}

// 38 Trip detail
@Composable
fun TripDetailScreen(key: TripDetail) {
    val nav = LocalNavigator.current
    val run = rememberRunner()
    val ride = rememberLoad(key.rideId) { Api.ride(key.rideId) }
    DeskPage("Trip ${Fmt.shortId(key.rideId)}", subtitle = ride.data?.let { "${Fmt.status(it.status)} · ${Fmt.day(it.createdAt)} · ${Fmt.time(it.startedAt ?: it.createdAt)} → ${Fmt.time(it.completedAt ?: it.endedAt)}" }) { padding ->
        LoadedContent(ride, padding) { r ->
            PageList(padding) {
                item { Text("${Fmt.km(r.distanceMeters)} · ${Fmt.mins(r.durationSeconds)}", style = type.bodyMedium, color = scheme.onSurfaceVariant) }
                item {
                    Panel {
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text("Fare", style = type.titleMediumEmphasized, modifier = Modifier.weight(1f))
                            Text(Fmt.money(r.fareCents, r.currency), style = type.headlineMediumEmphasized)
                        }
                        r.upfrontFareCents?.takeIf { it != r.fareCents }?.let { InfoLine("Price quoted", Fmt.money(it, r.currency)) }
                        r.fareChangeReason?.let { InfoLine("Why it changed", it.replace('_', ' ')) }
                        if (r.waitFeeCents > 0) InfoLine("Wait fee", Fmt.money(r.waitFeeCents, r.currency))
                        if (r.cancelFeeCents > 0) InfoLine("Cancel fee", Fmt.money(r.cancelFeeCents, r.currency))
                        r.serviceFeeCents?.let { InfoLine("Nova's fee", Fmt.money(it, r.currency)) }
                        r.driverEarningsCents?.let { InfoLine("Driver gets", Fmt.money(it, r.currency)) }
                        InfoLine("Paid", if (r.paymentMethod == "card") "Card" else "Cash to ${r.driverName?.let { Fmt.firstName(it) } ?: "driver"}")
                    }
                }
                item {
                    RowCard(r.callerName, "Rider" + (r.startedAt?.let { " · picked up ${Fmt.time(it)}" } ?: ""), leading = { Avatar(r.callerName, 40) },
                        onClick = { nav.go(RiderProfile(userId = r.riderId.takeIf { !r.isDispatched }, phone = r.callerPhone)) })
                }
                r.driverId?.let { did ->
                    item {
                        RowCard(r.driverName ?: "Driver", listOfNotNull("Driver", r.vehicle).joinToString(" · "), leading = { Avatar(r.driverName ?: "D", 40, scheme.secondaryContainer, scheme.onSecondaryContainer) },
                            onClick = { nav.go(DriverProfile(did)) })
                    }
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (r.paymentMethod == "card" && r.status == "completed") FilledTonalButton(enabled = !run.busy, onClick = { run.run("Payment sent again") { Api.retryPayment(r.id) } }, modifier = Modifier.weight(1f)) { Text("Retry card payment") }
                        OutlinedButton(onClick = { nav.go(Activity) }, modifier = Modifier.weight(1f)) { Text("Activity") }
                    }
                }
                item { Text("Refunds and fare fixes are done in Stripe for now; this app shows them once they're made.", style = type.bodySmall, color = scheme.onSurfaceVariant) }
            }
        }
    }
}

// 39 Cancel trip
@Composable
fun CancelTripScreen(key: CancelTrip) {
    val nav = LocalNavigator.current
    val context = LocalContext.current
    val run = rememberRunner()
    val ride = rememberLoad(key.rideId) { Api.ride(key.rideId) }
    val reasons = listOf("Rider didn't come out", "Rider changed mind", "Booked twice", "Driver can't get there", "Other")
    var reason by rememberSaveable { mutableIntStateOf(-1) }
    var other by rememberSaveable { mutableStateOf("") }
    var textRider by rememberSaveable { mutableStateOf(true) }
    DeskPage(
        ride.data?.let { "Cancel ${Fmt.firstName(it.callerName)}'s trip?" } ?: "Cancel trip",
        subtitle = ride.data?.let { "${it.pickupName} → ${it.dropoffName}" },
        bottomBar = {
            val r = ride.data
            BottomAction("Cancel trip", enabled = r != null && reason >= 0 && (reason < reasons.lastIndex || other.isNotBlank()), busy = run.busy, destructive = true,
                secondary = "Keep trip", onSecondary = { nav.back() }) {
                val why = if (reason == reasons.lastIndex) other.trim() else reasons[reason]
                run.run("Trip cancelled") {
                    Api.cancelDispatch(key.rideId, why)
                    if (textRider && r?.callerPhone != null && !Fmt.isLandline(r.callerPhone)) {
                        Phone.text(context, r.callerPhone, "Nova Taxis: your trip from ${r.pickupName} to ${r.dropoffName} is cancelled ($why). Call us to rebook.")
                    }
                    nav.reset(Desk); nav.go(Trips)
                }
            }
        },
    ) { padding ->
        LoadedContent(ride, padding) { r ->
            PageList(padding) {
                if (!r.isDispatched) item {
                    Panel(container = scheme.errorContainer) {
                        Text("This trip was booked in the rider app, so the rider or driver cancels it there.", style = type.bodyMedium, color = scheme.onErrorContainer)
                    }
                }
                item { SectionTitle("WHY") }
                reasons.forEachIndexed { i, label ->
                    item {
                        RowCard(label, leading = { RadioButton(selected = reason == i, onClick = { reason = i }) }, onClick = { reason = i })
                    }
                }
                if (reason == reasons.lastIndex) item {
                    OutlinedTextField(other, { other = it.take(200) }, label = { Text("What happened") }, modifier = Modifier.fillMaxWidth())
                }
                item { SwitchRow("Text ${Fmt.firstName(r.callerName)} why", "Opens Messages with the text ready", textRider, enabled = !Fmt.isLandline(r.callerPhone)) { textRider = it } }
                item { SwitchRow("Charge a no-show fee", "Not yet: drivers charge it from the driver app when they mark a no-show", false, enabled = false) {} }
                item { Text("The driver is freed for the next trip straight away.", style = type.bodySmall, color = scheme.onSurfaceVariant) }
            }
        }
    }
}

// 40 Reassign
@Composable
fun ReassignScreen(key: Reassign) {
    val nav = LocalNavigator.current
    val run = rememberRunner()
    val ride = rememberLoad(key.rideId) { Api.ride(key.rideId) }
    var why by rememberSaveable { mutableStateOf("") }
    DeskPage("Give to another driver", subtitle = ride.data?.let { "${it.callerName} · ${it.pickupName} → ${it.dropoffName}" }) { padding ->
        LoadedContent(ride, padding) { r ->
            // Rides list gives no pickup point, so look drivers up by the ride's product; the server orders by distance when it knows the pickup.
            val drivers = rememberLoad(r.id, pollMs = 10_000) { Api.dispatchDrivers(null, r.productId) }
            PageList(padding) {
                if (!r.isDispatched) item {
                    Panel(container = scheme.errorContainer) { Text("Only phone bookings can be moved here. App trips are re-offered by Nova itself.", color = scheme.onErrorContainer) }
                }
                item {
                    Panel(container = scheme.secondaryContainer) {
                        Text(r.driverName?.let { "${Fmt.firstName(it)} has it now" } ?: "Needs a driver", style = type.titleSmallEmphasized, color = scheme.onSecondaryContainer)
                        OutlinedTextField(why, { why = it.take(160) }, label = { Text("Why (for the log)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    }
                }
                item { SectionTitle("FREE NOW, CLOSEST FIRST") }
                val list = drivers.data.orEmpty().filter { it.free && it.id != r.driverId }.sortedBy { it.distanceMeters ?: Long.MAX_VALUE }
                if (drivers.data == null) item { LoadingIndicator() }
                else if (list.isEmpty()) item { EmptyState("No free drivers for this ride", "Offer it to everyone instead.", NovaIcons.Car) }
                items(list, key = { it.id }) { dr ->
                    RowCard(
                        dr.name, listOfNotNull(dr.vehicle, dr.plate).joinToString(" · ").ifBlank { null },
                        leading = { Avatar(dr.name, 40) },
                        trailing = {
                            FilledTonalButton(enabled = !run.busy && r.isDispatched, onClick = {
                                run.run("Given to ${Fmt.firstName(dr.name)}") { Api.reassign(r.id, dr.id, why.ifBlank { null }); nav.back() }
                            }) { Text("Give") }
                        },
                    )
                }
                item {
                    OutlinedButton(enabled = !run.busy && r.isDispatched, onClick = {
                        run.run("Offered to every driver") { Api.reassign(r.id, null, why.ifBlank { null }); nav.back() }
                    }, modifier = Modifier.fillMaxWidth()) { Text("Offer to every driver") }
                }
                item { Text("${Fmt.firstName(r.callerName)} sees the new car in the app. Callers without the app don't get a text yet, so tell them on the phone.", style = type.bodySmall, color = scheme.onSurfaceVariant) }
            }
        }
    }
}

// 22 Rider not at pickup
@Composable
fun ProblemScreen(key: Problem) {
    val nav = LocalNavigator.current
    val context = LocalContext.current
    val ride = rememberLoad(key.rideId, pollMs = 5_000) { Api.ride(key.rideId) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(1000); now = System.currentTimeMillis() } }
    DeskPage("Rider not at pickup", subtitle = ride.data?.let { "${it.callerName} · ${it.pickupName} → ${it.dropoffName}" }) { padding ->
        LoadedContent(ride, padding) { r ->
            val driver = r.driverName?.let { Fmt.firstName(it) } ?: "The driver"
            val waited = Fmt.instant(r.arrivedAt)?.let { (now - it.toEpochMilli()) / 1000 } ?: 0
            PageList(padding) {
                item {
                    Panel(container = Brand.colors.cautionContainer) {
                        Text(if (r.status == "arriving") "$driver is here" else Fmt.status(r.status), style = type.titleMediumEmphasized)
                        Text(Fmt.clock(waited), style = type.displaySmallEmphasized)
                        Text("waited so far", style = type.bodySmall)
                    }
                }
                item { SectionTitle("WHAT NEXT") }
                item {
                    RowCard("Call ${Fmt.firstName(r.callerName)}", Fmt.phone(r.callerPhone).ifBlank { "No number" },
                        leading = { ShapeIcon(NovaIcons.Phone, scheme.primaryContainer, scheme.onPrimaryContainer, 40) },
                        trailing = { FilledTonalButton(onClick = { Phone.dial(context, r.callerPhone) }, enabled = r.callerPhone != null) { Text("Call") } })
                }
                item {
                    RowCard("Ask $driver to wait a few more minutes", "Wait time is charged by Nova's rules after the free minutes",
                        leading = { ShapeIcon(NovaIcons.Clock, scheme.secondaryContainer, scheme.onSecondaryContainer, 40) },
                        trailing = { FilledTonalButton(onClick = { Phone.dial(context, r.driverPhone) }, enabled = r.driverPhone != null) { Text("Ask") } })
                }
                if (r.isDispatched) item {
                    RowCard("Cancel as no-show", "Frees $driver for the next trip",
                        leading = { ShapeIcon(NovaIcons.Close, scheme.errorContainer, scheme.onErrorContainer, 40) },
                        onClick = { nav.go(CancelTrip(r.id)) })
                }
            }
        }
    }
}
