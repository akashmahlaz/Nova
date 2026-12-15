package com.nova.admin.feature

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nova.admin.data.Api
import com.nova.admin.data.DeskPrefs
import com.nova.admin.data.Fmt
import com.nova.admin.navigation.*
import com.nova.admin.ui.components.rememberRunner
import com.nova.admin.ui.nd.*
import kotlinx.coroutines.delay

// Screens 1-6 of the Nova Desk canvas (Welcome, Intro2, Intro3, SignIn, Invite, Verify).
// Every size, colour and position below is the canvas' own CSS value, 1 px = 1 dp.

/** The work email typed on Sign in, shared with Invite. */
object SignInDraft {
    var email by mutableStateOf("")
    val valid get() = email.trim().let { it.contains('@') && it.substringAfter('@').contains('.') }
}

private val h1Hero = nd(52, 1000, Nd.ink, 52, -2, wide = true)
private val h1Intro = nd(44, 1000, Nd.ink, 46, -1.6, wide = true)
private val pHero = nd(17, 600, Nd.inkSoft, 23)
private val pIntro = nd(16, 600, Nd.inkSoft, 22)
private val h1Page = nd(34, 1000, Nd.ink, 38, -0.8)

/** Page dots 16 dp above the bottom bar (the canvas: `bottom: 116px`), then the bar. */
@Composable
private fun IntroBar(page: Int, skip: Boolean, next: String, nextIcon: Boolean, onNext: () -> Unit) {
    val nav = LocalNavigator.current
    Column {
        NdDots(3, page)
        VSpace(16.dp)
        NdBottomBar {
            if (skip) NdButton("Skip", { nav.go(SignIn) }, kind = Btn.Text, fontSize = 16)
            NdButton(next, onNext, Modifier.weight(1f), icon = if (nextIcon) NdIcons.chevronRight else null)
        }
    }
}

// ---------------------------------------------------------------------------------------------
// 1 Welcome

@Composable
fun WelcomeScreen() {
    val nav = LocalNavigator.current
    NdPage(top = 52.dp, gap = 14.dp, bottomBar = { IntroBar(0, skip = true, next = "Next", nextIcon = true) { nav.go(Intro2) } }) {
        Stage(390.dp, 380.dp, Modifier.bleed(16.dp).semantics { contentDescription = "Nova Desk" }) {
            Art {
                guideCircle(195f, 190f, 150f)
                guideCircle(195f, 190f, 95f)
            }
            Blob(NdShapes.burst, 160.dp, Nd.coral, Modifier.at(115.dp, 110.dp).ndSpin())
            Box(Modifier.at(115.dp, 110.dp).size(160.dp), contentAlignment = Alignment.Center) { NdIcon(NdIcons.headset, 64.dp, Nd.white) }
            BlobIcon(NdShapes.puffy, 72.dp, Nd.indigoSoft, NdIcons.phone, 30.dp, Nd.indigoInk, modifier = Modifier.at(30.dp, 46.dp))
            BlobIcon(NdShapes.cookie, 68.dp, Nd.volt, NdIcons.car, 30.dp, Nd.voltInk, modifier = Modifier.at(292.dp, 72.dp))
            BlobIcon(NdShapes.gem, 56.dp, Nd.indigoSoft, NdIcons.person, 24.dp, Nd.indigoInk, modifier = Modifier.at(300.dp, 262.dp))
            BlobIcon(NdShapes.flower, 60.dp, Nd.voltSoft, NdIcons.car, 26.dp, Nd.voltSoftInk, modifier = Modifier.at(52.dp, 282.dp))
            Box(Modifier.at(180.dp, 12.dp).size(14.dp).clip(CircleShape).background(Nd.volt))
            Box(Modifier.at(196.dp, 352.dp).size(10.dp).clip(CircleShape).background(Nd.coral))
        }
        T("Nova Desk", h1Hero)
        T("Every call, every car, one desk. Made for the Nova Taxis dispatch team.", pHero)
    }
}

