package com.nova.rider.feature.account

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nova.designsystem.components.NovaButton
import com.nova.designsystem.components.NovaOutlinedButton
import com.nova.designsystem.components.NovaShape
import com.nova.designsystem.components.NovaTonalButton
import com.nova.designsystem.components.ShapeBadge
import com.nova.designsystem.icons.NovaIcons
import com.nova.rider.data.AppConfigStore
import com.nova.rider.data.auth.NovaApi
import com.nova.rider.data.auth.authErrorMessage
import com.nova.rider.navigation.DataExport
import com.nova.rider.navigation.Navigator
import com.nova.rider.navigation.SupportTopicChat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

private const val LEGAL_UPDATED = "13 December 2026"
private const val COMPANY_LEGAL = "NOVA TAXIS LIMITED"
private const val COMPANY_NZBN = "9429053389596"
private const val COMPANY_NUMBER = "9399303"
private const val COMPANY_DUNS = "594335430"
private const val COMPANY_ADDRESS = "209A Pomona Street, Strathern, Invercargill 9812, New Zealand"
private const val COMPANY_EMAIL = "info@novataxis.co.nz"
private const val COMPANY_PHONE_DISPLAY = "0800 11 9090"
private const val COMPANY_PHONE_TEL = "tel:+64800119090"
private const val OPC_URL = "https://www.privacy.org.nz"

private data class LegalSection(
    val number: String,
    val title: String,
    val paragraphs: List<String>,
)

private data class TableRowData(
    val primary: String,
    val secondary: String,
)

