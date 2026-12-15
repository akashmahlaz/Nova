@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.nova.admin.feature

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nova.admin.data.*
import com.nova.admin.navigation.*
import com.nova.admin.platform.CallControl
import com.nova.admin.platform.Notifier
import com.nova.admin.platform.Ringing
import com.nova.admin.ui.nd.*
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay

// Answering, missing and declining --------------------------------------------------------------

/** Picks up (when Android lets Nova Desk), opens a booking for [phone] and goes to [then]. */
internal fun answerCall(
    context: Context,
    phone: String,
    info: CallerInfo?,
    typedName: String,
    then: Route = Pickup("pickup"),
    seedPickup: String = "",
    seedDropoff: String = "",
    navigate: (Route) -> Unit,
) {
    Notifier.clearIncomingCall(context)
    CallControl.pickUp(context)
    val number = info?.phone ?: phone
    if (CallDraft.callerPhone != number || !CallDraft.active) CallDraft.startCall(number)
    CallDraft.callerName = info?.account?.name?.takeIf { it.isNotBlank() } ?: typedName.trim()
    CallDraft.caller = info
    CallDraft.seedPickup = seedPickup
    CallDraft.seedDropoff = seedDropoff
    navigate(then)
}

/** "Missed it": stops the ringing card and logs a missed call so it shows for a call back. */
internal fun missedCall(context: Context, phone: String, name: String?, note: String? = null) {
    Notifier.clearIncomingCall(context)
    CallLog.launchLog(LogCallRequest(phone = phone, callerName = name?.ifBlank { null }, direction = "in", outcome = "missed", note = note))
}

/** The red button: rejects the call where Android allows it, then logs it as missed. */
internal fun declineCall(context: Context, phone: String, name: String?) {
    val ended = CallControl.decline(context)
    missedCall(context, phone, name, if (ended) "Declined" else null)
}

/** A caller's past trips, grouped by route, most used first. */
class UsualTrip(val pickup: String, val dropoff: String, val times: Int, val lastAt: String, val fareCents: Long, val currency: String)

internal fun CallerInfo.usualTrips(): List<UsualTrip> =
    recentTrips.filter { it.pickupName.isNotBlank() && it.dropoffName.isNotBlank() }
        .groupBy { it.pickupName to it.dropoffName }
        .map { (k, list) ->
            val last = list.maxBy { it.createdAt }
            UsualTrip(k.first, k.second, list.size, last.createdAt, last.fareCents, last.currency)
        }
        .sortedWith(compareByDescending<UsualTrip> { it.times }.thenByDescending { it.lastAt })

private fun landlineRegion(e164: String): String? = when {
    !Fmt.isLandline(e164) -> null
    e164.startsWith("+644") -> "Wellington"
    e164.startsWith("+649") -> "Auckland"
    e164.startsWith("+643") -> "South Island"
    e164.startsWith("+647") -> "Waikato and Bay of Plenty"
    e164.startsWith("+646") -> "Lower North Island"
    else -> null
}

// 12 Incoming call · 13 New caller -----------------------------------------------------------