// ---------------------------------------------------------------------------------------------
// 2 Intro: one call, four taps

private const val ROUTE = "M 70 70 C 250 40 330 120 300 170 S 80 200 90 260 S 250 330 320 330"
private val route by lazy { TravelPath(ROUTE) }

/** A 76 dp morphing step blob with a numbered badge on one top corner. */
@Composable
private fun StepBlob(x: Dp, y: Dp, second: Boolean, fill: Color, icon: NdIconData, ink: Color, n: Int, badgeRight: Boolean) {
    val poly = if (second) rememberMorph(NdShapes.morphB0, NdShapes.morphB1, 6000)
    else rememberMorph(NdShapes.morphA0, NdShapes.morphA1, 5000)
    Box(Modifier.at(x, y).size(76.dp)) {
        Blob(poly, 76.dp, fill) { NdIcon(icon, 30.dp, ink, 2.2f) }
        Box(
            Modifier.align(if (badgeRight) Alignment.TopEnd else Alignment.TopStart)
                .offset(if (badgeRight) 6.dp else (-6).dp, (-6).dp)
                .size(26.dp).clip(CircleShape).background(Nd.dark),
            contentAlignment = Alignment.Center,
        ) { T("$n", nd(13, 1000, Nd.chipSoft, wide = true)) }
    }
}

/** A speech bubble: 36 high, tail corner 4 dp (bottom-left when [tailLeft], else bottom-right). */
@Composable
private fun Bubble(text: String, tailLeft: Boolean, modifier: Modifier) {
    val shape = RoundedCornerShape(18.dp, 18.dp, if (tailLeft) 18.dp else 4.dp, if (tailLeft) 4.dp else 18.dp)
    Box(
        modifier.height(36.dp).ndShadow(shape, 6.dp, 20.dp, .14f).clip(shape).background(Nd.bg)
            .border(1.dp, Nd.line, shape).padding(horizontal = 14.dp),
        contentAlignment = Alignment.CenterStart,
    ) { T(text, nd(13, 800, Nd.ink), maxLines = 1) }
}

@Composable
fun Intro2Screen() {
    val nav = LocalNavigator.current
    NdPage(top = 44.dp, gap = 12.dp, bottomBar = { IntroBar(1, skip = true, next = "Next", nextIcon = true) { nav.go(Intro3) } }) {
        Stage(390.dp, 400.dp, Modifier.bleed(16.dp)) {
            Art {
                svgPath(ROUTE, Nd.coralSoft, stroke = 22f, round = true)
                svgPath(ROUTE, Nd.coral, stroke = 3f, dash = floatArrayOf(2f, 10f), round = true)
            }
            val p = rememberTravel(6000, CubicBezierEasing(.65f, 0f, .35f, 1f))
            Canvas(Modifier.matchParentSize()) {
                val o = route.at(p) * density
                drawCircle(Nd.coralSoft, 15.dp.toPx(), o)
                drawCircle(Nd.coral, 9.dp.toPx(), o)
            }
            StepBlob(32.dp, 32.dp, false, Nd.indigo, NdIcons.phone, Nd.white, 1, badgeRight = true)
            Bubble("“Kelburn Park, please”", true, Modifier.at(116.dp, 52.dp).ndFloat())
            StepBlob(262.dp, 132.dp, true, Nd.coral, NdIcons.pin, Nd.white, 2, badgeRight = false)
            Bubble("Salamanca Rd gate", false, atRight(136.dp, 152.dp).ndFloat(second = true))
            StepBlob(52.dp, 222.dp, false, Nd.coralSoft, NdIcons.car, Nd.coralInk, 3, badgeRight = true)
            Bubble("Go · \$16.90", true, Modifier.at(136.dp, 242.dp).ndFloat())
            StepBlob(282.dp, 292.dp, true, Nd.volt, NdIcons.send, Nd.voltInk, 4, badgeRight = false)
            Bubble("Rawiri said yes", false, atRight(116.dp, 312.dp).ndFloat(second = true))
            Row(
                atRight(22.dp, 8.dp).height(30.dp).clip(CircleShape).background(Nd.dark).padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                NdIcon(NdIcons.timer, 14.dp, Nd.chipSoft)
                T("0:52 call", nd(12, 900, Nd.chipSoft, wide = true))
            }
        }
        T("One call.\nFour taps.", h1Intro)
        T("Answer, confirm the pickup, pick a ride, send it. The caller hears the car and plate before they hang up.", pIntro)
    }
}

