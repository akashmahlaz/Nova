@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.nova.admin.feature

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.nova.admin.data.*
import com.nova.admin.navigation.*
import com.nova.admin.platform.DeskWatcher
import com.nova.admin.platform.Net
import com.nova.admin.platform.Phone
import com.nova.admin.ui.components.*
import com.nova.admin.ui.icons.NovaIcons
import com.nova.admin.ui.theme.Brand
import com.nova.admin.ui.theme.scheme
import com.nova.admin.ui.theme.type
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.coroutines.delay

/** "On call · 0:42", ticking. */
@Composable
internal fun callClock(): String {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(1000); now = System.currentTimeMillis() } }
    val start = CallDraft.callStartedAt
    return if (start <= 0) "Booking" else "On call · ${Fmt.clock((now - start) / 1000)}"
}

private fun callerTitle(): String = CallDraft.callerName.ifBlank { Fmt.phone(CallDraft.callerPhone).ifBlank { "New booking" } }

// 14 Find the pickup (and the drop-off)
@Composable
fun PickupScreen(key: Pickup) {
    val nav = LocalNavigator.current
    val run = rememberRunner()
    val isPickup = key.field == "pickup"
    val seed = if (isPickup) CallDraft.seedPickup else CallDraft.seedDropoff
    var query by rememberSaveable(key.field) { mutableStateOf(seed.ifBlank { (if (isPickup) CallDraft.pickup else CallDraft.dropoff)?.name ?: "" }) }
    var results by remember { mutableStateOf<List<PlaceSuggestion>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    LaunchedEffect(query) {
        if (query.trim().length < 2) { results = emptyList(); return@LaunchedEffect }
        delay(280)
        searching = true
        try {
            val near = CallDraft.pickup?.let { LatLng(it.lat, it.lng) }
            results = Api.searchPlaces(query.trim(), CallDraft.placesSession, near)
            error = null
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            error = e.friendly()
        }
        searching = false
    }
    fun choose(s: PlaceSuggestion) = run.run {
        val place = Api.placeDetails(s.placeId, CallDraft.placesSession)
        CallDraft.newPlacesSession()
        if (isPickup) { CallDraft.pickup = place; CallDraft.seedPickup = "" } else { CallDraft.dropoff = place; CallDraft.seedDropoff = "" }
        CallDraft.quote = null
        if (isPickup && CallDraft.dropoff == null) nav.replaceTop(Pickup("dropoff")) else nav.backToOrReplace(CallSheet)
    }
    val first = Fmt.firstName(CallDraft.callerName.ifBlank { "them" })
    DeskPage(callerTitle(), subtitle = callClock()) { padding ->
        PageList(padding) {
            item { Text(if (isPickup) "Where are you, $first?" else "Where are you going?", style = type.headlineSmallEmphasized) }
            item {
                OutlinedTextField(
                    query, { query = it.take(80) },
                    label = { Text(if (isPickup) "Pickup" else "Drop-off") },
                    leadingIcon = { Icon(NovaIcons.Pin, null) },
                    trailingIcon = { if (searching) LoadingIndicator(Modifier.size(24.dp)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                )
            }
            val usual = CallDraft.caller?.recentTrips.orEmpty().flatMap { listOf(it.pickupName, it.dropoffName) }.filter { it.isNotBlank() }.distinct().take(4)
            if (usual.isNotEmpty() && query.length < 2) item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Their usual places", style = type.labelLargeEmphasized, color = scheme.onSurfaceVariant)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { usual.forEach { u -> AssistChip(onClick = { query = u }, label = { Text(u) }) } }
                }
            }
            error?.let { item { Text(it, color = scheme.error, style = type.bodySmall) } }
            items(results, key = { it.placeId }) { s ->
                RowCard(
                    s.primaryText, listOfNotNull(s.secondaryText.ifBlank { null }, s.distanceMeters?.let { Fmt.km(it) + " away" }).joinToString(" · "),
                    leading = { ShapeIcon(NovaIcons.Pin, scheme.secondaryContainer, scheme.onSecondaryContainer, 40) },
                    onClick = { choose(s) },
                )
            }
            if (query.length >= 2 && results.isEmpty() && !searching && error == null) item { Text("No places match yet. Try a street name or a landmark.", style = type.bodySmall, color = scheme.onSurfaceVariant) }
            CallDraft.pickup?.let { p ->
                if (isPickup) item {
                    Panel(container = scheme.secondaryContainer) {
                        Text("Say it back", style = type.labelMediumEmphasized, color = scheme.onSecondaryContainer)
                        Text("“${p.name}${p.address.takeIf { it.isNotBlank() && it != p.name }?.let { ", $it" } ?: ""}. Is that right?”", style = type.titleMedium, color = scheme.onSecondaryContainer)
                    }
                }
            }
        }
    }
}

// 15 Call to trip
@Composable
fun CallSheetScreen() {
    val nav = LocalNavigator.current
    val context = LocalContext.current
    val run = rememberRunner()
    val d = CallDraft
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(1000); now = System.currentTimeMillis() } }
    var pickingDate by remember { mutableStateOf(false) }
    var pickingTime by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }

    // Price the trip as soon as both ends are known, and again when the held price runs out.
    val needsQuote = d.pickup != null && d.dropoff != null && (d.quote == null || d.quoteSecondsLeft(now) == 0L)
    LaunchedEffect(needsQuote, d.pickup, d.dropoff) {
        if (!needsQuote || !Net.online) return@LaunchedEffect
        val p = d.pickup ?: return@LaunchedEffect
        val q = d.dropoff ?: return@LaunchedEffect
        try {
            val quote = Api.quote(LatLng(p.lat, p.lng), LatLng(q.lat, q.lng))
            d.quote = quote; d.quotedAt = System.currentTimeMillis()
            if (d.productId == null || quote.options.none { it.productId == d.productId }) d.productId = quote.options.firstOrNull()?.productId
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            run.say(e.friendly())
        }
    }
    val ready = d.pickup != null && d.dropoff != null && d.option != null && d.callerPhone.isNotBlank()
    DeskPage(
        callerTitle(), subtitle = callClock(),
        actions = {
            d.quote?.let { Pill("Price held ${Fmt.clock(d.quoteSecondsLeft(now))}", if (d.quoteSecondsLeft(now) < 60) Tone.Warn else Tone.Info) }
            Box {
                IconButton(onClick = { menu = true }) { Icon(NovaIcons.Dots, "More") }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem(text = { Text("Call dropped") }, onClick = {
                        menu = false; d.dropped = true; d.droppedAt = System.currentTimeMillis(); nav.replaceTop(CallDropped)
                    })
                    DropdownMenuItem(text = { Text("Call them") }, onClick = { menu = false; Phone.dial(context, d.callerPhone) })
                    DropdownMenuItem(text = { Text("Start over") }, onClick = { menu = false; d.reset(); nav.reset(Desk) })
                }
            }
        },
        bottomBar = {
            val label = d.option?.let { "${it.name} · ${Fmt.money(it.fareCents, d.quote?.currency ?: "NZD")}" }
            BottomAction(
                if (!Net.online) "Save booking" else if (d.scheduledAt != null) "Book for later" else "Find a driver",
                enabled = ready, busy = run.busy, secondary = label,
            ) {
                if (!Net.online) {
                    val p = d.pickup!!; val q = d.dropoff!!; val o = d.option!!
                    DeskPrefs.putSavedBookings(
                        DeskPrefs.savedBookings() + SavedBooking(
                            java.util.UUID.randomUUID().toString(), System.currentTimeMillis(), d.callerName, d.callerPhone,
                            p, q, o.productId, o.name, d.note.ifBlank { null }, d.wheelchair,
                        ),
                    )
                    d.reset(); nav.reset(Desk); nav.go(Offline)
                } else nav.go(Dispatch)
            }
        },
    ) { padding ->
        PageList(padding) {
            if (d.caller?.account == null) item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(d.callerName, { d.callerName = it.take(60) }, label = { Text("Caller's name") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(d.callerPhone, { d.callerPhone = it.take(20) }, label = { Text("Number") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), modifier = Modifier.weight(1f))
                }
            }
            item { PlaceRow("PICKUP", d.pickup) { nav.go(Pickup("pickup")) } }
            item { PlaceRow("DROP-OFF", d.dropoff) { nav.go(Pickup("dropoff")) } }
            val q = d.quote
            if (d.pickup != null && d.dropoff != null) {
                if (q == null) item { Row(verticalAlignment = Alignment.CenterVertically) { LoadingIndicator(Modifier.size(32.dp)); Text("Pricing the trip…", style = type.bodyMedium) } }
                else {
                    item { SectionTitle("RIDE · ${Fmt.km(q.distanceMeters).uppercase()} · ABOUT ${Fmt.mins(q.durationSeconds).uppercase()}", if (q.surgeMultiplier > 1.0) "Busy ×${"%.1f".format(q.surgeMultiplier)}" else null) }
                    item {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            q.options.forEach { o ->
                                val selected = d.productId == o.productId
                                Column(
                                    Modifier.widthIn(min = 140.dp).clip(RoundedCornerShape(24.dp))
                                        .background(if (selected) scheme.primaryContainer else scheme.surfaceContainerLow)
                                        .border(2.dp, if (selected) scheme.primary else scheme.surfaceContainerLow, RoundedCornerShape(24.dp))
                                        .clickable { d.productId = o.productId }.padding(14.dp),
                                ) {
                                    Text(o.name + if (o.seats > 4) " · ${o.seats}" else "", style = type.titleSmallEmphasized)
                                    Text(Fmt.money(o.fareCents, q.currency), style = type.headlineSmallEmphasized, color = if (selected) scheme.onPrimaryContainer else scheme.onSurface)
                                }
                            }
                        }
                    }
                }
            }
            item {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = true, onClick = {}, enabled = DeskPrefs.takeCash, label = { Text(if (DeskPrefs.takeCash) "Cash to driver" else "Cash off") })
                    FilterChip(selected = d.wheelchair, onClick = { d.wheelchair = !d.wheelchair }, label = { Text("Wheelchair") }, leadingIcon = { Icon(NovaIcons.Access, null, Modifier.size(18.dp)) })
                    FilterChip(
                        selected = d.scheduledAt != null,
                        onClick = { if (d.scheduledAt != null) d.scheduledAt = null else pickingDate = true },
                        label = { Text(d.scheduledAt?.let { "Later · " + Fmt.dayTime(it.toInstant().toString()) } ?: "Later") },
                        leadingIcon = { Icon(NovaIcons.Calendar, null, Modifier.size(18.dp)) },
                    )
                }
            }
            item {
                OutlinedTextField(d.note, { d.note = it.take(200) }, label = { Text("Note to driver") }, placeholder = { Text("Gate code, walker, which door…") }, modifier = Modifier.fillMaxWidth())
            }
            if (!Net.online) item { OfflineBanner { nav.go(Offline) } }
        }
    }
    if (pickingDate) {
        val state = rememberDatePickerState(initialSelectedDateMillis = System.currentTimeMillis())
        DatePickerDialog(
            onDismissRequest = { pickingDate = false },
            confirmButton = { TextButton(onClick = {
                pickingDate = false
                val millis = state.selectedDateMillis ?: return@TextButton
                val day = Instant.ofEpochMilli(millis).atZone(ZoneId.of("UTC")).toLocalDate()
                d.scheduledAt = day.atTime(java.time.LocalTime.now().plusHours(1).withMinute(0)).atZone(ZoneId.systemDefault())
                pickingTime = true
            }) { Text("Next") } },
            dismissButton = { TextButton(onClick = { pickingDate = false }) { Text("Cancel") } },
        ) { DatePicker(state) }
    }
    if (pickingTime) {
        val at = d.scheduledAt ?: ZonedDateTime.now()
        TimeDialog(at.hour, at.minute, onDismiss = { pickingTime = false }) { h, m ->
            pickingTime = false
            val picked = at.withHour(h).withMinute(m).withSecond(0)
            if (picked.isBefore(ZonedDateTime.now().plusMinutes(10))) { d.scheduledAt = null; run.say("Pick a time at least 10 minutes from now") } else d.scheduledAt = picked
        }
    }
}