@Composable
fun PrivacyPolicyScreen(nav: Navigator) {
    val c = MaterialTheme.colorScheme
    val context = LocalContext.current
    fun openUrl(url: String) = runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }

    val subProcessors = listOf(
        TableRowData("Google Maps Platform", "Maps, place search, geocoding, and route estimates."),
        TableRowData("Stripe", "Card payments, receipts, refunds, and driver payouts. Nova never sees or stores full card numbers or CVC."),
        TableRowData("Twilio", "One-time SMS verification codes for sign-in and account security."),
        TableRowData("Resend", "Transactional sign-in verification emails and trip receipts."),
        TableRowData("Amazon Web Services", "Private encrypted S3 storage for driver documents, profile photos, and support attachments."),
        TableRowData("Google Firebase", "Push notification delivery tokens for ride status and safety alerts."),
        TableRowData("Hosting & messaging providers", "Core API hosting, server security logs, and live message routing."),
    )

    val retentionRows = listOf(
        TableRowData("Active account", "Kept while your Nova account remains open."),
        TableRowData("After deletion request", "Personal details permanently erased after a 30-day grace period."),
        TableRowData("Trip & payment records", "7 years (de-identified after account deletion) for New Zealand tax and accounting law."),
        TableRowData("Driver tax & payout records", "7 years (de-identified) for statutory tax compliance."),
        TableRowData("Support & complaint records", "2 years after the ticket or complaint is resolved."),
        TableRowData("Safety reports & SOS logs", "2 years from the incident date."),
        TableRowData("Server & security logs", "90 days rolling retention."),
        TableRowData("In-trip audio recordings", "Stored only on your phone until you delete them or choose to share them."),
    )

    val sectionsBeforeTables = listOf(
        LegalSection(
            "01",
            "Who we are",
            listOf(
                "$COMPANY_LEGAL (trading as Nova Taxis) operates the Nova Rider, Nova Driver, and Nova Desk apps. Incorporated on 3 February 2026 in New Zealand.",
                "NZBN: $COMPANY_NZBN · Company number: $COMPANY_NUMBER · DUNS: $COMPANY_DUNS.",
                "Postal address: $COMPANY_ADDRESS. Contact: $COMPANY_EMAIL or $COMPANY_PHONE_DISPLAY.",
            ),
        ),
        LegalSection(
            "02",
            "Information we collect",
            listOf(
                "Account & profile: your name, verified phone number, email address, saved places (Home, Work, custom places), trusted emergency contacts, passkey credentials, and ride preferences (wheelchair-accessible vehicle, quiet ride, and location-only-during-trips setting).",
                "Trips & location: pickup, stops, drop-off, route, distance, duration, fare breakdown, and GPS location while booking or riding. When 'Location only during trips' is turned on, Nova stops collecting background location after drop-off.",
                "Payments: processed directly by Stripe. Nova stores only the card brand, last four digits, expiry, and settlement status — never your full card number or CVC.",
                "Safety & support: SOS incident logs, support chats, lost-item reports, and any attachments you send. Optional trip audio stays on your device unless you explicitly share it.",
            ),
        ),
        LegalSection(
            "03",
            "How we use your information",
            listOf(
                "To match you with nearby drivers (including wheelchair-accessible vehicles when requested), calculate upfront fares, navigate trips, process payments and tips, and send receipts.",
                "To protect riders and drivers through live trip sharing, SOS escalation, fraud prevention, and fair dispute resolution.",
                "We never sell your personal information or share it with third-party ad networks or data brokers.",
            ),
        ),
    )

    val sectionsAfterTables = listOf(
        LegalSection(
            "05",
            "Overseas storage & safeguards",
            listOf(
                "Some of our infrastructure providers store or process data in Australia, the United States, or the European Union.",
                "Whenever personal information is transferred outside New Zealand, we use contractual safeguards comparable to the New Zealand Privacy Act 2020 (Information Privacy Principle 12).",
            ),
        ),
        LegalSection(
            "07",
            "Your rights under the Privacy Act 2020",
            listOf(
                "Access & export (Principle 6): you can download a complete copy of everything Nova holds about you at any time from Settings → Download my data.",
                "Correction (Principle 7): update your profile directly in-app or ask us to correct any inaccurate record. We respond to formal privacy requests within 20 working days.",
                "Deletion: requesting account deletion in Settings immediately signs out all devices, stops push notifications, cancels scheduled rides, and permanently erases personal details after 30 days (signing back in within 30 days cancels the request).",
                "Complaints: if you are not satisfied with our response, you can complain to the Office of the Privacy Commissioner at privacy.org.nz.",
            ),
        ),
    )

    SubPage(
        "Privacy policy",
        onBack = { nav.back() },
        actions = {
            AppConfigStore.privacyUrl?.let { url ->
                TextButton(onClick = { openUrl(url) }) { Text("Web") }
            }
        },
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = c.primaryContainer,
            contentColor = c.onPrimaryContainer,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    ShapeBadge(NovaShape.Cookie, 52.dp, c.primary) {
                        Icon(NovaIcons.Shield, null, tint = c.onPrimary, modifier = Modifier.size(24.dp))
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("Nova Taxis Privacy Policy", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold)
                        Text("Last updated $LEGAL_UPDATED · NZ Privacy Act 2020", style = MaterialTheme.typography.labelMedium)
                    }
                }
                Text(
                    "Plain-language disclosure of what Nova Taxis Limited collects, who processes it, how long we keep it, and how you can export or erase it.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }

        sectionsBeforeTables.forEach { LegalCard(it) }

        LegalTableCard(
            number = "04",
            title = "Who we share it with",
            intro = "Your assigned driver receives only your first name, pickup/drop-off points, and ride needs (wheelchair access or quiet ride) — never your personal phone number. Essential service providers:",
            rows = subProcessors,
        )

        LegalCard(sectionsAfterTables[0])

        LegalTableCard(
            number = "06",
            title = "How long we keep your data",
            intro = "We keep personal information only for as long as needed for the purpose it was collected or to comply with New Zealand law:",
            rows = retentionRows,
        )

        LegalCard(sectionsAfterTables[1])

        // Direct actions
        LegalActionRow(
            icon = NovaIcons.Download,
            title = "Download my data",
            subtitle = "Export a JSON file or readable HTML report (Principle 6)",
            onClick = { nav.go(DataExport) },
        )
        LegalActionRow(
            icon = NovaIcons.Msg,
            title = "Message Privacy & Support",
            subtitle = "Chat with Nova Support in-app",
            onClick = { nav.go(SupportTopicChat("Privacy & data request")) },
        )
        LegalActionRow(
            icon = NovaIcons.Phone,
            title = "Call $COMPANY_PHONE_DISPLAY",
            subtitle = COMPANY_EMAIL,
            onClick = { openUrl(COMPANY_PHONE_TEL) },
        )
        LegalActionRow(
            icon = NovaIcons.Globe,
            title = "Office of the Privacy Commissioner",
            subtitle = "privacy.org.nz — independent NZ regulator",
            onClick = { openUrl(OPC_URL) },
        )
    }
}

