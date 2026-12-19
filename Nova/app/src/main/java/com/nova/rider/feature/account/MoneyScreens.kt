package com.nova.rider.feature.account

import androidx.compose.foundation.layout.heightIn
import com.nova.rider.feature.common.readableWidth
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nova.designsystem.components.CookieAvatar
import com.nova.designsystem.components.IconTile
import com.nova.designsystem.components.NovaButton
import com.nova.designsystem.components.NovaOutlinedButton
import com.nova.designsystem.components.NovaShape
import com.nova.designsystem.components.NovaTextField
import com.nova.designsystem.components.NovaTopBar
import com.nova.designsystem.components.RiderTab
import com.nova.designsystem.components.SectionLabel
import com.nova.designsystem.components.ShapeBadge
import com.nova.designsystem.icons.NovaIcons
import com.nova.designsystem.theme.NovaPalette
import com.nova.designsystem.theme.NovaTheme
import com.nova.rider.data.auth.NovaApi
import com.nova.rider.data.auth.Ride
import com.nova.rider.data.trip.TripFormat
import com.nova.rider.data.trip.TripStore
import com.nova.rider.data.trip.tripErrorMessage
import kotlinx.coroutines.launch
import com.nova.rider.feature.common.fitTo
import com.nova.rider.feature.common.ConnectedButton
import com.nova.rider.feature.common.MiniRouteMap
import com.nova.rider.feature.common.TabPage
import com.nova.rider.navigation.AddCard
import com.nova.rider.navigation.Help
import com.nova.rider.navigation.Home
import com.nova.rider.navigation.LostItem
import com.nova.rider.navigation.Navigator
import com.nova.rider.navigation.Receipt
import com.nova.rider.navigation.Schedule
import com.nova.rider.navigation.SupportChat

