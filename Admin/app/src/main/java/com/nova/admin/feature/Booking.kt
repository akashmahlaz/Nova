@file:OptIn(
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package com.nova.admin.feature

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nova.admin.data.*
import com.nova.admin.navigation.*
import com.nova.admin.platform.DeskWatcher
import com.nova.admin.platform.InCall
import com.nova.admin.platform.Net
import com.nova.admin.platform.Phone
import com.nova.admin.platform.currentDeviceLocation
import com.nova.admin.platform.hasLocationPermission
import com.nova.admin.ui.AdminDriversMap
import com.nova.admin.ui.components.rememberRunner
import com.nova.admin.ui.nd.*
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.absoluteValue
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.delay

/** "On call · 0:42", ticking; "Booking" when no call is on. */
@Composable
internal fun callClock(): String {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(1000); now = System.currentTimeMillis() } }
    val start = CallDraft.callStartedAt
    return if (start <= 0) "Booking" else "On call · ${Fmt.clock((now - start) / 1000)}"
}

private fun callerTitle(): String = CallDraft.callerName.ifBlank { Fmt.phone(CallDraft.callerPhone).ifBlank { "New booking" } }

/** Hangs up from the call bar and keeps the booking going. */
@Composable
private fun rememberHangUp(): () -> Unit {
    val context = LocalContext.current
    val run = rememberRunner()
    return {
        if (InCall.end(context)) CallDraft.callStartedAt = 0L
        else run.say("Android won't let Nova Desk hang up here. Use the phone's own End button.")
    }
}