@Composable
fun TermsOfServiceScreen(nav: Navigator) {
    val c = MaterialTheme.colorScheme
    val context = LocalContext.current
    fun openUrl(url: String) = runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }

    val sections = listOf(
        LegalSection(
            "01",
            "Who can use Nova",
            listOf(
                "You must be at least 18 years old to create a Nova account and book or drive trips. By creating an account or using our apps, you agree to these Terms of Service.",
                "Nova Taxis Limited operates the technology platform connecting riders with independent licensed passenger service drivers.",
            ),
        ),
        LegalSection(
            "02",
            "Your account",
            listOf(
                "Provide accurate, up-to-date contact information and keep your login credentials, passkeys, and device secure. You are responsible for activity carried out on your account.",
                "Each Nova account has a single role (rider or driver). Do not share, transfer, or sell your account.",
            ),
        ),
        LegalSection(
            "03",
            "Bookings and fares",
            listOf(
                "Before you confirm a booking, Nova shows an upfront fare estimate in the trip's local currency based on distance, estimated duration, and live demand.",
                "If the route, stops, or waiting time change materially during the trip, the final settled fare is adjusted to reflect the actual distance, time, and waiting fees.",
                "Scheduled rides are matched ahead of pickup time; cancellation fees may apply if you cancel after a driver has already travelled to your pickup or waited past the free grace window.",
            ),
        ),
        LegalSection(
            "04",
            "Paying",
            listOf(
                "Card fares are charged automatically via Stripe when the trip completes. Optional tips go 100% to your driver.",
                "If a card charge fails, you must settle the outstanding balance in-app before booking your next ride. Cash trips are paid directly to the driver.",
            ),
        ),
        LegalSection(
            "05",
            "Riding with us",
            listOf(
                "Wear your seatbelt at all times, treat drivers and vehicles with respect, and do not smoke, vape, or carry illegal or hazardous goods.",
                "You are responsible for reasonable cleaning or repair costs if you or your party cause damage or mess in a vehicle.",
            ),
        ),
        LegalSection(
            "06",
            "Driving with Nova",
            listOf(
                "Drivers operate as independent contractors and must hold a valid driver licence, P-endorsement (where required), current vehicle registration, WoF/CoF, and appropriate commercial passenger insurance.",
                "Drivers must keep all compliance documents up to date in the Nova Driver app and maintain safe, courteous conduct at all times.",
            ),
        ),
        LegalSection(
            "07",
            "Safety and emergencies",
            listOf(
                "In an immediate emergency in New Zealand, call 111 (or your local emergency number) right away. You can also trigger SOS in-app to alert Nova's safety team and share your live trip with trusted contacts.",
                "Abusive, threatening, discriminatory, or unsafe behaviour results in immediate suspension or permanent removal.",
            ),
        ),
        LegalSection(
            "08",
            "Lost property",
            listOf(
                "If you leave an item behind, report it via Help → Lost items as soon as possible. Nova notifies your driver and helps coordinate return, though neither Nova nor drivers can guarantee recovery of unattended items.",
            ),
        ),
        LegalSection(
            "09",
            "Our liability",
            listOf(
                "Nothing in these terms limits or excludes your statutory consumer rights under the New Zealand Consumer Guarantees Act 1993 or Fair Trading Act 1986.",
                "To the extent permitted by law, Nova is not liable for indirect or consequential loss arising from third-party network outages or events outside our reasonable control.",
            ),
        ),
        LegalSection(
            "10",
            "Suspension and termination",
            listOf(
                "You may delete your account at any time in Settings. Nova may suspend or terminate access if you breach these terms, fail to pay an owed fare, or pose a safety risk.",
            ),
        ),
        LegalSection(
            "11",
            "Privacy",
            listOf(
                "Our Privacy Policy explains how we collect, use, store, and delete your personal information under the New Zealand Privacy Act 2020.",
            ),
        ),
        LegalSection(
            "12",
            "Changes to these terms",
            listOf(
                "We may update these terms as our service evolves. We will notify you of material changes in-app or by email; continued use after notice means you accept the updated terms.",
            ),
        ),
        LegalSection(
            "13",
            "Governing law",
            listOf(
                "These terms are governed by the laws of New Zealand, and any disputes are subject to the non-exclusive jurisdiction of the New Zealand courts.",
            ),
        ),
        LegalSection(
            "14",
            "Contact",
            listOf(
                "$COMPANY_LEGAL (NZBN $COMPANY_NZBN, Company No. $COMPANY_NUMBER).",
                "$COMPANY_ADDRESS · $COMPANY_EMAIL · $COMPANY_PHONE_DISPLAY.",
            ),
        ),
    )

    SubPage(
        "Terms of service",
        onBack = { nav.back() },
        actions = {
            AppConfigStore.termsUrl?.let { url ->
                TextButton(onClick = { openUrl(url) }) { Text("Web") }
            }
        },
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = c.tertiaryContainer,
            contentColor = c.onTertiaryContainer,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    ShapeBadge(NovaShape.Sunny, 52.dp, c.tertiary) {
                        Icon(NovaIcons.Doc, null, tint = c.onTertiary, modifier = Modifier.size(24.dp))
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("Nova Taxis Terms of Service", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold)
                        Text("Last updated $LEGAL_UPDATED · New Zealand law", style = MaterialTheme.typography.labelMedium)
                    }
                }
                Text(
                    "Clear upfront fares, 100% tips to drivers, safety standards, and full statutory consumer protection under New Zealand law.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }

        sections.forEach { LegalCard(it) }

        LegalActionRow(
            icon = NovaIcons.Msg,
            title = "Questions about a trip or policy?",
            subtitle = "Chat with Nova Support in-app",
            onClick = { nav.go(SupportTopicChat("Terms & fare question")) },
        )
        LegalActionRow(
            icon = NovaIcons.Phone,
            title = "Call $COMPANY_PHONE_DISPLAY",
            subtitle = COMPANY_EMAIL,
            onClick = { openUrl(COMPANY_PHONE_TEL) },
        )
    }
}