@Composable
fun IncomingScreen(key: Incoming) {
    val nav = LocalNavigator.current
    val context = LocalContext.current
    val preloaded = Ringing.info?.takeIf { Ringing.phone == key.phone }
    val caller = rememberLoad(key.phone) { Api.caller(key.phone) }
    val info = caller.data ?: preloaded
    val opened = remember { if (Ringing.phone == key.phone) Ringing.since else System.currentTimeMillis() }
    var seconds by remember { mutableLongStateOf(0L) }
    LaunchedEffect(opened) { while (true) { seconds = (System.currentTimeMillis() - opened) / 1000; delay(1000) } }
    val name = info?.account?.name?.takeIf { it.isNotBlank() } ?: key.name
    fun answer(then: Route = Pickup("pickup"), from: String = "", to: String = "") =
        answerCall(context, key.phone, info, key.name, then, from, to) { nav.replaceTop(it) }
    val decline: () -> Unit = { declineCall(context, info?.phone ?: key.phone, name); nav.back() }
    if (info?.known == true || key.name.isNotBlank()) {
        IncomingKnownContent(
            name = name.ifBlank { Fmt.phone(key.phone) },
            phone = Fmt.phone(info?.phone ?: key.phone),
            chip = callerChip(info),
            seconds = seconds,
            usual = info?.usualTrips().orEmpty().take(2),
            onBack = { nav.back() },
            onUsual = { t -> answer(Pickup("pickup"), t.pickup, t.dropoff) },
            onDecline = decline,
            onAnswer = { answer() },
        )
    } else {
        IncomingNewContent(
            phone = info?.phone ?: key.phone,
            loading = info == null && caller.error == null,
            onDecline = decline,
            onMissed = { missedCall(context, info?.phone ?: key.phone, null); nav.back() },
            onAnswer = { answer() },
        )
    }
}

private fun callerChip(info: CallerInfo?): String {
    if (info == null) return "Looking up their trips…"
    val role = when (info.account?.role) { "driver" -> "Driver"; "admin" -> "Nova team"; null -> "Caller"; else -> "Rider" }
    return listOfNotNull(
        role,
        info.tripsCount.takeIf { it > 0 }?.let { "$it trip${if (it == 1L) "" else "s"}" },
        info.lastCall?.let { "last called ${Fmt.ago(it.startedAt)}" },
        "blocked".takeIf { info.account?.deactivated == true },
        "open SOS".takeIf { info.openSos },
    ).joinToString(" · ")
}

@Composable
fun IncomingKnownContent(
    name: String,
    phone: String,
    chip: String,
    seconds: Long,
    usual: List<UsualTrip>,
    onBack: () -> Unit,
    onUsual: (UsualTrip) -> Unit,
    onDecline: () -> Unit,
    onAnswer: () -> Unit,
) {
    Box(Modifier.fillMaxSize().background(Nd.coralSoft)) {
        BackBlob(NdShapes.cookie, 560.dp, Nd.bg, Alignment.TopStart, (-85).dp, 70.dp, .35f)
        if (LocalNdPreview.current) NdStatusBar(Nd.coralInk)
        Row(
            Modifier.ndTop(16.dp).padding(horizontal = 24.dp).fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            NdRoundButton(NdIcons.back, "Back to the desk", Nd.white.copy(alpha = .35f), Nd.coralInk, 48.dp, 48.dp, 999.dp, 22.dp, 2.4f, onBack)
            NdPill(
                "NOVA LINE · RINGING ${Fmt.clock(seconds)}", Nd.coral, Nd.white, {}, height = 36.dp, hPad = 14.dp, fontSize = 13,
                icon = NdIcons.phone, iconSize = 16.dp, iconStroke = 2.4f, tracking = .4f,
            )
        }
        Column(Modifier.ndTop(96.dp).fillMaxWidth().padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(184.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.fillMaxSize().ndPulse().clip(CircleShape).background(Nd.coral))
                Box(Modifier.fillMaxSize().ndPulse(second = true).clip(CircleShape).background(Nd.coral))
                Blob(NdShapes.puffy, 184.dp, Nd.indigoSoft, Modifier.ndSpin())
                T(Fmt.initials(name), nd(64, 1000, Nd.indigoInk, tracking = -1))
            }
            T(name, nd(44, 1000, Nd.coralInk, 46, -0.8, align = TextAlign.Center), Modifier.padding(top = 20.dp), maxLines = 2)
            T(phone, nd(17, 600, Nd.coralInk), Modifier.padding(top = 6.dp))
            Row(
                Modifier.padding(top = 12.dp).height(32.dp).clip(CircleShape).background(Nd.indigoSoft).padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                NdIcon(NdIcons.star, 14.dp, Nd.indigoInk)
                T(chip, nd(13, 800, Nd.indigoInk), ellipsis = true)
            }
        }
        if (usual.isNotEmpty()) Column(Modifier.ndTop(476.dp).fillMaxWidth().padding(horizontal = 16.dp)) {
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(32.dp)).background(Nd.bg).padding(16.dp),
            ) {
                T("ANSWER AND BOOK THEIR USUAL", nd(13, 900, Nd.inkSoft, tracking = .6), Modifier.padding(start = 4.dp, end = 4.dp, bottom = 10.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    usual.forEachIndexed { i, t ->
                        val first = i == 0
                        val ink = if (first) Nd.indigoInk else Nd.ink
                        Row(
                            Modifier.fillMaxWidth().height(56.dp).clip(RoundedCornerShape(18.dp)).background(if (first) Nd.indigoSoft else Nd.chipLight)
                                .clickable(role = Role.Button) { onUsual(t) }.padding(horizontal = 14.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            NdIcon(if (first) NdIcons.home else NdIcons.history, 20.dp, ink)
                            Column(Modifier.weight(1f)) {
                                T("${t.pickup} → ${t.dropoff}", nd(15, 900, ink), ellipsis = true)
                                T(
                                    "${if (t.times == 1) "Once" else "${t.times} times"} · last ${Fmt.dayTime(t.lastAt)}",
                                    nd(12, 600, if (first) ink else Nd.inkSoft), ellipsis = true,
                                )
                            }
                            NdIcon(NdIcons.chevronRight, 18.dp, ink)
                        }
                    }
                }
            }
        }
        Row(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = callBottom(32.dp)),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                NdRoundButton(NdIcons.hangup, "Decline call", Nd.red, Nd.white, 80.dp, 80.dp, 999.dp, 32.dp, onClick = onDecline)
                NdPill("Answer", Nd.green, Nd.bg, onAnswer, Modifier.weight(1f), height = 80.dp, fontSize = 20, weight = 1000, radius = 28.dp, icon = NdIcons.phone, iconSize = 26.dp, iconStroke = 2.4f, gap = 10.dp)
        }
    }
}

