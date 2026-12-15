@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.nova.admin.feature

import android.Manifest
import android.app.role.RoleManager
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.unit.sp
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.nova.admin.data.Api
import com.nova.admin.data.DeskPrefs
import com.nova.admin.data.Fmt
import com.nova.admin.data.SessionStore
import com.nova.admin.data.friendly
import com.nova.admin.data.rememberLoad
import com.nova.admin.navigation.*
import com.nova.admin.platform.Notifier
import com.nova.admin.ui.components.*
import com.nova.admin.ui.icons.NovaIcons
import com.nova.admin.ui.theme.Brand
import com.nova.admin.ui.theme.scheme
import com.nova.admin.ui.theme.type
import kotlinx.coroutines.delay

/** A full-bleed intro/onboarding page with a step label, headline, body and bottom actions. */
@Composable
private fun SetupPage(
    step: String?,
    title: String,
    body: String,
    primary: String,
    onPrimary: () -> Unit,
    secondary: String? = null,
    onSecondary: () -> Unit = {},
    busy: Boolean = false,
    enabled: Boolean = true,
    content: @Composable ColumnScope.() -> Unit = {},
) {
    Scaffold(containerColor = scheme.surface, bottomBar = {
        Box(Modifier.navigationBarsPadding()) {
            BottomAction(primary, enabled = enabled, busy = busy, secondary = secondary, onSecondary = onSecondary, onClick = onPrimary)
        }
    }) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).readableWidth()
                .padding(horizontal = 24.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (step != null) Text(step, style = type.labelLargeEmphasized, color = scheme.primary)
            Text(title, style = type.headlineMediumEmphasized)
            Text(body, style = type.bodyLarge, color = scheme.onSurfaceVariant)
            Spacer(Modifier.height(4.dp))
            content()
        }
    }
}

// 1 Welcome
@Composable
fun WelcomeScreen() {
    val nav = LocalNavigator.current
    Scaffold(containerColor = scheme.primaryContainer) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).padding(28.dp).readableWidth(),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Spacer(Modifier.height(24.dp))
            Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
                Box(
                    Modifier.size(120.dp).clip(MaterialShapes.SoftBurst.toShape()).background(scheme.primary),
                    contentAlignment = Alignment.Center,
                ) { Icon(NovaIcons.Phone, null, tint = scheme.onPrimary, modifier = Modifier.size(52.dp)) }
                Text("Nova Desk", style = type.displaySmallEmphasized, color = scheme.onPrimaryContainer)
                Text(
                    "Every call, every car, one desk. Made for the Nova Taxis dispatch team.",
                    style = type.titleLarge, color = scheme.onPrimaryContainer,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { nav.go(SignIn) }) { Text("Skip") }
                Button(onClick = { nav.go(Intro2) }, modifier = Modifier.weight(1f).heightIn(min = 56.dp)) { Text("Next", style = type.labelLargeEmphasized) }
            }
        }
    }
}

// 2 Intro: one call, four taps
@Composable
fun Intro2Screen() {
    val nav = LocalNavigator.current
    SetupPage(
        step = null,
        title = "One call. Four taps.",
        body = "Answer, confirm the pickup, pick a ride, send it. The caller hears the car and plate before they hang up.",
        primary = "Next", onPrimary = { nav.go(Intro3) },
        secondary = "Skip", onSecondary = { nav.go(SignIn) },
    ) {
        listOf(
            "“Kelburn Park, please”" to NovaIcons.PhoneIn,
            "Salamanca Rd gate" to NovaIcons.Pin,
            "Go · \$16.90" to NovaIcons.Car,
            "Rawiri said yes" to NovaIcons.Check,
        ).forEachIndexed { i, (label, icon) ->
            RowCard(label, leading = { ShapeIcon(icon, scheme.secondaryContainer, scheme.onSecondaryContainer) }, trailing = { Pill("${i + 1}", Tone.Brand) })
        }
    }
}

// 3 Intro: nothing slips through
@Composable
fun Intro3Screen() {
    val nav = LocalNavigator.current
    SetupPage(
        step = null,
        title = "Nothing slips through.",
        body = "Every driver live on the desk. Missed calls, late pickups and papers about to run out come to you first.",
        primary = "Get started", onPrimary = { nav.go(SignIn) },
    ) {
        RowCard("Missed call · 04 471 9032", "Call back", leading = { ShapeIcon(NovaIcons.Phone, scheme.errorContainer, scheme.onErrorContainer) })
        RowCard("A driver is waiting 5 min", "Rider not at pickup", leading = { ShapeIcon(NovaIcons.Clock, Brand.colors.cautionContainer, Brand.colors.caution) })
        RowCard("Car papers: 26 days left", "Remind the driver", leading = { ShapeIcon(NovaIcons.Doc, scheme.secondaryContainer, scheme.onSecondaryContainer) })
    }
}