@Composable
private fun PlaceRow(label: String, place: PlaceDetails?, onClick: () -> Unit) {
    RowCard(
        place?.name ?: "Add ${label.lowercase()}",
        place?.address?.takeIf { it.isNotBlank() && it != place.name },
        overline = label,
        leading = { ShapeIcon(if (label == "PICKUP") NovaIcons.Pin else NovaIcons.Flag, if (label == "PICKUP") scheme.primaryContainer else scheme.secondaryContainer, if (label == "PICKUP") scheme.onPrimaryContainer else scheme.onSecondaryContainer, 40) },
        trailing = { Icon(NovaIcons.Edit, "Change", tint = scheme.onSurfaceVariant) },
        onClick = onClick,
    )
}

/** Rough minutes for a driver this far away, at city speed (about 25 km/h). */
internal fun etaMinutes(meters: Long?): Long? = meters?.let { ((it / 1000.0) / 25.0 * 60).toLong().coerceAtLeast(1) }

// 16 Send to a driver
@Composable
fun DispatchScreen() {
    val nav = LocalNavigator.current
    val run = rememberRunner()
    val d = CallDraft
    val pickup = d.pickup
    val option = d.option
    if (pickup == null || option == null) { LaunchedEffect(Unit) { nav.backToOrReplace(CallSheet) }; return }
    val drivers = rememberLoad(pollMs = 10_000) { Api.dispatchDrivers(LatLng(pickup.lat, pickup.lng), option.productId) }
    var chosen by rememberSaveable { mutableStateOf<String?>(null) }
    var fallback by rememberSaveable { mutableStateOf(true) }
    fun send(driverId: String?) = run.run(onError = { e -> if ((e as? ApiException)?.code?.startsWith("quote") == true) { d.quote = null; nav.backToOrReplace(CallSheet) } }) {
        val q = d.quote ?: error("no quote")
        val res = Api.dispatch(
            DispatchRequest(
                quoteId = q.quoteId, productId = option.productId,
                pickupName = pickup.name, pickupAddress = pickup.address,
                dropoffName = d.dropoff!!.name, dropoffAddress = d.dropoff!!.address,
                passengerName = d.callerName.ifBlank { "Caller" }, passengerPhone = Fmt.toE164(d.callerPhone),
                scheduledAt = d.scheduledAt?.toInstant()?.toString(), note = d.note.ifBlank { null },
                driverId = driverId, fallback = fallback, wheelchair = d.wheelchair,
            ),
        )
        d.rideId = res.rideId
        DeskWatcher.watchTrip(res.rideId)
        CallLog.launchLog(LogCallRequest(phone = Fmt.toE164(d.callerPhone), callerName = d.callerName.ifBlank { null }, direction = "in", outcome = "booked", rideId = res.rideId,
            durationSeconds = if (d.callStartedAt > 0) ((System.currentTimeMillis() - d.callStartedAt) / 1000).toInt() else null))
        nav.replaceTop(Confirm(res.rideId))
    }
    DeskPage("Send to a driver", subtitle = "${pickup.name} → ${d.dropoff?.name} · ${option.name} · ${Fmt.money(option.fareCents)}") { padding ->
        LoadedContent(drivers, padding) { list ->
            val sorted = list.filter { it.canTake }.sortedWith(compareBy({ !it.free }, { it.distanceMeters ?: Long.MAX_VALUE }))
            val free = sorted.filter { it.free }
            val pick = chosen?.let { id -> sorted.firstOrNull { it.id == id } } ?: free.firstOrNull()
            Column(Modifier.fillMaxSize().padding(padding)) {
                PageList(PaddingValues(), Modifier.weight(1f)) {
                    if (d.scheduledAt != null) item {
                        Panel(container = scheme.secondaryContainer) {
                            Text("Booked for ${Fmt.dayTime(d.scheduledAt!!.toInstant().toString())}", style = type.titleSmallEmphasized, color = scheme.onSecondaryContainer)
                            Text("Nova offers it to drivers shortly before pickup. You can name a driver now if they've agreed.", style = type.bodySmall, color = scheme.onSecondaryContainer)
                        }
                    }
                    item { SectionTitle("NEAREST FREE DRIVERS · ${option.name.uppercase()}", "${free.size} free") }
                    if (sorted.isEmpty()) item { EmptyState("No drivers online for ${option.name}", "Offer it to every driver, or book it for later.", NovaIcons.Car) }
                    items(sorted, key = { it.id }) { dr ->
                        val eta = etaMinutes(dr.distanceMeters)
                        RowCard(
                            dr.name.ifBlank { "Driver" },
                            listOfNotNull(dr.vehicle, dr.plate).joinToString(" · ").ifBlank { null },
                            leading = { Avatar(dr.name, 44, if (dr.free) scheme.secondaryContainer else scheme.surfaceContainerHighest, if (dr.free) scheme.onSecondaryContainer else scheme.onSurfaceVariant) },
                            trailing = {
                                when {
                                    dr.onTrip -> Pill("Busy", Tone.Neutral)
                                    dr.deciding -> Pill("Deciding", Tone.Warn)
                                    else -> Text(eta?.let { "~$it min" } ?: "", style = type.titleSmallEmphasized)
                                }
                            },
                            container = if (pick?.id == dr.id) scheme.primaryContainer else scheme.surfaceContainerLow,
                            onClick = if (dr.free) ({ chosen = dr.id }) else null,
                        )
                    }
                    item { SwitchRow("If they say no, offer it to the nearest driver", null, fallback) { fallback = it } }
                    if (free.isEmpty() && d.scheduledAt == null) item {
                        OutlinedButton(onClick = { nav.go(NoDrivers) }, modifier = Modifier.fillMaxWidth()) { Text("No driver free nearby: what now?") }
                    }
                }
                BottomAction(
                    when { pick != null -> "Send to ${Fmt.firstName(pick.name)}"; d.scheduledAt != null -> "Book for later"; else -> "Offer to every driver" },
                    busy = run.busy,
                ) { send(pick?.id) }
            }
        }
    }
}