@Composable
fun ActivityScreen(nav: Navigator, empty: Boolean = false) {
    val c = MaterialTheme.colorScheme
    var filter by rememberSaveable { mutableIntStateOf(0) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    // Rides from the server, newest first (first page; older pages load with "Show more").
    var rides by androidx.compose.runtime.remember { mutableStateOf<List<Ride>?>(null) }
    var loadError by androidx.compose.runtime.remember { mutableStateOf<String?>(null) }
    var hasMore by androidx.compose.runtime.remember { mutableStateOf(false) }
    var cancelTarget by androidx.compose.runtime.remember { mutableStateOf<Ride?>(null) }
    suspend fun load() {
        loadError = null
        runCatching { NovaApi.rides(limit = 20) }
            .onSuccess { rides = it; hasMore = it.size == 20 }
            .onFailure { loadError = tripErrorMessage(it) }
    }
    // Rides friends booked for me ("For someone" from the other side). Best effort: a failure
    // here just hides the section, it never blocks my own Activity.
    var forMe by androidx.compose.runtime.remember { mutableStateOf<List<com.nova.rider.data.auth.RideForMe>>(emptyList()) }
    androidx.compose.runtime.LaunchedEffect(empty) {
        if (!empty) {
            load()
            forMe = runCatching { NovaApi.ridesForMe() }.getOrDefault(emptyList())
        } else rides = emptyList()
    }
    val upcomingRides = rides.orEmpty().filter { it.status == "scheduled" }.sortedBy { it.scheduledAt }
    val pastRides = rides.orEmpty().filter { it.status != "scheduled" }
    TabPage("Activity", RiderTab.Activity, nav::tab) {
        Row(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("All", "Rides", "Scheduled").forEachIndexed { i, label ->
                val on = i == filter
                FilterChip(
                    selected = on, onClick = { filter = i },
                    label = { Text(label, fontSize = 14.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.SemiBold) },
                    leadingIcon = if (on) { { Icon(NovaIcons.Check, null, Modifier.size(FilterChipDefaults.IconSize)) } } else null,
                    shape = if (on) CircleShape else RoundedCornerShape(12.dp),
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = c.primary, selectedLabelColor = Color.White, selectedLeadingIconColor = Color.White),
                    modifier = Modifier.heightIn(min = 40.dp),
                )
            }
        }
        if (rides == null) {
            Box(Modifier.fillMaxWidth().padding(top = 48.dp), contentAlignment = Alignment.Center) {
                val err = loadError
                if (err != null) Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(err, style = MaterialTheme.typography.bodyLarge, color = c.onSurfaceVariant)
                    NovaOutlinedButton("Try again", onClick = { scope.launch { load() } })
                } else androidx.compose.material3.LoadingIndicator()
            }
            return@TabPage
        }
        val showTrips = filter != 2 && pastRides.isNotEmpty()
        val showUpcoming = filter != 1 && upcomingRides.isNotEmpty()
        // Scheduled filter: only upcoming ones booked for me; Rides/All: all of them.
        val shownForMe = if (filter == 2) forMe.filter { it.status == "scheduled" } else forMe
        if (!showTrips && !showUpcoming && shownForMe.isEmpty()) {
            EmptyActivity(onBook = { nav.reset(Home) })
            return@TabPage
        }
        if (shownForMe.isNotEmpty()) {
            SectionLabel("Booked for you", Modifier.padding(horizontal = 4.dp))
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                shownForMe.forEachIndexed { i, r ->
                    val shape = when {
                        shownForMe.size == 1 -> RoundedCornerShape(24.dp)
                        i == 0 -> RoundedCornerShape(24.dp, 24.dp, 6.dp, 6.dp)
                        i == shownForMe.lastIndex -> RoundedCornerShape(6.dp, 6.dp, 24.dp, 24.dp)
                        else -> RoundedCornerShape(6.dp)
                    }
                    val whenIso = r.scheduledAt ?: r.requestedAt ?: r.createdAt
                    val (statusText, statusColor) = when (r.status) {
                        "scheduled" -> "Scheduled" to c.tertiary
                        "requested" -> "Finding driver" to c.primary
                        "accepted", "arriving" -> "Driver on the way" to c.primary
                        "in_progress" -> "On the ride" to c.primary
                        "completed" -> "Completed" to NovaTheme.colors.success
                        "cancelled" -> "Cancelled" to c.error
                        else -> "No driver found" to c.onSurfaceVariant
                    }
                    Surface(onClick = { nav.go(com.nova.rider.navigation.TrackRide(r.shareToken)) }, shape = shape, color = c.primaryContainer, contentColor = c.onPrimaryContainer) {
                        Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            CookieAvatar(r.bookerName.take(1).uppercase(), c.primary, c.onPrimary, size = 44.dp)
                            Column(Modifier.weight(1f)) {
                                Text("From ${r.bookerName} · to ${r.dropoffName}", maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                                Text("${RideTime.day(whenIso)} · ${RideTime.time(whenIso)} · ${r.productName}", fontSize = 13.sp)
                            }
                            Text(statusText, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = statusColor)
                        }
                    }
                }
            }
        }
        if (showUpcoming) upcomingRides.forEach { r ->
            Column(Modifier.clip(RoundedCornerShape(28.dp)).background(c.tertiaryContainer).padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    IconTile(NovaIcons.Calendar, c.tertiary, Color.White, size = 48.dp, radius = 16.dp, iconSize = 22.dp)
                    Column(Modifier.weight(1f)) {
                        Text("Upcoming · ${RideTime.day(r.scheduledAt)}", fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, color = c.onTertiaryContainer)
                        Text("${RideTime.time(r.scheduledAt)} to ${r.dropoff.name}", maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, color = c.onTertiaryContainer)
                        Text(
                            "${r.productName} · ${TripFormat.money(r.fareCents, r.currency)}" + (r.passenger?.let { " · for ${it.name}" } ?: ""),
                            fontSize = 13.sp, color = c.onTertiaryContainer,
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(onClick = { cancelTarget = r }, shape = CircleShape, color = Color.Transparent, contentColor = c.onTertiaryContainer, border = BorderStroke(1.dp, c.tertiary), modifier = Modifier.heightIn(min = 40.dp)) {
                        Box(Modifier.padding(horizontal = 16.dp), contentAlignment = Alignment.Center) { Text("Cancel ride", fontSize = 14.sp, fontWeight = FontWeight.Bold) }
                    }
                }
            }
        }
        if (showTrips) {
            SectionLabel("Recent", Modifier.padding(horizontal = 4.dp))
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                pastRides.forEachIndexed { i, t ->
                    val shape = when {
                        pastRides.size == 1 -> RoundedCornerShape(20.dp)
                        i == 0 -> RoundedCornerShape(20.dp, 20.dp, 4.dp, 4.dp)
                        i == pastRides.lastIndex -> RoundedCornerShape(4.dp, 4.dp, 20.dp, 20.dp)
                        else -> RoundedCornerShape(4.dp)
                    }
                    val (statusText, statusColor) = when (t.status) {
                        "completed" -> "Paid" to NovaTheme.colors.success
                        "cancelled" -> (if (t.cancelFeeCents > 0) "Cancellation fee" else "Cancelled") to c.error
                        "no_drivers" -> "No driver found" to c.onSurfaceVariant
                        else -> "In progress" to c.primary
                    }
                    Surface(
                        onClick = {
                            when {
                                t.status == "completed" || t.status == "cancelled" -> nav.go(Receipt(t.id))
                                // Finding driver resumes the active ride from the server.
                                t.isActive -> { TripStore.forgetRide(); nav.go(com.nova.rider.navigation.FindingDriver) }
                            }
                        },
                        shape = shape, color = c.surfaceContainer,
                    ) {
                        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            IconTile(NovaIcons.Car, c.primaryContainer, c.onPrimaryContainer, size = 44.dp)
                            Column(Modifier.weight(1f)) {
                                Text(t.dropoff.name, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                                Text("${RideTime.day(t.requestedAt ?: t.createdAt)} · ${RideTime.time(t.requestedAt ?: t.createdAt)} · ${t.productName}", fontSize = 13.sp, color = c.onSurfaceVariant)
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(TripFormat.money(if (t.isActive) t.fareCents else com.nova.rider.data.trip.FareSummary.total(t), t.currency), fontSize = 16.sp, fontWeight = FontWeight.ExtraBold)
                                Text(statusText, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = statusColor)
                            }
                        }
                    }
                }
            }
            if (hasMore) {
                NovaOutlinedButton("Show more", onClick = {
                    scope.launch {
                        val last = rides?.lastOrNull() ?: return@launch
                        runCatching { NovaApi.rides(before = last.createdAt, limit = 20) }.onSuccess {
                            rides = rides.orEmpty() + it
                            hasMore = it.size == 20
                        }
                    }
                }, modifier = Modifier.fillMaxWidth())
            }
        }
    }
    cancelTarget?.let { r ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { cancelTarget = null },
            title = { Text("Cancel this ride?") },
            text = { Text("${RideTime.day(r.scheduledAt)}, ${RideTime.time(r.scheduledAt)} to ${r.dropoff.name}. You won't be charged.") },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    cancelTarget = null
                    scope.launch {
                        runCatching { NovaApi.cancelRide(r.id, "rider_cancelled_scheduled") }
                            .onSuccess { updated -> rides = rides?.map { if (it.id == updated.id) updated else it } }
                            .onFailure { loadError = tripErrorMessage(it) }
                    }
                }) { Text("Cancel ride") }
            },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { cancelTarget = null }) { Text("Keep ride") } },
        )
    }
}

