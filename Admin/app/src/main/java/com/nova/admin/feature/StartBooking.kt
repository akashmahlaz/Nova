package com.nova.admin.feature

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.nova.admin.data.Api
import com.nova.admin.data.CallDraft
import com.nova.admin.data.Fmt
import com.nova.admin.data.rememberLoad
import com.nova.admin.navigation.LocalNavigator
import com.nova.admin.navigation.Pickup
import com.nova.admin.platform.PickPhoneContact
import com.nova.admin.platform.PickedContact
import com.nova.admin.platform.hasContactsPermission
import com.nova.admin.platform.loadPhoneContacts
import com.nova.admin.platform.readPickedContact
import com.nova.admin.ui.nd.BlobIcon
import com.nova.admin.ui.nd.BlobText
import com.nova.admin.ui.nd.Btn
import com.nova.admin.ui.nd.Nd
import com.nova.admin.ui.nd.NdButton
import com.nova.admin.ui.nd.NdGroup
import com.nova.admin.ui.nd.NdGroupRow
import com.nova.admin.ui.nd.NdIcon
import com.nova.admin.ui.nd.NdIcons
import com.nova.admin.ui.nd.NdLabel
import com.nova.admin.ui.nd.NdPage
import com.nova.admin.ui.nd.NdPill
import com.nova.admin.ui.nd.NdShapes
import com.nova.admin.ui.nd.T
import com.nova.admin.ui.nd.nd
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Step 1 of 3 for starting a booking:
 * Pick from phone contacts or saved Nova riders, or enter passenger/caller name, phone,
 * and optional booked-by / sender name, then continue straight to Pickup & Drop-off.
 */
