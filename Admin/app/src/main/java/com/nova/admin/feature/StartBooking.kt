package com.nova.admin.feature

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.nova.admin.data.Api
import com.nova.admin.data.CallDraft
import com.nova.admin.data.Fmt
import com.nova.admin.data.Passenger
import com.nova.admin.navigation.LocalNavigator
import com.nova.admin.navigation.Pickup
import com.nova.admin.platform.PickPhoneContact
import com.nova.admin.platform.PickedContact
import com.nova.admin.platform.Phone
import com.nova.admin.platform.RecentCall
import com.nova.admin.platform.hasCallLogPermission
import com.nova.admin.platform.hasContactsPermission
import com.nova.admin.platform.loadPhoneContacts
import com.nova.admin.platform.loadRecentCalls
import com.nova.admin.platform.phoneKey
import com.nova.admin.platform.readPickedContact
import com.nova.admin.ui.nd.BlobIcon
import com.nova.admin.ui.nd.BlobText
import com.nova.admin.ui.nd.Nd
import com.nova.admin.ui.nd.NdButton
import com.nova.admin.ui.nd.NdChip
import com.nova.admin.ui.nd.NdGroup
import com.nova.admin.ui.nd.NdGroupRow
import com.nova.admin.ui.nd.NdIcon
import com.nova.admin.ui.nd.NdIconData
import com.nova.admin.ui.nd.NdIcons
import com.nova.admin.ui.nd.NdLabel
import com.nova.admin.ui.nd.NdPage
import com.nova.admin.ui.nd.NdPill
import com.nova.admin.ui.nd.NdShapes
import com.nova.admin.ui.nd.T
import com.nova.admin.ui.nd.nd
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class Source(val label: String) { Calls("Calls"), Riders("Nova riders"), Contacts("Contacts") }

/**
 * Step 1 of 3: who is the trip for. Three ways to find them, one search box over all of them:
 *  - Calls: the phone's recent and missed calls (most phone bookings start here),
 *  - Nova riders: every rider account in the Nova app, plus people booked by phone before,
 *  - Contacts: the dispatcher's own phone book.
 * Any number that belongs to a Nova account is tagged wherever it appears. Someone new is typed
 * in under "New passenger".
 */