@Composable
fun IncomingNewContent(phone: String, loading: Boolean, onDecline: () -> Unit, onMissed: () -> Unit, onAnswer: () -> Unit) {
    val landline = Fmt.isLandline(phone)
    Box(Modifier.fillMaxSize().background(Nd.indigoSoft)) {
        BackBlob(NdShapes.flower, 520.dp, Nd.bg, Alignment.TopStart, (-65).dp, 60.dp, .5f)
        if (LocalNdPreview.current) NdStatusBar(Nd.indigoInk)
        Column(
            Modifier.ndTop(80.dp).fillMaxWidth().padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(Modifier.size(120.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.fillMaxSize().ndPulse().clip(CircleShape).background(Nd.indigo))
                BlobIcon(NdShapes.puffy, 120.dp, Nd.indigo, NdIcons.deskPhone, 52.dp, Nd.white, modifier = Modifier.ndSpin())
            }
            T("NEW CALLER · NOVA LINE", nd(13, 900, Nd.indigoInk, tracking = 1), Modifier.padding(top = 8.dp))
            T(Fmt.phone(phone), nd(40, 1000, Nd.indigoInk, 44, -1, wide = true, align = TextAlign.Center))
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                NewChip(if (landline) NdIcons.deskPhone else NdIcons.phone, listOfNotNull(if (landline) "Landline" else "Mobile", landlineRegion(phone)).joinToString(" · "))
                NewChip(NdIcons.history, if (loading) "Checking…" else "Never called before")
            }
        }
        Column(
                Modifier.ndTop(430.dp).padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Nd.bg).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    NdIcon(NdIcons.sparkle, 18.dp, Nd.coral)
                    T("Nova Desk will handle this caller", nd(14, 900, Nd.coral))
                }
                if (landline) T("Landlines can't get texts. Call them back when the driver is outside and read out the plate.", nd(14, 600, Nd.ink, 19))
                else T("Mobiles get the driver's name and plate by text once a driver takes the trip.", nd(14, 600, Nd.ink, 19))
                T("Ask their name first. It goes on the booking.", nd(13, 600, Nd.inkSoft, 18))
        }
        Row(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = 32.dp, end = 32.dp, bottom = callBottom(56.dp)),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                NdRoundButton(NdIcons.hangup, "Decline", Nd.red, Nd.white, 72.dp, 72.dp, 999.dp, 30.dp, onClick = onDecline)
                NdPill("Missed it", Nd.bg, Nd.ink, onMissed, height = 52.dp, hPad = 18.dp, icon = NdIcons.close, iconSize = 18.dp)
                NdRoundButton(NdIcons.phone, "Answer", Nd.green, Nd.white, 96.dp, 72.dp, 28.dp, 32.dp, 2.4f, onAnswer)
        }
    }
}

