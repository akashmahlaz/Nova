package com.nova.rider.feature.support

import androidx.compose.foundation.layout.heightIn
import com.nova.rider.feature.common.readableWidth
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.SheetValue
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nova.designsystem.components.CookieAvatar
import com.nova.designsystem.components.IconTile
import com.nova.designsystem.components.NovaButton
import com.nova.designsystem.components.NovaListItem
import com.nova.designsystem.components.NovaShape
import com.nova.designsystem.components.NovaTextField
import com.nova.designsystem.components.NovaTopBar
import com.nova.designsystem.components.SegmentedColumn
import com.nova.designsystem.components.ShapeBadge
import com.nova.designsystem.icons.NovaIcons
import com.nova.designsystem.theme.NovaPalette
import com.nova.designsystem.theme.NovaTheme
import com.nova.rider.data.auth.authErrorMessage
import com.nova.rider.data.profile.ProfileStore
import com.nova.rider.feature.account.SubPage
import com.nova.rider.navigation.LostItem
import com.nova.rider.navigation.Navigator
import com.nova.rider.navigation.ShareTrip
import com.nova.rider.navigation.SosActive
import com.nova.rider.navigation.SupportChat
import kotlinx.coroutines.launch

private val SafetySurface = Color(0xFFFFF8F7)
private val SafetyContainer = Color(0xFFF5EDEC)
private val SafetyInk = Color(0xFF201A19)
private val SafetyVariant = Color(0xFF534341)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SafetyScreen(nav: Navigator) {
    val c = MaterialTheme.colorScheme
    val sos = com.nova.rider.data.safety.rememberEmergencyNumber()
    val hold = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    var showContactsSheet by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { ProfileStore.refreshIfNeeded() }
    val contacts = ProfileStore.contacts
    val watchingSummary = when (contacts.size) {
        0 -> "Add a trusted contact to share trips"
        1 -> "${contacts[0].name} can watch your trip"
        else -> "${contacts[0].name} and ${contacts.size - 1} other${if (contacts.size > 2) "s" else ""}"
    }

    Column(Modifier.fillMaxSize().background(SafetySurface)) {
        NovaTopBar(onBack = { nav.back() }, title = "Safety")
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).navigationBarsPadding().padding(start = 16.dp, end = 16.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                // Press and hold for 2 seconds; the ring fills while held and resets on release.
                Box(
                    Modifier.size(200.dp)
                        .semantics {
                            role = Role.Button
                            contentDescription = "SOS. Hold for 2 seconds to call $sos"
                            onClick(label = "Call $sos") { nav.go(SosActive); true }
                        }
                        .pointerInput(Unit) {
                            detectTapGestures(onPress = {
                                val job = scope.launch {
                                    hold.animateTo(1f, tween(2000, easing = LinearEasing))
                                    nav.go(SosActive)
                                }
                                tryAwaitRelease()
                                if (hold.value < 1f) { job.cancel(); scope.launch { hold.animateTo(0f, tween(250)) } }
                            })
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    ShapeBadge(NovaShape.Sunny, 200.dp, c.errorContainer)
                    Canvas(Modifier.size(172.dp)) {
                        drawArc(c.error, -90f, 360f * hold.value, false, Offset.Zero, Size(size.width, size.height), style = Stroke(6.dp.toPx(), cap = StrokeCap.Round))
                    }
                    Column(
                        Modifier.size(148.dp).shadow(16.dp, CircleShape, ambientColor = c.error, spotColor = c.error).clip(CircleShape).background(c.error),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                    ) {
                        Text("SOS", fontSize = 44.sp, lineHeight = 44.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.sp, color = Color.White)
                        Text("Hold to call $sos", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color.White, modifier = Modifier.padding(top = 4.dp))
                    }
                }
                Text(
                    "We'll share your live location, car and driver details with emergency services and your contacts.",
                    fontSize = 14.sp, lineHeight = 20.sp, color = SafetyVariant, textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 280.dp),
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Surface(onClick = { nav.go(ShareTrip) }, shape = RoundedCornerShape(20.dp, 20.dp, 4.dp, 4.dp), color = c.errorContainer, contentColor = c.onErrorContainer, modifier = Modifier.fillMaxWidth().heightIn(min = 68.dp)) {
                    Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Icon(NovaIcons.Share, null)
                        Column(Modifier.weight(1f)) {
                            Text("Share live trip", fontSize = 16.sp, fontWeight = FontWeight.ExtraBold)
                            Text(watchingSummary, fontSize = 13.sp)
                        }
                        if (contacts.isNotEmpty()) {
                            Row {
                                contacts.take(2).forEachIndexed { idx, contact ->
                                    MiniAvatar(
                                        contact.name.firstOrNull()?.uppercase() ?: "?",
                                        if (idx == 0) c.primaryContainer else NovaPalette.Mint,
                                        if (idx == 0) c.onPrimaryContainer else NovaPalette.OnMint,
                                        c.errorContainer,
                                        if (idx == 1) Modifier.offset(x = (-8).dp) else Modifier,
                                    )
                                }
                            }
                        }
                    }
                }
                val audioContext = androidx.compose.ui.platform.LocalContext.current
                val askMic = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { granted ->
                    if (granted) com.nova.rider.data.safety.TripAudio.start(audioContext, com.nova.rider.data.trip.TripStore.ride?.id)
                }
                val recordingAudio = com.nova.rider.data.safety.TripAudio.recording
                SafetyRow(
                    NovaIcons.Mic, if (recordingAudio) "Stop recording trip audio" else "Record trip audio", RoundedCornerShape(4.dp),
                    trailing = if (recordingAudio) "Recording" else "Stays on your phone",
                ) {
                    when {
                        recordingAudio -> com.nova.rider.data.safety.TripAudio.stop()
                        androidx.core.content.ContextCompat.checkSelfPermission(audioContext, android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED ->
                            com.nova.rider.data.safety.TripAudio.start(audioContext, com.nova.rider.data.trip.TripStore.ride?.id)
                        else -> askMic.launch(android.Manifest.permission.RECORD_AUDIO)
                    }
                }
                SafetyRow(NovaIcons.Flag, "Report a safety issue", RoundedCornerShape(4.dp)) { nav.go(com.nova.rider.navigation.SupportTopicChat("Safety")) }
                SafetyRow(NovaIcons.People, "Trusted contacts", RoundedCornerShape(4.dp, 4.dp, 20.dp, 20.dp), trailing = contacts.size.toString()) {
                    showContactsSheet = true
                }
            }
        }
    }

    if (showContactsSheet) {
        TrustedContactsSheet(onDismiss = { showContactsSheet = false })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TrustedContactsSheet(onDismiss: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val contacts = ProfileStore.contacts
    var name by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var relationship by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded))) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 24.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Trusted contacts", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            if (contacts.isNotEmpty()) {
                SegmentedColumn {
                    contacts.forEachIndexed { idx, contact ->
                        val sub = listOfNotNull(contact.relationship.ifBlank { null }, contact.phone).joinToString(" · ")
                        NovaListItem(
                            idx,
                            contacts.size,
                            contact.name,
                            supporting = sub,
                            trailing = {
                                IconButton(
                                    onClick = {
                                        scope.launch {
                                            runCatching { ProfileStore.deleteContact(contact.id) }
                                                .onFailure { error = authErrorMessage(it) }
                                        }
                                    },
                                ) { Icon(NovaIcons.Close, "Remove ${contact.name}", Modifier.size(18.dp)) }
                            },
                        )
                    }
                }
            }
            NovaTextField(name, { name = it }, "Contact name", keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words))
            NovaTextField(phone, { phone = it }, "Mobile (+country code)", placeholder = com.nova.rider.feature.account.exampleInternationalMobile(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone))
            NovaTextField(relationship, { relationship = it }, "Relationship (optional)", placeholder = "Mum, Partner, Friend", keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words))
            error?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = c.error) }
            NovaButton(
                if (busy) "Adding…" else "Add trusted contact",
                enabled = name.isNotBlank() && phone.trim().startsWith("+") && !busy,
                onClick = {
                    scope.launch {
                        busy = true
                        error = null
                        try {
                            ProfileStore.addContact(name.trim(), phone.trim(), relationship.trim())
                            name = ""
                            phone = ""
                            relationship = ""
                        } catch (e: Throwable) {
                            error = authErrorMessage(e)
                        } finally {
                            busy = false
                        }
                    }
                },
            )
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun MiniAvatar(text: String, bg: Color, fg: Color, ring: Color, modifier: Modifier = Modifier) {
    Box(modifier.size(32.dp).clip(CircleShape).background(ring).padding(2.dp).clip(CircleShape).background(bg), contentAlignment = Alignment.Center) {
        Text(text, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, color = fg)
    }
}