/** 3-step progress indicator shared across StartBooking, Pickup/Route, and Dispatch. */
@Composable
internal fun BookingSteps(step: Int, modifier: Modifier = Modifier) {
    val steps = listOf(1 to "Passenger", 2 to "Route & fare", 3 to "Dispatch")
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        steps.forEach { (num, label) ->
            val done = num < step
            val active = num == step
            val bg = when {
                active -> Nd.coral
                done -> Nd.greenSoft
                else -> Nd.field
            }
            val ink = when {
                active -> Nd.white
                done -> Nd.greenInk
                else -> Nd.inkSoft
            }
            Row(
                Modifier.weight(1f).height(34.dp).clip(CircleShape).background(bg).padding(horizontal = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (done) NdIcon(NdIcons.check, 13.dp, ink, 2.8f)
                else T("$num", nd(12, 1000, ink))
                T(label, nd(12, if (active) 900 else 800, ink), ellipsis = true)
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// The call bar at the top of the booking screens: who you're talking to, mute, speaker, hang up.

@Composable
fun NdCallBar(
    name: String,
    sub: String,
    live: Boolean,
    onEnd: () -> Unit,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    big: Boolean = false,
) {
    val context = LocalContext.current
    Row(
        modifier.fillMaxWidth().height(if (big) 60.dp else 56.dp).clip(CircleShape).background(Nd.dark)
            .padding(start = if (big) 18.dp else if (onBack != null) 6.dp else 16.dp, end = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) Box(
            Modifier.size(40.dp).clip(CircleShape)
                .clickable(role = Role.Button, onClickLabel = "Back", onClick = onBack)
                .semantics { contentDescription = "Back" },
            contentAlignment = Alignment.Center,
        ) { NdIcon(NdIcons.back, 20.dp, Nd.chipSoft) }
        if (big) Box(Modifier.size(10.dp)) {
            if (live) Box(Modifier.requiredSize(18.dp).align(Alignment.Center).ndPulse().clip(CircleShape).background(Nd.mint))
            Box(Modifier.fillMaxSize().clip(CircleShape).background(if (live) Nd.mint else Nd.inkMute))
        } else Box(
            Modifier.size(8.dp).then(if (live) Modifier.ndPulse(millis = 1400) else Modifier).clip(CircleShape)
                .background(if (live) Nd.green else Nd.inkMute),
        )
        Column(Modifier.weight(1f).padding(start = if (big) 6.dp else 0.dp)) {
            T(name, nd(14, 900, Nd.chipSoft), ellipsis = true)
            T(sub, nd(12, if (big) 600 else 700, Nd.chipSoft, wide = !big), Modifier.alpha(if (big) .8f else .75f), ellipsis = true)
        }
        if (live) {
            BarButton(NdIcons.micOff, if (InCall.muted) "Unmute" else "Mute", InCall.muted, big) { InCall.toggleMute(context) }
            BarButton(NdIcons.volume, if (InCall.speaker) "Speaker off" else "Speaker", InCall.speaker, big) { InCall.toggleSpeaker(context) }
            NdRoundButton(
                NdIcons.hangup, "End call", Nd.red, Nd.white, 52.dp, if (big) 44.dp else 40.dp, 999.dp, if (big) 24.dp else 20.dp,
                onClick = onEnd,
            )
        }
    }
}

@Composable
private fun BarButton(icon: NdIconData, label: String, pressed: Boolean, big: Boolean, onClick: () -> Unit) {
    val shape = if (pressed && big) RoundedCornerShape(14.dp) else CircleShape
    val bg = when {
        pressed -> Nd.white.copy(alpha = .16f)
        big -> Color.Transparent
        else -> Nd.white.copy(alpha = .12f)
    }
    Box(
        Modifier.size(40.dp).clip(shape).background(bg)
            .clickable(role = Role.Button, onClickLabel = label, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { NdIcon(icon, if (big) 20.dp else 18.dp, Nd.chipSoft) }
}

/** The canvas' sub-page header: 48 dp grey back button, 22 / 26 title, 13 / 18 line under it. */
@Composable
fun NdBackHeader(title: String, sub: String?, onBack: () -> Unit, actions: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        NdIconButton(NdIcons.back, "Back", onBack)
        Column(Modifier.weight(1f)) {
            if (title.isNotEmpty()) T(title, nd(22, 1000, Nd.ink, 26, -.4))
            if (sub != null) T(sub, nd(13, 600, Nd.inkSoft, 18), ellipsis = true)
        }
        actions()
    }
}

/** 26 dp status pill (Working, 1 saved, Waiting to send). */
@Composable
internal fun NdTag(text: String, bg: Color, ink: Color, icon: NdIconData? = null) {
    Row(
        Modifier.height(26.dp).clip(CircleShape).background(bg).padding(horizontal = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) NdIcon(icon, 14.dp, ink)
        T(text, nd(12, 900, ink), ellipsis = true)
    }
}

/** h2 of the info screens: 16 / 22 / 1000. */
@Composable
private fun NdH2(text: String) = T(text, nd(16, 1000, Nd.ink, 22), Modifier.padding(start = 4.dp, end = 4.dp, top = 2.dp))

/** h2 of the call sheet and dispatch: 13 / 900, 0.6 tracking. */
@Composable
private fun SheetLabel(text: String, modifier: Modifier = Modifier) =
    T(text.uppercase(), nd(13, 900, Nd.inkSoft, tracking = .6), modifier.padding(horizontal = 4.dp))

/** The canvas' bottom bar buttons: 56 dp, 16 / 900, icon 20. */
@Composable
private fun RowScope.BarAction(text: String, icon: NdIconData, kind: Btn, weight: Float, enabled: Boolean = true, busy: Boolean = false, onClick: () -> Unit) =
    NdButton(text, onClick, Modifier.weight(weight), kind = kind, height = 56.dp, fontSize = 16, icon = icon, enabled = enabled, busy = busy)

// ---------------------------------------------------------------------------------------------
// 14 Find the pickup (and the drop-off)

@Composable
fun PickupScreen(key: Pickup) {
    val nav = LocalNavigator.current
    val context = LocalContext.current
    val run = rememberRunner()
    val isPickup = key.field == "pickup"
    val seed = if (isPickup) CallDraft.seedPickup else CallDraft.seedDropoff
    var query by rememberSaveable(key.field) { mutableStateOf(seed.ifBlank { (if (isPickup) CallDraft.pickup else CallDraft.dropoff)?.name ?: "" }) }
    var results by remember { mutableStateOf<List<PlaceSuggestion>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    var hasLocPerm by remember { mutableStateOf(hasLocationPermission(context)) }
    var locating by remember { mutableStateOf(false) }
    var currentPlace by remember { mutableStateOf<PlaceDetails?>(null) }
    var autoFilledName by remember(key.field) { mutableStateOf<String?>(null) }
    var nearby by remember { mutableStateOf(CallDraft.nearbyPlaces) }
    var askedPermOnce by rememberSaveable { mutableStateOf(false) }

    val focus = remember { FocusRequester() }
    val locPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        hasLocPerm = granted[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            granted[Manifest.permission.ACCESS_COARSE_LOCATION] == true
    }

    // Request location permission automatically once on entry so pickup auto-fills and nearby places load.
    LaunchedEffect(Unit) {
        if (!hasLocPerm && !askedPermOnce) {
            askedPermOnce = true
            runCatching {
                locPermLauncher.launch(
                    arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
                )
            }
        }
    }

    // Resolve current GPS position -> auto-fill pickup (if empty) + load nearest landmarks.
    LaunchedEffect(hasLocPerm, key.field) {
        if (!hasLocPerm) return@LaunchedEffect
        locating = true
        val loc = currentDeviceLocation(context) ?: CallDraft.deviceLocation
        if (loc != null) {
            CallDraft.deviceLocation = loc
            if (isPickup) {
                runCatching { Api.reverseGeocode(loc.lat, loc.lng) }.onSuccess { place ->
                    currentPlace = place
                    if (CallDraft.pickup == null && CallDraft.seedPickup.isBlank() && query.isBlank()) {
                        CallDraft.pickup = place
                        query = place.name
                        autoFilledName = place.name
                    }
                }
            }
            if (nearby.isEmpty()) {
                runCatching { Api.nearbyPlaces(loc.lat, loc.lng) }.onSuccess { list ->
                    nearby = list
                    CallDraft.nearbyPlaces = list
                }
            }
        }
        locating = false
    }

    // Focus the search field when picking drop-off or when pickup isn't auto-filled.
    LaunchedEffect(key.field) {
        if (!isPickup || seed.isNotBlank()) runCatching { focus.requestFocus() }
    }

    LaunchedEffect(query, CallDraft.deviceLocation) {
        val trimmed = query.trim()
        if (trimmed.length < 2 || (autoFilledName != null && trimmed == autoFilledName)) {
            results = emptyList()
            return@LaunchedEffect
        }
        delay(280)
        searching = true
        try {
            val near = if (isPickup) {
                CallDraft.deviceLocation ?: CallDraft.pickup?.let { LatLng(it.lat, it.lng) }
            } else {
                CallDraft.pickup?.let { LatLng(it.lat, it.lng) } ?: CallDraft.deviceLocation
            }
            results = Api.searchPlaces(trimmed, CallDraft.placesSession, near)
            error = null
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            error = e.friendly()
        }
        searching = false
    }

    fun selectPlace(place: PlaceDetails) {
        if (isPickup) {
            CallDraft.pickup = place
            CallDraft.seedPickup = ""
        } else {
            CallDraft.dropoff = place
            CallDraft.seedDropoff = ""
        }
        CallDraft.quote = null
        if (isPickup && CallDraft.dropoff == null) nav.replaceTop(Pickup("dropoff")) else nav.backToOrReplace(CallSheet)
    }

    fun choose(s: PlaceSuggestion) = run.run {
        val place = Api.placeDetails(s.placeId, CallDraft.placesSession)
        CallDraft.newPlacesSession()
        selectPlace(place)
    }

    val voice = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let {
            autoFilledName = null
            query = it.take(80)
        }
    }
    val phone = CallDraft.callerPhone
    val usual = CallDraft.caller?.recentTrips.orEmpty().flatMap { listOf(it.pickupName, it.dropoffName) }.filter { it.isNotBlank() }.distinct().take(4)
    val chosen = if (isPickup) CallDraft.pickup else CallDraft.dropoff
    val hangUp = rememberHangUp()

    PickupContent(
        name = callerTitle(), clock = callClock(), live = CallDraft.callStartedAt > 0,
        isPickup = isPickup, first = Fmt.firstName(CallDraft.callerName.ifBlank { "them" }),
        query = query,
        onQuery = {
            autoFilledName = null
            query = it.take(80)
        },
        searching = searching, error = error, results = results, usual = usual,
        sayBack = results.firstOrNull()?.let { sayBack(it.primaryText, it.secondaryText) } ?: chosen?.let { sayBack(it.name, it.address) },
        canText = phone.isNotBlank() && !Fmt.isLandline(phone),
        focus = focus,
        onBack = { nav.back() },
        onEnd = hangUp,
        onChoose = ::choose,
        onVoice = {
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_PROMPT, if (isPickup) "Say the pickup" else "Say the drop-off")
            try { voice.launch(intent) } catch (_: ActivityNotFoundException) { run.say("This phone has no voice typing") }
        },
        onTextLink = {
            Phone.text(context, phone, "Hi, it's Nova Taxis. To show us where you are, open Google Maps, tap the blue dot, then Share, and send it to this number.")
        },
        onUsual = { autoFilledName = null; query = it },
        currentPlace = currentPlace ?: if (isPickup) CallDraft.pickup else null,
        locating = locating,
        needsLocationPerm = !hasLocPerm,
        nearby = nearby,
        onPickPlace = ::selectPlace,
        onUseCurrentLocation = {
            val p = currentPlace
            if (p != null) {
                selectPlace(p)
            } else if (!hasLocPerm) {
                runCatching {
                    locPermLauncher.launch(
                        arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
                    )
                }
            } else {
                run.run {
                    val loc = currentDeviceLocation(context) ?: error("Couldn't get GPS location yet. Try again.")
                    CallDraft.deviceLocation = loc
                    val place = Api.reverseGeocode(loc.lat, loc.lng)
                    currentPlace = place
                    selectPlace(place)
                }
            }
        },
        onEnableLocation = {
            runCatching {
                locPermLauncher.launch(
                    arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
                )
            }
        },
    )
}

private fun sayBack(name: String, detail: String): String =
    "“$name${detail.takeIf { it.isNotBlank() && it != name }?.let { ", $it" } ?: ""}. Is that right?”"

@Composable
fun PickupContent(
    name: String,
    clock: String,
    live: Boolean,
    isPickup: Boolean,
    first: String,
    query: String,
    onQuery: (String) -> Unit,
    searching: Boolean,
    error: String?,
    results: List<PlaceSuggestion>,
    usual: List<String>,
    sayBack: String?,
    canText: Boolean,
    focus: FocusRequester? = null,
    onBack: () -> Unit = {},
    onEnd: () -> Unit = {},
    onChoose: (PlaceSuggestion) -> Unit = {},
    onVoice: () -> Unit = {},
    onTextLink: () -> Unit = {},
    onUsual: (String) -> Unit = {},
    currentPlace: PlaceDetails? = null,
    locating: Boolean = false,
    needsLocationPerm: Boolean = false,
    nearby: List<PlaceDetails> = emptyList(),
    onPickPlace: (PlaceDetails) -> Unit = {},
    onUseCurrentLocation: () -> Unit = {},
    onEnableLocation: () -> Unit = {},
) {
    NdPage(top = 44.dp, gap = 12.dp, bottomSpace = 24.dp) {
        if (live) NdCallBar(name, clock, live, onEnd, onBack = onBack)
        else {
            NdBackHeader(if (isPickup) "Pickup location" else "Drop-off location", name, onBack)
            BookingSteps(step = 2)
        }
        T(if (isPickup) "Where are you picking up $first?" else "Where is $first going?", nd(24, 1000, Nd.ink, 29, -.4), Modifier.padding(top = 2.dp))
        val field = RoundedCornerShape(18.dp)
        Row(
            Modifier.fillMaxWidth().height(60.dp).clip(field).background(Nd.field).border(2.dp, Nd.coral, field).padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            NdIcon(NdIcons.search, 20.dp, Nd.inkSoft)
            Column(Modifier.weight(1f)) {
                T(if (isPickup) "Pickup" else "Drop-off", nd(11, 800, Nd.coral, 14))
                val style = nd(16, 700, Nd.ink, 22)
                BasicTextField(
                    query, onQuery,
                    Modifier.fillMaxWidth().then(if (focus != null) Modifier.focusRequester(focus) else Modifier),
                    singleLine = true,
                    textStyle = style,
                    cursorBrush = SolidColor(Nd.coral),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    decorationBox = { inner ->
                        Box {
                            if (query.isEmpty()) T("Street, village, landmark or town", style.copy(color = Nd.inkMute), ellipsis = true)
                            inner()
                        }
                    },
                )
            }
            if (query.isNotEmpty() && !searching) {
                Box(
                    Modifier.size(32.dp).clip(CircleShape).background(Nd.chip)
                        .clickable(role = Role.Button, onClickLabel = "Clear", onClick = { onQuery("") })
                        .semantics { contentDescription = "Clear search" },
                    contentAlignment = Alignment.Center,
                ) { NdIcon(NdIcons.close, 15.dp, Nd.inkSoft) }
            }
            Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                if (searching || locating) LoadingIndicator(Modifier.requiredSize(26.dp), color = Nd.coral)
                else Box(
                    Modifier.requiredSize(38.dp).clip(CircleShape)
                        .clickable(role = Role.Button, onClickLabel = "Say the place", onClick = onVoice)
                        .semantics { contentDescription = "Say the place" },
                    contentAlignment = Alignment.Center,
                ) { NdIcon(NdIcons.mic, 20.dp, Nd.inkSoft) }
            }
        }
        if (error != null) T(error, nd(13, 700, Nd.red, 17), Modifier.padding(horizontal = 4.dp))

        // Auto-filled current location shortcut for Pickup (or prompt to enable GPS).
        if (isPickup && currentPlace != null && results.isEmpty()) {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Nd.greenSoft)
                    .clickable(role = Role.Button, onClick = onUseCurrentLocation)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BlobIcon(NdShapes.gem, 40.dp, Nd.green, NdIcons.pin, 20.dp, Nd.white)
                Column(Modifier.weight(1f)) {
                    T("Current location · auto-filled", nd(11, 900, Nd.greenInk, 14))
                    T(currentPlace.name, nd(15, 900, Nd.ink, 19), ellipsis = true)
                    if (currentPlace.address.isNotBlank() && currentPlace.address != currentPlace.name) {
                        T(currentPlace.address, nd(12, 600, Nd.inkSoft, 16), ellipsis = true)
                    }
                }
                NdTag("Use", Nd.green, Nd.white, NdIcons.chevronRight)
            }
        } else if (needsLocationPerm && results.isEmpty()) {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Nd.indigoSoft)
                    .clickable(role = Role.Button, onClick = onEnableLocation)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                NdIcon(NdIcons.pin, 20.dp, Nd.indigoInk)
                Column(Modifier.weight(1f)) {
                    T("Turn on location", nd(14, 900, Nd.indigoInk, 18))
                    T("Auto-fill pickup and suggest the closest places first", nd(12, 600, Nd.indigoInk, 16))
                }
                NdTag("Allow", Nd.indigo, Nd.white)
            }
        }

        if (results.isNotEmpty()) NdGroup {
            val shown = results.take(6)
            shown.forEachIndexed { i, s ->
                val top = i == 0
                NdGroupRow(
                    i, shown.size, s.primaryText,
                    listOfNotNull(s.secondaryText.ifBlank { null }, s.distanceMeters?.let { Fmt.km(it) + " away" }).joinToString(" · ").ifBlank { null },
                    minHeight = 64.dp,
                    leading = {
                        val icon = if (Regex("(?i)universit|hospital|school|station|airport|mall|centre|center|college").containsMatchIn(s.primaryText)) NdIcons.building else NdIcons.pin
                        BlobIcon(NdShapes.gem, 40.dp, if (top) Nd.coralSoft else Nd.chip, icon, 20.dp, if (top) Nd.coralInk else Nd.ink)
                    },
                    trailing = if (top) ({ NdIcon(NdIcons.chevronRight, 20.dp, Nd.inkSoft) }) else null,
                    onClick = { onChoose(s) },
                )
            }
        } else if (nearby.isNotEmpty()) {
            NdLabel("Nearest to you", modifier = Modifier.padding(horizontal = 4.dp))
            NdGroup {
                val shown = nearby.take(5)
                shown.forEachIndexed { i, p ->
                    NdGroupRow(
                        i, shown.size, p.name,
                        p.address.takeIf { it.isNotBlank() && it != p.name },
                        minHeight = 60.dp,
                        leading = { BlobIcon(NdShapes.gem, 38.dp, Nd.chip, NdIcons.pin, 18.dp, Nd.ink) },
                        trailing = { NdIcon(NdIcons.chevronRight, 18.dp, Nd.inkSoft) },
                        onClick = { onPickPlace(p) },
                    )
                }
            }
        } else if (query.trim().length >= 2 && !searching && error == null && (currentPlace == null || query.trim() != currentPlace.name)) {
            T("No places match yet. Try adding the town or district name.", nd(13, 600, Nd.inkSoft, 17), Modifier.padding(horizontal = 4.dp))
        }

        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PickTile(
                Modifier.weight(1f).fillMaxHeight(), Nd.indigoSoft, Nd.indigoInk, NdIcons.link, "Text them a\nlocation link",
                if (canText) "They reply with a pin from their maps app" else "Not on a landline", Nd.indigoInk, canText, onTextLink,
            )
            var open by remember { mutableStateOf(false) }
            Box(Modifier.weight(1f).fillMaxHeight()) {
                PickTile(
                    Modifier.fillMaxSize(), Nd.card, Nd.ink, NdIcons.star, "Their usual\nplaces",
                    usual.joinToString(" · ").ifBlank { "None yet" }, Nd.inkSoft, usual.isNotEmpty(),
                ) { open = true }
                DropdownMenu(open, { open = false }) {
                    usual.forEach { u -> DropdownMenuItem(text = { Text(u) }, onClick = { open = false; onUsual(u) }) }
                }
            }
        }
        if (sayBack != null) Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Nd.coralSoft).padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            NdIcon(NdIcons.headset, 22.dp, Nd.coral)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                NdLabel("Say it back", Nd.coral)
                T(sayBack, nd(16, 800, Nd.coralInk, 21))
            }
        }
    }
}