/** Local day and time labels for server timestamps (ISO-8601 UTC). */
private object RideTime {
    private val zone get() = java.time.ZoneId.systemDefault()
    private fun parse(iso: String?) = iso?.let { runCatching { java.time.Instant.parse(it).atZone(zone) }.getOrNull() }
    fun day(iso: String?): String {
        val t = parse(iso) ?: return ""
        val today = java.time.LocalDate.now(zone)
        return when (t.toLocalDate()) {
            today -> "Today"
            today.plusDays(1) -> "Tomorrow"
            today.minusDays(1) -> "Yesterday"
            else -> t.format(java.time.format.DateTimeFormatter.ofPattern("EEE d MMM"))
        }
    }
    fun time(iso: String?): String =
        parse(iso)?.format(java.time.format.DateTimeFormatter.ofPattern("h:mm a")) ?: ""
}

/** Empty state (also used for the "no trips yet" edge case). */
@Composable
fun EmptyActivity(onBook: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(top = 48.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(contentAlignment = Alignment.Center) {
            ShapeBadge(NovaShape.Cookie, 168.dp, c.primaryContainer)
            ShapeBadge(NovaShape.Sunny, 72.dp, c.tertiaryContainer, Modifier.offset(x = 64.dp, y = (-56).dp))
            Icon(NovaIcons.Receipt, null, tint = c.onPrimaryContainer, modifier = Modifier.size(64.dp))
        }
        Text("No trips yet", style = MaterialTheme.typography.headlineMedium)
        Text("Your rides and receipts will show up here.\nWhere are we heading first?", style = MaterialTheme.typography.bodyLarge, color = c.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        NovaButton("Book your first ride", onClick = onBook, modifier = Modifier.padding(top = 8.dp, start = 24.dp, end = 24.dp), height = 56.dp, leadingIcon = NovaIcons.Car)
    }
}

@Composable
fun ReceiptScreen(nav: Navigator, rideId: String) {
    val c = MaterialTheme.colorScheme
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var ride by androidx.compose.runtime.remember { mutableStateOf(TripStore.ride?.takeIf { it.id == rideId }) }
    var error by androidx.compose.runtime.remember { mutableStateOf<String?>(null) }
    suspend fun load() {
        error = null
        runCatching { NovaApi.ride(rideId) }.onSuccess { ride = it }.onFailure { if (ride == null) error = tripErrorMessage(it) }
    }
    androidx.compose.runtime.LaunchedEffect(rideId) { load() }
    val r = ride
    Column(Modifier.fillMaxSize().background(c.surface).readableWidth()) {
        NovaTopBar(onBack = { nav.back() }, title = "Trip details", actions = {
            if (r != null) IconButton(onClick = { shareReceipt(context, r) }) { Icon(NovaIcons.Share, "Share receipt") }
        })
        if (r == null) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                val err = error
                if (err != null) Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(err, style = MaterialTheme.typography.bodyLarge, color = c.onSurfaceVariant)
                    NovaOutlinedButton("Try again", onClick = { scope.launch { load() } })
                } else androidx.compose.material3.LoadingIndicator()
            }
            return@Column
        }
        val whenIso = r.startedAt ?: r.requestedAt ?: r.createdAt
        val total = com.nova.rider.data.trip.FareSummary.total(r)
        val lines = com.nova.rider.data.trip.FareSummary.lines(r)
        val explanation = com.nova.rider.data.trip.FareSummary.explanation(r)
        androidx.compose.runtime.LaunchedEffect(Unit) { com.nova.rider.data.payments.Payments.refreshIfNeeded() }
        val payment = paymentLine(r)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            RideRouteThumbnail(r)
            Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.Bottom) {
                Column(Modifier.weight(1f)) {
                    Text("${RideTime.day(whenIso)} · ${RideTime.time(whenIso)} · ${r.productName}", fontSize = 14.sp, color = c.onSurfaceVariant)
                    Text(TripFormat.money(total, r.currency), style = MaterialTheme.typography.displaySmall)
                }
                Box(Modifier.padding(bottom = 8.dp).heightIn(min = 32.dp).clip(CircleShape).background(NovaPalette.Mint).padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
                    Text(if (total > 0) payment else "Not charged", fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, color = NovaPalette.OnMint)
                }
            }
            Text("${r.pickup.name} → ${r.dropoff.name}", Modifier.padding(horizontal = 4.dp), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            if (lines.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp, 20.dp, 4.dp, 4.dp)).background(c.surfaceContainer).padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    lines.forEach { line ->
                        Row {
                            Text(line.label, Modifier.weight(1f), fontSize = 15.sp, color = if (line.struck) c.onSurfaceVariant else c.onSurface)
                            Text(
                                line.amount, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                                color = if (line.struck) c.onSurfaceVariant else c.onSurface,
                                textDecoration = if (line.struck) androidx.compose.ui.text.style.TextDecoration.LineThrough else null,
                            )
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(4.dp, 4.dp, 20.dp, 20.dp)).background(c.primaryContainer).padding(horizontal = 16.dp, vertical = 14.dp)) {
                    Text("Total", Modifier.weight(1f), fontSize = 17.sp, fontWeight = FontWeight.ExtraBold, color = c.onPrimaryContainer)
                    Text(TripFormat.money(total, r.currency), fontSize = 17.sp, fontWeight = FontWeight.ExtraBold, color = c.onPrimaryContainer)
                }
            }
            if (explanation != null) {
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.tertiaryContainer).padding(horizontal = 16.dp, vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(NovaIcons.Info, null, tint = c.onTertiaryContainer)
                    Text(explanation, fontSize = 14.sp, lineHeight = 20.sp, color = c.onTertiaryContainer)
                }
            }
            r.driver?.let { d ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.surfaceContainer).padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    CookieAvatar(d.initials, c.primaryContainer, c.onPrimaryContainer, size = 40.dp)
                    Column {
                        Text(d.firstName, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        Text("${d.vehicle.label} · ${d.vehicle.plate}", fontSize = 13.sp, color = c.onSurfaceVariant)
                    }
                }
            }
        }
        Row(Modifier.navigationBarsPadding().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            ConnectedButton("Lost an item", 0, 3, onClick = { nav.go(LostItem) })
            ConnectedButton("Fare issue", 1, 3, onClick = { nav.go(SupportChat) })
            ConnectedButton("Get help", 2, 3, onClick = { nav.go(Help) }, container = c.primary, content = Color.White)
        }
    }
}