private data class ExportStats(
    val jsonText: String,
    val generatedAt: String,
    val sizeKb: Int,
    val ridesCount: Int,
    val placesCount: Int,
    val contactsCount: Int,
    val ticketsCount: Int,
    val notificationsCount: Int,
)

private fun parseExportStats(rawJson: String): ExportStats {
    val root = runCatching { Json.parseToJsonElement(rawJson).jsonObject }.getOrNull() ?: JsonObject(emptyMap())
    fun arrCount(key: String) = (root[key] as? JsonArray)?.size ?: 0
    val bytes = rawJson.toByteArray(Charsets.UTF_8).size
    val now = ZonedDateTime.now().format(DateTimeFormatter.ofPattern("d MMM yyyy, h:mm a"))
    return ExportStats(
        jsonText = rawJson,
        generatedAt = now,
        sizeKb = ((bytes + 1023) / 1024).coerceAtLeast(1),
        ridesCount = arrCount("rides"),
        placesCount = arrCount("saved_places"),
        contactsCount = arrCount("trusted_contacts"),
        ticketsCount = arrCount("support_tickets"),
        notificationsCount = arrCount("notifications"),
    )
}

private fun buildHtmlExportReport(stats: ExportStats): String {
    val escapedJson = stats.jsonText
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
    return """
<!DOCTYPE html>
<html lang="en">
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1" />
  <title>Nova Taxis — Personal Data Export</title>
  <style>
    body { font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif; margin: 0; padding: 32px 20px; background: #f8fafc; color: #0f172a; line-height: 1.55; }
    .wrap { max-width: 860px; margin: 0 auto; }
    .card { background: #ffffff; border: 1px solid #e2e8f0; border-radius: 16px; padding: 24px; margin-bottom: 20px; }
    h1 { margin: 0 0 6px; font-size: 26px; }
    .meta { color: #475569; font-size: 13px; margin: 0; }
    .grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(140px, 1fr)); gap: 12px; margin-top: 16px; }
    .stat { background: #f1f5f9; border-radius: 12px; padding: 14px; }
    .stat strong { display: block; font-size: 22px; color: #0f172a; }
    .stat span { font-size: 12px; color: #475569; }
    pre { background: #0f172a; color: #e2e8f0; padding: 18px; border-radius: 12px; overflow-x: auto; font-size: 12px; line-height: 1.5; }
  </style>
</head>
<body>
  <div class="wrap">
    <div class="card">
      <h1>Nova Taxis — Personal Data Export</h1>
      <p class="meta">Prepared on ${stats.generatedAt} · Issued under New Zealand Privacy Act 2020 (Information Privacy Principle 6)</p>
      <p class="meta">$COMPANY_LEGAL · NZBN $COMPANY_NZBN · Company No. $COMPANY_NUMBER · $COMPANY_ADDRESS</p>
      <div class="grid">
        <div class="stat"><strong>${stats.ridesCount}</strong><span>Trips</span></div>
        <div class="stat"><strong>${stats.placesCount}</strong><span>Saved places</span></div>
        <div class="stat"><strong>${stats.contactsCount}</strong><span>Trusted contacts</span></div>
        <div class="stat"><strong>${stats.ticketsCount}</strong><span>Support tickets</span></div>
        <div class="stat"><strong>${stats.notificationsCount}</strong><span>Notifications</span></div>
        <div class="stat"><strong>${stats.sizeKb} KB</strong><span>Export size</span></div>
      </div>
    </div>
    <div class="card">
      <h2>Complete machine-readable record (JSON)</h2>
      <pre>$escapedJson</pre>
    </div>
  </div>
</body>
</html>
    """.trimIndent()
}