@Composable
private fun PickTile(
    modifier: Modifier,
    bg: Color,
    ink: Color,
    icon: NdIconData,
    title: String,
    sub: String,
    subInk: Color,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Column(
        modifier.clip(RoundedCornerShape(24.dp)).background(bg)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .alpha(if (enabled) 1f else .6f).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        NdIcon(icon, 22.dp, ink)
        T(title, nd(14, 900, ink, 18))
        T(sub, nd(12, 600, subInk, 15), maxLines = 2)
    }
}

// ---------------------------------------------------------------------------------------------
// 15 Call to trip

/** What the call sheet shows. */
data class SheetView(
    val name: String,
    val first: String,
    val clock: String,
    val live: Boolean,
    val pickup: PlaceDetails?,
    val dropoff: PlaceDetails?,
    val pickupFromHistory: Boolean,
    val quote: RideQuote?,
    val productId: String?,
    val heldSeconds: Long?,
    val cash: Boolean,
    val wheelchair: Boolean,
    val later: String?,
    val note: String,
    val askCaller: Boolean = false,
    val callerName: String = "",
    val callerPhone: String = "",
    val primary: String = "Find a driver",
    val ready: Boolean = true,
    val busy: Boolean = false,
)

/** What the call sheet's buttons do. */
class SheetActions(
    val onBack: () -> Unit = {},
    val onEnd: () -> Unit = {},
    val onPickup: () -> Unit = {},
    val onDropoff: () -> Unit = {},
    val onSwap: () -> Unit = {},
    val onAddStop: () -> Unit = {},
    val onQuick: (String) -> Unit = {},
    val onProduct: (String) -> Unit = {},
    val onWheelchair: () -> Unit = {},
    val onLater: () -> Unit = {},
    val onNote: (String) -> Unit = {},
    val onCallerName: (String) -> Unit = {},
    val onCallerPhone: (String) -> Unit = {},
    val onPrimary: () -> Unit = {},
    val onDropped: () -> Unit = {},
    val onCallThem: () -> Unit = {},
    val onStartOver: () -> Unit = {},
)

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
    val ready = d.pickup != null && d.dropoff != null && d.option != null && d.hasContact
    val fromHistory = d.pickup?.let { p -> d.caller?.recentTrips.orEmpty().any { it.pickupName == p.name || it.dropoffName == p.name } } ?: false
    val hangUp = rememberHangUp()
    CallSheetContent(
        SheetView(
            name = callerTitle(), first = Fmt.firstName(d.callerName), clock = callClock(), live = d.callStartedAt > 0,
            pickup = d.pickup, dropoff = d.dropoff, pickupFromHistory = fromHistory,
            quote = d.quote, productId = d.productId, heldSeconds = d.quote?.let { d.quoteSecondsLeft(now) },
            cash = DeskPrefs.takeCash, wheelchair = d.wheelchair,
            later = d.scheduledAt?.let { Fmt.dayTime(it.toInstant().toString()) }, note = d.note,
            askCaller = !d.hasContact || d.callerName.isBlank(),
            callerName = d.callerName, callerPhone = d.callerPhone,
            primary = if (!Net.online) "Save booking" else if (d.scheduledAt != null) "Book for later" else "Find a driver",
            ready = ready, busy = run.busy,
        ),
        SheetActions(
            onBack = { nav.back() },
            onEnd = hangUp,
            onPickup = { nav.go(Pickup("pickup")) },
            onDropoff = { nav.go(Pickup("dropoff")) },
            onSwap = { val p = d.pickup; d.pickup = d.dropoff; d.dropoff = p; d.quote = null },
            onAddStop = { if (!d.note.startsWith("Stop on the way")) d.note = ("Stop on the way: " + d.note).take(200) },
            onQuick = { place -> d.seedDropoff = place; nav.go(Pickup("dropoff")) },
            onProduct = { d.productId = it },
            onWheelchair = { d.wheelchair = !d.wheelchair },
            onLater = { if (d.scheduledAt != null) d.scheduledAt = null else pickingDate = true },
            onNote = { d.note = it.take(200) },
            onCallerName = { d.callerName = it.take(60) },
            onCallerPhone = { d.callerPhone = it.take(20) },
            onPrimary = {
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
            },
            onDropped = { d.dropped = true; d.droppedAt = System.currentTimeMillis(); nav.replaceTop(CallDropped) },
            onCallThem = { Phone.dial(context, d.callerPhone) },
            onStartOver = { d.reset(); nav.reset(Desk) },
        ),
    )
    if (pickingDate) {
        val state = rememberDatePickerState(initialSelectedDateMillis = System.currentTimeMillis())
        DatePickerDialog(
            onDismissRequest = { pickingDate = false },
            confirmButton = {
                TextButton(onClick = {
                    pickingDate = false
                    val millis = state.selectedDateMillis ?: return@TextButton
                    val day = Instant.ofEpochMilli(millis).atZone(ZoneId.of("UTC")).toLocalDate()
                    d.scheduledAt = day.atTime(java.time.LocalTime.now().plusHours(1).withMinute(0)).atZone(ZoneId.systemDefault())
                    pickingTime = true
                }) { Text("Next") }
            },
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
fun CallSheetContent(v: SheetView, a: SheetActions) {
    val q = v.quote
    val option = q?.options?.firstOrNull { it.productId == v.productId }
    Box(Modifier.fillMaxSize().background(Nd.bg)) {
        if (LocalNdPreview.current) NdStatusBar()
        Column(
            Modifier.fillMaxSize().ndTop(8.dp).verticalScroll(rememberScrollState()).align(Alignment.TopCenter).widthIn(max = 560.dp)
                .padding(start = 16.dp, end = 16.dp, bottom = 120.dp),
        ) {
            if (v.live) NdCallBar(v.name, v.clock, v.live, a.onEnd, big = true)
            else {
                NdBackHeader("Trip details", v.name, a.onBack)
                VSpace(8.dp)
                BookingSteps(step = 2)
            }
            VSpace(14.dp)
            Row(Modifier.fillMaxWidth().heightIn(min = 32.dp).padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                T(if (v.first.isNotBlank()) "Trip for ${v.first}" else "New trip", nd(22, 1000, Nd.ink, 28, -.3), Modifier.weight(1f), ellipsis = true)
                if (v.heldSeconds != null) {
                    val low = v.heldSeconds < 60
                    val ink = if (low) Nd.amber else Nd.greenInk
                    Row(
                        Modifier.height(30.dp).clip(CircleShape).background(if (low) Nd.amberSoft else Nd.greenSoft).padding(horizontal = 10.dp)
                            .semantics { contentDescription = "Price held for ${Fmt.clock(v.heldSeconds)} more" },
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        NdIcon(NdIcons.clock, 14.dp, ink)
                        T("Held ${Fmt.clock(v.heldSeconds)}", nd(12, 800, ink))
                    }
                }
            }
            if (v.askCaller) {
                VSpace(12.dp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SheetInput(v.callerName, a.onCallerName, "Caller's name", Modifier.weight(1f))
                    SheetInput(v.callerPhone, a.onCallerPhone, "Phone number", Modifier.weight(1f), KeyboardType.Phone)
                }
            }
            VSpace(14.dp)
            RouteCard(v, a)
            VSpace(14.dp)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SheetChip("Add stop", NdIcons.plus, a.onAddStop)
                SheetChip("Airport", null) { a.onQuick("Airport") }
                SheetChip("Bus stand", null) { a.onQuick("Bus stand") }
                SheetChip("Railway station", null) { a.onQuick("Railway station") }
            }
            VSpace(18.dp)
            if (q != null) {
                SheetLabel(
                    "Vehicle class · ${Fmt.km(q.distanceMeters)} · ~${Fmt.mins(q.durationSeconds)}" +
                        if (q.surgeMultiplier > 1.0) " · busy ×${"%.1f".format(q.surgeMultiplier)}" else "",
                )
                VSpace(8.dp)
                RideOptions(q, v.productId, a.onProduct)
            } else {
                SheetLabel("Vehicle class")
                VSpace(8.dp)
                Row(
                    Modifier.fillMaxWidth().height(76.dp).clip(RoundedCornerShape(22.dp)).background(Nd.field).padding(horizontal = 18.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (v.pickup != null && v.dropoff != null) {
                        LoadingIndicator(Modifier.size(30.dp), color = Nd.coral)
                        T("Calculating fare…", nd(15, 800, Nd.ink))
                    } else T("Select pickup and drop-off to view fares", nd(14, 700, Nd.inkSoft, 18))
                }
            }
            VSpace(14.dp)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SheetToggle(if (v.cash) "Cash" else "No cash", NdIcons.cash, if (v.cash) Nd.greenSoft else Nd.field, if (v.cash) Nd.greenInk else Nd.inkSoft, null, weight = 900)
                SheetToggle("Wheelchair", NdIcons.wheelchair, if (v.wheelchair) Nd.coralSoft else Nd.field, if (v.wheelchair) Nd.coralInk else Nd.ink, a.onWheelchair)
                SheetToggle(
                    v.later ?: "Later", NdIcons.calendar,
                    if (v.later != null) Nd.coralSoft else Nd.field, if (v.later != null) Nd.coralInk else Nd.ink, a.onLater,
                    Modifier.weight(1f), hPad = 12.dp, center = true,
                )
            }
            VSpace(16.dp)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SheetLabel("Note for driver")
                val shape = RoundedCornerShape(16.dp)
                val style = nd(15, 600, Nd.ink)
                BasicTextField(
                    v.note, a.onNote,
                    Modifier.fillMaxWidth().height(52.dp).clip(shape).background(Nd.card).border(1.5.dp, Nd.line, shape),
                    singleLine = true,
                    textStyle = style,
                    cursorBrush = SolidColor(Nd.coral),
                    decorationBox = { inner ->
                        Box(Modifier.fillMaxSize().padding(horizontal = 14.dp), contentAlignment = Alignment.CenterStart) {
                            if (v.note.isEmpty()) T("Gate code, landmark, luggage, special instructions…", style.copy(color = Nd.inkMute), ellipsis = true)
                            inner()
                        }
                    },
                )
            }
            if (option != null) {
                VSpace(18.dp)
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Nd.card).border(1.dp, Nd.line, RoundedCornerShape(20.dp))
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        T("${option.name} · ${option.seats} seats", nd(15, 900, Nd.ink), ellipsis = true)
                        T(if (v.cash) "Cash collected by driver" else "Pay the driver", nd(12, 600, Nd.inkSoft), ellipsis = true)
                    }
                    T(Fmt.money(option.fareCents, q.currency), nd(26, 1000, Nd.ink, tracking = -.4))
                }
            }
        }
        var menu by remember { mutableStateOf(false) }
        Row(
            Modifier.align(Alignment.BottomCenter).widthIn(max = 560.dp).fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, bottom = ndBottomInset() + 4.dp).height(62.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            SplitMain(v.primary, NdIcons.car, Nd.coral, Nd.white, v.ready, v.busy, Modifier.weight(1f), a.onPrimary)
            Box {
                SplitMore("More ways to book", Nd.coral, Nd.white, 60.dp) { menu = true }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem(text = { Text(if (v.later != null) "Send now instead" else "Book for later") }, onClick = { menu = false; a.onLater() })
                    DropdownMenuItem(text = { Text("Call dropped") }, onClick = { menu = false; a.onDropped() })
                    DropdownMenuItem(text = { Text("Call them") }, onClick = { menu = false; a.onCallThem() })
                    DropdownMenuItem(text = { Text("Start over") }, onClick = { menu = false; a.onStartOver() })
                }
            }
        }
    }
}