// 17 Booked, read back
@Composable
fun ConfirmScreen(key: Confirm) {
    val nav = LocalNavigator.current
    val context = LocalContext.current
    val ride = rememberLoad(key.rideId, pollMs = 4_000) { Api.ride(key.rideId) }
    DeskPage(ride.data?.callerName ?: "Booked", subtitle = callClock(), back = false,
        bottomBar = {
            BottomAction("End call", secondary = "Watch trip", onSecondary = { CallDraft.reset(); nav.reset(Desk); nav.go(TripLive(key.rideId)) }) {
                CallDraft.reset(); nav.reset(Desk)
            }
        }) { padding ->
        LoadedContent(ride, padding) { r ->
            val driver = r.driverName?.let { Fmt.firstName(it) }
            val waitingMin = Fmt.minutesSince(r.createdAt)
            PageList(padding) {
                item {
                    Panel(container = if (driver != null) Brand.colors.successContainer else scheme.secondaryContainer) {
                        Text(
                            when {
                                r.scheduledAt != null && r.status == "scheduled" -> "Booked for ${Fmt.dayTime(r.scheduledAt)}"
                                driver != null -> "$driver said yes"
                                r.status in listOf("no_drivers", "expired") -> "No driver took it"
                                r.assignedDriverName != null -> "Waiting for ${Fmt.firstName(r.assignedDriverName)} to say yes"
                                else -> "Finding a driver…"
                            },
                            style = type.headlineSmallEmphasized,
                        )
                        Text("Trip ${Fmt.shortId(r.id)} · ${r.pickupName} → ${r.dropoffName}", style = type.bodyMedium)
                        if (driver == null && r.status == "requested") LinearWavyProgressIndicator(Modifier.fillMaxWidth())
                    }
                }
                if (driver != null) item {
                    Panel {
                        Text("Booked · read this to ${Fmt.firstName(r.callerName)}", style = type.labelMediumEmphasized, color = scheme.onSurfaceVariant)
                        Text(
                            "“$driver is coming${r.vehicle?.let { " in a $it" } ?: ""}. $driver will be at ${r.pickupName} soon. It's ${Fmt.money(r.fareCents, r.currency)} ${if (r.paymentMethod == "card") "on card" else "cash"}.”",
                            style = type.titleLarge,
                        )
                    }
                }
                if (r.status in listOf("no_drivers", "expired") || (r.status == "requested" && waitingMin >= 2)) item {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(onClick = { nav.go(Reassign(r.id)) }, modifier = Modifier.weight(1f)) { Text("Pick a driver") }
                        OutlinedButton(onClick = { nav.go(NoDrivers) }, modifier = Modifier.weight(1f)) { Text("What now?") }
                    }
                }
                item { SectionTitle("How ${Fmt.firstName(r.callerName)} hears from us") }
                item {
                    val phone = r.callerPhone
                    RowCard(
                        "Text the booking", if (Fmt.isLandline(phone)) "This is a landline, so call them instead" else "To ${Fmt.phone(phone)} · opens Messages",
                        leading = { ShapeIcon(NovaIcons.Msg, scheme.secondaryContainer, scheme.onSecondaryContainer, 40) },
                        onClick = if (!Fmt.isLandline(phone)) ({
                            Phone.text(context, phone, buildString {
                                append("Nova Taxis: your trip ${r.pickupName} to ${r.dropoffName} is booked")
                                r.driverName?.let { append(". ${Fmt.firstName(it)} is coming") }
                                r.vehicle?.let { append(" in a $it") }
                                append(". Fare ${Fmt.money(r.fareCents, r.currency)}.")
                            })
                        }) else null,
                    )
                }
                item {
                    RowCard("Ring ${Fmt.firstName(r.callerName)} when the driver is outside", "Shows on the trip as Driver outside, with a Call button",
                        leading = { ShapeIcon(NovaIcons.Phone, scheme.secondaryContainer, scheme.onSecondaryContainer, 40) }, onClick = { nav.go(TripLive(r.id)) })
                }
            }
        }
    }
}