@Composable
private fun NewChip(icon: NdIconData, text: String) {
    Row(
        Modifier.height(30.dp).clip(CircleShape).background(Nd.bg).padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NdIcon(icon, 16.dp, Nd.indigoInk)
        T(text, nd(13, 800, Nd.indigoInk), ellipsis = true)
    }
}

/** Space under the call buttons: the canvas' gap, or the gesture area plus the same gap. */
@Composable
private fun callBottom(gap: Dp): Dp {
    if (LocalNdPreview.current) return gap
    val nav = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    return if (nav > 0.dp) nav + (gap - 12.dp).coerceAtLeast(12.dp) else gap
}

// 50 Lock-screen call -------------------------------------------------------------------------

private val lockTime = DateTimeFormatter.ofPattern("h:mm", Locale("en", "NZ"))
private val lockDate = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale("en", "NZ"))

/** True when a Bluetooth or wired headset is connected, so the call also rings there. */
internal fun headsetConnected(context: Context): Boolean {
    val am = context.getSystemService(AudioManager::class.java) ?: return false
    val kinds = setOf(
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_WIRED_HEADSET,
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_BLE_HEADSET,
    )
    return am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { it.type in kinds }
}

/** What the lock-screen card shows about the caller. */
class LockCaller(val name: String, val phone: String, val usual: UsualTrip?, val trips: Long)

internal fun lockCaller(phone: String, fallbackName: String, info: CallerInfo?) = LockCaller(
    name = info?.account?.name?.takeIf { it.isNotBlank() } ?: fallbackName,
    phone = phone,
    usual = info?.usualTrips()?.firstOrNull(),
    trips = info?.tripsCount ?: 0,
)