/** "cash" / "card" (server values) as the rider reads them. */
fun paymentLabel(method: String): String = when (method) { "cash" -> "Cash"; else -> "Card" }

/**
 * The receipt's payment line: "Paid with cash" or "Charged to Visa •••• 4242". The server charges
 * the newest saved card; rides don't carry the card yet, so that card is shown.
 */
fun paymentLine(r: Ride): String = when (r.paymentMethod) {
    "card" -> com.nova.rider.data.payments.Payments.chargedCard?.let { "Charged to ${com.nova.rider.data.payments.Payments.label(it)}" } ?: "Charged to your card"
    else -> "Paid with cash"
}

/** The ride's real route on a small, non-interactive map (drawn thumbnail without a Maps key). */
@Composable
private fun RideRouteThumbnail(r: Ride) {
    if (!com.nova.rider.BuildConfig.MAPS_ENABLED || r.polyline.isBlank()) { MiniRouteMap(); return }
    val points = androidx.compose.runtime.remember(r.polyline) { com.nova.rider.feature.common.decodeRoute(r.polyline) }
    val camera = com.google.maps.android.compose.rememberCameraPositionState {
        position = com.google.android.gms.maps.model.CameraPosition.fromLatLngZoom(r.pickup.point.let { com.google.android.gms.maps.model.LatLng(it.lat, it.lng) }, 12f)
    }
    androidx.compose.runtime.LaunchedEffect(r.id) { kotlinx.coroutines.delay(300); camera.fitTo(points.ifEmpty { listOf(com.google.android.gms.maps.model.LatLng(r.pickup.lat, r.pickup.lng)) }, paddingPx = 60) }
    Box(Modifier.fillMaxWidth().height(132.dp).clip(RoundedCornerShape(28.dp))) {
        com.nova.rider.feature.common.NovaMap(cameraPositionState = camera, gesturesEnabled = false) {
            com.nova.rider.feature.common.RouteLine(r.polyline)
            com.nova.rider.feature.common.PickupMarker(r.pickup.point)
            com.nova.rider.feature.common.DestinationMarker(r.dropoff.point)
        }
    }
}