@Composable
private fun SheetInput(value: String, onValue: (String) -> Unit, label: String, modifier: Modifier, type: KeyboardType = KeyboardType.Text) {
    val shape = RoundedCornerShape(16.dp)
    val style = nd(15, 700, Nd.ink)
    BasicTextField(
        value, onValue,
        modifier.height(52.dp).clip(shape).background(Nd.field),
        singleLine = true,
        textStyle = style,
        cursorBrush = SolidColor(Nd.coral),
        keyboardOptions = KeyboardOptions(keyboardType = type),
        decorationBox = { inner ->
            Box(Modifier.fillMaxSize().padding(horizontal = 14.dp), contentAlignment = Alignment.CenterStart) {
                if (value.isEmpty()) T(label, style.copy(color = Nd.inkMute), ellipsis = true)
                inner()
            }
        },
    )
}

@Composable
private fun RouteCard(v: SheetView, a: SheetActions) {
    val shape = RoundedCornerShape(24.dp)
    Row(
        Modifier.fillMaxWidth().height(IntrinsicSize.Min).clip(shape).background(Nd.card).border(1.dp, Nd.line, shape)
            .padding(start = 16.dp, top = 8.dp, end = 8.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.width(20.dp).fillMaxHeight().padding(vertical = 26.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(14.dp).drawBehind {
                drawCircle(Nd.indigoSoft, radius = size.width / 2 + 4.dp.toPx())
                drawCircle(Nd.indigo)
            })
            Box(Modifier.weight(1f).padding(vertical = 6.dp).width(2.dp).drawBehind {
                drawLine(
                    Nd.inkMute, Offset(size.width / 2, 0f), Offset(size.width / 2, size.height), 2.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 6.dp.toPx())),
                )
            })
            NdIcon(NdIcons.flag, 20.dp, Nd.coral, 2.4f)
        }
        Column(Modifier.weight(1f)) {
            RouteStop("Pickup", v.pickup, v.pickupFromHistory, a.onPickup)
            Box(Modifier.fillMaxWidth().height(1.dp).background(Nd.line))
            RouteStop("Drop-off", v.dropoff, false, a.onDropoff)
        }
        Box(
            Modifier.align(Alignment.CenterVertically).size(44.dp).clip(RoundedCornerShape(14.dp)).background(Nd.field)
                .clickable(enabled = v.pickup != null || v.dropoff != null, role = Role.Button, onClickLabel = "Swap pickup and drop-off", onClick = a.onSwap)
                .semantics { contentDescription = "Swap pickup and drop-off" },
            contentAlignment = Alignment.Center,
        ) { NdIcon(NdIcons.swap, 20.dp, Nd.ink) }
    }
}

@Composable
private fun RouteStop(label: String, place: PlaceDetails?, fromHistory: Boolean, onClick: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().height(64.dp).clickable(role = Role.Button, onClickLabel = "Change ${label.lowercase()}", onClick = onClick),
        verticalArrangement = Arrangement.Center,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            T(label.uppercase(), nd(11, 800, Nd.inkSoft))
            if (fromHistory) Box(
                Modifier.height(18.dp).clip(RoundedCornerShape(6.dp)).background(Nd.indigoSoft).padding(horizontal = 6.dp),
                contentAlignment = Alignment.Center,
            ) { T("Usual", nd(10, 800, Nd.indigoInk)) }
        }
        if (place != null) {
            T(place.name, nd(16, 900, Nd.ink), ellipsis = true)
            if (place.address.isNotBlank() && place.address != place.name) T(place.address, nd(12, 500, Nd.inkSoft), ellipsis = true)
        } else T("Tap to set ${label.lowercase()}", nd(15, 800, Nd.inkMute))
    }
}

@Composable
private fun SheetChip(text: String, icon: NdIconData?, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier.height(38.dp).clip(shape).background(Nd.card).border(1.dp, Nd.line, shape).clickable(role = Role.Button, onClick = onClick)
            .padding(start = if (icon != null) 10.dp else 14.dp, end = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) NdIcon(icon, 16.dp, Nd.ink)
        T(text, nd(13, 800, Nd.ink))
    }
}

@Composable
private fun RideOptions(q: RideQuote, selected: String?, onPick: (String) -> Unit) {
    val n = q.options.size
    val scroll = n > 3
    Row(
        Modifier.fillMaxWidth().height(84.dp).then(if (scroll) Modifier.horizontalScroll(rememberScrollState()) else Modifier),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        q.options.forEach { o ->
            val on = o.productId == selected
            val shape = RoundedCornerShape(20.dp)
            val label = o.name + if (o.seats > 4) " · ${o.seats}" else ""
            val size = if (scroll) Modifier.width(124.dp) else Modifier.weight(1f)
            Column(
                size.fillMaxHeight().clip(shape)
                    .background(if (on) Nd.coral else Nd.card)
                    .border(if (on) 2.dp else 1.dp, if (on) Nd.coral else Nd.line, shape)
                    .clickable(role = Role.RadioButton, onClick = { onPick(o.productId) })
                    .padding(horizontal = 10.dp)
                    .semantics { contentDescription = "$label, ${Fmt.money(o.fareCents, q.currency)}" + if (on) ", chosen" else "" },
                verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (on) NdIcon(NdIcons.check, 14.dp, Nd.white, 3f)
                    T(label, nd(13, 900, if (on) Nd.white else Nd.ink), ellipsis = true)
                }
                T(Fmt.money(o.fareCents, q.currency), nd(if (on) 20 else 17, 1000, if (on) Nd.white else Nd.ink))
            }
        }
    }
}

@Composable
private fun SheetToggle(
    text: String,
    icon: NdIconData,
    bg: Color,
    ink: Color,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    hPad: Dp = 14.dp,
    center: Boolean = false,
    weight: Int = 800,
) {
    Row(
        modifier.height(48.dp).clip(RoundedCornerShape(16.dp)).background(bg)
            .then(if (onClick != null) Modifier.clickable(role = Role.Switch, onClick = onClick) else Modifier)
            .padding(horizontal = hPad),
        horizontalArrangement = Arrangement.spacedBy(6.dp, if (center) Alignment.CenterHorizontally else Alignment.Start),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NdIcon(icon, 18.dp, ink)
        T(text, nd(14, weight, ink), ellipsis = true)
    }
}

/** Left half of a split button: 999 / 10 corners, 17 / 1000 label, icon 20. */
@Composable
private fun SplitMain(text: String, icon: NdIconData, bg: Color, ink: Color, enabled: Boolean, busy: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier.fillMaxHeight().clip(RoundedCornerShape(topStart = 999.dp, bottomStart = 999.dp, topEnd = 10.dp, bottomEnd = 10.dp)).background(bg)
            .clickable(enabled = enabled && !busy, role = Role.Button, onClick = onClick).alpha(if (enabled) 1f else .6f),
        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (busy) LoadingIndicator(Modifier.size(30.dp), color = ink)
        else {
            NdIcon(icon, 20.dp, ink, 2.4f)
            T(text, nd(17, 1000, ink), ellipsis = true)
        }
    }
}