// ---------------------------------------------------------------------------------------------
// 3 Intro: nothing slips through

private const val ROAD_A = "M 40 250 C 90 180 150 210 190 150 S 290 90 350 120"
private const val ROAD_B = "M 60 90 C 120 130 160 90 220 140 S 300 260 340 240"
private val roadA by lazy { TravelPath(ROAD_A) }
private val roadB by lazy { TravelPath(ROAD_B) }

@Composable
private fun IntroCard(
    height: Dp, radius: Dp, margin: Dp, modifier: Modifier = Modifier, opacity: Float = 1f,
    content: @Composable RowScope.() -> Unit,
) {
    val shape = RoundedCornerShape(radius)
    // CSS opacity fades the card and its shadow without clipping the shadow to the card.
    Row(
        modifier.padding(horizontal = margin).fillMaxWidth().height(height)
            .ndShadow(shape, 10.dp, 28.dp, .14f * opacity).clip(shape)
            .graphicsLayer { alpha = opacity }.background(Nd.bg).padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

@Composable
fun Intro3Screen() {
    val nav = LocalNavigator.current
    NdPage(top = 44.dp, gap = 12.dp, bottomBar = { IntroBar(2, skip = false, next = "Get started", nextIcon = false) { nav.go(SignIn) } }) {
        Box(Modifier.fillMaxWidth().height(400.dp)) {
            Box(Modifier.padding(top = 8.dp).fillMaxWidth().height(300.dp).clip(RoundedCornerShape(44.dp)).background(Nd.mapWater)) {
                Art {
                    svgPath("M-10 0 H 370 V 60 C 300 90 260 40 200 70 S 120 150 60 130 S -10 160 -10 160z", Nd.mapLand)
                    svgPath("M-10 300 V 230 C 60 200 110 260 170 240 S 280 170 370 200 V 300z", Nd.mapLand)
                    drawRoundRect(Nd.mapPark, Offset(250.dp.toPx(), 220.dp.toPx()), Size(80.dp.toPx(), 50.dp.toPx()), CornerRadius(18.dp.toPx()))
                    svgPath(ROAD_A, Nd.bg, stroke = 8f, round = true, alpha = .9f)
                    svgPath(ROAD_B, Nd.bg, stroke = 8f, round = true, alpha = .9f)
                }
                val a = roadA.at(rememberClock(9000))
                val b = roadB.at((rememberClock(12000) + 5f / 12f) % 1f)
                BlobIcon(NdShapes.cookie, 34.dp, Nd.volt, NdIcons.car, 16.dp, Nd.voltInk, modifier = Modifier.at((a.x - 17).dp, (a.y - 17).dp))
                BlobIcon(NdShapes.cookie, 34.dp, Nd.olive, NdIcons.car, 16.dp, Nd.bg, modifier = Modifier.at((b.x - 17).dp, (b.y - 17).dp))
                Box(Modifier.at(172.dp, 128.dp).size(40.dp)) {
                    Box(Modifier.matchParentSize().ndPulse().clip(CircleShape).background(Nd.coral))
                    BlobIcon(NdShapes.gem, 40.dp, Nd.coral, NdIcons.pin, 20.dp, Nd.white)
                }
            }
            Column(
                Modifier.padding(horizontal = 14.dp).offset(y = 214.dp).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                IntroCard(56.dp, 22.dp, 0.dp, Modifier.ndFloat()) {
                    BlobIcon(NdShapes.puffy, 36.dp, Nd.redSoft, NdIcons.phone, 18.dp, Nd.redInk)
                    T("Missed call · 04 471 9032", nd(14, 900, Nd.ink), Modifier.weight(1f), ellipsis = true)
                    Box(Modifier.height(32.dp).clip(CircleShape).background(Nd.coralSoft).padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
                        T("Call back", nd(12, 900, Nd.coralInk))
                    }
                }
                IntroCard(56.dp, 22.dp, 14.dp, Modifier.ndFloat(second = true)) {
                    BlobIcon(NdShapes.gem, 36.dp, Nd.indigoSoft, NdIcons.timer, 18.dp, Nd.indigoInk)
                    T("Sione's driver waiting 5 min", nd(14, 900, Nd.ink), Modifier.weight(1f), ellipsis = true)
                }
                IntroCard(48.dp, 20.dp, 30.dp, opacity = .85f) {
                    BlobIcon(NdShapes.gem, 30.dp, Nd.chip, NdIcons.doc, 15.dp, Nd.ink)
                    T("Rawiri's car papers: 26 days left", nd(13, 800, Nd.ink), Modifier.weight(1f), ellipsis = true)
                }
            }
        }
        T("Nothing slips\nthrough.", h1Intro)
        T("Every driver live on the map. Missed calls, late pickups and papers about to run out come to you first.", pIntro)
    }
}

// ---------------------------------------------------------------------------------------------
// 4 Sign in

/** The canvas header: 48 dp back button, empty title area, optional right-hand action. */
@Composable
internal fun NdHeader(onBack: () -> Unit, title: String = "", action: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        NdIconButton(NdIcons.back, "Back", onBack)
        T(title, nd(22, 1000, Nd.ink, 26, -0.4), Modifier.weight(1f), ellipsis = true)
        action()
    }
}

/** The canvas' filled text field: 60 high, 18 dp corners, label over value, coral ring when active. */
@Composable
private fun EmailField(value: String, onValue: (String) -> Unit, onGo: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val shape = RoundedCornerShape(18.dp)
    val valid = SignInDraft.valid
    BasicTextField(
        value = value,
        onValueChange = { onValue(it.take(80).trim()) },
        singleLine = true,
        interactionSource = source,
        textStyle = nd(16, 700, Nd.ink, 22),
        cursorBrush = SolidColor(Nd.coral),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Go, autoCorrectEnabled = false),
        keyboardActions = KeyboardActions(onGo = { onGo() }),
        modifier = Modifier.fillMaxWidth(),
        decorationBox = { inner ->
            Row(
                Modifier.fillMaxWidth().height(60.dp).clip(shape).background(Nd.field)
                    .then(if (focused || value.isNotEmpty()) Modifier.border(2.dp, Nd.coral, shape) else Modifier)
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                NdIcon(NdIcons.mail, 22.dp, Nd.inkSoft)
                Column(Modifier.weight(1f)) {
                    T("Work email", nd(12, 800, Nd.coral, 16))
                    Box {
                        if (value.isEmpty()) T("name@novataxis.co.nz", nd(16, 700, Nd.inkMute, 22))
                        inner()
                    }
                }
                if (valid) NdIcon(NdIcons.check, 22.dp, Nd.green, 2.6f)
            }
        },
    )
}