@Composable
private fun SafetyRow(icon: ImageVector, text: String, shape: RoundedCornerShape, trailing: String? = null, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = shape, color = SafetyContainer, contentColor = SafetyInk, modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp)) {
        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Icon(icon, null)
            Text(text, Modifier.weight(1f), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            if (trailing != null) Text(trailing, fontSize = 14.sp, color = SafetyVariant)
        }
    }
}

/** The rider's most recent finished ride (for help, lost items and fare issues). Null while loading or if none. */
@Composable
private fun rememberLastTrip(): com.nova.rider.data.auth.Ride? {
    var last by remember { mutableStateOf<com.nova.rider.data.auth.Ride?>(null) }
    LaunchedEffect(Unit) {
        last = runCatching { com.nova.rider.data.auth.NovaApi.rides(limit = 10) }.getOrNull()
            ?.firstOrNull { it.status == "completed" || (it.status == "cancelled" && it.cancelFeeCents > 0) }
    }
    return last
}

private fun tripWhen(r: com.nova.rider.data.auth.Ride): String {
    val t = runCatching { java.time.Instant.parse(r.startedAt ?: r.requestedAt ?: r.createdAt).atZone(java.time.ZoneId.systemDefault()) }.getOrNull() ?: return ""
    val day = if (t.toLocalDate() == java.time.LocalDate.now()) "Today" else t.format(java.time.format.DateTimeFormatter.ofPattern("EEE d MMM"))
    return "$day ${t.format(java.time.format.DateTimeFormatter.ofPattern("h:mm a"))}"
}