@Composable
private fun SplitMore(label: String, bg: Color, ink: Color, width: Dp, onClick: () -> Unit) {
    Box(
        Modifier.width(width).fillMaxHeight().clip(RoundedCornerShape(topStart = 10.dp, bottomStart = 10.dp, topEnd = 999.dp, bottomEnd = 999.dp)).background(bg)
            .clickable(role = Role.Button, onClickLabel = label, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { NdIcon(NdIcons.chevronDown, 22.dp, ink, 2.6f) }
}

// ---------------------------------------------------------------------------------------------
// 16 Send to a driver

/** Rough minutes for a driver this far away, at city speed (about 25 km/h). */
internal fun etaMinutes(meters: Long?): Long? = meters?.let { ((it / 1000.0) / 25.0 * 60).toLong().coerceAtLeast(1) }

/** Kept for DesignShotsTest / map helper compatibility. */
internal fun mapSpot(d: DispatchDriver): Offset {
    val m = (etaMinutes(d.distanceMeters) ?: 12).toFloat()
    val r = (if (m <= 3f) 20f * m else 60f + (m - 3f) * 50f / 3f).coerceIn(30f, 165f)
    val a = Math.toRadians((d.id.hashCode().absoluteValue % 360).toDouble())
    return Offset((179 + r * cos(a)).toFloat().coerceIn(20f, 338f), (150 + r * sin(a)).toFloat().coerceIn(20f, 280f))
}

@Composable
fun DispatchScreen() {
    val nav = LocalNavigator.current
    val context = LocalContext.current
    val run = rememberRunner()
    val d = CallDraft
    val pickup = d.pickup
    val option = d.option
    if (pickup == null || option == null) { LaunchedEffect(Unit) { nav.backToOrReplace(CallSheet) }; return }
    val drivers = rememberLoad(pollMs = 10_000) { Api.dispatchDrivers(LatLng(pickup.lat, pickup.lng), option.productId) }
    var chosen by rememberSaveable { mutableStateOf<String?>(null) }
    var fallback by rememberSaveable { mutableStateOf(true) }
    fun send(driverId: String?, everyone: Boolean) = run.run(onError = { e -> if ((e as? ApiException)?.code?.startsWith("quote") == true) { d.quote = null; nav.backToOrReplace(CallSheet) } }) {
        val q = d.quote ?: error("The price ran out. Check the trip again.")
        val fullNote = buildString {
            val sender = d.bookedByName.trim()
            val raw = d.note.trim()
            if (sender.isNotBlank() && !raw.contains("Booked by", ignoreCase = true)) {
                append("Booked by $sender")
                if (raw.isNotBlank()) append(" · ")
            }
            append(raw)
        }.ifBlank { null }
        val res = Api.dispatch(
            DispatchRequest(
                quoteId = q.quoteId, productId = option.productId,
                pickupName = pickup.name, pickupAddress = pickup.address,
                dropoffName = d.dropoff!!.name, dropoffAddress = d.dropoff!!.address,
                passengerName = d.callerName.ifBlank { d.caller?.account?.name ?: "Caller" },
                passengerPhone = d.callerPhone.takeIf { it.isNotBlank() }?.let { Fmt.toE164(it) },
                passengerUserId = d.passengerUserId ?: d.caller?.account?.userId,
                passengerEmail = d.passengerEmail.takeIf { it.isNotBlank() },
                scheduledAt = d.scheduledAt?.toInstant()?.toString(), note = fullNote,
                driverId = driverId, fallback = everyone, wheelchair = d.wheelchair,
            ),
        )
        d.rideId = res.rideId
        d.lastDispatchResult = res
        DeskWatcher.watchTrip(res.rideId)
        if (d.callerPhone.isNotBlank()) {
            CallLog.launchLog(
                LogCallRequest(
                    phone = Fmt.toE164(d.callerPhone), callerName = d.callerName.ifBlank { null }, direction = "in", outcome = "booked", rideId = res.rideId,
                    durationSeconds = if (d.callStartedAt > 0) ((System.currentTimeMillis() - d.callStartedAt) / 1000).toInt() else null,
                ),
            )
        }
        nav.replaceTop(Confirm(res.rideId))
    }
    val list = drivers.data.orEmpty().filter { it.canTake }.sortedWith(compareBy({ !it.free }, { it.distanceMeters ?: Long.MAX_VALUE }))
    val pick = chosen?.let { id -> list.firstOrNull { it.id == id && it.free } } ?: list.firstOrNull { it.free }
    DispatchContent(
        initials = Fmt.initials(d.callerName.ifBlank { "Caller" }),
        route = "${pickup.name} → ${d.dropoff?.name ?: ""}",
        fare = "${option.name} · ${Fmt.money(option.fareCents, d.quote?.currency ?: Fmt.localCurrencyCode())}${if (DeskPrefs.takeCash) " cash" else ""}",
        later = d.scheduledAt?.let { Fmt.dayTime(it.toInstant().toString()) },
        product = option.name,
        drivers = list,
        loading = drivers.loading && drivers.data == null,
        error = drivers.error?.friendly(),
        picked = pick,
        fallback = fallback,
        busy = run.busy,
        spot = ::mapSpot,
        pickupLat = pickup.lat,
        pickupLng = pickup.lng,
        onBack = { nav.back() },
        onPick = { chosen = it.id },
        onFallback = { fallback = !fallback },
        onCall = { pick?.phone?.let { Phone.dial(context, it) } ?: run.say("No number for this driver") },
        onSend = { send(pick?.id, fallback) },
        onEveryone = { send(null, true) },
        onNoDrivers = { nav.go(NoDrivers) },
        onRetry = { drivers.refresh() },
    )
}

@Composable
fun DispatchContent(
    initials: String,
    route: String,
    fare: String,
    later: String?,
    product: String,
    drivers: List<DispatchDriver>,
    loading: Boolean,
    error: String?,
    picked: DispatchDriver?,
    fallback: Boolean,
    busy: Boolean,
    spot: (DispatchDriver) -> Offset,
    pickupLat: Double? = null,
    pickupLng: Double? = null,
    onBack: () -> Unit = {},
    onPick: (DispatchDriver) -> Unit = {},
    onFallback: () -> Unit = {},
    onCall: () -> Unit = {},
    onSend: () -> Unit = {},
    onEveryone: () -> Unit = {},
    onNoDrivers: () -> Unit = {},
    onRetry: () -> Unit = {},
) {
    val pickedFirst = picked?.let { Fmt.firstName(it.name.ifBlank { "the driver" }) }
    val freeCount = drivers.count { it.free }
    val busyCount = drivers.size - freeCount
    Box(Modifier.fillMaxSize().background(Nd.bg)) {
        if (LocalNdPreview.current) NdStatusBar()
        Column(
            Modifier.fillMaxSize().ndTop(8.dp).verticalScroll(rememberScrollState()).align(Alignment.TopCenter).widthIn(max = 560.dp)
                .padding(bottom = 120.dp),
        ) {
            Box(Modifier.padding(horizontal = 16.dp)) {
                NdBackHeader(
                    if (later != null) "Schedule dispatch" else "Choose a driver",
                    if (drivers.isNotEmpty()) "$freeCount free · $busyCount busy · $product" else "Live drivers near pickup",
                    onBack = onBack,
                )
            }
            if (later == null) {
                VSpace(8.dp)
                BookingSteps(step = 3, modifier = Modifier.padding(horizontal = 16.dp))
            }
            VSpace(12.dp)
            // Crisp trip summary card
            Row(
                Modifier.padding(horizontal = 16.dp).fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp)).background(Nd.card).border(1.dp, Nd.line, RoundedCornerShape(20.dp))
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(38.dp).clip(CircleShape).background(Nd.indigoSoft), contentAlignment = Alignment.Center) {
                    T(initials, nd(13, 900, Nd.indigoInk))
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    T(route, nd(14, 900, Nd.ink, 18), maxLines = 2)
                    T(later?.let { "$fare · $it" } ?: fare, nd(12, 700, Nd.inkSoft, 16), ellipsis = true)
                }
            }
            VSpace(12.dp)
            AdminDriversMap(
                drivers = drivers,
                pickupLat = pickupLat,
                pickupLng = pickupLng,
                selectedDriverId = picked?.id,
                onSelectDriver = onPick,
                height = 230.dp,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            VSpace(14.dp)
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                var all by remember { mutableStateOf(false) }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    SheetLabel("Available drivers · $product", Modifier.weight(1f))
                    if (drivers.size > 4) T(
                        if (all) "Show fewer" else "Show all ${drivers.size}", nd(13, 900, Nd.coral),
                        Modifier.clickable(role = Role.Button) { all = !all }.padding(horizontal = 4.dp),
                    )
                }
                when {
                    loading -> Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Nd.card).padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        LoadingIndicator(Modifier.size(28.dp), color = Nd.coral)
                        T("Finding drivers near the pickup…", nd(14, 700, Nd.inkSoft))
                    }
                    error != null && drivers.isEmpty() -> NdSection(bg = Nd.redSoft) {
                        T(error, nd(14, 800, Nd.redInk, 19))
                        NdPill("Try again", Nd.white, Nd.redInk, onRetry, height = 40.dp, fontSize = 13)
                    }
                    drivers.isEmpty() -> NdSection {
                        T("No drivers online for $product", nd(15, 900, Nd.ink, 20))
                        T("You can still broadcast the trip to all drivers as they come online, or schedule it for later.", nd(13, 600, Nd.inkSoft, 18))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            NdPill("Offer to everyone", Nd.coral, Nd.white, onEveryone, height = 40.dp, fontSize = 13)
                            NdPill("More options", Nd.field, Nd.ink, onNoDrivers, height = 40.dp, fontSize = 13)
                        }
                    }
                    else -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        val shown = if (all) drivers else drivers.take(4).let { top -> if (picked != null && top.none { it.id == picked.id }) top.take(3) + picked else top }
                        shown.forEach { dr -> DriverRow(dr, dr.id == picked?.id) { onPick(dr) } }
                    }
                }
            }
            if (drivers.isNotEmpty() && picked != null) {
                VSpace(14.dp)
                Row(
                    Modifier.padding(horizontal = 16.dp).fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp)).background(Nd.card).border(1.dp, Nd.line, RoundedCornerShape(18.dp))
                        .clickable(role = Role.Switch, onClick = onFallback)
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    NdSwitch(fallback)
                    Column(Modifier.weight(1f)) {
                        T("Auto-fallback if $pickedFirst misses it", nd(14, 800, Nd.ink, 18))
                        T("Automatically offers to the next nearest free driver", nd(12, 600, Nd.inkSoft, 16))
                    }
                }
            }
        }
        var menu by remember { mutableStateOf(false) }
        Row(
            Modifier.align(Alignment.BottomCenter).widthIn(max = 560.dp).fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, bottom = ndBottomInset()).height(62.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            NdRoundButton(NdIcons.phone, "Call ${pickedFirst ?: "the driver"}", Nd.field, Nd.ink, 62.dp, 62.dp, 20.dp, 22.dp, onClick = onCall)
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                SplitMain(
                    if (picked != null) "Send to $pickedFirst" else "Offer to everyone", NdIcons.send, Nd.volt, Nd.voltInk,
                    !loading, busy, Modifier.weight(1f),
                ) { if (picked != null) onSend() else onEveryone() }
                Box {
                    SplitMore("Other ways to send", Nd.volt, Nd.voltInk, 54.dp) { menu = true }
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem(text = { Text("Offer to every free driver") }, onClick = { menu = false; onEveryone() })
                        DropdownMenuItem(text = { Text("No driver free nearby") }, onClick = { menu = false; onNoDrivers() })
                    }
                }
            }
        }
    }
}

