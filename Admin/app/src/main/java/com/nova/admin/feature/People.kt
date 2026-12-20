@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.nova.admin.feature

import android.content.Intent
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
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.nova.admin.data.*
import com.nova.admin.navigation.*
import com.nova.admin.platform.ContactPicker
import com.nova.admin.platform.Phone
import com.nova.admin.ui.AdminDriversMap
import com.nova.admin.ui.components.ReasonDialog
import com.nova.admin.ui.components.rememberRunner
import com.nova.admin.ui.nd.*
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

// ---------------------------------------------------------------------------------------------
// Shared pieces of the people screens

/** The canvas' person badges take turns between these shapes. */
internal val personShapes = listOf(NdShapes.cookie, NdShapes.puffy, NdShapes.gem, NdShapes.flower)

/** The same shape for the same person every time. */
internal fun shapeFor(key: String): NdPolygon = personShapes[Math.floorMod(key.hashCode(), personShapes.size)]

/** "MT" for Mere Tane; the first two digits for a bare number. */
internal fun initialsOf(name: String): String =
    if (name.any { it.isLetter() }) Fmt.initials(name) else name.filter { it.isDigit() }.take(2)

/** A list group item with up to three lines: 15 / 900, 13 / 600, then an optional 12 / 800 line. */
@Composable
internal fun PersonRow(
    index: Int,
    count: Int,
    title: String,
    sub: String?,
    minHeight: Dp,
    leading: @Composable () -> Unit,
    status: String? = null,
    statusColor: Color = Nd.inkSoft,
    bg: Color = Nd.card,
    trailing: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    Row(
        Modifier.fillMaxWidth().clip(groupShape(index == 0, index == count - 1)).background(bg)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .heightIn(min = minHeight).padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leading()
        Column(Modifier.weight(1f)) {
            T(title, nd(15, 900, Nd.ink, 20), ellipsis = true)
            if (sub != null) T(sub, nd(13, 600, Nd.inkSoft, 17), ellipsis = true)
            if (status != null) T(status, nd(12, 800, statusColor, 16), ellipsis = true)
        }
        trailing?.invoke()
    }
}

/** 24 dp tag at the end of a rider row: 8 dp corners, 11 / 900. */
@Composable
private fun RowTag(text: String, bg: Color, ink: Color) {
    Box(Modifier.height(24.dp).clip(RoundedCornerShape(8.dp)).background(bg).padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
        T(text, nd(11, 900, ink), maxLines = 1)
    }
}

/** The 44 dp grey square call button at the end of a driver row. */
@Composable
private fun RowCall(name: String, onClick: () -> Unit) =
    NdRoundButton(NdIcons.phone, "Call $name", Nd.field, Nd.ink, 44.dp, 44.dp, 14.dp, 22.dp, onClick = onClick)

/** A 56 dp bottom-bar pill whose label may take two centred lines, like a CSS flex button. */
@Composable
private fun WrapPill(text: String, icon: NdIconData, bg: Color, ink: Color, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.height(56.dp).clip(CircleShape).background(bg).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NdIcon(icon, 20.dp, ink, 2.4f)
        T(text, nd(16, 900, ink, 19, align = TextAlign.Center), maxLines = 2)
    }
}

/** A calm row for an empty list. */
@Composable
internal fun EmptyRow(text: String, icon: NdIconData = NdIcons.check) =
    NdGroupRow(0, 1, text, null, minHeight = 64.dp, leading = { NdSquareIcon(icon, Nd.chip, Nd.ink) })

/** The canvas' grey label field (60 dp, 18 dp corners) with a real text box inside. */
@Composable
internal fun NdInputField(
    label: String,
    value: String,
    onValue: (String) -> Unit,
    placeholder: String,
    icon: NdIconData,
    modifier: Modifier = Modifier,
    type: KeyboardType = KeyboardType.Text,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(18.dp)
    val style = nd(16, 700, Nd.ink, 22)
    Row(
        modifier.fillMaxWidth().height(60.dp).clip(shape).background(Nd.field)
            .then(if (focused) Modifier.border(2.dp, Nd.coral, shape) else Modifier)
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NdIcon(icon, 22.dp, Nd.inkSoft)
        Column(Modifier.weight(1f)) {
            T(label, nd(12, 800, if (focused) Nd.coral else Nd.inkSoft, 16))
            BasicTextField(
                value, onValue, Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused },
                singleLine = true, textStyle = style, cursorBrush = SolidColor(Nd.coral),
                keyboardOptions = KeyboardOptions(keyboardType = type),
                decorationBox = { inner ->
                    Box {
                        if (value.isEmpty()) T(placeholder, style.copy(color = Nd.inkSoft), ellipsis = true)
                        inner()
                    }
                },
            )
        }
    }
}

@Composable
internal fun ListLoading() = Box(Modifier.fillMaxWidth().padding(top = 60.dp), contentAlignment = Alignment.Center) {
    LoadingIndicator(color = Nd.coral)
}

/** A big rounded hero card with a blob spilling off its top right corner. */
@Composable
private fun Hero(bg: Color, blob: NdPolygon, blobFill: Color, blobAlpha: Float, gap: Dp, content: @Composable ColumnScope.() -> Unit) {
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(36.dp)).background(bg)) {
        BackBlob(blob, 240.dp, blobFill, Alignment.TopEnd, 80.dp, (-90).dp, blobAlpha)
        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(gap), content = content)
    }
}

// ---------------------------------------------------------------------------------------------
// 23 Drivers

/** Drivers joined with who is online right now. */
internal data class DriverBoard(val drivers: List<AdminDriver>, val live: Map<String, DispatchDriver>)

data class DriverLine(
    val id: String,
    val initials: String,
    val shape: NdPolygon,
    val name: String,
    val car: String,
    val status: String,
    val free: Boolean,
    val phone: String?,
    val onTrip: Boolean = false,
    val activeRideId: String? = null,
)

data class DriversView(
    val sub: String,
    val tabs: List<String>,
    val tab: Int,
    val pending: Int,
    val lines: List<DriverLine>,
    val liveDrivers: List<DispatchDriver> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
    val empty: String = "No drivers here",
)

class DriversActions(
    val tab: (Int) -> Unit = {},
    val search: () -> Unit = {},
    val approvals: () -> Unit = {},
    val open: (DriverLine) -> Unit = {},
    val openTrip: (String) -> Unit = {},
    val call: (DriverLine) -> Unit = {},
    val retry: () -> Unit = {},
)

