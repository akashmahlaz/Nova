@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.nova.admin.feature

import android.Manifest
import android.app.role.RoleManager
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.nova.admin.data.Api
import com.nova.admin.data.DeskPrefs
import com.nova.admin.data.Fmt
import com.nova.admin.data.SessionStore
import com.nova.admin.data.rememberLoad
import com.nova.admin.navigation.*
import com.nova.admin.platform.Notifier
import com.nova.admin.ui.components.rememberRunner
import com.nova.admin.ui.nd.*

private val h1Setup = nd(30, 1000, Nd.ink, 34, -0.8)
private val pSetup = nd(16, 600, Nd.inkSoft, 22)

/** The four set-up steps share this frame: step line, headline, intro, then the step's content. */
@Composable
private fun SetupFrame(
    step: Int,
    title: String,
    body: String,
    gap: Int,
    back: String,
    onBack: () -> Unit,
    next: String,
    onNext: () -> Unit,
    nextIcon: NdIconData? = null,
    busy: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    NdPage(
        top = 44.dp, gap = gap.dp,
        bottomBar = {
            NdBottomBar {
                NdButton(back, onBack, kind = Btn.Text, fontSize = 16)
                NdButton(next, onNext, Modifier.weight(1f), icon = nextIcon, busy = busy)
            }
        },
    ) {
        NdStepHeader(step)
        T(title, h1Setup)
        T(body, pSetup)
        content()
    }
}

// 7 Where calls ring ---------------------------------------------------------------------------

@Composable
fun Onboard1Screen() {
    val nav = LocalNavigator.current
    val run = rememberRunner()
    Onboard1Content(
        selected = DeskPrefs.callRouting,
        onPick = { v ->
            if (v == "app") run.say("Ringing in Nova Desk needs the Nova phone line, which isn't set up yet. Calls ring on this phone for now.")
            else DeskPrefs.saveCallRouting(v)
        },
        onNext = { nav.go(Onboard2) },
    )
}

private class RouteOption(val key: String, val shape: NdPolygon, val icon: NdIconData, val title: String, val body: String, val badge: String? = null)

private val routeOptions = listOf(
    RouteOption("app", NdShapes.puffy, NdIcons.headset, "Ring in Nova Desk", "Answer over the internet. Shared queue, so a call never rings out while you're busy.", "Best for a team"),
    RouteOption("forward", NdShapes.gem, NdIcons.deskPhone, "Forward the office line", "Calls to the office phone come here when no one picks up in 3 rings."),
    RouteOption("sim", NdShapes.cookie, NdIcons.phone, "Use this phone's SIM", "Calls ring as normal. Nova Desk shows the caller's card on top."),
)

@Composable
fun Onboard1Content(selected: String, onPick: (String) -> Unit, onNext: () -> Unit) {
    SetupFrame(
        1, "How should calls reach you?", "Callers keep dialling the same Nova number. You choose where it rings.", 16,
        "Skip for now", onNext, "Continue", onNext,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            routeOptions.forEach { o -> RouteCard(o, o.key == selected) { onPick(o.key) } }
        }
    }
}

@Composable
private fun RouteCard(o: RouteOption, on: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(28.dp)
    val ink = if (on) Nd.coralInk else Nd.ink
    Row(
        Modifier.fillMaxWidth().clip(shape).background(if (on) Nd.coralSoft else Nd.card)
            .then(if (on) Modifier.border(2.5.dp, Nd.coral, shape) else Modifier)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BlobIcon(o.shape, 48.dp, if (on) Nd.bg else Nd.field, o.icon, 24.dp, if (on) Nd.coral else Nd.ink)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            if (o.badge != null) Box(Modifier.height(24.dp).clip(CircleShape).background(Nd.volt).padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
                T(o.badge, nd(11, 900, Nd.voltInk))
            }
            T(o.title, nd(16, 900, ink, 20))
            T(o.body, nd(13, 600, ink, 17), Modifier.alpha(.85f))
        }
        NdRadio(on)
    }
}

// 8 Permissions --------------------------------------------------------------------------------