@Composable
fun SignInScreen() {
    val nav = LocalNavigator.current
    val run = rememberRunner()
    fun send() {
        if (!SignInDraft.valid) { run.say("Type your work email first"); return }
        val email = SignInDraft.email.trim().lowercase()
        run.run { Api.sendCode("email", email); nav.go(Verify("email", email)) }
    }
    NdPage(top = 44.dp, gap = 16.dp) {
        NdHeader(onBack = { nav.back() }) {
            NdButton("I have an invite", { nav.go(Invite) }, kind = Btn.Text, height = 48.dp, fontSize = 14, hPad = 8.dp, icon = NdIcons.mail)
        }
        T("Sign in to the desk", h1Page)
        T("Use the work email Nova Taxis invited.", pIntro)
        EmailField(SignInDraft.email, { SignInDraft.email = it }, ::send)
        NdButton(
            "Continue with passkey",
            { run.say("Passkeys aren't switched on for Nova yet. Use the email code.") },
            Modifier.fillMaxWidth(), radius = 20.dp, icon = NdIcons.fingerprint,
        )
        NdDivider("or")
        NdButton(
            "Email me a 6-digit code", ::send, Modifier.fillMaxWidth(),
            kind = Btn.Tonal, height = 56.dp, radius = 20.dp, fontSize = 16, icon = NdIcons.mail, busy = run.busy,
        )
        NdSection {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
                BlobIcon(NdShapes.gem, 44.dp, Nd.indigoSoft, NdIcons.shield, 22.dp, Nd.indigoInk)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    T("New phone? An owner approves it.", nd(14, 700, Nd.ink, 19))
                    T("Bhavya gets a request the first time you sign in on a new phone. Riders' numbers stay safe if a phone is lost.", nd(13, 600, Nd.inkSoft, 18))
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// 5 Invite

@Composable
fun InviteScreen() {
    val nav = LocalNavigator.current
    val run = rememberRunner()
    val email = SignInDraft.email.trim().lowercase()
    var editing by rememberSaveable { mutableStateOf(email.isEmpty()) }
    fun accept() {
        if (!SignInDraft.valid) { editing = true; run.say("Type the work email Bhavya invited"); return }
        run.run { Api.sendCode("email", email); nav.go(Verify("email", email)) }
    }
    NdPage(
        top = 52.dp, gap = 14.dp, bottomSpace = 10.dp,
        bottomBar = {
            NdBottomBar {
                NdButton("Not me", { nav.back() }, kind = Btn.Text, height = 56.dp, fontSize = 16)
                NdButton("Accept and continue", ::accept, Modifier.weight(1f), height = 56.dp, fontSize = 16, busy = run.busy)
            }
        },
    ) {
        Stage(390.dp, 300.dp, Modifier.bleed(16.dp)) {
            Art { guideCircle(195f, 150f, 120f) }
            Blob(NdShapes.puffy, 160.dp, Nd.coralSoft, Modifier.at(115.dp, 70.dp).ndSpin())
            Blob(NdShapes.cookie, 96.dp, Nd.coral, Modifier.at(147.dp, 102.dp).semantics { contentDescription = "BS" }) {
                T("BS", nd(32.64, 900, Nd.white))
            }
            BlobIcon(NdShapes.gem, 52.dp, Nd.volt, NdIcons.mail, 24.dp, Nd.voltInk, modifier = Modifier.at(236.dp, 96.dp).ndFloat())
            BlobIcon(NdShapes.flower, 52.dp, Nd.indigoSoft, NdIcons.headset, 24.dp, Nd.indigoInk, modifier = Modifier.at(92.dp, 190.dp).ndFloat(second = true))
        }
        T("Bhavya invited you to Nova Desk", nd(34, 1000, Nd.ink, 38, -1))
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            NdRow(
                "Role: Dispatcher", "Take calls, book trips, send drivers",
                Modifier.clip(groupShape(true, false)).background(Nd.card),
                leading = { BlobIcon(NdShapes.gem, 40.dp, Nd.coralSoft, NdIcons.person, 20.dp, Nd.coralInk) },
            )
            NdRow(
                email.ifEmpty { "Your work email" }, "We'll email a code to check it's you",
                Modifier.clip(groupShape(false, true)).background(Nd.card),
                leading = { BlobIcon(NdShapes.puffy, 40.dp, Nd.chip, NdIcons.mail, 20.dp, Nd.ink) },
                onClick = { editing = true },
            )
        }
        if (editing) EmailField(SignInDraft.email, { SignInDraft.email = it }, ::accept)
    }
}

// ---------------------------------------------------------------------------------------------
// 6 Verify

internal fun twelveHour(hhmm: String): String {
    val (h, m) = hhmm.split(":").let { (it.getOrNull(0)?.toIntOrNull() ?: 0) to (it.getOrNull(1)?.toIntOrNull() ?: 0) }
    val h12 = if (h % 12 == 0) 12 else h % 12
    return "%d:%02d %s".format(h12, m, if (h < 12) "AM" else "PM")
}

/** Six code boxes over one hidden field: filled boxes grey, the next box white with a coral ring and caret. */
@Composable
private fun CodeBoxes(code: String, onCode: (String) -> Unit, onDone: () -> Unit) {
    BasicTextField(
        value = code,
        onValueChange = { v -> onCode(v.filter { it.isDigit() }.take(6)) },
        singleLine = true,
        cursorBrush = SolidColor(Color.Transparent),
        textStyle = nd(1, 400, Color.Transparent),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = "6-digit code" },
        decorationBox = { inner ->
            Box {
                Box(Modifier.size(1.dp).alpha(0f)) { inner() }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    repeat(6) { i ->
                        val active = i == code.length
                        val shape = RoundedCornerShape(18.dp)
                        Box(
                            Modifier.weight(1f).height(68.dp).clip(shape)
                                .background(if (active) Nd.bg else Nd.field)
                                .then(if (active) Modifier.border(2.dp, Nd.coral, shape) else Modifier),
                            contentAlignment = Alignment.Center,
                        ) {
                            when {
                                i < code.length -> T(code[i].toString(), nd(32, 1000, Nd.ink, wide = true))
                                active -> Box(Modifier.size(2.dp, 30.dp).background(Nd.coral))
                            }
                        }
                    }
                }
            }
        },
    )
}

