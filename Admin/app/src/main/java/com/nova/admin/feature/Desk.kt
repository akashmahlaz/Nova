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
    DeskPrefs.areas.let { mine -> if (mine.isEmpty()) this else filter { it.serviceAreaName.isBlank() || it.serviceAreaName in mine } }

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

/** Fire-and-forget call logging that outlives the screen. */
internal object CallLog {
    private val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main)
    fun launchLog(req: LogCallRequest) { scope.launch { runCatching { Api.logCall(req) } } }
    /** Fire-and-forget work that must outlive the screen that started it. */
    fun launch(block: suspend () -> Unit) { scope.launch { runCatching { block() } } }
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