@Composable
fun DataExportScreen(nav: Navigator) {
    val c = MaterialTheme.colorScheme
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var loading by remember { mutableStateOf(false) }
    var stats by remember { mutableStateOf<ExportStats?>(null) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val saveJsonLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val current = stats ?: return@rememberLauncherForActivityResult
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { it.write(current.jsonText.toByteArray(Charsets.UTF_8)) }
                }
            }.onSuccess {
                statusMessage = "JSON export saved to your device."
                errorMessage = null
            }.onFailure {
                errorMessage = "Couldn't save the JSON file."
            }
        }
    }

    val saveHtmlLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/html")) { uri ->
        val current = stats ?: return@rememberLauncherForActivityResult
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            runCatching {
                val html = buildHtmlExportReport(current)
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { it.write(html.toByteArray(Charsets.UTF_8)) }
                }
            }.onSuccess {
                statusMessage = "Readable HTML report saved to your device."
                errorMessage = null
            }.onFailure {
                errorMessage = "Couldn't save the HTML report."
            }
        }
    }

    SubPage("Download my data", onBack = { nav.back() }) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = c.primaryContainer,
            contentColor = c.onPrimaryContainer,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    ShapeBadge(NovaShape.Cookie, 52.dp, c.primary) {
                        Icon(NovaIcons.Download, null, tint = c.onPrimary, modifier = Modifier.size(24.dp))
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("Your personal data copy", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold)
                        Text("NZ Privacy Act 2020 · Principle 6", style = MaterialTheme.typography.labelMedium)
                    }
                }
                Text(
                    "Export a complete copy of your account profile, ride preferences, trips, saved places, trusted contacts, support tickets, promos, and notifications.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }

        val ready = stats
        if (ready == null) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
                    .background(c.surfaceContainerLow)
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("What's inside your export", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold)
                listOf(
                    "Account details, verified contacts, and ride preferences",
                    "Complete trip history with routes, fares, and preferences",
                    "Saved places, trusted emergency contacts, and support tickets",
                    "Promotions, notifications, and data controller metadata",
                ).forEach { item ->
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
                        Icon(NovaIcons.Check, null, tint = c.primary, modifier = Modifier.size(18.dp))
                        Text(item, style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
                    }
                }
                Spacer(Modifier.height(4.dp))
                NovaButton(
                    if (loading) "Preparing your export…" else "Prepare my data export",
                    enabled = !loading,
                    onClick = {
                        scope.launch {
                            loading = true
                            errorMessage = null
                            statusMessage = null
                            runCatching { NovaApi.exportMyData() }
                                .onSuccess { raw -> stats = parseExportStats(raw) }
                                .onFailure { e -> errorMessage = authErrorMessage(e) }
                            loading = false
                        }
                    },
                )
            }
        } else {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(24.dp))
                    .background(c.surfaceContainerLow)
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Column {
                        Text("Export ready", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold)
                        Text("Generated ${ready.generatedAt} · ${ready.sizeKb} KB", style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                    }
                    Box(Modifier.clip(CircleShape).background(c.primaryContainer).padding(horizontal = 10.dp, vertical = 4.dp)) {
                        Text("Verified", fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, color = c.onPrimaryContainer)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    ExportCountPill("${ready.ridesCount}", "Trips", Modifier.weight(1f))
                    ExportCountPill("${ready.placesCount}", "Places", Modifier.weight(1f))
                    ExportCountPill("${ready.contactsCount}", "Contacts", Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    ExportCountPill("${ready.ticketsCount}", "Tickets", Modifier.weight(1f))
                    ExportCountPill("${ready.notificationsCount}", "Alerts", Modifier.weight(1f))
                    ExportCountPill("${ready.sizeKb} KB", "Size", Modifier.weight(1f))
                }
                NovaButton(
                    "Save readable HTML report",
                    leadingIcon = NovaIcons.Doc,
                    onClick = { saveHtmlLauncher.launch("nova-my-data-${LocalDate.now()}.html") },
                )
                NovaTonalButton(
                    "Save machine-readable JSON",
                    leadingIcon = NovaIcons.Download,
                    onClick = { saveJsonLauncher.launch("nova-my-data-${LocalDate.now()}.json") },
                )
                NovaOutlinedButton(
                    "Share export summary",
                    onClick = {
                        val summary = buildString {
                            appendLine("Nova Taxis Personal Data Export (${ready.generatedAt})")
                            appendLine("Controller: $COMPANY_LEGAL (NZBN $COMPANY_NZBN)")
                            appendLine("Trips: ${ready.ridesCount} · Saved places: ${ready.placesCount} · Trusted contacts: ${ready.contactsCount} · Support tickets: ${ready.ticketsCount}")
                            appendLine("Size: ${ready.sizeKb} KB")
                        }
                        val intent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_SUBJECT, "Nova Taxis — Personal Data Export")
                            putExtra(Intent.EXTRA_TEXT, summary)
                        }
                        runCatching { context.startActivity(Intent.createChooser(intent, "Share export summary")) }
                    },
                )
            }
        }

        if (loading) {
            Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                LoadingIndicator()
            }
        }
        statusMessage?.let {
            Text(it, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = c.primary, modifier = Modifier.padding(horizontal = 4.dp))
        }
        errorMessage?.let {
            Text(it, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = c.error, modifier = Modifier.padding(horizontal = 4.dp))
        }
    }
}