private fun tripTotal(r: com.nova.rider.data.auth.Ride) = com.nova.rider.data.trip.TripFormat.money(com.nova.rider.data.trip.FareSummary.total(r), r.currency)

private data class HelpArticle(
    val topic: String,
    val title: String,
    val body: String,
    val actionLabel: String? = null,
)

private val AllHelpArticles = listOf(
    HelpArticle(
        "Payments & fares",
        "How upfront fares and card charges work",
        "You see the estimated fare before booking. When your trip ends, Nova calculates the final fare and charges your saved card automatically via Stripe. You can also pay by cash if offered in your area.",
        actionLabel = "Open Wallet",
    ),
    HelpArticle(
        "Payments & fares",
        "Why a card payment failed or shows as due",
        "If your bank declines the charge after a trip (for example insufficient funds or an expired card), Nova flags the unpaid balance so you can update your card in Wallet and settle it before booking your next ride.",
        actionLabel = "Open Wallet",
    ),
    HelpArticle(
        "Payments & fares",
        "Cancellation fees & receipts",
        "Cancelling within the grace window is free. If a driver has already travelled to your pickup, a small cancellation fee may apply. Every finished trip has a full receipt under Activity.",
    ),
    HelpArticle(
        "Safety",
        "Using the 2-second SOS hold",
        "Open Safety during or before any trip and hold the red SOS button for 2 seconds. Nova immediately alerts Nova Desk with your live coordinates, notifies your trusted contacts, and lets you call emergency services directly.",
        actionLabel = "Open Safety",
    ),
    HelpArticle(
        "Safety",
        "Live trip sharing & on-device audio recording",
        "Share your live trip link with trusted contacts so they can watch your route in real time. Trip audio recording stays encrypted on your phone and stops automatically when the trip ends.",
        actionLabel = "Open Safety",
    ),
    HelpArticle(
        "Safety",
        "Reporting a driver or vehicle concern",
        "If anything felt unsafe, the vehicle didn't match the plate shown in-app, or you need urgent follow-up, message Nova Desk right away and our safety team will review the trip.",
    ),
    HelpArticle(
        "Lost items",
        "Left something in the car?",
        "Use Report a lost item to message your driver and Nova Desk with the item details and your last trip. If you lost your phone, make sure an email address is saved on your account so we can reach you.",
        actionLabel = "Report a lost item",
    ),
    HelpArticle(
        "Account",
        "Sign-in, Passkeys & changing your details",
        "You can update your name, email, and phone in Edit profile. Passkeys let you sign in with your fingerprint or face via Android Credential Manager.",
        actionLabel = "Open Settings",
    ),
    HelpArticle(
        "Account",
        "Exporting your data or deleting your account",
        "Under Settings → Privacy & Data you can download a JSON copy of your profile, trips, receipts, and support history, or request permanent account deletion with a 30-day grace period.",
        actionLabel = "Open Settings",
    ),
    HelpArticle(
        "Accessibility",
        "Wheelchair-accessible rides & quiet mode",
        "Turn on Wheelchair-accessible vehicle or Quiet ride in Settings → Ride preferences. Your preferences are shared with your driver automatically on every booking.",
        actionLabel = "Open Settings",
    ),
    HelpArticle(
        "Accessibility",
        "App language & display",
        "Nova supports Android per-app language selection in Settings → Language, as well as dark theme and system font scaling.",
        actionLabel = "Open Settings",
    ),
    HelpArticle(
        "Offers",
        "Redeeming promo codes & inviting friends",
        "Enter promo codes or share your personal NOVA referral code from Account → Offers. Redeemed promos and friend referrals are tracked in your Offers screen.",
        actionLabel = "Open Offers",
    ),
)