@Composable
fun StartBookingScreen() {
    val nav = LocalNavigator.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var query by rememberSaveable { mutableStateOf("") }
    var source by rememberSaveable { mutableStateOf<Source?>(null) }
    var manualOpen by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf(CallDraft.callerName) }
    var phone by rememberSaveable { mutableStateOf(CallDraft.callerPhone) }
    var email by rememberSaveable { mutableStateOf(CallDraft.passengerEmail) }
    var bookedBy by rememberSaveable { mutableStateOf(CallDraft.bookedByName) }

    var callPerm by remember { mutableStateOf(hasCallLogPermission(context)) }
    var contactPerm by remember { mutableStateOf(hasContactsPermission(context)) }
    var calls by remember { mutableStateOf<List<RecentCall>?>(null) }
    var contacts by remember { mutableStateOf<List<PickedContact>?>(null) }
    /** phoneKey -> Nova account / past passenger, for tagging call-log and contact rows. */
    var matches by remember { mutableStateOf<Map<String, Passenger>>(emptyMap()) }
    var riders by remember { mutableStateOf<List<Passenger>?>(null) }
    var ridersError by remember { mutableStateOf(false) }

    // Warm the dispatcher's GPS fix and nearby landmarks so Pickup can auto-fill straight away.
    LaunchedEffect(Unit) {
        if (com.nova.admin.platform.hasLocationPermission(context)) {
            val loc = com.nova.admin.platform.currentDeviceLocation(context)
            if (loc != null) {
                CallDraft.deviceLocation = loc
                if (CallDraft.nearbyPlaces.isEmpty()) {
                    runCatching { Api.nearbyPlaces(loc.lat, loc.lng) }.onSuccess { if (it.isNotEmpty()) CallDraft.nearbyPlaces = it }
                }
            }
        }
    }
    LaunchedEffect(callPerm) { calls = if (callPerm) loadRecentCalls(context) else emptyList() }
    LaunchedEffect(contactPerm) { contacts = if (contactPerm) loadPhoneContacts(context) else emptyList() }
    // Tag call-log and contact numbers that belong to Nova riders.
    LaunchedEffect(calls, contacts) {
        val numbers = (calls.orEmpty().map { it.number } + contacts.orEmpty().map { it.phone }).distinctBy { phoneKey(it) }
        if (numbers.isEmpty()) return@LaunchedEffect
        runCatching { Api.matchPassengers(numbers) }.onSuccess { list ->
            matches = list.associate { phoneKey(it.raw) to it.toPassenger() }
        }
    }
    // Server-side rider search, debounced while typing.
    LaunchedEffect(query) {
        if (query.isNotEmpty()) delay(250)
        runCatching { Api.passengers(query.trim()) }
            .onSuccess { riders = it; ridersError = false }
            .onFailure { ridersError = true; if (riders == null) riders = emptyList() }
    }

    val callPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { callPerm = it }
    val contactPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { contactPerm = it }

    fun proceed(
        passengerName: String,
        passengerPhone: String = "",
        sender: String = "",
        userId: String? = null,
        passengerEmail: String = "",
    ) {
        val cleanPhone = passengerPhone.trim()
        val cleanEmail = passengerEmail.trim()
        val cleanSender = sender.trim()
        CallDraft.startBooking(
            phone = cleanPhone,
            name = passengerName.trim(),
            bookedBy = cleanSender,
            userId = userId,
            email = cleanEmail,
        )
        if (cleanSender.isNotBlank()) CallDraft.note = "Booked by $cleanSender"
        if (cleanPhone.isNotBlank()) scope.launch { runCatching { CallDraft.caller = Api.caller(Fmt.toE164(cleanPhone)) } }
        nav.go(Pickup("pickup"))
    }

    /** Nova riders can be booked without a phone (in-app notification + email); phone-only guests need phone or email. */
    fun choose(p: Passenger) {
        if (p.isAccount || !p.phone.isNullOrBlank() || !p.email.isNullOrBlank()) {
            proceed(
                passengerName = p.displayName,
                passengerPhone = p.phone.orEmpty(),
                userId = p.userId,
                passengerEmail = p.email.orEmpty(),
            )
        } else {
            name = p.displayName; phone = ""; email = ""; manualOpen = true
        }
    }

    val pickOneLauncher = rememberLauncherForActivityResult(PickPhoneContact()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val picked = withContext(Dispatchers.IO) { readPickedContact(context, uri) } ?: return@launch
            val m = matches[phoneKey(picked.phone)]
            proceed(m?.displayName ?: picked.name, picked.phone, userId = m?.userId, passengerEmail = m?.email.orEmpty())
        }
    }

    // ---------- filtering ----------
    val q = query.trim().lowercase()
    val qDigits = q.filter { it.isDigit() }
    fun hit(vararg texts: String?, number: String?): Boolean =
        q.isEmpty() || texts.any { it?.lowercase()?.contains(q) == true } ||
            (qDigits.length >= 3 && number?.filter { it.isDigit() }?.contains(qDigits) == true)

    val shownCalls = remember(calls, matches, q) {
        calls.orEmpty().filter { c -> hit(c.cachedName, matches[phoneKey(c.number)]?.name, number = c.number) }
    }
    val shownContacts = remember(contacts, q) { contacts.orEmpty().filter { hit(it.name, number = it.phone) }.take(60) }
    val shownAccounts = riders.orEmpty().filter { it.isAccount }
    val shownGuests = riders.orEmpty().filter { !it.isAccount }
    val missedCount = calls.orEmpty().count { it.missed && it.unreturnedMissed > 0 && System.currentTimeMillis() - it.at < 86_400_000L }

    // Open on Calls when there is a call log to show, otherwise on Nova riders.
    val current = source ?: if (callPerm && calls.orEmpty().isNotEmpty()) Source.Calls else Source.Riders
    val typedNumber = qDigits.length >= 7 && q.all { it.isDigit() || it in "+ -()" }
    val typedEmail = q.contains('@') && q.substringAfter('@').contains('.') && !q.contains(' ')

    NdPage(top = 44.dp, gap = 12.dp, bottomSpace = 40.dp) {
        NdBackHeader("New booking", "Who is the trip for?", onBack = { nav.back() })
        BookingSteps(step = 1)

        NdInputField("Search", query, { query = it.take(60) }, "Name, phone or email", NdIcons.search, type = KeyboardType.Text)

        // A typed phone or email: book it straight away.
        if (typedNumber) {
            NdGroup {
                NdGroupRow(
                    0, 1, "Book for ${query.trim()}", "Use this number as typed",
                    minHeight = 62.dp, bg = Nd.coralSoft,
                    leading = { BlobIcon(NdShapes.gem, 40.dp, Nd.coral, NdIcons.phone, 20.dp, Nd.white) },
                    trailing = { NdIcon(NdIcons.chevronRight, 20.dp, Nd.coralInk) },
                    onClick = {
                        val m = matches[phoneKey(query)]
                        proceed(m?.displayName ?: "", query, userId = m?.userId, passengerEmail = m?.email.orEmpty())
                    },
                )
            }
        } else if (typedEmail && shownAccounts.none { it.email.equals(q, ignoreCase = true) }) {
            NdGroup {
                NdGroupRow(
                    0, 1, "Book for ${query.trim()}", "Send confirmation & tracking link by email",
                    minHeight = 62.dp, bg = Nd.indigoSoft,
                    leading = { BlobIcon(NdShapes.gem, 40.dp, Nd.indigo, NdIcons.mail, 20.dp, Nd.white) },
                    trailing = { NdIcon(NdIcons.chevronRight, 20.dp, Nd.indigoInk) },
                    onClick = { proceed(query.trim().substringBefore('@'), passengerEmail = query.trim()) },
                )
            }
        }

        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Source.entries.forEach { s ->
                val label = when (s) {
                    Source.Calls -> if (missedCount > 0) "Calls · $missedCount missed" else "Calls"
                    Source.Riders -> s.label
                    Source.Contacts -> s.label
                }
                NdChip(label, selected = current == s, onClick = { source = s })
            }
        }

        when (current) {
            Source.Calls -> CallsList(
                hasPerm = callPerm,
                loading = calls == null,
                calls = shownCalls,
                matches = matches,
                filtering = q.isNotEmpty(),
                onAllow = { callPermLauncher.launch(Manifest.permission.READ_CALL_LOG) },
                onPick = { c ->
                    val m = matches[phoneKey(c.number)]
                    proceed(
                        passengerName = m?.displayName ?: c.cachedName,
                        passengerPhone = m?.phone ?: c.number,
                        userId = m?.userId,
                        passengerEmail = m?.email.orEmpty(),
                    )
                },
                onCallBack = { c -> Phone.dial(context, c.number) },
            )
            Source.Riders -> RidersList(
                loading = riders == null,
                error = ridersError,
                accounts = shownAccounts,
                guests = shownGuests,
                filtering = q.isNotEmpty(),
                onPick = ::choose,
            )
            Source.Contacts -> ContactsList(
                hasPerm = contactPerm,
                loading = contacts == null,
                contacts = shownContacts,
                matches = matches,
                filtering = q.isNotEmpty(),
                onAllow = { contactPermLauncher.launch(Manifest.permission.READ_CONTACTS) },
                onPickOne = { runCatching { pickOneLauncher.launch(Unit) } },
                onPick = { c ->
                    val m = matches[phoneKey(c.phone)]
                    proceed(
                        passengerName = m?.displayName ?: c.name,
                        passengerPhone = m?.phone ?: c.phone,
                        userId = m?.userId,
                        passengerEmail = m?.email.orEmpty(),
                    )
                },
            )
        }

        // ---------- someone new ----------
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Nd.card),
        ) {
            Row(
                Modifier.fillMaxWidth().clickable { manualOpen = !manualOpen }.padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BlobIcon(NdShapes.gem, 40.dp, Nd.chip, NdIcons.personAdd, 20.dp, Nd.ink)
                Column(Modifier.weight(1f)) {
                    T("New passenger", nd(15, 900, Nd.ink, 20))
                    T("Not in the list? Type their name and phone or email", nd(13, 600, Nd.inkSoft, 18))
                }
                NdIcon(if (manualOpen) NdIcons.chevronDown else NdIcons.chevronRight, 20.dp, Nd.inkSoft)
            }
            if (manualOpen) {
                Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    NdInputField("Passenger name", name, { name = it.take(60) }, "Full name", NdIcons.person)
                    NdInputField("Phone number", phone, { phone = it.take(20) }, "Optional if email is given", NdIcons.phone, type = KeyboardType.Phone)
                    NdInputField("Email (optional)", email, { email = it.take(80) }, "Sends booking & live tracking link", NdIcons.mail, type = KeyboardType.Email)
                    NdInputField("Booked by (optional)", bookedBy, { bookedBy = it.take(60) }, "Hotel desk, family member…", NdIcons.people)
                    val hasPhone = phone.count { it.isDigit() } >= 7
                    val hasEmail = email.trim().contains('@') && email.trim().substringAfter('@').contains('.')
                    NdButton(
                        "Continue to route",
                        onClick = {
                            proceed(
                                passengerName = name.ifBlank { phone.ifBlank { email } },
                                passengerPhone = phone,
                                sender = bookedBy,
                                passengerEmail = email,
                            )
                        },
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        height = 54.dp,
                        fontSize = 16,
                        icon = NdIcons.chevronRight,
                        enabled = name.isNotBlank() && (hasPhone || hasEmail),
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------

@Composable
private fun CallsList(
    hasPerm: Boolean,
    loading: Boolean,
    calls: List<RecentCall>,
    matches: Map<String, Passenger>,
    filtering: Boolean,
    onAllow: () -> Unit,
    onPick: (RecentCall) -> Unit,
    onCallBack: (RecentCall) -> Unit,
) {
    if (!hasPerm) {
        PermissionCard(
            "See your recent and missed calls",
            "Riders often call this phone to book. Allow call history to book any caller in one tap and spot missed calls you haven't returned.",
            "Allow call history",
            onAllow,
        )
        return
    }
    NdGroup {
        when {
            loading -> NdGroupRow(0, 1, "Loading recent calls…", null)
            calls.isEmpty() -> EmptyRow(if (filtering) "No calls match your search" else "No calls in the last 14 days", NdIcons.phone)
            else -> calls.forEachIndexed { i, c ->
                val m = matches[phoneKey(c.number)]
                val title = m?.displayName?.takeIf { it.isNotBlank() } ?: c.cachedName.ifBlank { c.number }
                val what = when {
                    c.missed && c.unreturnedMissed > 1 -> "${c.unreturnedMissed} missed calls"
                    c.missed -> "Missed call"
                    c.type == "out" -> "Outgoing"
                    else -> "Incoming"
                }
                val sub = listOfNotNull(
                    if (title != c.number) c.number else null,
                    "$what · ${Fmt.ago(Instant.ofEpochMilli(c.at).toString())}",
                ).joinToString(" · ")
                PersonRow(
                    i, calls.size, title, sub,
                    tag = tagFor(m),
                    avatar = {
                        if (c.missed) BlobIcon(NdShapes.gem, 40.dp, Nd.redSoft, NdIcons.phone, 20.dp, Nd.red)
                        else BlobText(shapeFor(c.number), 40.dp, Nd.chip, Nd.ink, initialsOf(title))
                    },
                    trailingAction = Triple(NdIcons.phone, "Call back", { onCallBack(c) }),
                    onClick = { onPick(c) },
                )
            }
        }
    }
}

@Composable
private fun RidersList(
    loading: Boolean,
    error: Boolean,
    accounts: List<Passenger>,
    guests: List<Passenger>,
    filtering: Boolean,
    onPick: (Passenger) -> Unit,
) {
    if (error && accounts.isEmpty() && guests.isEmpty()) {
        NdGroup { EmptyRow("Couldn't load riders. Check the connection.", NdIcons.wifiOff) }
        return
    }
    NdLabel("Nova app accounts", modifier = Modifier.padding(horizontal = 4.dp))
    NdGroup {
        when {
            loading -> NdGroupRow(0, 1, "Loading riders…", null)
            accounts.isEmpty() -> EmptyRow(if (filtering) "No Nova rider matches your search" else "No Nova riders yet", NdIcons.people)
            else -> accounts.forEachIndexed { i, p ->
                PersonRow(
                    i, accounts.size, p.displayName, passengerLine(p),
                    tag = if (p.phone.isNullOrBlank()) "In-app · email" to Nd.indigoSoft else "Nova rider" to Nd.greenSoft,
                    avatar = { BlobText(shapeFor(p.userId ?: p.displayName), 40.dp, Nd.indigoSoft, Nd.indigoInk, initialsOf(p.displayName)) },
                    onClick = { onPick(p) },
                )
            }
        }
    }
    if (guests.isNotEmpty()) {
        NdLabel("Booked by phone before", modifier = Modifier.padding(horizontal = 4.dp))
        NdGroup {
            guests.forEachIndexed { i, p ->
                PersonRow(
                    i, guests.size, p.displayName, passengerLine(p),
                    avatar = { BlobText(shapeFor(p.phone ?: p.displayName), 40.dp, Nd.chip, Nd.ink, initialsOf(p.displayName)) },
                    onClick = { onPick(p) },
                )
            }
        }
    }
}

@Composable
private fun ContactsList(
    hasPerm: Boolean,
    loading: Boolean,
    contacts: List<PickedContact>,
    matches: Map<String, Passenger>,
    filtering: Boolean,
    onAllow: () -> Unit,
    onPickOne: () -> Unit,
    onPick: (PickedContact) -> Unit,
) {
    if (!hasPerm) {
        PermissionCard(
            "Search your phone contacts",
            "Allow contacts to search everyone saved on this phone, or pick one contact without giving access.",
            "Allow contacts",
            onAllow,
            secondary = "Pick one" to onPickOne,
        )
        return
    }
    NdGroup {
        when {
            loading -> NdGroupRow(0, 1, "Loading contacts…", null)
            contacts.isEmpty() -> EmptyRow(if (filtering) "No contact matches your search" else "No contacts with phone numbers", NdIcons.people)
            else -> contacts.forEachIndexed { i, c ->
                PersonRow(
                    i, contacts.size, c.name, c.phone,
                    tag = tagFor(matches[phoneKey(c.phone)]),
                    avatar = { BlobText(shapeFor(c.phone), 40.dp, Nd.coralSoft, Nd.coralInk, initialsOf(c.name)) },
                    onClick = { onPick(c) },
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------

private fun tagFor(p: Passenger?): Pair<String, Color>? = when {
    p == null -> null
    p.isAccount -> "Nova rider" to Nd.indigoSoft
    else -> "${p.tripsCount} trip${if (p.tripsCount == 1L) "" else "s"}" to Nd.chip
}

private fun passengerLine(p: Passenger): String = listOfNotNull(
    p.phone?.takeIf { it.isNotBlank() } ?: p.email,
    when (p.tripsCount) { 0L -> "No trips yet"; 1L -> "1 trip"; else -> "${p.tripsCount} trips" },
    p.usualPickup?.takeIf { it.isNotBlank() }?.let { "usually $it" },
).joinToString(" · ")

@Composable
private fun PersonRow(
    index: Int,
    count: Int,
    title: String,
    sub: String,
    avatar: @Composable () -> Unit,
    onClick: () -> Unit,
    tag: Pair<String, Color>? = null,
    trailingAction: Triple<NdIconData, String, () -> Unit>? = null,
) {
    NdGroupRow(
        index, count, title, sub,
        minHeight = 64.dp,
        leading = avatar,
        trailing = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                tag?.let { (text, bg) ->
                    T(text, nd(11, 900, Nd.ink, 14), Modifier.clip(RoundedCornerShape(8.dp)).background(bg).padding(horizontal = 8.dp, vertical = 4.dp))
                }
                trailingAction?.let { (icon, _, action) ->
                    Box(
                        Modifier.size(40.dp).clip(CircleShape).background(Nd.greenSoft).clickable(onClick = action),
                        contentAlignment = Alignment.Center,
                    ) { NdIcon(icon, 18.dp, Nd.greenInk) }
                } ?: NdIcon(NdIcons.chevronRight, 20.dp, Nd.inkSoft)
            }
        },
        onClick = onClick,
    )
}

@Composable
private fun PermissionCard(title: String, body: String, allow: String, onAllow: () -> Unit, secondary: Pair<String, () -> Unit>? = null) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Nd.indigoSoft).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        T(title, nd(15, 900, Nd.indigoInk, 20))
        T(body, nd(13, 600, Nd.indigoInk, 18))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            NdPill(allow, Nd.indigo, Nd.white, onClick = onAllow, modifier = Modifier.weight(1f), height = 44.dp, fontSize = 14)
            secondary?.let { (label, action) ->
                NdPill(label, Nd.white, Nd.indigoInk, onClick = action, height = 44.dp, hPad = 16.dp, fontSize = 14)
            }
        }
    }
}