@Composable
fun StartBookingScreen() {
    val nav = LocalNavigator.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var name by rememberSaveable { mutableStateOf(CallDraft.callerName) }
    var phone by rememberSaveable { mutableStateOf(CallDraft.callerPhone) }
    var bookedBy by rememberSaveable { mutableStateOf(CallDraft.bookedByName) }
    var query by rememberSaveable { mutableStateOf("") }

    var hasPerm by remember { mutableStateOf(hasContactsPermission(context)) }
    var phoneContacts by remember { mutableStateOf<List<PickedContact>>(emptyList()) }
    var loadingContacts by remember { mutableStateOf(false) }

    val riders = rememberLoad { Api.users().filter { it.role == "rider" } }

    // Warm the dispatcher's current GPS fix and nearby landmarks while they pick a passenger,
    // so the Pickup screen can auto-fill their current location immediately.
    LaunchedEffect(Unit) {
        if (com.nova.admin.platform.hasLocationPermission(context)) {
            val loc = com.nova.admin.platform.currentDeviceLocation(context)
            if (loc != null) {
                CallDraft.deviceLocation = loc
                if (CallDraft.nearbyPlaces.isEmpty()) {
                    runCatching { Api.nearbyPlaces(loc.lat, loc.lng) }
                        .onSuccess { if (it.isNotEmpty()) CallDraft.nearbyPlaces = it }
                }
            }
        }
    }

    LaunchedEffect(hasPerm) {
        if (hasPerm) {
            loadingContacts = true
            phoneContacts = loadPhoneContacts(context)
            loadingContacts = false
        }
    }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasPerm = granted
    }

    fun proceed(passengerName: String, passengerPhone: String, sender: String) {
        val cleanName = passengerName.trim()
        val cleanPhone = passengerPhone.trim()
        val cleanSender = sender.trim()
        CallDraft.startBooking(phone = cleanPhone, name = cleanName, bookedBy = cleanSender)
        if (cleanSender.isNotBlank() && !CallDraft.note.contains("Booked by", ignoreCase = true)) {
            CallDraft.note = "Booked by $cleanSender"
        }
        scope.launch {
            runCatching {
                if (cleanPhone.isNotBlank()) CallDraft.caller = Api.caller(Fmt.toE164(cleanPhone))
            }
        }
        nav.go(Pickup("pickup"))
    }

    val pickOneLauncher = rememberLauncherForActivityResult(PickPhoneContact()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val picked = withContext(Dispatchers.IO) { readPickedContact(context, uri) } ?: return@launch
            name = picked.name
            phone = Fmt.phone(picked.phone).ifBlank { picked.phone }
            proceed(picked.name, picked.phone, bookedBy)
        }
    }

    val q = query.trim().lowercase()
    val qDigits = q.filter { it.isDigit() }

    val filteredContacts = remember(phoneContacts, q, qDigits) {
        phoneContacts.filter { c ->
            if (q.isEmpty()) true
            else c.name.lowercase().contains(q) ||
                (qDigits.length >= 2 && c.phone.filter { it.isDigit() }.contains(qDigits))
        }.take(25)
    }

    val filteredRiders = remember(riders.data, q, qDigits) {
        riders.data.orEmpty().filter { u ->
            !u.phone.isNullOrBlank() && (
                q.isEmpty() ||
                    u.name.lowercase().contains(q) ||
                    (qDigits.length >= 2 && u.phone.filter { it.isDigit() }.contains(qDigits))
                )
        }.sortedByDescending { it.ridesCount }.take(15)
    }

    val canContinue = phone.count { it.isDigit() } >= 7 || name.trim().length >= 2

    NdPage(top = 44.dp, gap = 12.dp, bottomSpace = 40.dp) {
        NdBackHeader("New booking", "Choose a passenger to begin", onBack = { nav.back() })
        BookingSteps(step = 1)

        // Manual entry / selected passenger card
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Nd.card).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            NdLabel("Passenger details")
            NdInputField("Passenger name", name, { name = it.take(60) }, "Full name", NdIcons.person)
            NdInputField("Phone number", phone, { phone = it.take(20) }, "Mobile or landline", NdIcons.phone, type = KeyboardType.Phone)
            NdInputField("Booked by (optional)", bookedBy, { bookedBy = it.take(60) }, "Hotel desk, family, reception…", NdIcons.people)
            NdButton(
                "Continue to route",
                onClick = { proceed(name.ifBlank { phone }, phone, bookedBy) },
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                height = 54.dp,
                fontSize = 16,
                icon = NdIcons.chevronRight,
                enabled = canContinue,
            )
        }

        // Search across phone contacts and Nova riders
        NdInputField("Search contacts or riders", query, { query = it.take(60) }, "Name or phone number", NdIcons.search)

        // Phone contacts section
        NdLabel("Phone contacts", modifier = Modifier.padding(horizontal = 4.dp))
        if (!hasPerm) {
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Nd.indigoSoft).padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                T("Show your phone contacts here", nd(15, 900, Nd.indigoInk, 20))
                T(
                    "Allow contacts permission to search and tap any saved contact instantly, or pick a single contact without permission.",
                    nd(13, 600, Nd.indigoInk, 18),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    NdPill(
                        "Allow contacts",
                        Nd.indigo,
                        Nd.white,
                        onClick = { permLauncher.launch(Manifest.permission.READ_CONTACTS) },
                        modifier = Modifier.weight(1f),
                        height = 44.dp,
                        fontSize = 14,
                    )
                    NdPill(
                        "Pick one",
                        Nd.white,
                        Nd.indigoInk,
                        onClick = { runCatching { pickOneLauncher.launch(Unit) } },
                        height = 44.dp,
                        hPad = 16.dp,
                        fontSize = 14,
                    )
                }
            }
        } else {
            NdGroup {
                if (loadingContacts) {
                    NdGroupRow(0, 1, "Loading phone contacts…", null, minHeight = 60.dp)
                } else if (filteredContacts.isEmpty()) {
                    NdGroupRow(
                        0, 1,
                        if (q.isEmpty()) "No phone contacts with numbers found" else "No phone contacts match “$query”",
                        "Tap to pick from the system contact list",
                        minHeight = 60.dp,
                        leading = { BlobIcon(NdShapes.gem, 40.dp, Nd.chip, NdIcons.people, 20.dp, Nd.ink) },
                        onClick = { runCatching { pickOneLauncher.launch(Unit) } },
                    )
                } else {
                    filteredContacts.forEachIndexed { i, c ->
                        NdGroupRow(
                            i, filteredContacts.size, c.name, Fmt.phone(c.phone).ifBlank { c.phone },
                            minHeight = 62.dp,
                            leading = { BlobText(shapeFor(c.phone), 40.dp, Nd.coralSoft, Nd.coralInk, initialsOf(c.name)) },
                            trailing = { NdIcon(NdIcons.chevronRight, 20.dp, Nd.inkSoft) },
                            onClick = { proceed(c.name, c.phone, bookedBy) },
                        )
                    }
                }
            }
        }

        // Saved Nova riders section
        NdLabel("Saved Nova riders", modifier = Modifier.padding(horizontal = 4.dp))
        NdGroup {
            if (riders.data == null && riders.error == null) {
                NdGroupRow(0, 1, "Loading saved riders…", null, minHeight = 60.dp)
            } else if (filteredRiders.isEmpty()) {
                EmptyRow(if (q.isEmpty()) "No saved riders yet" else "No saved riders match “$query”", NdIcons.people)
            } else {
                filteredRiders.forEachIndexed { i, u ->
                    val uPhone = u.phone.orEmpty()
                    val sub = listOfNotNull(
                        Fmt.phone(uPhone).ifBlank { null },
                        if (u.ridesCount > 0) "${u.ridesCount} trip${if (u.ridesCount == 1L) "" else "s"}" else null,
                    ).joinToString(" · ")
                    NdGroupRow(
                        i, filteredRiders.size, u.name, sub,
                        minHeight = 62.dp,
                        leading = { BlobText(shapeFor(u.id), 40.dp, Nd.indigoSoft, Nd.indigoInk, initialsOf(u.name)) },
                        trailing = { NdIcon(NdIcons.chevronRight, 20.dp, Nd.inkSoft) },
                        onClick = { proceed(u.name, uPhone, bookedBy) },
                    )
                }
            }
        }
    }
}