/** CSS `border: 2px dashed` on a circle. */
private fun Modifier.dashedCircle(color: Color): Modifier = drawBehind {
    val w = 2.dp.toPx()
    drawCircle(color, size.minDimension / 2 - w / 2, style = Stroke(w, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 6.dp.toPx()))))
}

@Composable
private fun DriverRow(dr: DispatchDriver, picked: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    val eta = etaMinutes(dr.distanceMeters)
    val ink = if (picked) Nd.voltSoftInk else if (dr.free) Nd.ink else Nd.inkSoft
    Row(
        Modifier.fillMaxWidth().heightIn(min = 66.dp).clip(shape)
            .background(if (picked) Nd.voltSoft else Nd.card)
            .border(if (picked) 2.dp else 1.dp, if (picked) Nd.voltInk.copy(alpha = .45f) else Nd.line, shape)
            .clickable(enabled = dr.free, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val badge = Modifier.size(42.dp)
        when {
            picked -> Box(badge.clip(RoundedCornerShape(14.dp)).background(Nd.volt), contentAlignment = Alignment.Center) { T(Fmt.initials(dr.name), nd(14, 1000, Nd.voltInk)) }
            dr.free -> Box(badge.clip(CircleShape).background(Nd.greenSoft), contentAlignment = Alignment.Center) { T(Fmt.initials(dr.name), nd(14, 1000, Nd.greenInk)) }
            else -> Box(badge.dashedCircle(Nd.inkMute), contentAlignment = Alignment.Center) { T(Fmt.initials(dr.name), nd(14, 1000, Nd.inkSoft)) }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            T(dr.name.ifBlank { "Driver" }, nd(15, 900, ink), ellipsis = true)
            val sub = when {
                dr.onTrip -> "On a trip" + (eta?.let { " · $it min away" } ?: "")
                dr.deciding -> "Viewing another offer"
                else -> listOfNotNull(dr.vehicle, dr.plate).joinToString(" · ").ifBlank { "Available now" } + if (dr.wheelchairAccessible) " · Wheelchair" else ""
            }
            T(sub, nd(12, 600, if (picked || !dr.free) ink else Nd.inkSoft), ellipsis = true)
        }
        if (dr.free) {
            NdTag(
                eta?.let { "$it min" } ?: "Free",
                if (picked) Nd.volt else Nd.greenSoft,
                if (picked) Nd.voltInk else Nd.greenInk,
            )
        } else {
            NdTag(if (dr.deciding) "Deciding" else "On trip", Nd.chip, Nd.inkSoft)
        }
    }
}

// ---------------------------------------------------------------------------------------------
// 17 Booked, read back

/** The words to read to the caller once a driver has said yes. */
internal fun readBack(driver: String, vehicle: String?, pickup: String, etaMin: Long?, fare: String): AnnotatedString = buildAnnotatedString {
    val bold = SpanStyle(fontWeight = FontWeight(1000), fontFamily = ndFamily(1000, false, 21f))
    append("“$driver is coming")
    if (!vehicle.isNullOrBlank()) {
        append(" in a ")
        withStyle(bold.copy(background = Nd.volt, color = Nd.voltInk)) { append(" $vehicle ") }
    }
    append(". $driver will be at $pickup ")
    if (etaMin != null) {
        append("in about ")
        withStyle(bold) { append("$etaMin minutes") }
    } else append("soon")
    append(". It's ")
    withStyle(bold) { append(fare) }
    append(".”")
}

@Composable
fun ConfirmScreen(key: Confirm) {
    val nav = LocalNavigator.current
    val context = LocalContext.current
    val run = rememberRunner()
    val ride = rememberLoad(key.rideId, pollMs = 4_000) { Api.ride(key.rideId) }
    val r = ride.data
    val dispatchRes = CallDraft.lastDispatchResult?.takeIf { it.rideId == key.rideId }
    val phone = r?.callerPhone ?: CallDraft.callerPhone
    val noPhone = phone.isBlank()
    val landline = noPhone || Fmt.isLandline(phone)
    val notifiedInApp = dispatchRes?.notifiedInApp == true || CallDraft.passengerUserId != null || CallDraft.caller?.account != null
    val notifiedEmail = dispatchRes?.notifiedEmail ?: CallDraft.passengerEmail.takeIf { it.isNotBlank() }
    val trackUrl = dispatchRes?.trackUrl
    var textIt by rememberSaveable(key.rideId) { mutableStateOf(!landline) }
    var follow by rememberSaveable(key.rideId) { mutableStateOf(true) }
    var alert by rememberSaveable(key.rideId) { mutableStateOf(true) }
    LaunchedEffect(key.rideId, follow) { if (follow) DeskWatcher.watchTrip(key.rideId) else DeskWatcher.unwatchTrip(key.rideId) }
    LaunchedEffect(key.rideId, alert) { DeskWatcher.alertIfUnassigned(key.rideId, alert) }
    val callerName = r?.callerName?.takeIf { it.isNotBlank() } ?: CallDraft.callerName
    val first = Fmt.firstName(callerName.ifBlank { "them" })
    val driver = r?.driverName?.let { Fmt.firstName(it) }
    val failed = r?.status in listOf("no_drivers", "expired")
    val waiting = r != null && r.status == "requested" && Fmt.minutesSince(r.createdAt) >= 2
    val title = when {
        r == null -> if (ride.error != null) "Couldn't load the trip" else "Sending trip…"
        r.scheduledAt != null && r.status == "scheduled" -> "Booked for ${Fmt.dayTime(r.scheduledAt)}"
        driver != null -> "$driver accepted"
        failed -> "No driver responded"
        r.assignedDriverName != null -> "Waiting for ${Fmt.firstName(r.assignedDriverName)}"
        else -> "Finding a driver…"
    }
    val fare = r?.let { "${Fmt.money(it.fareCents, it.currency)} ${if (it.paymentMethod == "card") "on card" else "cash"}" } ?: ""
    fun bookingText() = buildString {
        append("Nova Taxis: your trip ${r?.pickupName} to ${r?.dropoffName} is booked")
        r?.driverName?.let { append(". ${Fmt.firstName(it)} is coming") }
        r?.vehicle?.let { append(" in a $it") }
        if (r != null) append(". Fare ${Fmt.money(r.fareCents, r.currency)}.")
        if (!trackUrl.isNullOrBlank()) append(" Track live: $trackUrl")
    }
    ConfirmContent(
        name = callerName.ifBlank { callerTitle() }, clock = callClock(), live = CallDraft.callStartedAt > 0,
        ok = driver != null || r?.status == "scheduled", title = title,
        sub = r?.let { "Trip ${Fmt.shortId(it.id)} · ${it.pickupName} → ${it.dropoffName}" } ?: ride.error?.friendly() ?: "",
        readLabel = if (driver != null) "Booked · read this to $first" else "Say to $first while you wait",
        read = if (driver != null && r != null) readBack(driver, r.vehicle, r.pickupName, null, fare)
        else AnnotatedString(if (failed) "“All nearby drivers missed that request. Let me re-send it right now.”" else "“I've sent your trip to a driver now. It usually takes under a minute.”"),
        stuck = failed || waiting,
        first = first, driver = driver,
        phoneLine = when {
            noPhone -> "No mobile number on file"
            landline -> "This is a landline, so no texts"
            else -> "To ${Fmt.phone(phone)} · includes tracking link"
        },
        landline = landline, textIt = textIt, follow = follow, alert = alert,
        onEnd = {
            if (CallDraft.callStartedAt > 0) InCall.end(context)
            if (textIt && !landline && r != null) Phone.text(context, phone, bookingText())
            CallDraft.reset(); nav.reset(Desk)
        },
        onWatch = { CallDraft.reset(); nav.reset(Desk); nav.go(TripLive(key.rideId)) },
        onText = { textIt = !textIt },
        onFollow = { follow = !follow },
        onAlert = { alert = !alert },
        onPickDriver = { nav.go(Reassign(key.rideId)) },
        onWhatNow = { nav.go(NoDrivers) },
        busy = run.busy,
        onResendAll = {
            run.run {
                Api.reassign(key.rideId, null, "Re-sent by dispatcher")
                ride.refresh()
                run.say("Trip re-sent to nearby free drivers")
            }
        },
        notifiedInApp = notifiedInApp,
        notifiedEmail = notifiedEmail,
    )
}

@Composable
fun ConfirmContent(
    name: String,
    clock: String,
    live: Boolean,
    ok: Boolean,
    title: String,
    sub: String,
    readLabel: String,
    read: AnnotatedString,
    stuck: Boolean,
    first: String,
    driver: String?,
    phoneLine: String,
    landline: Boolean,
    textIt: Boolean,
    follow: Boolean,
    alert: Boolean,
    onEnd: () -> Unit = {},
    onWatch: () -> Unit = {},
    onText: () -> Unit = {},
    onFollow: () -> Unit = {},
    onAlert: () -> Unit = {},
    onPickDriver: () -> Unit = {},
    onWhatNow: () -> Unit = {},
    busy: Boolean = false,
    onResendAll: (() -> Unit)? = null,
    notifiedInApp: Boolean = false,
    notifiedEmail: String? = null,
) {
    NdPage(
        top = 44.dp, gap = 12.dp, bottomSpace = 10.dp,
        bottomBar = {
            NdBottomBar {
                BarAction("Watch trip", NdIcons.car, Btn.Field, 1f, onClick = onWatch)
                BarAction(if (live) "End call" else "Done", if (live) NdIcons.hangup else NdIcons.check, Btn.Filled, 1.3f, onClick = onEnd)
            }
        },
    ) {
        if (live) NdCallBar(name, clock, live, onEnd)
        else NdBackHeader("Booking status", name, onEnd)
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Nd.card).border(1.dp, Nd.line, RoundedCornerShape(24.dp))
                .padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (ok) BlobIcon(NdShapes.burst, 52.dp, Nd.volt, NdIcons.check, 26.dp, Nd.voltInk)
            else if (stuck) BlobIcon(NdShapes.burst, 52.dp, Nd.redSoft, NdIcons.repeat, 24.dp, Nd.redInk)
            else Blob(NdShapes.burst, 52.dp, Nd.field, Modifier.ndSpin())
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                T(title, nd(22, 1000, Nd.ink, 26, -.3))
                T(sub, nd(13, 600, Nd.inkSoft, 18), maxLines = 2)
            }
        }
        if (stuck) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (onResendAll != null) {
                NdButton("Re-send to everyone", onResendAll, Modifier.weight(1.2f), kind = Btn.Filled, height = 50.dp, fontSize = 14, icon = NdIcons.send, busy = busy)
            }
            NdButton("Pick a driver", onPickDriver, Modifier.weight(1f), kind = Btn.Tonal, height = 50.dp, fontSize = 14)
        }
        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Nd.coral)) {
            BackBlob(NdShapes.puffy, 220.dp, Nd.white, Alignment.BottomEnd, 60.dp, 80.dp, .14f)
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                NdLabel(readLabel, Nd.white, Modifier.alpha(.9f))
                T(read, nd(19, 800, Nd.white, 26))
            }
        }
        NdLabel("How $first hears from us")
        if (notifiedInApp || !notifiedEmail.isNullOrBlank()) {
            NdGroup {
                val autoCount = (if (notifiedInApp) 1 else 0) + (if (!notifiedEmail.isNullOrBlank()) 1 else 0)
                var idx = 0
                if (notifiedInApp) {
                    NdGroupRow(
                        idx++, autoCount, "Nova Rider app notification",
                        "Sent · live trip tracking active in their app",
                        minHeight = 64.dp,
                        leading = { BlobIcon(NdShapes.gem, 40.dp, Nd.greenSoft, NdIcons.bell, 20.dp, Nd.greenInk) },
                        trailing = { NdTag("Sent", Nd.greenSoft, Nd.greenInk, NdIcons.check) },
                    )
                }
                if (!notifiedEmail.isNullOrBlank()) {
                    NdGroupRow(
                        idx, autoCount, "Email confirmation",
                        "Sent to $notifiedEmail with live tracking link",
                        minHeight = 64.dp,
                        leading = { BlobIcon(NdShapes.gem, 40.dp, Nd.indigoSoft, NdIcons.mail, 20.dp, Nd.indigoInk) },
                        trailing = { NdTag("Sent", Nd.indigoSoft, Nd.indigoInk, NdIcons.check) },
                    )
                }
            }
        }
        NdGroup {
            HearRow(0, "SMS message", phoneLine, NdIcons.message, Nd.indigoSoft, Nd.indigoInk, textIt, !landline, onText)
            HearRow(
                1, "Follow it on my lock screen",
                if (driver != null) "Shows when $driver is outside" else "Shows when the driver is outside",
                NdIcons.phone, Nd.indigoSoft, Nd.indigoInk, follow, true, onFollow,
            )
            HearRow(2, "Tell me if no driver takes it", "After 2 minutes", NdIcons.bell, Nd.coralSoft, Nd.coralInk, alert, true, onAlert)
        }
    }
}