@Composable
private fun ExportCountPill(value: String, label: String, modifier: Modifier = Modifier) {
    val c = MaterialTheme.colorScheme
    Column(
        modifier
            .clip(RoundedCornerShape(16.dp))
            .background(c.surfaceContainerHigh)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(value, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, color = c.onSurface)
        Text(label, fontSize = 12.sp, color = c.onSurfaceVariant)
    }
}

@Composable
private fun LegalCard(section: LegalSection) {
    val c = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(c.surfaceContainerLow)
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                section.number,
                fontSize = 12.sp,
                fontWeight = FontWeight.ExtraBold,
                color = c.primary,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(c.primaryContainer)
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            )
            Text(section.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold, color = c.onSurface)
        }
        section.paragraphs.forEach { body ->
            Text(body, style = MaterialTheme.typography.bodyMedium, lineHeight = 21.sp, color = c.onSurfaceVariant)
        }
    }
}

@Composable
private fun LegalTableCard(number: String, title: String, intro: String, rows: List<TableRowData>) {
    val c = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(c.surfaceContainerLow)
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                number,
                fontSize = 12.sp,
                fontWeight = FontWeight.ExtraBold,
                color = c.primary,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(c.primaryContainer)
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            )
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold, color = c.onSurface)
        }
        Text(intro, style = MaterialTheme.typography.bodyMedium, lineHeight = 21.sp, color = c.onSurfaceVariant)
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(c.surfaceContainer)
                .padding(horizontal = 14.dp, vertical = 8.dp),
        ) {
            rows.forEachIndexed { idx, row ->
                Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(row.primary, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = c.onSurface)
                    Text(row.secondary, fontSize = 13.sp, lineHeight = 19.sp, color = c.onSurfaceVariant)
                }
                if (idx < rows.lastIndex) {
                    HorizontalDivider(color = c.outlineVariant.copy(alpha = 0.5f))
                }
            }
        }
    }
}

@Composable
private fun LegalActionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(20.dp),
        color = c.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(icon, null, tint = c.primary)
            Column(Modifier.weight(1f)) {
                Text(title, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold, color = c.onSurface)
                Text(subtitle, fontSize = 13.sp, color = c.onSurfaceVariant)
            }
            Icon(NovaIcons.Chev, null, tint = c.onSurfaceVariant)
        }
    }
}