/** Plain-text receipt through the system share sheet (email, files, messages). */
private fun shareReceipt(context: android.content.Context, r: Ride) {
    val total = TripFormat.money(com.nova.rider.data.trip.FareSummary.total(r), r.currency)
    val text = buildString {
        appendLine("Nova receipt · ${r.productName}")
        appendLine("${RideTime.day(r.startedAt ?: r.createdAt)} ${RideTime.time(r.startedAt ?: r.createdAt)}")
        appendLine("${r.pickup.name} → ${r.dropoff.name}")
        com.nova.rider.data.trip.FareSummary.lines(r).forEach { appendLine("${it.label}: ${it.amount}") }
        appendLine("Total: $total · ${paymentLine(r)}")
        com.nova.rider.data.trip.FareSummary.explanation(r)?.let { appendLine(it) }
    }
    val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
        .putExtra(android.content.Intent.EXTRA_SUBJECT, "Nova receipt").putExtra(android.content.Intent.EXTRA_TEXT, text)
    runCatching {
        context.startActivity(android.content.Intent.createChooser(send, "Share receipt"))
    }
}

@Composable
fun WalletScreen(nav: Navigator) {
    val c = MaterialTheme.colorScheme
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val payments = com.nova.rider.data.payments.Payments
    androidx.compose.runtime.LaunchedEffect(Unit) { payments.refresh() }
    var busy by rememberSaveable { mutableStateOf(false) }
    var message by rememberSaveable { mutableStateOf<String?>(null) }
    var removing by androidx.compose.runtime.remember { mutableStateOf<NovaApi.SavedCard?>(null) }
    val addCard = rememberAddCardSheet(onDone = { msg, _ -> message = msg; busy = false })
    TabPage("Wallet", RiderTab.Wallet, nav::tab) {
        // Hero: what the next ride is charged to.
        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(32.dp)).background(c.onSurface)) {
            ShapeBadge(NovaShape.Burst, 180.dp, NovaPalette.Volt, Modifier.align(Alignment.TopEnd).offset(x = 40.dp, y = (-40).dp))
            Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Column {
                    Text("Next ride is paid with", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = c.outlineVariant)
                    val next = payments.chargedCard?.let { payments.label(it) }
                    Text(next ?: "No card yet", style = MaterialTheme.typography.headlineMedium, color = Color.White)
                }
                if (payments.cardsEnabled) Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    ConnectedButton(
                        if (busy) "Opening…" else "Add card", 0, 1,
                        onClick = { if (!busy) { busy = true; message = null; scope.launch { addCard() } } },
                        container = NovaPalette.Volt, content = NovaPalette.OnVolt, height = 52.dp, icon = NovaIcons.Plus,
                    )
                }
            }
        }
        (message ?: payments.lastError)?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp)) }
        SectionLabel("Payment methods", Modifier.padding(horizontal = 4.dp))
        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            val cards = payments.cards
            val rows = cards.size
            @Composable
            fun shape(i: Int) = when {
                rows == 1 -> RoundedCornerShape(20.dp)
                i == 0 -> RoundedCornerShape(20.dp, 20.dp, 4.dp, 4.dp)
                i == rows - 1 -> RoundedCornerShape(4.dp, 4.dp, 20.dp, 20.dp)
                else -> RoundedCornerShape(4.dp)
            }
            cards.forEachIndexed { i, card ->
                // The server always charges the newest card, so only that one can be chosen.
                val charged = i == 0
                val on = charged
                Row(
                    Modifier.fillMaxWidth().clip(shape(i)).background(if (on) c.primaryContainer else c.surfaceContainer)
                        .then(if (charged) Modifier.selectable(on, onClick = { TripStore.paymentMethod = "card" }, role = Role.RadioButton) else Modifier)
                        .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    IconTile(NovaIcons.Card, c.surfaceContainerHighest, c.onSurface)
                    Column(Modifier.weight(1f)) {
                        Text(payments.label(card), fontSize = 16.sp, fontWeight = if (on) FontWeight.ExtraBold else FontWeight.Bold, color = if (on) c.onPrimaryContainer else c.onSurface)
                        Text(
                            listOfNotNull(
                                card.expMonth.takeIf { it > 0 }?.let { "Expires %02d/%02d".format(it, card.expYear % 100) },
                                if (charged) null else "Saved",
                            ).joinToString(" · "),
                            fontSize = 13.sp, color = if (on) c.onPrimaryContainer else c.onSurfaceVariant,
                        )
                    }
                    if (charged) RadioButton(selected = on, onClick = null)
                    IconButton(onClick = { removing = card }) { Icon(NovaIcons.Trash, "Remove ${payments.label(card)}", tint = c.onSurfaceVariant) }
                }
            }
        }
        when {
            !payments.loaded -> {}
            !payments.cardsEnabled -> Text("Card payments aren't available right now, so rides can't be booked. Try again later.", fontSize = 14.sp, color = c.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp))
            payments.cards.isEmpty() -> Text("Add a card to book rides. The fare is held when you book and charged when the trip ends.", fontSize = 14.sp, color = c.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp))
            payments.cards.size > 1 -> Text("Your newest card is the one charged. Remove it to use an older one.", fontSize = 13.sp, color = c.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp))
        }
    }
    removing?.let { card ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("Remove ${payments.label(card)}?") },
            text = { Text("You can add it again any time.") },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    removing = null
                    scope.launch {
                        if (!payments.remove(card)) message = "Couldn't remove that card. Try again."
                    }
                }) { Text("Remove") }
            },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { removing = null }) { Text("Keep") } },
        )
    }
}