@Composable
private fun HearRow(i: Int, title: String, sub: String, icon: NdIconData, bg: Color, ink: Color, on: Boolean, enabled: Boolean, onClick: () -> Unit) {
    NdRow(
        title, sub,
        Modifier.clip(groupShape(i == 0, i == 2)).background(Nd.card).alpha(if (enabled) 1f else .6f)
            .semantics { contentDescription = "$title, ${if (on && enabled) "on" else "off"}" },
        minHeight = 68.dp,
        leading = { BlobIcon(NdShapes.gem, 40.dp, bg, icon, 20.dp, ink) },
        trailing = { NdSwitch(on && enabled) },
        onClick = if (enabled) onClick else null,
    )
}

// ---------------------------------------------------------------------------------------------
// 37 No driver free nearby

@Composable
fun NoDriversScreen() {
    val nav = LocalNavigator.current
    val context = LocalContext.current
    val run = rememberRunner()
    val d = CallDraft
    val pickup = d.pickup
    val drivers = rememberLoad(pollMs = 15_000) { pickup?.let { Api.dispatchDrivers(LatLng(it.lat, it.lng), d.productId) } ?: emptyList() }
    val list = drivers.data.orEmpty()
    val nearest = list.filter { it.free }.minByOrNull { it.distanceMeters ?: Long.MAX_VALUE }
    val nextBusy = list.filter { it.canTake && !it.free }.minByOrNull { it.distanceMeters ?: Long.MAX_VALUE }
    val nearestMin = nearest?.let { etaMinutes(it.distanceMeters) }
    NoDriversContent(
        sub = listOfNotNull(d.callerName.ifBlank { null }, listOfNotNull(pickup?.name, d.dropoff?.name).joinToString(" → ").ifBlank { null }).joinToString(" · "),
        area = pickup?.name ?: "Pickup",
        nearest = when {
            drivers.data == null -> null
            nearestMin != null -> "Nearest free: $nearestMin min"
            else -> "No free drivers online"
        },
        waitFor = nextBusy?.let { Fmt.firstName(it.name.ifBlank { "the driver" }) },
        waitLine = nextBusy?.let { b -> (if (b.deciding) "Deciding on another trip" else "On a trip") + (etaMinutes(b.distanceMeters)?.let { " · $it min away" } ?: "") },
        canOffer = d.quote != null && pickup != null && d.dropoff != null && d.option != null,
        say = "“All our cars are busy near you.${nearestMin?.let { " The next one is about $it minutes." } ?: ""} Shall I book it?”",
        busy = run.busy,
        onBack = { nav.back() },
        onAsk = { nextBusy?.phone?.let { Phone.dial(context, it) } ?: run.say("No number for this driver") },
        onOffer = {
            val q = d.quote
            val o = d.option
            if (q != null && o != null && pickup != null) run.run {
                val res = Api.dispatch(
                    DispatchRequest(
                        quoteId = q.quoteId, productId = o.productId, pickupName = pickup.name, pickupAddress = pickup.address,
                        dropoffName = d.dropoff!!.name, dropoffAddress = d.dropoff!!.address,
                        passengerName = d.callerName.ifBlank { d.caller?.account?.name ?: "Caller" },
                        passengerPhone = d.callerPhone.takeIf { it.isNotBlank() }?.let { Fmt.toE164(it) },
                        passengerUserId = d.passengerUserId ?: d.caller?.account?.userId,
                        passengerEmail = d.passengerEmail.takeIf { it.isNotBlank() },
                        note = d.note.ifBlank { null }, fallback = true, wheelchair = d.wheelchair,
                    ),
                )
                d.rideId = res.rideId
                d.lastDispatchResult = res
                DeskWatcher.watchTrip(res.rideId)
                nav.reset(Desk); nav.go(Confirm(res.rideId))
            }
        },
        onLater = { nav.backToOrReplace(CallSheet) },
    )
}

@Composable
fun NoDriversContent(
    sub: String,
    area: String,
    nearest: String?,
    waitFor: String?,
    waitLine: String?,
    canOffer: Boolean,
    say: String,
    busy: Boolean,
    onBack: () -> Unit = {},
    onAsk: () -> Unit = {},
    onOffer: () -> Unit = {},
    onLater: () -> Unit = {},
) {
    NdPage(top = 44.dp, gap = 10.dp, bottomSpace = 40.dp) {
        NdBackHeader("No driver free nearby", sub.ifBlank { null }, onBack)
        Box(
            Modifier.fillMaxWidth().height(220.dp).clip(RoundedCornerShape(36.dp)).background(Nd.card)
                .semantics { contentDescription = "No drivers free near $area" },
        ) {
            Stage(358.dp, 220.dp) {
                Art {
                    guideCircle(179f, 118f, 94f)
                    guideCircle(179f, 118f, 56f)
                }
                Box(Modifier.at(155.dp, 94.dp).size(48.dp).ndPulse().clip(CircleShape).background(Nd.coral))
                BlobIcon(NdShapes.gem, 44.dp, Nd.coral, NdIcons.pin, 22.dp, Nd.white, modifier = Modifier.at(157.dp, 96.dp))
                val turn = rememberOrbit()
                val a = Math.toRadians(turn.toDouble() - 90.0)
                BlobIcon(
                    NdShapes.cookie, 36.dp, Nd.chip, NdIcons.car, 18.dp, Nd.inkSoft,
                    modifier = Modifier.at((179 + 100 * cos(a) - 18).toFloat().dp, (118 + 100 * sin(a) - 18).toFloat().dp).graphicsLayer { rotationZ = turn },
                )
            }
            Box(Modifier.align(Alignment.TopStart).padding(start = 16.dp, top = 14.dp)) { NdTag(area, Nd.bg, Nd.ink, NdIcons.pin) }
            if (nearest != null) Box(Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = 14.dp)) { NdTag(nearest, Nd.bg, Nd.red, NdIcons.clock) }
        }
        NdGroup {
            val rows = if (waitFor != null) 3 else 2
            var i = 0
            if (waitFor != null) NdGroupRow(
                i++, rows, "Wait for $waitFor", waitLine, minHeight = 68.dp,
                leading = { BlobIcon(NdShapes.gem, 44.dp, Nd.voltSoft, NdIcons.timer, 22.dp, Nd.voltSoftInk) },
                trailing = { NdPill("Ask", Nd.coralSoft, Nd.coralInk, onAsk, height = 40.dp, hPad = 14.dp, fontSize = 13) },
            )
            NdGroupRow(
                i++, rows, "Offer it to every driver", "Every free driver can take it", minHeight = 68.dp,
                leading = { BlobIcon(NdShapes.cookie, 44.dp, Nd.volt, NdIcons.send, 22.dp, Nd.voltInk) },
                trailing = {
                    if (busy) LoadingIndicator(Modifier.size(32.dp), color = Nd.coral)
                    else NdPill("Offer", Nd.field, Nd.ink, { if (canOffer) onOffer() }, Modifier.alpha(if (canOffer) 1f else .6f), height = 40.dp, hPad = 14.dp, fontSize = 13)
                },
            )
            NdGroupRow(
                i, rows, "Book it for later", "Pick a time with the caller", minHeight = 68.dp,
                leading = { BlobIcon(NdShapes.puffy, 44.dp, Nd.chip, NdIcons.calendar, 22.dp, Nd.ink) },
                trailing = { NdIcon(NdIcons.chevronRight, 20.dp, Nd.inkSoft) },
                onClick = onLater,
            )
        }
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Nd.indigoSoft).padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            NdLabel("Say to the caller")
            T(say, nd(16, 800, Nd.indigoInk, 22))
        }
    }
}

// ---------------------------------------------------------------------------------------------
// 36 Call dropped