private fun quickRepliesForTopic(topic: String?): List<String> = when (topic) {
    "Payments & fares" -> listOf("Fare looks wrong", "Card payment failed", "Need a receipt")
    "Safety" -> listOf("Report a safety concern", "Driver behaviour", "Wrong vehicle / plate")
    "Lost items" -> listOf("Left my phone", "Left a bag or wallet", "Driver hasn't replied")
    "Account" -> listOf("Update my details", "Passkey / sign-in issue", "Data or deletion request")
    "Accessibility" -> listOf("Wheelchair vehicle help", "Quiet ride request", "App accessibility issue")
    "Offers" -> listOf("Promo code didn't work", "Referral reward question", "Other offer question")
    else -> listOf("Fare issue", "Lost item", "Something else")
}

private fun navigateTopicShortcut(nav: Navigator, actionLabel: String) {
    when (actionLabel) {
        "Open Wallet" -> nav.go(com.nova.rider.navigation.Wallet)
        "Open Safety" -> nav.go(com.nova.rider.navigation.Safety)
        "Report a lost item" -> nav.go(LostItem)
        "Open Settings" -> nav.go(com.nova.rider.navigation.Settings)
        "Open Offers" -> nav.go(com.nova.rider.navigation.Offers)
    }
}

@Composable
fun HelpScreen(nav: Navigator) {
    val c = MaterialTheme.colorScheme
    var query by rememberSaveable { mutableStateOf("") }
    val last = rememberLastTrip()
    val trimmed = query.trim()
    val matchingArticles = remember(trimmed) {
        if (trimmed.isEmpty()) emptyList()
        else AllHelpArticles.filter {
            it.title.contains(trimmed, ignoreCase = true) ||
                it.body.contains(trimmed, ignoreCase = true) ||
                it.topic.contains(trimmed, ignoreCase = true)
        }
    }

    Box(Modifier.fillMaxSize()) {
        SubPage("Help", onBack = { nav.back() }) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(CircleShape).background(c.surfaceContainerHigh).padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(NovaIcons.Search, null, tint = c.onSurfaceVariant)
                Box(Modifier.weight(1f)) {
                    if (query.isEmpty()) Text("Search help articles", fontSize = 16.sp, color = c.onSurfaceVariant)
                    BasicTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true, textStyle = MaterialTheme.typography.bodyLarge.copy(color = c.onSurface), cursorBrush = SolidColor(c.primary))
                }
                if (query.isNotEmpty()) {
                    IconButton(onClick = { query = "" }, modifier = Modifier.size(32.dp)) {
                        Icon(NovaIcons.Close, "Clear search", modifier = Modifier.size(18.dp), tint = c.onSurfaceVariant)
                    }
                }
            }
            if (trimmed.isNotEmpty()) {
                Text(
                    if (matchingArticles.isEmpty()) "No matching articles" else "${matchingArticles.size} article${if (matchingArticles.size == 1) "" else "s"} found",
                    style = MaterialTheme.typography.labelMedium,
                    color = c.onSurfaceVariant,
                    modifier = Modifier.padding(start = 4.dp, top = 4.dp),
                )
                if (matchingArticles.isEmpty()) {
                    Surface(
                        onClick = { nav.go(com.nova.rider.navigation.SupportTopicChat(trimmed)) },
                        shape = RoundedCornerShape(24.dp),
                        color = c.surfaceContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Can't find what you need?", fontSize = 16.sp, fontWeight = FontWeight.ExtraBold)
                            Text("Tap to start a live chat with Nova Desk about \"$trimmed\".", fontSize = 14.sp, color = c.onSurfaceVariant)
                        }
                    }
                } else {
                    matchingArticles.forEach { article ->
                        HelpArticleCard(article, nav)
                    }
                }
            } else {
                if (last != null) Surface(onClick = { nav.go(com.nova.rider.navigation.Receipt(last.id)) }, shape = RoundedCornerShape(28.dp), color = c.primaryContainer, contentColor = c.onPrimaryContainer) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        ShapeBadge(NovaShape.Cookie, 52.dp, c.primary) { Icon(NovaIcons.Car, null, tint = Color.White, modifier = Modifier.size(22.dp)) }
                        Column(Modifier.weight(1f)) {
                            Text("Your last trip · ${tripWhen(last)}", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            Text("${last.dropoff.name} · ${tripTotal(last)}", fontSize = 17.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
                            Text("Get help with this trip", fontSize = 14.sp)
                        }
                        Icon(NovaIcons.Chev, null)
                    }
                }
                Text("Browse topics", style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant, modifier = Modifier.padding(start = 4.dp, top = 4.dp))
                val topics = listOf(
                    Triple("Payments & fares", NovaIcons.Card, c.surfaceContainer to c.onSurface),
                    Triple("Safety", NovaIcons.Shield, c.errorContainer to c.onErrorContainer),
                    Triple("Lost items", NovaIcons.Search, c.tertiaryContainer to c.onTertiaryContainer),
                    Triple("Account", NovaIcons.User, c.surfaceContainer to c.onSurface),
                    Triple("Accessibility", NovaIcons.Access, NovaPalette.Mint to NovaPalette.OnMint),
                    Triple("Offers", NovaIcons.Tag, c.surfaceContainer to c.onSurface),
                )
                topics.chunked(2).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { (label, icon, colors) ->
                            Surface(
                                onClick = {
                                    if (label == "Lost items") nav.go(LostItem)
                                    else nav.go(com.nova.rider.navigation.HelpTopic(label))
                                },
                                shape = RoundedCornerShape(24.dp), color = colors.first, contentColor = colors.second,
                                modifier = Modifier.weight(1f).height(96.dp),
                            ) {
                                Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.SpaceBetween) {
                                    Icon(icon, null)
                                    Text(label, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold)
                                }
                            }
                        }
                        if (row.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
            Spacer(Modifier.heightIn(min = 80.dp))
        }
        Surface(
            onClick = { nav.go(SupportChat) },
            shape = RoundedCornerShape(20.dp), color = c.primary, contentColor = Color.White, shadowElevation = 6.dp,
            modifier = Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(16.dp).heightIn(min = 64.dp),
        ) {
            Row(Modifier.padding(start = 18.dp, end = 22.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(NovaIcons.Msg, null); Text("Chat with us", fontSize = 16.sp, fontWeight = FontWeight.ExtraBold)
            }
        }
    }
}