/**
 * Stripe PaymentSheet in SetupIntent mode with a customer session: the card is typed into Stripe's
 * own sheet (card data never touches Nova), saved to the rider's Stripe customer, then the list is
 * re-read from the server. Returns a suspend launcher; [onDone] gets a short message (or null) and
 * whether a card was saved.
 */
@Composable
private fun rememberAddCardSheet(onDone: (message: String?, saved: Boolean) -> Unit): suspend () -> Unit {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val paymentResultCallback by androidx.compose.runtime.rememberUpdatedState<(com.stripe.android.paymentsheet.PaymentSheetResult) -> Unit>({ result ->
        when (result) {
            is com.stripe.android.paymentsheet.PaymentSheetResult.Completed -> scope.launch {
                com.nova.rider.data.payments.Payments.refresh()
                TripStore.paymentMethod = "card"
                onDone("Card saved. Your rides are charged to it.", true)
            }
            is com.stripe.android.paymentsheet.PaymentSheetResult.Canceled -> scope.launch {
                // Removing a card inside the sheet also ends as Canceled: refresh either way.
                com.nova.rider.data.payments.Payments.refresh()
                onDone(null, com.nova.rider.data.payments.Payments.cards.isNotEmpty())
            }
            is com.stripe.android.paymentsheet.PaymentSheetResult.Failed -> {
                android.util.Log.w("NovaPayments", "PaymentSheet failed", result.error)
                onDone(result.error.localizedMessage ?: "Couldn't save the card. Try again.", false)
            }
        }
    })
    val sheet = com.stripe.android.paymentsheet.PaymentSheet.Builder(paymentResultCallback).build()
    return remember@{
        val setup = runCatching { NovaApi.paymentsSetup() }
        setup.onFailure {
            android.util.Log.w("NovaPayments", "payments/setup failed", it)
            onDone(addCardErrorMessage(it), false)
            return@remember
        }
        val s = setup.getOrThrow()
        runCatching {
            com.stripe.android.PaymentConfiguration.init(context, s.publishableKey)
            val user = com.nova.rider.data.auth.AuthStore.session?.user
            @OptIn(com.stripe.android.paymentsheet.ExperimentalCustomerSessionApi::class)
            val config = com.stripe.android.paymentsheet.PaymentSheet.Configuration.Builder("Nova")
                .customer(com.stripe.android.paymentsheet.PaymentSheet.CustomerConfiguration.createWithCustomerSession(s.customerId, s.customerSessionClientSecret))
                .defaultBillingDetails(com.stripe.android.paymentsheet.PaymentSheet.BillingDetails(
                    name = listOfNotNull(user?.firstName, user?.lastName).joinToString(" ").ifBlank { null },
                    email = user?.email,
                ))
                .allowsDelayedPaymentMethods(false)
                .build()
            sheet.presentWithSetupIntent(s.setupIntentClientSecret, config)
        }.onFailure {
            android.util.Log.w("NovaPayments", "PaymentSheet could not open", it)
            onDone("Couldn't open the card form. Try again.", false)
        }
    }
}