@Composable
fun CallDroppedScreen() {
    val nav = LocalNavigator.current
    val context = LocalContext.current
    val d = CallDraft
    val first = Fmt.firstName(d.callerName.ifBlank { "the caller" })
    val landline = d.callerPhone.isNotBlank() && Fmt.isLandline(d.callerPhone)
    val o = d.option
    CallDroppedContent(
        first = first,
        at = if (d.droppedAt > 0) Fmt.time(Instant.ofEpochMilli(d.droppedAt).toString()) else null,
        callLength = if (d.callStartedAt > 0 && d.droppedAt > d.callStartedAt) Fmt.clock((d.droppedAt - d.callStartedAt) / 1000) else null,
        lines = listOf(
            "Caller" to listOf(d.callerName, Fmt.phone(d.callerPhone), if (d.callerPhone.isBlank()) "" else if (landline) "landline" else "mobile")
                .filter { it.isNotBlank() }.joinToString(" · ").ifBlank { null },
            "Pickup" to d.pickup?.let { listOf(it.name, it.address).filter { s -> s.isNotBlank() }.distinct().joinToString(", ") },
            "Drop-off" to d.dropoff?.let { listOf(it.name, it.address).filter { s -> s.isNotBlank() }.distinct().joinToString(", ") },
            "Ride and time" to o?.let { "${it.name} · ${Fmt.money(it.fareCents, d.quote?.currency ?: Fmt.localCurrencyCode())}" + (d.scheduledAt?.let { t -> " · " + Fmt.dayTime(t.toInstant().toString()) } ?: " · now") },
        ),
        landline = landline,
        onBack = { nav.back() },
        onText = { Phone.text(context, d.callerPhone, "Hi, it's Nova Taxis. Sorry we got cut off. Reply with your pickup and the time you need, or call us back.") },
        onCallBack = { Phone.dial(context, d.callerPhone); d.dropped = false; nav.replaceTop(CallSheet) },
        onFinish = { d.dropped = false; nav.replaceTop(CallSheet) },
        onDiscard = {
            CallLog.launchLog(
                LogCallRequest(
                    phone = d.callerPhone, callerName = d.callerName.ifBlank { null }, direction = "in", outcome = "dropped",
                    durationSeconds = if (d.callStartedAt > 0) ((d.droppedAt - d.callStartedAt) / 1000).toInt() else null,
                ),
            )
            d.reset(); nav.reset(Desk)
        },
    )
}

@Composable
fun CallDroppedContent(
    first: String,
    at: String?,
    callLength: String?,
    lines: List<Pair<String, String?>>,
    landline: Boolean,
    onBack: () -> Unit = {},
    onText: () -> Unit = {},
    onCallBack: () -> Unit = {},
    onFinish: () -> Unit = {},
    onDiscard: () -> Unit = {},
) {
    NdPage(
        top = 44.dp, gap = 10.dp, bottomSpace = 10.dp,
        bottomBar = {
            NdBottomBar {
                BarAction("Text them", NdIcons.message, Btn.Field, 1f, enabled = !landline, onClick = onText)
                BarAction("Call $first back", NdIcons.phone, Btn.Filled, 1.4f, onClick = onCallBack)
            }
        },
    ) {
        NdBackHeader("Booking not finished", "Saved as a draft" + (at?.let { " · $it" } ?: ""), onBack)
        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(32.dp)).background(Nd.redSoft)) {
            BackBlob(NdShapes.burst, 190.dp, Nd.red, Alignment.TopEnd, 50.dp, (-60).dp, .2f, Modifier.ndSpin())
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    BlobIcon(NdShapes.puffy, 56.dp, Nd.red, NdIcons.hangup, 26.dp, Nd.white)
                    Column(Modifier.weight(1f)) {
                        NdLabel("Call ended" + (callLength?.let { " · $it in" } ?: ""), Nd.redInk)
                        T("$first hung up before booking", nd(22, 1000, Nd.redInk, 26))
                    }
                }
                T("Nothing is lost. What you had is saved below, so the call back takes seconds.", nd(14, 700, Nd.redInk, 19))
            }
        }
        NdH2("Saved so far · ${lines.count { it.second != null }} of ${lines.size}")
        NdGroup {
            lines.forEachIndexed { i, (label, value) ->
                NdGroupRow(
                    i, lines.size, label, value ?: "Not picked yet", minHeight = 58.dp,
                    leading = {
                        Box(Modifier.size(32.dp).clip(CircleShape).background(if (value != null) Nd.green else Nd.chip), contentAlignment = Alignment.Center) {
                            NdIcon(if (value != null) NdIcons.check else NdIcons.close, 16.dp, if (value != null) Nd.white else Nd.inkSoft, 3f)
                        }
                    },
                )
            }
        }
        T(
            if (landline) "This is a landline, so a text won't reach $first. Call back, or finish the booking with what you have."
            else "If $first doesn't pick up, a text asks them to reply with the pickup and time, or call back.",
            nd(13, 600, Nd.inkSoft, 18), Modifier.padding(horizontal = 4.dp),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NdButton("Finish booking", onFinish, Modifier.weight(1f), kind = Btn.Text, height = 44.dp, fontSize = 15)
            NdButton("Discard draft", onDiscard, Modifier.weight(1f), kind = Btn.Text, height = 44.dp, fontSize = 15)
        }
    }
}

// ---------------------------------------------------------------------------------------------
// 35 Offline

@Composable
fun OfflineScreen() {
    val nav = LocalNavigator.current
    val run = rememberRunner()
    var saved by remember { mutableStateOf(DeskPrefs.savedBookings()) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(1000); now = System.currentTimeMillis() } }
    fun sendAll() = run.run(onError = { saved = DeskPrefs.savedBookings() }) {
        val sent = sendSavedBookings()
        saved = DeskPrefs.savedBookings()
        run.say(if (sent > 0) "Sent $sent saved booking${if (sent == 1) "" else "s"}" else if (Net.online) "You're back online" else "Still offline")
    }
    LaunchedEffect(Net.online) { if (Net.online && saved.isNotEmpty()) sendAll() }
    OfflineContent(
        date = ZonedDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("EEE d MMM", java.util.Locale.getDefault())),
        online = Net.online,
        lostAgo = Fmt.clock(((now - Net.lostAt).coerceAtLeast(0)) / 1000),
        saved = saved,
        busy = run.busy,
        onBack = { nav.back() },
        onDrivers = { nav.go(Drivers) },
        onRetry = { sendAll() },
    )
}

@Composable
fun OfflineContent(
    date: String,
    online: Boolean,
    lostAgo: String,
    saved: List<SavedBooking>,
    busy: Boolean,
    onBack: () -> Unit = {},
    onDrivers: () -> Unit = {},
    onRetry: () -> Unit = {},
) {
    NdPage(
        top = 44.dp, gap = 10.dp, bottomSpace = 10.dp,
        bottomBar = {
            NdBottomBar {
                BarAction("Call a driver", NdIcons.phone, Btn.Field, 1.16f, onClick = onDrivers)
                BarAction(if (saved.isNotEmpty() && online) "Send now" else "Try again", NdIcons.repeat, Btn.Filled, 1.34f, busy = busy, onClick = onRetry)
            }
        },
    ) {
        NdBackHeader("Nova Desk", "${if (online) "Back online" else "Offline"} · $date", onBack)
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Nd.dark).padding(16.dp)
                .semantics { contentDescription = if (online) "Back online" else "No internet on this phone" },
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(48.dp)) {
                    if (!online) Box(Modifier.fillMaxSize().ndPulse().clip(RoundedCornerShape(16.dp)).background(Nd.volt))
                    Box(
                        Modifier.fillMaxSize().clip(RoundedCornerShape(16.dp)).background(if (online) Nd.mint else Nd.volt),
                        contentAlignment = Alignment.Center,
                    ) { NdIcon(if (online) NdIcons.wifi else NdIcons.wifiOff, 24.dp, Nd.voltInk) }
                }
                Column(Modifier.weight(1f)) {
                    T(if (online) "Back online" else "No internet on this phone", nd(18, 1000, Nd.chipSoft, 22))
                    T(
                        if (online) "Saved bookings send by themselves" else "Tries again by itself · lost it $lostAgo ago",
                        nd(13, 600, Nd.chipSoft, 18), Modifier.alpha(.85f),
                    )
                }
            }
            if (!online) Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(Nd.white.copy(alpha = .16f))) {
                Box(Modifier.fillMaxWidth(.3f).fillMaxHeight().ndSlide().clip(CircleShape).background(Nd.volt))
            }
        }
        NdH2("What still works")
        NdGroup {
            NdGroupRow(
                0, 3, "Calls still ring", "Phone network, not Wi-Fi", minHeight = 68.dp,
                leading = { BlobIcon(NdShapes.puffy, 44.dp, Nd.indigoSoft, NdIcons.phone, 22.dp, Nd.indigoInk) },
                trailing = { NdTag("Working", Nd.greenSoft, Nd.greenInk, NdIcons.check) },
            )
            NdGroupRow(
                1, 3, "Bookings are saved", "They send when you're back", minHeight = 68.dp,
                leading = { BlobIcon(NdShapes.gem, 44.dp, Nd.coralSoft, NdIcons.draft, 22.dp, Nd.coralInk) },
                trailing = { NdTag("${saved.size} saved", Nd.coralSoft, Nd.coralInk) },
            )
            NdGroupRow(
                2, 3, "Drivers can't see new trips", "Call one yourself if urgent", minHeight = 68.dp,
                leading = { BlobIcon(NdShapes.cookie, 44.dp, Nd.voltSoft, NdIcons.car, 22.dp, Nd.voltSoftInk) },
                trailing = { NdIcon(NdIcons.chevronRight, 20.dp, Nd.inkSoft) },
                onClick = onDrivers,
            )
        }
        if (saved.isNotEmpty()) {
            NdH2("Saved on this phone · ${saved.size}")
            NdSection(pad = PaddingValues(horizontal = 14.dp, vertical = 12.dp)) {
                saved.forEach { b ->
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        val who = b.callerName.ifBlank { Fmt.phone(b.callerPhone) }
                        BlobText(NdShapes.puffy, 40.dp, Nd.indigoSoft, Nd.indigoInk, Fmt.initials(who))
                        Column(Modifier.weight(1f)) {
                            val at = Instant.ofEpochMilli(b.savedAt).atZone(java.time.ZoneId.systemDefault())
                                .format(java.time.format.DateTimeFormatter.ofPattern("h:mm"))
                            T("$who · $at", nd(15, 900, Nd.ink), maxLines = 2)
                            T("${b.pickup.name} → ${b.dropoff.name} · ${b.productName}", nd(13, 600, Nd.inkSoft), maxLines = 3)
                        }
                        NdTag("Waiting to send", Nd.chip, Nd.ink, NdIcons.clock)
                    }
                }
            }
        }
    }
}