/** What the four switches on step 2 show. */
data class SetupPermissions(val calls: Boolean, val answer: Boolean, val alerts: Boolean, val record: Boolean)

@Composable
fun Onboard2Screen() {
    val nav = LocalNavigator.current
    val context = LocalContext.current
    val run = rememberRunner()
    var tick by remember { mutableIntStateOf(0) }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { tick++ }
    val roleLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { tick++ }
    val answerLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { tick++ }
    val roleManager = remember { if (Build.VERSION.SDK_INT >= 29) context.getSystemService(RoleManager::class.java) else null }
    val hasRole = remember(tick) { Build.VERSION.SDK_INT < 29 || roleManager?.isRoleHeld(RoleManager.ROLE_CALL_SCREENING) == true }
    val notifOk = remember(tick) { Notifier.canNotify(context) }
    val fullScreenOk = remember(tick) { Notifier.canFullScreen(context) }
    val answerOk = remember(tick) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.ANSWER_PHONE_CALLS) == PackageManager.PERMISSION_GRANTED
    }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycle) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) tick++ }
        lifecycle.lifecycle.addObserver(obs)
        onDispose { lifecycle.lifecycle.removeObserver(obs) }
    }
    fun askCalls() {
        if (Build.VERSION.SDK_INT >= 29 && roleManager != null && roleManager.isRoleAvailable(RoleManager.ROLE_CALL_SCREENING)) {
            roleLauncher.launch(roleManager.createRequestRoleIntent(RoleManager.ROLE_CALL_SCREENING))
        }
    }
    fun askAlerts() {
        when {
            !notifOk && Build.VERSION.SDK_INT >= 33 -> notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            !fullScreenOk -> Notifier.openFullScreenSettings(context)
        }
    }
    fun askAnswer() = answerLauncher.launch(Manifest.permission.ANSWER_PHONE_CALLS)
    Onboard2Content(
        SetupPermissions(calls = hasRole, answer = answerOk, alerts = notifOk && fullScreenOk, record = DeskPrefs.recordCalls),
        onCalls = { if (!hasRole) askCalls() },
        onAnswer = { if (!answerOk) askAnswer() },
        onAlerts = { if (!(notifOk && fullScreenOk)) askAlerts() },
        onRecord = { run.say("Call recording stays off until Bhavya decides. Callers would hear a notice first.") },
        onBack = { nav.back() },
        onNext = {
            when {
                !hasRole -> askCalls()
                !notifOk && Build.VERSION.SDK_INT >= 33 -> askAlerts()
                !answerOk -> askAnswer()
                else -> nav.go(Onboard3)
            }
        },
        allOn = hasRole && notifOk && answerOk,
    )
}