// 4 Sign in
@Composable
fun SignInScreen(invite: Boolean = false) {
    val nav = LocalNavigator.current
    val run = rememberRunner()
    var channel by rememberSaveable { mutableIntStateOf(0) }
    var value by rememberSaveable { mutableStateOf("") }
    val email = channel == 0
    val valid = if (email) value.contains('@') && value.contains('.') else value.count { it.isDigit() } >= 8
    fun send() {
        if (!valid) return
        val dest = if (email) value.trim().lowercase() else Fmt.toE164(value)
        run.run { Api.sendCode(if (email) "email" else "phone", dest); nav.go(Verify(if (email) "email" else "phone", dest)) }
    }
    SetupPage(
        step = if (invite) "You're invited" else null,
        title = if (invite) "Accept your invite" else "Sign in to the desk",
        body = if (invite) "Bhavya invited your work email to Nova Desk as a dispatcher: take calls, book trips, send drivers. We'll email a code to check it's you."
        else "Use the work email or phone Nova Taxis invited. Only Nova Desk accounts can sign in here.",
        primary = if (email) "Email me a 6-digit code" else "Text me a 6-digit code",
        onPrimary = ::send, enabled = valid, busy = run.busy,
        secondary = if (invite) "Not me" else "I have an invite",
        onSecondary = { if (invite) nav.back() else nav.go(Invite) },
    ) {
        Segmented(listOf("Work email", "Phone"), channel, { channel = it; value = "" })
        OutlinedTextField(
            value = value, onValueChange = { value = it.take(80) },
            label = { Text(if (email) "Work email" else "Mobile number") },
            placeholder = { Text(if (email) "name@novataxis.co.nz" else "021 …") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = if (email) KeyboardType.Email else KeyboardType.Phone, imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { send() }),
            modifier = Modifier.fillMaxWidth(),
        )
        Panel {
            Text("New phone? An owner approves it.", style = type.titleSmallEmphasized)
            Text("Riders' numbers stay safe if a phone is lost: sign-in codes go only to the account Nova invited.", style = type.bodySmall, color = scheme.onSurfaceVariant)
        }
    }
}

// 5 Invite
@Composable
fun InviteScreen() = SignInScreen(invite = true)

// 6 Verify
@Composable
fun VerifyScreen(key: Verify) {
    val nav = LocalNavigator.current
    val run = rememberRunner()
    var code by rememberSaveable { mutableStateOf("") }
    var wait by remember { mutableIntStateOf(30) }
    LaunchedEffect(wait) { if (wait > 0) { delay(1000); wait-- } }
    fun verify() {
        if (code.length != 6) return
        run.run(onError = { code = "" }) {
            Api.verifyCode(key.channel, key.destination, code)
            nav.reset(if (DeskPrefs.onboarded) Desk else Onboard1)
        }
    }
    SetupPage(
        step = null,
        title = if (key.channel == "email") "Check your email" else "Check your texts",
        body = "We sent a 6-digit code to ${if (key.channel == "phone") Fmt.phone(key.destination) else key.destination}.",
        primary = "Verify and continue", onPrimary = ::verify, enabled = code.length == 6, busy = run.busy,
    ) {
        OutlinedTextField(
            value = code,
            onValueChange = { v -> code = v.filter { it.isDigit() }.take(6); if (code.length == 6) verify() },
            label = { Text("6-digit code") },
            singleLine = true,
            textStyle = type.headlineMediumEmphasized.copy(textAlign = TextAlign.Center, letterSpacing = 12.sp),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { verify() }),
            modifier = Modifier.fillMaxWidth(),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Code works for 10 minutes", style = type.bodySmall, color = scheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            TextButton(enabled = wait == 0 && !run.busy, onClick = {
                run.run("Sent a new code") { Api.sendCode(key.channel, key.destination); wait = 30 }
            }) { Text(if (wait > 0) "Resend in ${Fmt.clock(wait.toLong())}" else "Resend code") }
        }
        SwitchRow(
            "Sign me out when my shift ends",
            "Signs you out at ${DeskPrefs.shiftEnd}, so a shared phone is safe",
            DeskPrefs.signOutAfterShift,
        ) { DeskPrefs.saveSignOutAfterShift(it) }
    }
}