/** Add card errors: the server's reason in plain words, with its code when it's one we don't map. */
private fun addCardErrorMessage(error: Throwable): String {
    val code = (error as? com.nova.rider.data.auth.ApiException)?.code
    return when (code) {
        "payments_unavailable" -> "Card payments aren't switched on yet. Please try again later."
        "payments_failed" -> "Our card provider didn't respond. Try again in a moment."
        null -> "No connection. Check your internet and try again."
        else -> tripErrorMessage(code).let { if (it == "Something went wrong. Try again.") "Couldn't open the card form ($code). Try again." else it }
    }
}

/**
 * Opened from booking when the rider has no card yet: Stripe's sheet opens at once. A saved card
 * returns to booking; anything else stays here with the reason and a way to try again.
 */
@Composable
fun AddCardScreen(nav: Navigator) {
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var started by rememberSaveable { mutableStateOf(false) }
    var busy by rememberSaveable { mutableStateOf(true) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    val addCard = rememberAddCardSheet(onDone = { msg, saved ->
        busy = false
        if (saved) nav.back() else error = msg ?: "No card was added. You need a card to book a ride."
    })
    androidx.compose.runtime.LaunchedEffect(Unit) { if (!started) { started = true; addCard() } }
    SubPage("Add a card", onBack = { nav.back() }) {
        if (busy) {
            Box(Modifier.fillMaxWidth().padding(vertical = 48.dp), contentAlignment = Alignment.Center) {
                androidx.compose.material3.LoadingIndicator()
            }
        } else {
            Text(
                error ?: "",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
            )
            NovaButton(
                "Try again",
                onClick = { busy = true; error = null; scope.launch { addCard() } },
                modifier = Modifier.fillMaxWidth(),
                leadingIcon = NovaIcons.Card,
            )
        }
    }
}