@Composable
fun VerifyScreen(key: Verify, startCode: String = "", startWait: Int = 30) {
    val nav = LocalNavigator.current
    val run = rememberRunner()
    var code by rememberSaveable { mutableStateOf(startCode) }
    var wait by remember { mutableIntStateOf(startWait) }
    val preview = LocalNdPreview.current
    LaunchedEffect(wait) { if (!preview && wait > 0) { delay(1000); wait-- } }
    fun verify() {
        if (code.length != 6) { run.say("Type all 6 digits"); return }
        run.run(onError = { code = "" }) {
            Api.verifyCode(key.channel, key.destination, code)
            nav.reset(if (DeskPrefs.onboarded) Desk else Onboard1)
        }
    }
    val dest = if (key.channel == "phone") Fmt.phone(key.destination) else key.destination
    NdPage(
        top = 44.dp, gap = 18.dp,
        bottomBar = { NdBottomBar { NdButton("Verify and continue", ::verify, Modifier.weight(1f), busy = run.busy) } },
    ) {
        NdHeader(onBack = { nav.back() })
        T(if (key.channel == "phone") "Check your texts" else "Check your email", h1Page)
        T("We sent a 6-digit code to $dest.", pIntro)
        CodeBoxes(code, { code = it; if (it.length == 6) verify() }, ::verify)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            T("Code works for 10 minutes", nd(14, 700, Nd.inkSoft))
            NdButton(
                if (wait > 0) "Resend in ${Fmt.clock(wait.toLong())}" else "Resend code",
                { run.run("Sent a new code") { Api.sendCode(key.channel, key.destination); wait = 30 } },
                kind = Btn.Text, height = 40.dp, fontSize = 14, hPad = 4.dp, enabled = wait == 0,
            )
        }
        val shiftEnd = twelveHour(DeskPrefs.shiftEnd)
        NdRow(
            "Stay signed in for my shift", "Signs you out at $shiftEnd, when your shift ends",
            Modifier.clip(RoundedCornerShape(24.dp)).background(Nd.card),
            minHeight = 72.dp,
            leading = { BlobIcon(NdShapes.gem, 40.dp, Nd.coralSoft, NdIcons.lock, 20.dp, Nd.coralInk) },
            trailing = { NdSwitch(DeskPrefs.signOutAfterShift) },
            onClick = { DeskPrefs.saveSignOutAfterShift(!DeskPrefs.signOutAfterShift) },
        )
    }
}