@Composable
private fun ChoiceCard(title: String, body: String, selected: Boolean, enabled: Boolean = true, badge: String? = null, onClick: () -> Unit) {
    val border = if (selected) scheme.primary else scheme.outlineVariant
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))
            .background(if (selected) scheme.primaryContainer else scheme.surfaceContainerLow)
            .clickable(enabled = enabled, onClick = onClick).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onClick, enabled = enabled)
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = type.titleSmallEmphasized, color = if (enabled) scheme.onSurface else scheme.onSurfaceVariant, modifier = Modifier.weight(1f, fill = false))
                if (badge != null) { Spacer(Modifier.width(8.dp)); Pill(badge, Tone.Neutral) }
            }
            Text(body, style = type.bodySmall, color = scheme.onSurfaceVariant)
        }
        Box(Modifier.size(1.dp).background(border))
    }
}

// 7 Where calls ring
@Composable
fun Onboard1Screen() {
    val nav = LocalNavigator.current
    SetupPage(
        step = "1 of 4",
        title = "How should calls reach you?",
        body = "Callers keep dialling the same Nova number. You choose where it rings.",
        primary = "Continue", onPrimary = { nav.go(Onboard2) },
        secondary = "Skip for now", onSecondary = { nav.go(Onboard2) },
    ) {
        ChoiceCard(
            "Use this phone's SIM", "Calls ring as normal. Nova Desk shows the caller's card on top.",
            DeskPrefs.callRouting == "sim",
        ) { DeskPrefs.saveCallRouting("sim") }
        ChoiceCard(
            "Forward the office line", "Forward the office phone to this mobile when nobody picks up in 3 rings. Set it with your phone company; Nova Desk then shows each caller.",
            DeskPrefs.callRouting == "forward",
        ) { DeskPrefs.saveCallRouting("forward") }
        ChoiceCard(
            "Ring in Nova Desk", "Answer over the internet with a shared queue. Needs the Nova phone line, which isn't set up yet.",
            selected = false, enabled = false, badge = "Later",
        ) {}
    }
}

// 8 Permissions
@Composable
fun Onboard2Screen() {
    val nav = LocalNavigator.current
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { tick++ }
    val roleLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { tick++ }
    val answerLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { tick++ }
    val roleManager = remember { if (Build.VERSION.SDK_INT >= 29) context.getSystemService(RoleManager::class.java) else null }
    val hasRole = remember(tick) { Build.VERSION.SDK_INT >= 29 && roleManager?.isRoleHeld(RoleManager.ROLE_CALL_SCREENING) == true }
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
    fun askNotif() { if (Build.VERSION.SDK_INT >= 33) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }
    SetupPage(
        step = "2 of 4",
        title = "Let Nova Desk do its job",
        body = "You can change any of these later in Settings.",
        primary = if (notifOk && (hasRole || Build.VERSION.SDK_INT < 29)) "Continue" else "Allow and continue",
        onPrimary = {
            when {
                !notifOk && Build.VERSION.SDK_INT >= 33 -> askNotif()
                !hasRole && Build.VERSION.SDK_INT >= 29 -> askCalls()
                else -> nav.go(Onboard3)
            }
        },
        secondary = "Back", onSecondary = { nav.back() },
    ) {
        PermissionRow("Calls", "Show who is calling and their trips. Calls are never blocked.", hasRole || Build.VERSION.SDK_INT < 29) { askCalls() }
        PermissionRow("Alerts, even on silent", "Rings for calls and SOS alerts", notifOk) { askNotif() }
        PermissionRow("Calls on a locked phone", "Shows the caller full screen", fullScreenOk) { Notifier.openFullScreenSettings(context) }
        PermissionRow("Answer from Nova Desk", "Lets the Answer button pick up the call", answerOk) {
            answerLauncher.launch(Manifest.permission.ANSWER_PHONE_CALLS)
        }
        SwitchRow("Record calls", "Off until Bhavya decides. Callers would hear a notice first.", DeskPrefs.recordCalls, enabled = false) {}
        Panel(container = scheme.errorContainer) {
            Text("SOS alerts always ring loud. A driver in trouble needs someone to see it.", style = type.bodyMediumEmphasized, color = scheme.onErrorContainer)
        }
    }
}

@Composable
private fun PermissionRow(title: String, body: String, granted: Boolean, onAllow: () -> Unit) {
    RowCard(
        title, body,
        leading = { ShapeIcon(if (granted) NovaIcons.Check else NovaIcons.Shield, if (granted) Brand.colors.successContainer else scheme.surfaceContainerHighest, if (granted) Brand.colors.onSuccessContainer else scheme.onSurfaceVariant) },
        trailing = { if (granted) Pill("On", Tone.Good) else FilledTonalButton(onClick = onAllow) { Text("Allow") } },
    )
}