private fun liveStatus(d: AdminDriver, live: DispatchDriver?): Pair<String, Boolean> = when {
    d.status == "pending" -> "Papers to check" to false
    d.status == "suspended" -> "Paused" to false
    live == null -> "Off shift" to false
    live.onTrip -> (if (live.activeRideId != null) "On a trip · tap Live trip to track" else "On a trip") to false
    live.deciding -> "Looking at a trip" to false
    else -> "Free" + (etaMinutes(live.distanceMeters)?.let { " · $it min away" } ?: " · on shift") to true
}

@Composable
fun DriversScreen() {
    val nav = LocalNavigator.current
    val context = LocalContext.current
    val board = rememberLoad(pollMs = 10_000) {
        coroutineScope {
            val d = async { Api.drivers() }
            val l = async { Api.dispatchDrivers(null, null).associateBy { it.id } }
            DriverBoard(d.await(), l.await())
        }
    }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val b = board.data
    val approved = b?.drivers.orEmpty().filter { it.status == "approved" }
    val online = approved.filter { b?.live?.containsKey(it.userId) == true }
    val free = online.filter { b?.live?.get(it.userId)?.free == true }
    val onTrip = online.filter { b?.live?.get(it.userId)?.onTrip == true }
    val off = approved.filter { b?.live?.containsKey(it.userId) != true }
    val list = when (tab) { 0 -> online; 1 -> free; 2 -> onTrip; else -> off }
    val view = DriversView(
        sub = b?.let { "${it.drivers.size} signed up · ${online.size} online · ${onTrip.size} on trip" } ?: "Loading drivers",
        tabs = listOf("Online ${online.size}", "Free ${free.size}", "On trip ${onTrip.size}", "Off ${off.size}"),
        tab = tab,
        pending = b?.drivers.orEmpty().count { it.status == "pending" },
        lines = list.map { d ->
            val live = b?.live?.get(d.userId)
            val (status, isFree) = liveStatus(d, live)
            DriverLine(
                d.userId, initialsOf(d.name), shapeFor(d.userId), d.name,
                listOfNotNull(d.vehicle ?: live?.vehicle, live?.plate).joinToString(" · ").ifBlank { Fmt.phone(d.phone) },
                status, isFree, d.phone ?: live?.phone,
                onTrip = live?.onTrip == true,
                activeRideId = live?.activeRideId,
            )
        },
        liveDrivers = b?.live?.values.orEmpty().toList(),
        loading = b == null && board.error == null,
        error = if (b == null) board.error?.friendly() else null,
        empty = when {
            board.error != null -> "Couldn't load drivers"
            tab == 0 -> "Nobody is on shift right now"
            else -> "No drivers here"
        },
    )
    DriversContent(
        view,
        DriversActions(
            tab = { tab = it }, search = { nav.go(Search) }, approvals = { nav.go(Approvals) },
            open = { nav.go(DriverProfile(it.id)) }, openTrip = { nav.go(TripLive(it)) }, call = { Phone.dial(context, it.phone) },
            retry = { board.refresh() },
        ),
    )
}