@Composable
fun LockCallContent(
    c: LockCaller,
    seconds: Long,
    now: LocalDateTime,
    headset: Boolean,
    onAnswer: () -> Unit,
    onDecline: () -> Unit,
    onText: (String) -> Unit,
) {
    val preview = LocalNdPreview.current
    val landline = Fmt.isLandline(c.phone)
    Box(Modifier.fillMaxSize().background(Nd.chipLight)) {
        BackBlob(NdShapes.cookie, 520.dp, Nd.coralSoft, Alignment.TopStart, (-170).dp, (-120).dp, .55f)
        BackBlob(NdShapes.puffy, 420.dp, Nd.indigoSoft, Alignment.BottomEnd, 190.dp, (-60).dp, .6f)
        if (preview) {
            NdStatusBar()
            Row(
                Modifier.padding(start = 22.dp, end = 22.dp, top = 12.dp).height(28.dp).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                T("12:18", nd(14, 800, Nd.ink, wide = true))
                Spacer(Modifier.weight(1f))
                NdIcon(NdIcons.wifi, 16.dp, Nd.ink)
                T("5G", nd(12, 800, Nd.ink))
                Box(Modifier.size(26.dp, 14.dp))
            }
        }
        Column(Modifier.ndTop(8.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            NdIcon(NdIcons.lock, 18.dp, Nd.inkSoft)
            T(now.format(lockTime), nd(72, 1000, Nd.ink, 76, -2, wide = true))
            T(now.format(lockDate), nd(15, 800, Nd.inkSoft, 20))
        }
        Column(Modifier.ndTop(150.dp).fillMaxWidth().padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            val card = RoundedCornerShape(36.dp)
            Column(
                Modifier.fillMaxWidth().ndShadow(card, 12.dp, 36.dp, .14f).clip(card).background(Nd.white).padding(18.dp)
                    .semantics { contentDescription = "Incoming call on the Nova line from ${c.name}" },
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp)) {
                        Box(Modifier.requiredSize(22.dp).align(Alignment.Center).ndPulse().clip(CircleShape).background(Nd.coral))
                        Box(Modifier.fillMaxSize().clip(CircleShape).background(Nd.coral))
                    }
                    T("NOVA LINE · RINGING", nd(12, 900, Nd.coral, 16, .8))
                    Spacer(Modifier.weight(1f))
                    T(Fmt.clock(seconds), nd(13, 900, Nd.inkSoft, wide = true))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    BlobText(NdShapes.puffy, 68.dp, Nd.indigoSoft, Nd.indigoInk, Fmt.initials(c.name))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        T(c.name, nd(28, 1000, Nd.ink, 32), ellipsis = true)
                        T("${Fmt.phone(c.phone)} · ${if (landline) "landline" else "mobile"}", nd(14, 700, Nd.inkSoft, 18, wide = true), ellipsis = true)
                    }
                }
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Nd.indigoSoft).padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    T(if (c.usual != null) "USUAL TRIP" else "CALLER", nd(12, 900, Nd.indigoInk, 16, .8), Modifier.alpha(.8f))
                    T(c.usual?.let { "${it.pickup} → ${it.dropoff}" } ?: if (c.trips > 0) "Rides with Nova" else "Never called before", nd(17, 1000, Nd.indigoInk, 22), ellipsis = true)
                    T(
                        c.usual?.let { "About ${Fmt.money(it.fareCents, it.currency)} · ${c.trips} trip${if (c.trips == 1L) "" else "s"}" }
                            ?: "Answer to see their details",
                        nd(13, 700, Nd.indigoInk, 18), ellipsis = true,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    NdIcon(NdIcons.lock, 16.dp, Nd.inkSoft)
                    T("Full addresses show after you unlock", nd(13, 700, Nd.inkSoft, 18))
                }
            }
            if (headset) Row(
                Modifier.padding(top = 28.dp).height(26.dp).clip(CircleShape).background(Nd.white).padding(horizontal = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                NdIcon(NdIcons.headset, 14.dp, Nd.ink)
                T("Ringing on your headset", nd(12, 900, Nd.ink))
            }
        }
        if (!landline) Column(Modifier.ndTop(500.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                NdLabel("Or text back")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NdOutlineChip("Calling you in 2 min", NdIcons.timer) { onText("Nova Taxis here. We'll call you back in 2 minutes.") }
                    NdOutlineChip("Line busy", NdIcons.message) { onText("Nova Taxis here. Our line is busy, we'll call you straight back.") }
                }
        }
        Row(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = callBottom(40.dp)),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    NdRoundButton(NdIcons.hangup, "Decline", Nd.red, Nd.white, 76.dp, 76.dp, 999.dp, 30.dp, onClick = onDecline)
                    T("Decline", nd(13, 800, Nd.ink))
                }
                Box(
                    Modifier.weight(1f).height(76.dp).clip(CircleShape).background(Nd.green).clickable(role = Role.Button, onClick = onAnswer),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(Modifier.align(Alignment.CenterStart).padding(start = 22.dp).size(40.dp).ndPulse().clip(CircleShape).background(Nd.white))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        NdIcon(NdIcons.phone, 26.dp, Nd.white, 2.4f)
                        T("Answer", nd(19, 1000, Nd.white))
                    }
                }
        }
    }
}