@Composable
fun Onboard2Content(
    p: SetupPermissions,
    onCalls: () -> Unit,
    onAnswer: () -> Unit,
    onAlerts: () -> Unit,
    onRecord: () -> Unit,
    onBack: () -> Unit,
    onNext: () -> Unit,
    allOn: Boolean = false,
) {
    SetupFrame(
        2, "Let Nova Desk do its job", "You can change any of these later in Settings.", 16,
        "Back", onBack, if (allOn) "Continue" else "Allow and continue", onNext,
    ) {
        NdGroup {
            PermissionRow(0, NdShapes.puffy, Nd.indigoSoft, NdIcons.phone, Nd.indigoInk, "Calls", "Show who is calling and their trips", p.calls, onCalls)
            PermissionRow(1, NdShapes.gem, Nd.indigoSoft, NdIcons.mic, Nd.indigoInk, "Microphone", "Talk to callers inside Nova Desk", p.answer, onAnswer)
            PermissionRow(2, NdShapes.cookie, Nd.coralSoft, NdIcons.bell, Nd.coralInk, "Alerts, even on silent", "Rings for calls and driver SOS alerts", p.alerts, onAlerts)
            PermissionRow(3, NdShapes.flower, Nd.chip, NdIcons.radio, Nd.ink, "Record calls", "Callers hear that calls are recorded", p.record, onRecord)
        }
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Nd.coralSoft).padding(horizontal = 14.dp, vertical = 12.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
                NdIcon(NdIcons.info, 22.dp, Nd.coral)
                T("Driver SOS alerts always ring loud. A driver in trouble needs someone to see it.", nd(13, 700, Nd.ink, 18), Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun PermissionRow(i: Int, shape: NdPolygon, fill: Color, icon: NdIconData, ink: Color, title: String, body: String, on: Boolean, onClick: () -> Unit) {
    NdGroupRow(
        i, 4, title, body, minHeight = 76.dp,
        leading = { BlobIcon(shape, 44.dp, fill, icon, 22.dp, ink) },
        trailing = { NdSwitch(on) },
        onClick = onClick,
    )
}

// 9 Your desk ----------------------------------------------------------------------------------

@Composable
fun Onboard3Screen() {
    val nav = LocalNavigator.current
    val me = SessionStore.user
    val areas = rememberLoad { Api.serviceAreas().filter { it.active }.map { it.name } }
    var greeting by rememberSaveable { mutableStateOf(DeskPrefs.greeting.ifBlank { "Nova Taxis, ${Fmt.firstName(me?.name ?: "")} speaking" }) }
    var picked by rememberSaveable { mutableStateOf(DeskPrefs.areas) }
    var start by rememberSaveable { mutableStateOf(DeskPrefs.shiftStart) }
    var end by rememberSaveable { mutableStateOf(DeskPrefs.shiftEnd) }
    var cash by rememberSaveable { mutableStateOf(DeskPrefs.takeCash) }
    var picking by remember { mutableStateOf<String?>(null) }
    Onboard3Content(
        greeting = greeting, onGreeting = { greeting = it.take(80) },
        areas = areas.data ?: picked, loadingAreas = areas.data == null && areas.error == null,
        picked = picked, onArea = { a -> picked = if (a in picked) picked - a else picked + a },
        start = start, end = end, onPickTime = { picking = it },
        cash = cash, onCash = { cash = !cash },
        onBack = { nav.back() },
        onNext = {
            DeskPrefs.saveGreeting(greeting.trim()); DeskPrefs.saveAreas(picked); DeskPrefs.setShift(start, end); DeskPrefs.saveTakeCash(cash)
            nav.go(Onboard4)
        },
    )
    picking?.let { which ->
        val initial = (if (which == "start") start else end).split(":").map { it.toIntOrNull() ?: 0 }
        TimeDialog(initial[0], initial.getOrElse(1) { 0 }, onDismiss = { picking = null }) { h, m ->
            val v = "%02d:%02d".format(h, m)
            if (which == "start") start = v else end = v
            picking = null
        }
    }
}

@Composable
fun Onboard3Content(
    greeting: String,
    onGreeting: (String) -> Unit,
    areas: List<String>,
    loadingAreas: Boolean,
    picked: List<String>,
    onArea: (String) -> Unit,
    start: String,
    end: String,
    onPickTime: (String) -> Unit,
    cash: Boolean,
    onCash: () -> Unit,
    onBack: () -> Unit,
    onNext: () -> Unit,
) {
    SetupFrame(3, "Set up your desk", "So callers hear the right name, and you only see your area.", 12, "Back", onBack, "Continue", onNext) {
        GreetingField(greeting, onGreeting)
        NdLabel("Your area")
        FlowRow(horizontalArrangement = ndChipGap, verticalArrangement = ndChipGap) {
            when {
                areas.isNotEmpty() -> areas.forEach { a -> NdChip(a, a in picked, { onArea(a) }) }
                loadingAreas -> T("Loading areas…", nd(14, 700, Nd.inkSoft, 36))
                else -> T("No areas are switched on yet. You'll see every trip.", nd(14, 700, Nd.inkSoft, 20))
            }
        }
        NdLabel("Today's shift")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NdField("Starts", Modifier.weight(1f), leading = NdIcons.clock, onClick = { onPickTime("start") }) {
                T(twelveHour(start), nd(16, 700, Nd.ink, 22), ellipsis = true)
            }
            NdField("Ends", Modifier.weight(1f), onClick = { onPickTime("end") }) {
                T(twelveHour(end), nd(16, 700, Nd.ink, 22), ellipsis = true)
            }
        }
        NdGroup {
            NdGroupRow(
                0, 1, "Take cash bookings", "Drivers collect the fare in the car", minHeight = 68.dp,
                leading = { BlobIcon(NdShapes.gem, 40.dp, Nd.voltSoft, NdIcons.cash, 20.dp, Nd.voltSoftInk) },
                trailing = { NdSwitch(cash) },
                onClick = onCash,
            )
        }
    }
}

/** "Callers hear" field: shows the greeting in quotes; tap to edit it in place. */
@Composable
private fun GreetingField(value: String, onChange: (String) -> Unit) {
    var editing by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val style = nd(16, 700, Nd.ink, 22)
    NdField("Callers hear", Modifier.fillMaxWidth(), leading = NdIcons.headset, trailing = NdIcons.edit, onClick = { editing = true }) {
        if (editing) {
            BasicTextField(
                value, onChange, singleLine = true, textStyle = style, cursorBrush = SolidColor(Nd.coral),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { editing = false }),
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
            LaunchedEffect(Unit) { focus.requestFocus() }
        } else T("“$value”", style, ellipsis = true)
    }
}

@Composable
fun TimeDialog(hour: Int, minute: Int, onDismiss: () -> Unit, onPick: (Int, Int) -> Unit) {
    val state = rememberTimePickerState(initialHour = hour, initialMinute = minute, is24Hour = false)
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = { onPick(state.hour, state.minute) }) { Text("OK") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
        text = { TimePicker(state = state) },
    )
}

// 10 Practice call -----------------------------------------------------------------------------

private val practiceSteps = listOf("Answer the call", "Find the pickup: Te Papa", "Pick a ride: Go", "Send it to a driver")

@Composable
fun Onboard4Screen() {
    val nav = LocalNavigator.current
    var done by rememberSaveable { mutableIntStateOf(0) }
    fun finish() { DeskPrefs.saveOnboarded(true); nav.reset(Desk) }
    Onboard4Content(done, onStep = { i -> if (i == done) done++ }, onSkip = ::finish, onStart = ::finish)
}

@Composable
fun Onboard4Content(done: Int, onStep: (Int) -> Unit, onSkip: () -> Unit, onStart: () -> Unit) {
    SetupFrame(
        4, "Try one call first", "A pretend booking, start to finish. Takes about a minute.", 14,
        "Skip", onSkip, "Start my shift", onStart, nextIcon = NdIcons.headset,
    ) {
        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(32.dp)).background(Nd.coral)) {
            Blob(
                NdShapes.cookie, 200.dp, Nd.white,
                Modifier.align(Alignment.TopEnd).offset(50.dp, (-60).dp).graphicsLayer { alpha = .14f },
            )
            Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                NdLabel("Practice call · nobody is charged", Nd.white, Modifier.alpha(.9f))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    BlobText(NdShapes.puffy, 56.dp, Nd.indigoSoft, Nd.indigoInk, "SM")
                    Column {
                        T("Sam, a pretend caller", nd(22, 1000, Nd.white, 26))
                        T("“Te Papa to the airport, please”", nd(14, 600, Nd.white))
                    }
                }
            }
        }
        NdGroup {
            practiceSteps.forEachIndexed { i, s ->
                NdGroupRow(
                    i, practiceSteps.size, s, minHeight = 52.dp,
                    leading = {
                        if (i < done) Box(Modifier.size(32.dp).clip(CircleShape).background(Nd.green), contentAlignment = Alignment.Center) {
                            NdIcon(NdIcons.check, 18.dp, Nd.white, 3f)
                        } else Box(Modifier.size(32.dp).border(2.dp, Nd.inkMute, CircleShape), contentAlignment = Alignment.Center) {
                            T("${i + 1}", nd(14, 900, Nd.ink))
                        }
                    },
                    onClick = { onStep(i) },
                )
            }
        }
    }
}