// 9 Your desk
@Composable
fun Onboard3Screen() {
    val nav = LocalNavigator.current
    val me = SessionStore.user
    val areas = rememberLoad { Api.serviceAreas().filter { it.active } }
    var greeting by rememberSaveable { mutableStateOf(DeskPrefs.greeting.ifBlank { "Nova Taxis, ${Fmt.firstName(me?.name ?: "")} speaking" }) }
    var area by rememberSaveable { mutableStateOf(DeskPrefs.areaName) }
    var start by rememberSaveable { mutableStateOf(DeskPrefs.shiftStart) }
    var end by rememberSaveable { mutableStateOf(DeskPrefs.shiftEnd) }
    var picking by remember { mutableStateOf<String?>(null) }
    SetupPage(
        step = "3 of 4",
        title = "Set up your desk",
        body = "So callers hear the right name, and you only see your area.",
        primary = "Continue",
        onPrimary = {
            DeskPrefs.saveGreeting(greeting.trim()); DeskPrefs.saveAreaName(area); DeskPrefs.setShift(start, end)
            nav.go(Onboard4)
        },
        secondary = "Back", onSecondary = { nav.back() },
    ) {
        OutlinedTextField(greeting, { greeting = it.take(80) }, label = { Text("Callers hear") }, modifier = Modifier.fillMaxWidth())
        Text("Your area", style = type.labelLargeEmphasized)
        val list = areas.data
        when {
            list == null && areas.error == null -> LoadingIndicator()
            list.isNullOrEmpty() -> Text("No service areas are switched on yet. Bhavya can switch one on in Fares and areas.", style = type.bodySmall, color = scheme.onSurfaceVariant)
            else -> FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = area.isEmpty(), onClick = { area = "" }, label = { Text("All areas") })
                list.forEach { a -> FilterChip(selected = area == a.name, onClick = { area = a.name }, label = { Text(a.name) }) }
            }
        }
        Text("Today's shift", style = type.labelLargeEmphasized)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = { picking = "start" }, modifier = Modifier.weight(1f)) { Text("Starts $start") }
            OutlinedButton(onClick = { picking = "end" }, modifier = Modifier.weight(1f)) { Text("Ends $end") }
        }
        SwitchRow("Take cash bookings", "Drivers collect the fare in the car", DeskPrefs.takeCash) { DeskPrefs.saveTakeCash(it) }
    }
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
fun TimeDialog(hour: Int, minute: Int, onDismiss: () -> Unit, onPick: (Int, Int) -> Unit) {
    val state = rememberTimePickerState(initialHour = hour, initialMinute = minute, is24Hour = false)
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = { onPick(state.hour, state.minute) }) { Text("OK") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
        text = { TimePicker(state = state) },
    )
}

// 10 Practice call
@Composable
fun Onboard4Screen() {
    val nav = LocalNavigator.current
    var done by rememberSaveable { mutableIntStateOf(0) }
    val steps = listOf("Answer the call", "Find the pickup: Te Papa", "Pick a ride: Go", "Send it to a driver")
    fun finish() { DeskPrefs.saveOnboarded(true); nav.reset(Desk) }
    SetupPage(
        step = "4 of 4",
        title = "Try one call first",
        body = "A pretend booking, start to finish. Nothing is sent and nobody is charged.",
        primary = if (done >= steps.size) "Start my shift" else steps[done],
        onPrimary = { if (done >= steps.size) finish() else done++ },
        secondary = "Skip", onSecondary = ::finish,
    ) {
        Panel(container = scheme.secondaryContainer) {
            Text("Practice call · nobody is charged", style = type.labelMediumEmphasized, color = scheme.onSecondaryContainer)
            Text("Sam, a pretend caller", style = type.titleMediumEmphasized, color = scheme.onSecondaryContainer)
            Text("“Te Papa to the airport, please”", style = type.bodyLarge, color = scheme.onSecondaryContainer)
        }
        steps.forEachIndexed { i, s ->
            RowCard(
                s,
                leading = {
                    Box(
                        Modifier.size(36.dp).clip(CircleShape).background(if (i < done) Brand.colors.successContainer else scheme.surfaceContainerHighest),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (i < done) Icon(NovaIcons.Check, null, tint = Brand.colors.onSuccessContainer, modifier = Modifier.size(18.dp))
                        else Text("${i + 1}", style = type.labelLargeEmphasized)
                    }
                },
                container = if (i == done) scheme.primaryContainer else scheme.surfaceContainerLow,
            )
        }
        if (done >= steps.size) Text("That's it. Real calls work the same way.", style = type.titleSmallEmphasized, color = Brand.colors.success)
    }
}