// 37 No driver free nearby
@Composable
fun NoDriversScreen() {
    val nav = LocalNavigator.current
    val run = rememberRunner()
    val d = CallDraft
    val pickup = d.pickup
    val drivers = rememberLoad(pollMs = 15_000) { pickup?.let { Api.dispatchDrivers(LatLng(it.lat, it.lng), d.productId) } ?: emptyList() }
    DeskPage("No driver free nearby", subtitle = listOfNotNull(d.callerName.ifBlank { null }, pickup?.name).joinToString(" · ")) { padding ->
        LoadedContent(drivers, padding) { list ->
            val busy = list.filter { it.canTake && !it.free }.sortedBy { it.distanceMeters ?: Long.MAX_VALUE }
            val nearest = list.filter { it.free }.minByOrNull { it.distanceMeters ?: Long.MAX_VALUE }
            PageList(padding) {
                item {
                    Panel {
                        Text(nearest?.let { "Nearest free: about ${etaMinutes(it.distanceMeters)} min away" } ?: "No free drivers online for this ride", style = type.titleMediumEmphasized)
                        Text("${list.size} drivers online for ${d.option?.name ?: "this ride"}", style = type.bodySmall, color = scheme.onSurfaceVariant)
                    }
                }
                if (busy.isNotEmpty()) item { SectionTitle("Busy now, closest first") }
                items(busy.take(5), key = { it.id }) { dr ->
                    RowCard(dr.name, if (dr.deciding) "Deciding on another trip" else "On a trip", leading = { Avatar(dr.name, 40) },
                        trailing = { etaMinutes(dr.distanceMeters)?.let { Text("~$it min", style = type.titleSmallEmphasized) } })
                }
                item { SectionTitle("What next") }
                item {
                    RowCard("Offer it to every driver", "Nova keeps offering it, nearest first, until someone says yes",
                        leading = { ShapeIcon(NovaIcons.Megaphone, scheme.primaryContainer, scheme.onPrimaryContainer, 40) },
                        trailing = { FilledTonalButton(enabled = !run.busy && d.quote != null, onClick = {
                            val q = d.quote ?: return@FilledTonalButton
                            val o = d.option ?: return@FilledTonalButton
                            run.run {
                                val res = Api.dispatch(DispatchRequest(
                                    quoteId = q.quoteId, productId = o.productId, pickupName = pickup!!.name, pickupAddress = pickup.address,
                                    dropoffName = d.dropoff!!.name, dropoffAddress = d.dropoff!!.address,
                                    passengerName = d.callerName.ifBlank { "Caller" }, passengerPhone = Fmt.toE164(d.callerPhone),
                                    note = d.note.ifBlank { null }, fallback = true, wheelchair = d.wheelchair,
                                ))
                                DeskWatcher.watchTrip(res.rideId)
                                nav.reset(Desk); nav.go(Confirm(res.rideId))
                            }
                        }) { Text("Offer") } })
                }
                item {
                    RowCard("Book it for later", "Pick a time with the caller",
                        leading = { ShapeIcon(NovaIcons.Calendar, scheme.secondaryContainer, scheme.onSecondaryContainer, 40) },
                        onClick = { nav.backToOrReplace(CallSheet) })
                }
                item {
                    Panel(container = scheme.secondaryContainer) {
                        Text("Say to the caller", style = type.labelMediumEmphasized, color = scheme.onSecondaryContainer)
                        Text(
                            "“All our cars are busy near you.${nearest?.let { " The next one is about ${etaMinutes(it.distanceMeters)} minutes." } ?: ""} Shall I book it?”",
                            style = type.titleMedium, color = scheme.onSecondaryContainer,
                        )
                    }
                }
            }
        }
    }
}