@Composable
fun DriversContent(v: DriversView, a: DriversActions) {
    NdPage(top = 44.dp, gap = 10.dp, bottomSpace = 120.dp) {
        NdBigHeader("Drivers", v.sub) { NdIconButton(NdIcons.search, "Search drivers", a.search) }
        NdTabs(v.tabs, v.tab, a.tab, on = Nd.olive, onInk = Nd.bg)
        if (v.liveDrivers.isNotEmpty() && v.tab != 3) {
            AdminDriversMap(
                drivers = v.liveDrivers,
                onSelectDriver = { d ->
                    val rideId = d.activeRideId
                    if (rideId != null) a.openTrip(rideId)
                    else v.lines.firstOrNull { it.id == d.id }?.let(a.open)
                },
                height = 200.dp,
            )
        }
        if (v.pending > 0) Row(
            Modifier.fillMaxWidth().height(64.dp).clip(RoundedCornerShape(24.dp)).background(Nd.coralSoft)
                .clickable(role = Role.Button, onClick = a.approvals).padding(horizontal = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BlobIcon(NdShapes.gem, 40.dp, Nd.bg, NdIcons.doc, 20.dp, Nd.coral)
            Column(Modifier.weight(1f)) {
                T("${v.pending} new driver${if (v.pending == 1) "" else "s"} to check", nd(15, 900, Nd.coralInk, 20), ellipsis = true)
                T("Licence, endorsement and car papers", nd(13, 600, Nd.coralInk, 17), ellipsis = true)
            }
            NdIcon(NdIcons.chevronRight, 20.dp, Nd.coralInk)
        }
        if (v.loading) ListLoading()
        else if (v.error != null) NdGroup {
            NdGroupRow(
                0, 1, "Couldn't load drivers", v.error, minHeight = 72.dp, bg = Nd.redSoft,
                leading = { NdSquareIcon(NdIcons.warning, Nd.red, Nd.white) },
                trailing = { NdPill("Try again", Nd.red, Nd.white, a.retry, height = 38.dp, hPad = 14.dp, fontSize = 13) },
            )
        } else NdGroup {
            if (v.lines.isEmpty()) EmptyRow(v.empty, NdIcons.car)
            v.lines.forEachIndexed { i, l ->
                PersonRow(
                    i, v.lines.size, l.name, l.car, 72.dp,
                    leading = { BlobText(l.shape, 44.dp, if (l.free) Nd.voltSoft else if (l.onTrip) Nd.coralSoft else Nd.chip, if (l.free) Nd.voltSoftInk else if (l.onTrip) Nd.coralInk else Nd.ink, l.initials) },
                    status = l.status, statusColor = if (l.free) Nd.olive else if (l.onTrip) Nd.coral else Nd.inkSoft,
                    trailing = {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (l.activeRideId != null) {
                                NdPill("Live trip", Nd.coralSoft, Nd.coralInk, { a.openTrip(l.activeRideId) }, height = 38.dp, hPad = 12.dp, fontSize = 12)
                            }
                            if (l.phone != null) RowCall(Fmt.firstName(l.name)) { a.call(l) }
                        }
                    },
                    onClick = { a.open(l) },
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// 24 Driver profile

/** One paper or money line on the driver page. [action] is the small button, if any. */
data class DocLine(
    val key: String,
    val title: String,
    val sub: String,
    val icon: NdIconData,
    val fill: Color,
    val ink: Color,
    val ok: Boolean = false,
    val action: String? = null,
    val actionTonal: Boolean = true,
)

data class DriverProfileView(
    val initials: String,
    val name: String,
    val car: String,
    val status: String,
    val onShift: Boolean,
    val stats: List<Pair<String, String>>,
    val docs: List<DocLine>,
    val first: String,
    val canCall: Boolean,
    val driverStatus: String,
    val canApprove: Boolean,
    val note: String? = null,
)

class DriverProfileActions(
    val back: () -> Unit = {},
    val message: () -> Unit = {},
    val call: () -> Unit = {},
    val pause: () -> Unit = {},
    val resume: () -> Unit = {},
    val approve: () -> Unit = {},
    val doc: (DocLine) -> Unit = {},
)

private fun docTitle(d: AdminDriverDoc) = d.name.ifBlank { d.category.replace('_', ' ').replaceFirstChar { it.uppercase() } }

private fun docIcon(category: String): NdIconData = category.lowercase().let { c ->
    when {
        "insur" in c -> NdIcons.shield
        listOf("vehicle", "cof", "wof", "fitness", "rego", "regist", "car").any { it in c } -> NdIcons.car
        else -> NdIcons.doc
    }
}

private val monthYear = DateTimeFormatter.ofPattern("MMM yyyy", Locale.ENGLISH)

/** "Jun 2027" from a "2027-06-30" date, or the text as it came. */
private fun expiry(date: String?): String? = date?.let { runCatching { java.time.LocalDate.parse(it.take(10)).format(monthYear) }.getOrDefault(it) }

internal fun AdminDriverDoc.line(licenceExpiry: String?): DocLine {
    val title = docTitle(this)
    val icon = docIcon(category)
    val valid = if ("licen" in category.lowercase()) expiry(licenceExpiry) else null
    return when (status) {
        "verified" -> DocLine(category, title, "Checked" + (valid?.let { " · valid to $it" } ?: ""), icon, Nd.greenSoft, Nd.greenInk, ok = true)
        "rejected" -> DocLine(category, title, rejectionReason?.let { "Sent back · $it" } ?: "Sent back for a new photo", icon, Nd.redSoft, Nd.redInk, action = "Remind")
        null -> DocLine(
            category, title, if (required) "Not sent yet" else "Not sent · optional", icon,
            if (required) Nd.redSoft else Nd.chip, if (required) Nd.redInk else Nd.ink, action = if (required) "Remind" else null,
        )
        else -> DocLine(category, title, "To check" + (uploadedAt?.let { " · sent ${Fmt.ago(it)}" } ?: ""), icon, Nd.coralSoft, Nd.coralInk, action = "Check", actionTonal = false)
    }
}

@Composable
fun DriverProfileScreen(key: DriverProfile) {
    val nav = LocalNavigator.current
    val context = LocalContext.current
    val run = rememberRunner()
    val detail = rememberLoad(key.driverId) { Api.driver(key.driverId) }
    val trips = rememberLoad(key.driverId) { Api.rides().filter { it.driverId == key.driverId } }
    val live = rememberLoad(key.driverId, pollMs = 15_000) { Api.dispatchDrivers(null, null).firstOrNull { it.id == key.driverId } }
    var asking by remember { mutableStateOf(false) }
    val d = detail.data
    if (d == null) { LoadingPage(detail.error != null, { nav.back() }, "this driver") { detail.refresh() }; return }
    val first = Fmt.firstName(d.driver.name)
    val today = trips.data.orEmpty().filter { isToday(it.createdAt) && it.status == "completed" }
    val cash = today.filter { it.paymentMethod == "cash" }
    val l = live.data
    val (status, onShift) = when {
        d.driver.status == "pending" -> "Waiting for checks" to false
        d.driver.status == "suspended" -> "Paused · can't take trips" to false
        l == null -> "Off shift" to false
        l.onTrip -> "On a trip" to true
        l.deciding -> "Looking at a trip" to true
        else -> "Free · on shift" to true
    }
    val cashCur = cash.firstOrNull()?.currency ?: Fmt.localCurrencyCode()
    val todayCur = today.firstOrNull()?.currency ?: Fmt.localCurrencyCode()
    val docs = d.documents.map { it.line(d.driver.licenceExpiry) } + listOfNotNull(
        if (cash.isEmpty()) null else DocLine(
            "cash", "Cash $first took today",
            "${Fmt.money(cash.sumOf { it.fareCents }, cashCur)} from ${cash.size} cash trip${if (cash.size == 1) "" else "s"}",
            NdIcons.wallet, Nd.coralSoft, Nd.coralInk, action = "Settle", actionTonal = false,
        ),
    )
    val view = DriverProfileView(
        initials = initialsOf(d.driver.name), name = d.driver.name,
        car = d.vehicle?.let { v -> listOf("${v.make} ${v.model}".trim(), v.color.lowercase(), v.plate).filter { it.isNotBlank() }.joinToString(" · ") }
            ?: Fmt.phone(d.driver.phone),
        status = status, onShift = onShift,
        stats = listOf(
            "${today.size}" to "trips today",
            Fmt.money(today.sumOf { it.fareCents }, todayCur).substringBefore('.') to "fares today",
            "${d.completedTrips}" to "trips in all",
        ),
        docs = docs, first = first, canCall = d.driver.phone != null, driverStatus = d.driver.status,
        canApprove = d.readyForApproval, note = d.driver.reviewNote,
    )
    DriverProfileContent(
        view,
        DriverProfileActions(
            back = { nav.back() },
            message = { Phone.text(context, d.driver.phone) },
            call = { Phone.dial(context, d.driver.phone) },
            pause = { asking = true },
            resume = { run.run("$first can drive again") { Api.setDriverStatus(d.driver.userId, "approved", null); detail.refresh() } },
            approve = { run.run("$first approved") { Api.setDriverStatus(d.driver.userId, "approved", null); detail.refresh() } },
            doc = { line ->
                when (line.action) {
                    "Remind" -> Phone.text(
                        context, d.driver.phone,
                        "Hi $first, Nova needs a new photo of your ${line.title.lowercase()}. You can send it in the Nova Driver app. Thanks!",
                    )
                    "Check" -> nav.go(Approvals)
                    "Settle" -> nav.go(Money)
                }
            },
        ),
    )
    if (asking) ReasonDialog("Pause $first?", "Pause", hint = "Why (kept in the activity log)", destructive = true, minLength = 3, onDismiss = { asking = false }) { why ->
        asking = false
        run.run("$first paused") { Api.setDriverStatus(d.driver.userId, "suspended", why); detail.refresh() }
    }
}

@Composable
fun DriverProfileContent(v: DriverProfileView, a: DriverProfileActions) {
    NdPage(top = 44.dp, gap = 12.dp, bottomBar = {
        NdBottomBar {
            // As in the canvas' flex row: Message keeps its own width and Call takes the rest, wrapping a long name.
            NdPill("Message", Nd.field, Nd.ink, a.message, height = 56.dp, hPad = 20.dp, fontSize = 16, icon = NdIcons.message, iconStroke = 2.4f)
            WrapPill("Call ${v.first}", NdIcons.phone, Nd.volt, Nd.voltInk, a.call, Modifier.weight(1f).alpha(if (v.canCall) 1f else .5f))
            when (v.driverStatus) {
                "approved" -> NdRoundButton(NdIcons.pause, "Pause ${v.first}", Nd.field, Nd.ink, 56.dp, 56.dp, 18.dp, 22.dp, onClick = a.pause)
                "suspended" -> NdRoundButton(NdIcons.check, "Let ${v.first} drive again", Nd.field, Nd.ink, 56.dp, 56.dp, 18.dp, 22.dp, onClick = a.resume)
                else -> NdRoundButton(
                    NdIcons.check, "Approve ${v.first}", if (v.canApprove) Nd.voltSoft else Nd.field, Nd.ink, 56.dp, 56.dp, 18.dp, 22.dp,
                    onClick = { if (v.canApprove) a.approve() },
                )
            }
        }
    }) {
        NdBackHeader("", null, a.back) {
            Box {
                var menu by remember { mutableStateOf(false) }
                NdIconButton(NdIcons.moreVert, "More options", { menu = true })
                DropdownMenu(menu, { menu = false }) {
                    when (v.driverStatus) {
                        "approved" -> DropdownMenuItem(text = { Text("Pause ${v.first}") }, onClick = { menu = false; a.pause() })
                        "suspended" -> DropdownMenuItem(text = { Text("Let ${v.first} drive again") }, onClick = { menu = false; a.resume() })
                        else -> DropdownMenuItem(
                            text = { Text(if (v.canApprove) "Approve ${v.first}" else "Papers not all checked yet") },
                            enabled = v.canApprove, onClick = { menu = false; a.approve() },
                        )
                    }
                    DropdownMenuItem(text = { Text("Text ${v.first}") }, onClick = { menu = false; a.message() })
                }
            }
        }
        Hero(Nd.voltSoft, NdShapes.cookie, Nd.volt, .5f, 14.dp) {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                BlobText(NdShapes.cookie, 72.dp, Nd.volt, Nd.voltInk, v.initials)
                Column(Modifier.weight(1f)) {
                    T(v.name, nd(24, 1000, Nd.voltSoftInk, 28), ellipsis = true)
                    T(v.car, nd(14, 700, Nd.voltSoftInk), ellipsis = true)
                    Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(if (v.onShift) Nd.green else Nd.inkMute))
                        T(v.status, nd(13, 900, Nd.voltSoftInk), ellipsis = true)
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                v.stats.forEach { (fig, label) ->
                    Column(Modifier.weight(1f).height(58.dp).clip(RoundedCornerShape(18.dp)).background(Nd.bg).padding(horizontal = 12.dp, vertical = 10.dp)) {
                        T(fig, nd(22, 1000, Nd.ink, 26, wide = true), Modifier.height(26.dp), maxLines = 1)
                        T(label, nd(12, 800, Nd.inkSoft), ellipsis = true)
                    }
                }
            }
        }
        NdGroup {
            if (v.docs.isEmpty()) EmptyRow("No papers on file yet", NdIcons.doc)
            v.docs.forEachIndexed { i, l ->
                PersonRow(
                    i, v.docs.size, l.title, l.sub, 64.dp,
                    leading = { BlobIcon(NdShapes.gem, 40.dp, l.fill, l.icon, 20.dp, l.ink) },
                    trailing = when {
                        l.ok -> ({ NdIcon(NdIcons.check, 22.dp, Nd.green, 2.6f) })
                        l.action != null -> ({
                            NdPill(
                                l.action, if (l.actionTonal) Nd.coralSoft else Nd.field, if (l.actionTonal) Nd.coralInk else Nd.ink,
                                { a.doc(l) }, height = 40.dp, hPad = 14.dp, fontSize = 13,
                            )
                        })
                        else -> null
                    },
                )
            }
        }
        if (v.note != null) T("Last note: ${v.note}", nd(13, 600, Nd.inkSoft, 18), Modifier.padding(horizontal = 4.dp))
    }
}

// ---------------------------------------------------------------------------------------------
// 25 New drivers

/** [state]: 0 checked, 1 sent back or missing, 2 waiting to be checked. */
data class CheckLine(val key: String, val title: String, val sub: String, val state: Int, val canMark: Boolean = false)

data class LicenceCard(val over: String, val name: String, val line: String, val chip: String, val ready: Boolean)

data class ApprovalsView(
    val sub: String,
    val tabs: List<String>,
    val tab: Int,
    val card: LicenceCard?,
    val checks: List<CheckLine>,
    val canRequest: Boolean,
    val canApprove: Boolean,
    val busy: Boolean = false,
    val loading: Boolean = false,
    val error: String? = null,
)

class ApprovalsActions(
    val back: () -> Unit = {},
    val tab: (Int) -> Unit = {},
    val photo: () -> Unit = {},
    val open: (CheckLine) -> Unit = {},
    val mark: (CheckLine) -> Unit = {},
    val request: () -> Unit = {},
    val approve: () -> Unit = {},
    val retry: () -> Unit = {},
)

private fun AdminDriverDoc.check(): CheckLine {
    val title = docTitle(this)
    return when (status) {
        "verified" -> CheckLine(category, title, "Checked" + (uploadedAt?.let { " · sent ${Fmt.ago(it)}" } ?: ""), 0)
        "rejected" -> CheckLine(category, title, rejectionReason ?: "Sent back for a new photo", 1)
        null -> CheckLine(category, title, if (required) "Not sent yet" else "Not sent · optional", if (required) 1 else 2)
        else -> CheckLine(category, title, "Sent ${Fmt.ago(uploadedAt)} · tap to look", 2, canMark = mediaId != null)
    }
}

@Composable
fun ApprovalsScreen() {
    val nav = LocalNavigator.current
    val context = LocalContext.current
    val run = rememberRunner()
    val pending = rememberLoad { Api.drivers().filter { it.status == "pending" }.sortedBy { it.submittedAt ?: it.createdAt } }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val list = pending.data.orEmpty().take(4)
    val chosen = list.getOrNull(tab.coerceIn(0, (list.size - 1).coerceAtLeast(0)))
    val detail = rememberLoad(chosen?.userId) { chosen?.let { Api.driver(it.userId) } }
    var asking by remember { mutableStateOf<AdminDriverDoc?>(null) }
    val d = detail.data
    val docs = d?.documents.orEmpty()
    val licence = docs.firstOrNull { "licen" in it.category.lowercase() } ?: docs.firstOrNull()
    val toRequest = docs.firstOrNull { it.mediaId != null && it.status == "rejected" } ?: docs.firstOrNull { it.mediaId != null && it.status != "verified" }
    val all = pending.data
    val required = docs.count { it.required }.takeIf { it > 0 } ?: docs.size
    val view = ApprovalsView(
        sub = all?.let { l ->
            if (l.isEmpty()) "Nobody waiting" else "${l.size} waiting" + (l.firstOrNull()?.let { " · oldest ${Fmt.ago(it.submittedAt ?: it.createdAt)}" } ?: "")
        } ?: "Loading",
        tabs = list.map { Fmt.firstName(it.name) },
        tab = tab,
        card = d?.let {
            LicenceCard(
                over = (licence?.name?.ifBlank { null } ?: "Driver licence") + " · photo",
                name = it.driver.name,
                line = listOfNotNull(it.driver.licenceNumber, expiry(it.driver.licenceExpiry)?.let { e -> "valid to $e" }).joinToString(" · ")
                    .ifBlank { it.vehicle?.let { v -> "${v.make} ${v.model}".trim() } ?: "Licence details not sent" },
                chip = if (it.readyForApproval) "All papers checked" else "${docs.count { doc -> doc.status == "verified" }} of $required checked",
                ready = it.readyForApproval,
            )
        },
        checks = docs.map { it.check() },
        canRequest = toRequest != null, canApprove = d?.readyForApproval == true, busy = run.busy,
        loading = (all == null && pending.error == null) || (chosen != null && d == null && detail.error == null),
        error = pending.error?.friendly() ?: if (chosen != null && d == null) detail.error?.friendly() else null,
    )
    fun openDoc(doc: AdminDriverDoc?) {
        doc?.viewUrl?.let { url -> runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri())) } }
    }
    ApprovalsContent(
        view,
        ApprovalsActions(
            back = { nav.back() },
            tab = { tab = it },
            photo = { openDoc(licence) },
            open = { c -> openDoc(docs.firstOrNull { it.category == c.key }) },
            mark = { c ->
                docs.firstOrNull { it.category == c.key }?.mediaId?.let { m -> run.run("Marked as checked") { Api.reviewMedia(m, true, null); detail.refresh() } }
            },
            request = { asking = toRequest },
            approve = {
                chosen?.let { c -> run.run("${Fmt.firstName(c.name)} approved") { Api.setDriverStatus(c.userId, "approved", null); tab = 0; pending.refresh() } }
            },
            retry = { pending.refresh(); detail.refresh() },
        ),
    )
    asking?.let { doc ->
        ReasonDialog("Ask for a new ${docTitle(doc).lowercase()}", "Send back", hint = "What's wrong with it", minLength = 3, onDismiss = { asking = null }) { why ->
            asking = null
            doc.mediaId?.let { m -> run.run("Sent back to the driver") { Api.reviewMedia(m, false, why); detail.refresh() } }
        }
    }
}

@Composable
fun ApprovalsContent(v: ApprovalsView, a: ApprovalsActions) {
    NdPage(top = 44.dp, gap = 12.dp, bottomBar = if (v.card == null) null else ({
        NdBottomBar {
            NdPill(
                "Request photo", Nd.coralSoft, Nd.coralInk, { if (v.canRequest) a.request() },
                Modifier.weight(1.4f).alpha(if (v.canRequest) 1f else .5f), height = 56.dp, hPad = 20.dp, fontSize = 15, icon = NdIcons.message, iconStroke = 2.4f,
            )
            NdPill(
                "Approve", if (v.canApprove) Nd.volt else Nd.field, if (v.canApprove) Nd.voltInk else Nd.ink, { if (v.canApprove && !v.busy) a.approve() },
                Modifier.weight(1f).alpha(if (v.canApprove) 1f else .5f), height = 56.dp, hPad = 20.dp, fontSize = 15,
            )
        }
    })) {
        NdBackHeader("New drivers", v.sub, a.back)
        if (v.tabs.isNotEmpty()) NdTabs(v.tabs, v.tab, a.tab, check = true, on = Nd.olive, onInk = Nd.bg)
        val c = v.card
        when {
            v.loading -> ListLoading()
            v.error != null -> NdGroup {
                NdGroupRow(
                    0, 1, "Couldn't load applications", v.error, minHeight = 72.dp, bg = Nd.redSoft,
                    leading = { NdSquareIcon(NdIcons.warning, Nd.red, Nd.white) },
                    trailing = { NdPill("Try again", Nd.red, Nd.white, a.retry, height = 38.dp, hPad = 14.dp, fontSize = 13) },
                )
            }
            c == null -> NdGroup { EmptyRow("No new drivers to check", NdIcons.check) }
            else -> {
                Row(
                    Modifier.fillMaxWidth().height(182.dp).clip(RoundedCornerShape(28.dp)).background(Nd.dark).padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Box(
                        Modifier.size(92.dp, 118.dp).clip(RoundedCornerShape(18.dp)).background(Nd.chip)
                            .clickable(role = Role.Button, onClickLabel = "Open the photo", onClick = a.photo),
                        contentAlignment = Alignment.Center,
                    ) {
                        // The canvas' grey head-and-shoulders stand-in for the licence photo.
                        Canvas(Modifier.fillMaxSize()) {
                            val u = size.width / 92f
                            drawCircle(Nd.inkMute, 22f * u, Offset(46f * u, 44f * u))
                            drawOval(Nd.inkMute, Offset(6f * u, 76f * u), Size(80f * u, 84f * u))
                        }
                    }
                    Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        T(c.over.uppercase(), nd(12, 900, Nd.chipSoft.copy(alpha = .7f), 16, .8), ellipsis = true)
                        T(c.name, nd(22, 1000, Nd.chipSoft, 26), ellipsis = true)
                        T(c.line, nd(13, 700, Nd.chipSoft.copy(alpha = .8f), 18), maxLines = 2)
                        Spacer(Modifier.weight(1f))
                        Row(
                            Modifier.height(28.dp).clip(CircleShape).background(if (c.ready) Nd.volt else Nd.coralSoft).padding(horizontal = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically,
                        ) {
                            NdIcon(if (c.ready) NdIcons.check else NdIcons.clock, 14.dp, if (c.ready) Nd.voltInk else Nd.coralInk, 3f)
                            T(c.chip, nd(12, 900, if (c.ready) Nd.voltInk else Nd.coralInk), ellipsis = true)
                        }
                    }
                }
                NdGroup {
                    if (v.checks.isEmpty()) EmptyRow("No papers sent yet", NdIcons.doc)
                    v.checks.forEachIndexed { i, l ->
                        PersonRow(
                            i, v.checks.size, l.title, l.sub, 60.dp,
                            leading = {
                                when (l.state) {
                                    0 -> NdSquareIcon(NdIcons.check, Nd.card, Nd.green, iconSize = 22.dp)
                                    1 -> NdSquareIcon(NdIcons.warning, Nd.redSoft, Nd.red)
                                    else -> NdSquareIcon(NdIcons.clock, Nd.chip, Nd.ink)
                                }
                            },
                            trailing = if (l.canMark) ({ NdPill("Looks right", Nd.field, Nd.ink, { a.mark(l) }, height = 40.dp, hPad = 14.dp, fontSize = 13) }) else null,
                            onClick = { a.open(l) },
                        )
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// 26 Riders

data class RiderLine(
    val id: String,
    val phone: String?,
    val initials: String,
    val shape: NdPolygon,
    val name: String,
    val sub: String,
    val tag: String? = null,
    val tagBg: Color = Nd.chip,
    val tagInk: Color = Nd.ink,
)

data class RidersView(
    val sub: String,
    val query: String,
    val chips: List<String>,
    val chip: Int,
    val lines: List<RiderLine>,
    val loading: Boolean = false,
    val error: String? = null,
    val empty: String = "Nobody matches",
)

class RidersActions(
    val add: () -> Unit = {},
    val query: (String) -> Unit = {},
    val chip: (Int) -> Unit = {},
    val open: (RiderLine) -> Unit = {},
    val retry: () -> Unit = {},
)

internal fun AdminUser.riderLine(): RiderLine {
    val land = Fmt.isLandline(phone)
    val sub = listOfNotNull(
        Fmt.phone(phone).ifBlank { null }, if (land) "landline" else null, "$ridesCount trip${if (ridesCount == 1L) "" else "s"}",
    ).joinToString(" · ")
    val (tag, bg, ink) = when {
        !active -> Triple("Blocked", Nd.redSoft, Nd.redInk)
        land -> Triple("Landline", Nd.chip, Nd.ink)
        ridesCount >= 5 -> Triple("Regular", Nd.chip, Nd.ink)
        else -> Triple(null, Nd.chip, Nd.ink)
    }
    return RiderLine(id, phone, initialsOf(name), shapeFor(id), name, sub, tag, bg, ink)
}

internal val riderChips = listOf("Regulars", "Landline", "Blocked")

/** True when [q] (lower case) matches the rider's name, email or phone digits. */
internal fun AdminUser.matches(q: String): Boolean {
    if (q.isEmpty()) return true
    val digits = q.filter { it.isDigit() }
    return name.lowercase().contains(q) || email?.lowercase()?.contains(q) == true ||
        (digits.length >= 3 && (phone?.contains(digits) == true || Fmt.phone(phone).filter { it.isDigit() }.contains(digits)))
}

@Composable
fun RidersScreen() {
    val nav = LocalNavigator.current
    val users = rememberLoad { Api.users().filter { it.role == "rider" } }
    var query by rememberSaveable { mutableStateOf("") }
    var chip by rememberSaveable { mutableIntStateOf(-1) }
    val all = users.data.orEmpty()
    val q = query.trim().lowercase()
    val list = all.filter {
        when (chip) {
            0 -> it.ridesCount >= 5 && it.active
            1 -> Fmt.isLandline(it.phone)
            2 -> !it.active
            else -> true
        }
    }.filter { it.matches(q) }.sortedByDescending { it.ridesCount }
    val view = RidersView(
        sub = users.data?.let { l -> "${"%,d".format(l.size)} people · ${l.count { it.ridesCount >= 5 }} regulars" } ?: "Loading riders",
        query = query, chips = riderChips, chip = chip,
        lines = list.take(200).map { it.riderLine() },
        loading = users.data == null && users.error == null,
        error = if (users.data == null) users.error?.friendly() else null,
        empty = when {
            users.error != null -> "Couldn't load riders"
            q.isNotEmpty() -> "Nobody matches “$query”"
            else -> "Nobody here yet"
        },
    )
    RidersContent(
        view,
        RidersActions(
            add = { nav.go(AddRider) }, query = { query = it.take(60) }, chip = { chip = if (chip == it) -1 else it },
            open = { nav.go(RiderProfile(userId = it.id, phone = it.phone)) },
            retry = { users.refresh() },
        ),
    )
}

@Composable
fun RidersContent(v: RidersView, a: RidersActions) {
    NdPage(top = 44.dp, gap = 10.dp, bottomSpace = 120.dp) {
        NdBigHeader("Riders", v.sub) { NdIconButton(NdIcons.personAdd, "Add a rider", a.add) }
        NdInputField("Search", v.query, a.query, "Name, phone number or place", NdIcons.search)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            v.chips.forEachIndexed { i, c -> NdChip(c, i == v.chip, { a.chip(i) }, selBg = Nd.indigoSoft, selInk = Nd.indigoInk) }
        }
        if (v.loading) ListLoading()
        else if (v.error != null) NdGroup {
            NdGroupRow(
                0, 1, "Couldn't load riders", v.error, minHeight = 72.dp, bg = Nd.redSoft,
                leading = { NdSquareIcon(NdIcons.warning, Nd.red, Nd.white) },
                trailing = { NdPill("Try again", Nd.red, Nd.white, a.retry, height = 38.dp, hPad = 14.dp, fontSize = 13) },
            )
        } else NdGroup {
            if (v.lines.isEmpty()) EmptyRow(v.empty, NdIcons.people)
            v.lines.forEachIndexed { i, l ->
                PersonRow(
                    i, v.lines.size, l.name, l.sub, 68.dp,
                    leading = { BlobText(l.shape, 44.dp, Nd.indigoSoft, Nd.indigoInk, l.initials) },
                    trailing = if (l.tag != null) ({ RowTag(l.tag, l.tagBg, l.tagInk) }) else null,
                    onClick = { a.open(l) },
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// 27 Rider profile

data class RiderChip(val text: String, val icon: NdIconData)
data class PlaceLine(val title: String, val sub: String, val icon: NdIconData)
data class RecentLine(val id: String, val title: String, val sub: String)

data class RiderProfileView(
    val initials: String,
    val name: String,
    val phoneLine: String,
    val since: String,
    val chips: List<RiderChip>,
    val sos: Boolean,
    val places: List<PlaceLine>,
    val recent: List<RecentLine>,
    val first: String,
    val canCall: Boolean,
    val blocked: Boolean?,
)

class RiderProfileActions(
    val back: () -> Unit = {},
    val edit: () -> Unit = {},
    val call: () -> Unit = {},
    val book: () -> Unit = {},
    val block: () -> Unit = {},
    val sos: () -> Unit = {},
    val trip: (RecentLine) -> Unit = {},
)

/** What the rider page knows: the account (if any) and the phone history. */
internal data class RiderView(val user: AdminUser?, val caller: CallerInfo?)

@Composable
fun RiderProfileScreen(key: RiderProfile) {
    val nav = LocalNavigator.current
    val context = LocalContext.current
    val run = rememberRunner()
    val load = rememberLoad(key.userId, key.phone) {
        val byPhone = key.phone?.let { runCatching { Api.caller(it) }.getOrNull() }
        val id = key.userId ?: byPhone?.account?.userId
        val user = id?.let { i -> Api.users().firstOrNull { it.id == i } }
        RiderView(user, byPhone ?: user?.phone?.let { runCatching { Api.caller(it) }.getOrNull() })
    }
    var asking by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    val r = load.data
    if (r == null) { LoadingPage(load.error != null, { nav.back() }, "this rider") { load.refresh() }; return }
    val u = r.user
    val c = r.caller
    val phone = u?.phone ?: c?.phone ?: key.phone
    val name = (u?.name ?: c?.account?.name ?: Fmt.phone(phone)).ifBlank { "Rider" }
    val first = Fmt.firstName(name)
    val trips = c?.tripsCount ?: u?.ridesCount ?: 0L
    val recent = c?.recentTrips.orEmpty()
    val usual = c?.usualPickup
    val places = buildList {
        if (usual != null) add(PlaceLine("Usual pickup", usual, NdIcons.home))
        recent.groupingBy { it.dropoffName }.eachCount().entries.filter { it.key.isNotBlank() && it.key != usual }
            .sortedByDescending { it.value }.take(2)
            .forEach { (place, n) -> add(PlaceLine(place, "Dropped off here · $n trip${if (n == 1) "" else "s"}", NdIcons.building)) }
    }
    val since = Fmt.instant(u?.createdAt)?.atZone(ZoneId.systemDefault())?.format(monthYear)
    val view = RiderProfileView(
        initials = initialsOf(name), name = name,
        phoneLine = phone?.let { Fmt.phone(it) + if (Fmt.isLandline(it)) " · landline" else " · mobile" } ?: "No phone number",
        since = listOfNotNull(since?.let { "Rider since $it" }, "$trips trip${if (trips == 1L) "" else "s"}").joinToString(" · "),
        chips = buildList {
            if (u != null && !u.active) add(RiderChip("Blocked", NdIcons.warning))
            if (Fmt.isLandline(phone)) add(RiderChip("Landline", NdIcons.deskPhone))
            if (u == null) add(RiderChip("No app account", NdIcons.person))
            val calls = c?.callsCount ?: 0L
            if (calls > 0L) add(RiderChip("$calls call${if (calls == 1L) "" else "s"}", NdIcons.phone))
            if (trips >= 5L) add(RiderChip("Regular", NdIcons.star))
        },
        sos = c?.openSos == true,
        places = places,
        recent = recent.take(5).map { t ->
            RecentLine(t.rideId, "${t.pickupName} → ${t.dropoffName}", "${Fmt.dayTime(t.createdAt)} · ${Fmt.money(t.fareCents, t.currency)} · ${Fmt.status(t.status).lowercase()}")
        },
        first = first, canCall = phone != null, blocked = u?.let { !it.active },
    )
    RiderProfileContent(
        view,
        RiderProfileActions(
            back = { nav.back() },
            call = { Phone.dial(context, phone) },
            book = {
                CallDraft.startBooking(
                    phone = phone ?: "",
                    name = name,
                    userId = u?.id ?: c?.account?.userId,
                    email = u?.email ?: "",
                )
                CallDraft.caller = c
                nav.go(Pickup("pickup"))
            },
            edit = { editing = true },
            block = { asking = true },
            sos = { nav.go(Sos()) },
            trip = { nav.go(TripDetail(it.id)) },
        ),
    )
    if (editing && u != null) EditRiderDialog(
        u, busy = run.busy,
        onDismiss = { editing = false },
        onBlock = { editing = false; asking = true },
    ) { fullName, mobile, email ->
        run.run("Saved") {
            Api.updateUser(
                u.id, fullName.substringBefore(' '), fullName.substringAfter(' ', "").trim(),
                mobile.takeIf { it.isNotBlank() }?.let { Fmt.toE164(it) }?.takeIf { it != u.phone },
                email.trim().takeIf { it != (u.email ?: "") },
            )
            editing = false
            load.refresh()
        }
    }
    if (asking && u != null) ReasonDialog(
        if (u.active) "Block $first?" else "Unblock $first?", if (u.active) "Block" else "Unblock",
        destructive = u.active, minLength = 3, onDismiss = { asking = false },
    ) { why ->
        asking = false
        run.run(if (u.active) "$first blocked" else "$first unblocked") {
            if (u.active) Api.deactivateUser(u.id, why) else Api.reactivateUser(u.id, why)
            load.refresh()
        }
    }
}

/** Change a rider's name, mobile or email; blocking sits at the bottom. */
@Composable
private fun EditRiderDialog(u: AdminUser, busy: Boolean, onDismiss: () -> Unit, onBlock: () -> Unit, onSave: (String, String, String) -> Unit) {
    var name by remember { mutableStateOf(u.name.takeIf { u.firstName.isNotBlank() } ?: "") }
    var mobile by remember { mutableStateOf(Fmt.phone(u.phone)) }
    var email by remember { mutableStateOf(u.email ?: "") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Nd.bg,
        shape = RoundedCornerShape(28.dp),
        title = { T("Edit ${Fmt.firstName(u.name)}", nd(22, 1000, Nd.ink, 28)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                NdInputField("Name", name, { name = it.take(60) }, "First and last name", NdIcons.person)
                NdInputField("Mobile", mobile, { mobile = it.take(20) }, "021 …", NdIcons.phone, type = KeyboardType.Phone)
                NdInputField("Email", email, { email = it.take(80) }, "Optional", NdIcons.mail, type = KeyboardType.Email)
                NdButton(
                    if (u.active) "Block ${Fmt.firstName(u.name)}" else "Unblock ${Fmt.firstName(u.name)}", onBlock,
                    kind = Btn.Text, height = 44.dp, fontSize = 15, hPad = 4.dp,
                )
            }
        },
        confirmButton = {
            NdButton("Save", { onSave(name.trim(), mobile, email) }, height = 48.dp, fontSize = 15, enabled = name.isNotBlank(), busy = busy)
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
fun RiderProfileContent(v: RiderProfileView, a: RiderProfileActions) {
    NdPage(top = 44.dp, gap = 12.dp, bottomBar = {
        NdBottomBar {
            NdPill(
                "Call", Nd.field, Nd.ink, a.call, Modifier.weight(1f).alpha(if (v.canCall) 1f else .5f),
                height = 56.dp, hPad = 20.dp, fontSize = 16, icon = NdIcons.phone, iconStroke = 2.4f,
            )
            NdPill("Book for ${v.first}", Nd.coral, Nd.white, a.book, Modifier.weight(1.43f), height = 56.dp, hPad = 20.dp, fontSize = 16, icon = NdIcons.plus, iconStroke = 2.4f)
        }
    }) {
        NdBackHeader("", null, a.back) {
            if (v.blocked != null) NdIconButton(NdIcons.edit, "Edit ${v.first}", a.edit)
        }
        Hero(Nd.indigoSoft, NdShapes.puffy, Nd.indigo, .35f, 12.dp) {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                BlobText(NdShapes.puffy, 68.dp, Nd.indigo, Nd.white, v.initials)
                Column(Modifier.weight(1f)) {
                    T(v.name, nd(24, 1000, Nd.indigoInk, 28), ellipsis = true)
                    T(v.phoneLine, nd(14, 700, Nd.indigoInk), ellipsis = true)
                    T(v.since, nd(13, 700, Nd.indigoInk), ellipsis = true)
                }
            }
            if (v.chips.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                v.chips.forEach { ch ->
                    Row(
                        Modifier.height(30.dp).clip(RoundedCornerShape(10.dp)).background(Nd.bg).padding(horizontal = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically,
                    ) {
                        NdIcon(ch.icon, 16.dp, Nd.ink)
                        T(ch.text, nd(13, 800, Nd.ink), maxLines = 1)
                    }
                }
            }
        }
        if (v.sos) NdGroup {
            NdGroupRow(
                0, 1, "Open SOS", "Look at it now", minHeight = 64.dp, bg = Nd.redSoft,
                leading = { BlobIcon(NdShapes.burst, 40.dp, Nd.red, NdIcons.warning, 20.dp, Nd.white) }, onClick = a.sos,
            )
        }
        if (v.places.isNotEmpty()) {
            NdLabel("Saved places", modifier = Modifier.padding(horizontal = 4.dp))
            NdGroup {
                v.places.forEachIndexed { i, p ->
                    NdGroupRow(i, v.places.size, p.title, p.sub, leading = { BlobIcon(NdShapes.gem, 40.dp, Nd.chip, p.icon, 20.dp, Nd.ink) })
                }
            }
        }
        if (v.recent.isNotEmpty()) {
            NdLabel("Recent trips", modifier = Modifier.padding(horizontal = 4.dp))
            NdGroup {
                v.recent.forEachIndexed { i, t ->
                    NdGroupRow(i, v.recent.size, t.title, t.sub, trailing = { NdIcon(NdIcons.chevronRight, 20.dp, Nd.inkSoft) }, onClick = { a.trip(t) })
                }
            }
        }
        if (v.places.isEmpty() && v.recent.isEmpty() && !v.sos) NdGroup { EmptyRow("No trips yet", NdIcons.board) }
    }
}

// ---------------------------------------------------------------------------------------------
// 53 Add a rider (the Android contact picker fills the form)

data class AddRiderView(val name: String, val phone: String, val canAdd: Boolean, val busy: Boolean = false)

class AddRiderActions(
    val back: () -> Unit = {},
    val name: (String) -> Unit = {},
    val phone: (String) -> Unit = {},
    val pick: () -> Unit = {},
    val add: () -> Unit = {},
)

@Composable
fun AddRiderScreen() {
    val nav = LocalNavigator.current
    val context = LocalContext.current
    val run = rememberRunner()
    val scope = rememberCoroutineScope()
    var name by rememberSaveable { mutableStateOf("") }
    var phone by rememberSaveable { mutableStateOf("") }
    var asked by rememberSaveable { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val uri = res.data?.data ?: return@rememberLauncherForActivityResult
        scope.launch {
            ContactPicker.read(context, uri)?.let { p ->
                name = p.name
                phone = Fmt.phone(p.phone).ifBlank { p.phone }
            }
        }
    }
    // The canvas opens the contact picker straight away; the form waits behind it.
    LaunchedEffect(Unit) {
        if (!asked) { asked = true; runCatching { pick.launch(ContactPicker.intent()) } }
    }
    AddRiderContent(
        AddRiderView(name, phone, name.isNotBlank() && phone.count { it.isDigit() } >= 7, run.busy),
        AddRiderActions(
            back = { nav.back() },
            name = { name = it.take(60) },
            phone = { phone = it.take(20) },
            pick = { runCatching { pick.launch(ContactPicker.intent()) } },
            add = {
                val full = name.trim()
                run.run("${Fmt.firstName(full)} added") {
                    val u = Api.createUser(
                        Api.NewUser(firstName = full.substringBefore(' '), lastName = full.substringAfter(' ', "").trim(), phone = Fmt.toE164(phone), role = "rider"),
                    )
                    nav.replaceTop(RiderProfile(userId = u.id, phone = u.phone))
                }
            },
        ),
    )
}

@Composable
fun AddRiderContent(v: AddRiderView, a: AddRiderActions) {
    NdPage(top = 44.dp, gap = 10.dp, bottomSpace = 40.dp) {
        NdBackHeader("Add a rider", null, a.back)
        NdInputField("Name", v.name, a.name, "Type or pick a contact", NdIcons.person)
        NdInputField("Mobile", v.phone, a.phone, "021 …", NdIcons.phone, type = KeyboardType.Phone)
        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NdButton("Contacts", a.pick, Modifier.weight(1f), kind = Btn.Field, height = 52.dp, fontSize = 16, icon = NdIcons.people)
            NdButton("Add rider", a.add, Modifier.weight(1.6f), height = 52.dp, fontSize = 16, enabled = v.canAdd, busy = v.busy)
        }
        T(
            "Only the contact you pick is shared with Nova Desk. They can book by phone now, and in the app later with the same number.",
            nd(13, 600, Nd.inkSoft, 18), Modifier.padding(horizontal = 4.dp),
        )
    }
}