@Composable
private fun HelpArticleCard(article: HelpArticle, nav: Navigator) {
    val c = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = c.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(article.topic.uppercase(), style = MaterialTheme.typography.labelSmall, color = c.primary, fontWeight = FontWeight.Bold)
            Text(article.title, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, color = c.onSurface)
            Text(article.body, fontSize = 14.sp, lineHeight = 20.sp, color = c.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
                article.actionLabel?.let { label ->
                    Surface(
                        onClick = { navigateTopicShortcut(nav, label) },
                        shape = CircleShape,
                        color = c.primaryContainer,
                        contentColor = c.onPrimaryContainer,
                    ) {
                        Text(label, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp))
                    }
                }
                Surface(
                    onClick = { nav.go(com.nova.rider.navigation.SupportTopicChat(article.topic)) },
                    shape = CircleShape,
                    color = c.surfaceContainerHighest,
                    contentColor = c.onSurface,
                ) {
                    Text("Ask support", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp))
                }
            }
        }
    }
}

@Composable
fun HelpTopicScreen(nav: Navigator, topic: String) {
    val articles = remember(topic) { AllHelpArticles.filter { it.topic.equals(topic, ignoreCase = true) } }
    SubPage(
        topic,
        onBack = { nav.back() },
        bottom = {
            NovaButton("Chat with us about $topic", onClick = { nav.go(com.nova.rider.navigation.SupportTopicChat(topic)) })
        },
    ) {
        if (articles.isEmpty()) {
            Text(
                "Start a live chat with Nova Desk and we'll help you right away.",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            articles.forEach { article ->
                HelpArticleCard(article, nav)
            }
        }
    }
}

private data class SupportMessage(val id: String? = null, val me: Boolean, val text: String, val hasPhoto: Boolean = false)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SupportChatScreen(nav: Navigator, initialTopic: String? = null) {
    val c = MaterialTheme.colorScheme
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val last = rememberLastTrip()
    val messages = remember { mutableStateListOf<SupportMessage>() }
    var ticketId by rememberSaveable { mutableStateOf<String?>(null) }
    var options by remember(initialTopic) { mutableStateOf(quickRepliesForTopic(initialTopic)) }
    var draft by rememberSaveable { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val list = rememberLazyListState()

    val ticketCategory = remember(initialTopic) {
        when (initialTopic) {
            "Payments & fares" -> "payments"
            "Safety" -> "safety"
            "Lost items" -> "lost_item"
            "Account" -> "account"
            "Accessibility" -> "accessibility"
            "Offers" -> "offers"
            else -> "support"
        }
    }

    LaunchedEffect(Unit) {
        val tickets = runCatching { com.nova.rider.data.auth.NovaApi.supportTickets() }.getOrNull()
        val open = tickets?.firstOrNull { it.status == "open" }
        if (open != null) {
            ticketId = open.id
            val history = runCatching { com.nova.rider.data.auth.NovaApi.supportMessages(open.id) }.getOrNull().orEmpty()
            if (history.isNotEmpty()) {
                messages.clear()
                messages.addAll(history.map { SupportMessage(it.id, it.senderRole == "user", it.body, it.mediaId != null) })
                options = emptyList()
            }
        }
    }

    // Live WebSocket listener: Nova Desk replies appear instantly without polling.
    androidx.compose.runtime.DisposableEffect(Unit) {
        val prev = com.nova.rider.data.trip.LiveRide.onSupportMessage
        com.nova.rider.data.trip.LiveRide.onSupportMessage = { tid, msg ->
            prev?.invoke(tid, msg)
            scope.launch {
                if (ticketId == null) ticketId = tid
                if (tid == ticketId && messages.none { it.id == msg.id }) {
                    val isMe = msg.senderRole == "user"
                    // Avoid duplicating a message we just added optimistically before its ID arrived.
                    val duplicateOptimistic = isMe && messages.lastOrNull()?.let { it.id == null && it.me && it.text == msg.body } == true
                    if (!duplicateOptimistic) {
                        messages.add(SupportMessage(msg.id, isMe, msg.body, msg.mediaId != null))
                        options = emptyList()
                    }
                }
            }
        }
        onDispose {
            com.nova.rider.data.trip.LiveRide.onSupportMessage = prev
        }
    }

    fun send(t: String, mediaId: String? = null) {
        val s = t.trim()
        if ((s.isEmpty() && mediaId == null) || sending) return
        scope.launch {
            sending = true; error = null
            runCatching {
                val tid = ticketId
                if (tid == null) {
                    val subject = initialTopic?.let { "$it · ${s.take(60)}" } ?: s.take(80)
                    val created = com.nova.rider.data.auth.NovaApi.createSupportTicket(last?.id, ticketCategory, subject, s.ifEmpty { "Photo attached" }, mediaId)
                    ticketId = created.id
                    null
                } else {
                    com.nova.rider.data.auth.NovaApi.sendSupportMessage(tid, s.ifEmpty { "Photo attached" }, mediaId).id
                }
            }.onSuccess { sentId ->
                if (sentId == null || messages.none { it.id == sentId }) {
                    messages.add(SupportMessage(sentId, true, s.ifEmpty { "Photo attached" }, mediaId != null))
                }
                draft = ""
                options = emptyList()
            }.onFailure {
                error = "Couldn't send message. Check your connection."
            }
            sending = false
        }
    }

    val pickPhoto = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.GetContent(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            sending = true; error = null
            val bytes: ByteArray? = runCatching { context.contentResolver.openInputStream(uri)?.use { stream -> stream.readBytes() } }.getOrNull()
            if (bytes == null) {
                error = "Couldn't read that photo."
                sending = false
                return@launch
            }
            runCatching { com.nova.rider.data.auth.NovaApi.uploadMedia("support", "image/jpeg", "support.jpg", bytes) }
                .onSuccess { media -> send(draft, media.id) }
                .onFailure { error = "Couldn't upload photo."; sending = false }
        }
    }

    LaunchedEffect(messages.size) { list.animateScrollToItem((messages.size + 1).coerceAtLeast(0)) }
    Column(Modifier.fillMaxSize().background(c.surface).readableWidth().imePadding()) {
        Row(
            Modifier.fillMaxWidth().background(c.surfaceContainerLow).statusBarsPadding().padding(start = 8.dp, end = 16.dp, top = 4.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            IconButton(onClick = { nav.back() }) { Icon(NovaIcons.Back, "Back") }
            CookieAvatar("N", c.primary, Color.White, size = 44.dp, shape = NovaShape.Burst)
            Column {
                Text(initialTopic?.let { "Nova Support · $it" } ?: "Nova Support", fontSize = 17.sp, fontWeight = FontWeight.ExtraBold)
                Text("Live chat · connected to Nova Desk", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = c.primary)
            }
        }
        LazyColumn(Modifier.weight(1f), state = list, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (last != null) item {
                Row(
                    Modifier.padding(bottom = 8.dp).fillMaxWidth().border(1.dp, c.outlineVariant, RoundedCornerShape(20.dp)).padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    IconTile(NovaIcons.Car, c.primaryContainer, c.onPrimaryContainer, size = 36.dp, radius = 12.dp, iconSize = 18.dp)
                    Column {
                        Text("${last.productName} · ${tripWhen(last)}", fontSize = 14.sp, fontWeight = FontWeight.ExtraBold)
                        Text("${last.pickup.name} → ${last.dropoff.name} · ${tripTotal(last)}", fontSize = 13.sp, color = c.onSurfaceVariant, maxLines = 1)
                    }
                }
            }
            items(messages) { m ->
                Box(Modifier.fillMaxWidth(), contentAlignment = if (m.me) Alignment.CenterEnd else Alignment.CenterStart) {
                    Text(
                        m.text,
                        Modifier.widthIn(max = 280.dp)
                            .clip(if (m.me) RoundedCornerShape(22.dp, 6.dp, 22.dp, 22.dp) else RoundedCornerShape(6.dp, 22.dp, 22.dp, 22.dp))
                            .background(if (m.me) c.primary else c.surfaceContainerHigh).padding(horizontal = 16.dp, vertical = 12.dp),
                        fontSize = 15.sp, lineHeight = 21.sp, color = if (m.me) Color.White else c.onSurface,
                    )
                }
            }
            if (options.isNotEmpty()) item {
                FlowRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    options.forEach { o ->
                        Surface(onClick = { send(o) }, shape = CircleShape, color = c.primaryContainer, contentColor = c.onPrimaryContainer, modifier = Modifier.heightIn(min = 44.dp)) {
                            Box(Modifier.padding(horizontal = 16.dp), contentAlignment = Alignment.Center) { Text(o, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold) }
                        }
                    }
                }
            }
        }
        error?.let { Text(it, fontSize = 13.sp, color = c.error, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) }
        Row(
            Modifier.fillMaxWidth().background(c.surfaceContainerLow).navigationBarsPadding().padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            IconButton(onClick = { if (!sending) pickPhoto.launch("image/*") }) { Icon(NovaIcons.Image, "Attach photo", tint = c.onSurfaceVariant) }
            Box(Modifier.weight(1f).heightIn(min = 56.dp).clip(CircleShape).background(c.surfaceContainerHighest).padding(horizontal = 20.dp), contentAlignment = Alignment.CenterStart) {
                if (draft.isEmpty()) Text("Message", fontSize = 16.sp, color = c.onSurfaceVariant)
                BasicTextField(
                    draft, { draft = it }, Modifier.fillMaxWidth(), singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = c.onSurface), cursorBrush = SolidColor(c.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send), keyboardActions = KeyboardActions(onSend = { send(draft) }),
                )
            }
            FilledIconButton(onClick = { send(draft) }, shapes = IconButtonDefaults.shapes(RoundedCornerShape(18.dp), RoundedCornerShape(28.dp)), modifier = Modifier.size(56.dp)) {
                Icon(NovaIcons.Send, "Send")
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LostItemScreen(nav: Navigator) {
    val c = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    var description by rememberSaveable { mutableStateOf("") }
    var kind by rememberSaveable { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val last = rememberLastTrip()
    val driverName = last?.driver?.firstName ?: "your driver"
    val me = com.nova.rider.data.auth.AuthStore.session?.user
    SubPage("Lost item", onBack = { nav.back() }, bottom = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            error?.let { Text(it, fontSize = 13.sp, color = c.error) }
            NovaButton(
                if (sending) "Sending…" else "Send to $driverName",
                onClick = {
                    val rideId = last?.id
                    if (rideId == null) { nav.replaceTop(SupportChat); return@NovaButton }
                    scope.launch {
                        sending = true; error = null
                        runCatching { com.nova.rider.data.auth.NovaApi.reportLostItem(rideId, kind, description.trim()) }
                            .onSuccess { nav.replaceTop(SupportChat) }
                            .onFailure { error = "Couldn't send report. Check your connection." }
                        sending = false
                    }
                },
                enabled = description.isNotBlank() && !sending,
            )
        }
    }) {
        Text("What did you leave behind?", style = MaterialTheme.typography.headlineLarge, modifier = Modifier.padding(horizontal = 8.dp))
        if (last != null) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.surfaceContainer).padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            CookieAvatar(last.driver?.initials ?: "", c.primaryContainer, c.onPrimaryContainer, size = 44.dp)
            Column {
                Text(listOfNotNull(last.driver?.firstName, last.driver?.vehicle?.let { "${it.color} ${it.model} ${it.plate}" }).joinToString(" · ").ifBlank { last.productName }, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold)
                Text("${tripWhen(last)} · ${last.dropoff.name}", fontSize = 13.sp, color = c.onSurfaceVariant)
            }
        }
        com.nova.designsystem.components.NovaTextField(description, { description = it }, "Describe the item", singleLine = false, minLines = 3)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Umbrella", "Phone", "Wallet", "Bag").forEach { k ->
                val on = k == kind
                FilterChip(
                    selected = on, onClick = { kind = k },
                    label = { Text(k, fontSize = 14.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.SemiBold) },
                    leadingIcon = if (on) { { Icon(NovaIcons.Check, null, Modifier.size(FilterChipDefaults.IconSize)) } } else null,
                    shape = RoundedCornerShape(10.dp),
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = c.secondaryContainer, selectedLabelColor = c.onSecondaryContainer, selectedLeadingIconColor = c.onSecondaryContainer),
                )
            }
        }
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.tertiaryContainer).padding(horizontal = 16.dp, vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(NovaIcons.Smartphone, null, tint = c.onTertiaryContainer)
            Text(
                buildAnnotatedString {
                    val backup = me?.email?.takeIf { it.isNotBlank() } ?: me?.phone
                    if (backup != null) { append("Lost your phone? We'll reach you here instead: "); withStyle(SpanStyle(fontWeight = FontWeight.ExtraBold)) { append(backup) } }
                    else append("Lost your phone? Add an email to your account so we can reach you.")
                },
                fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, color = c.onTertiaryContainer,
            )
        }
    }
}
