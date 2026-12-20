package com.nova.driver.feature.account

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nova.designsystem.components.NovaButton
import com.nova.designsystem.components.NovaOutlinedButton
import com.nova.designsystem.components.NovaShape
import com.nova.designsystem.components.NovaTextField
import com.nova.designsystem.components.NovaTonalButton
import com.nova.designsystem.components.SegmentedColumn
import com.nova.designsystem.components.NovaListItem
import com.nova.designsystem.components.ShapeBadge
import com.nova.designsystem.icons.NovaIcons
import com.nova.designsystem.theme.NovaTheme
import com.nova.driver.data.AppConfigStore
import com.nova.driver.data.api.DriverApi
import com.nova.driver.data.api.errorMessage
import com.nova.driver.feature.common.SubPage
import com.nova.driver.navigation.DataExport
import com.nova.driver.navigation.Navigator
import com.nova.driver.navigation.Support
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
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

private data class DriverLegalSection(
    val number: String,
    val title: String,
    val paragraphs: List<String>,
)

private data class DriverTableRow(
    val primary: String,
    val secondary: String,
)

@Composable
fun PrivacyPolicyScreen(nav: Navigator) {
    val c = MaterialTheme.colorScheme
    val context = LocalContext.current
    fun openUrl(url: String) = runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }

    val subProcessors = listOf(
        DriverTableRow("Google Maps Platform", "Maps, place search, geocoding, and live turn-by-turn route estimates."),
        DriverTableRow("Stripe", "Card fare settlement, tips, identity verification (Stripe Connect), and bank payouts."),
        DriverTableRow("Twilio", "One-time SMS verification codes for sign-in and account security."),
        DriverTableRow("Resend", "Transactional account emails, document updates, and payout summaries."),
        DriverTableRow("Amazon Web Services", "Private encrypted S3 storage for driver licences, WoF/CoF, insurance documents, and support attachments."),
        DriverTableRow("Google Firebase", "Push notification delivery tokens for ride offers, messages, and safety alerts."),
        DriverTableRow("Hosting & messaging providers", "Core dispatch API hosting, server security logs, and live message routing."),
    )

    val retentionRows = listOf(
        DriverTableRow("Active driver account", "Kept while your Nova Driver account remains open."),
        DriverTableRow("After deletion request", "Personal details, licence & vehicle documents erased after a 30-day grace period."),
        DriverTableRow("Trip & payment records", "7 years (de-identified after deletion) for New Zealand tax and accounting law."),
        DriverTableRow("Driver tax & payout records", "7 years (de-identified) for IRD / statutory tax compliance."),
        DriverTableRow("Support & complaint records", "2 years after the ticket or complaint is resolved."),
        DriverTableRow("Safety reports & SOS logs", "2 years from the incident date."),
        DriverTableRow("Server & security logs", "90 days rolling retention."),
        DriverTableRow("Live GPS while online", "Used for dispatch and route pricing; live pings are not retained indefinitely outside trip records."),
    )

    val sectionsBeforeTables = listOf(
        DriverLegalSection(
            "01",
            "Who we are",
            listOf(
                "$COMPANY_LEGAL (trading as Nova Taxis) operates the Nova Rider, Nova Driver, and Nova Desk apps. Incorporated on 3 February 2026 in New Zealand.",
                "NZBN: $COMPANY_NZBN · Company number: $COMPANY_NUMBER · DUNS: $COMPANY_DUNS.",
                "Postal address: $COMPANY_ADDRESS. Contact: $COMPANY_EMAIL or $COMPANY_PHONE_DISPLAY.",
            ),
        ),
        DriverLegalSection(
            "02",
            "Information we collect from drivers",
            listOf(
                "Account & compliance: your name, verified phone number, email address, driver licence number and expiry, P-endorsement, vehicle registration, WoF/CoF, insurance certificates, and passkey credentials.",
                "Location & shift activity: GPS location, heading, and speed while you are online or on an active trip, plus online shift hours, trip routes, earnings, and rider/driver ratings.",
                "Payouts & tax: payout schedule, GST status, masked bank reference, and Stripe Connect onboarding status. Full identity and banking verification is handled directly by Stripe.",
                "Safety & support: SOS incident logs, support chat messages, and any documents or photos you upload.",
            ),
        ),
        DriverLegalSection(
            "03",
            "How we use your information",
            listOf(
                "To verify your eligibility to drive, dispatch nearby trips (including wheelchair-accessible requests when your vehicle qualifies), calculate earnings, and transfer payouts and 100% of tips.",
                "To maintain rider and driver safety, prevent fraud, comply with NZ transport and tax laws, and resolve fare or trip disputes.",
                "We never sell your personal information or share it with third-party ad networks or data brokers.",
            ),
        ),
    )

    val sectionsAfterTables = listOf(
        DriverLegalSection(
            "05",
            "Overseas storage & safeguards",
            listOf(
                "Some of our infrastructure providers store or process data in Australia, the United States, or the European Union.",
                "Whenever personal information is transferred outside New Zealand, we use contractual safeguards comparable to the New Zealand Privacy Act 2020 (Information Privacy Principle 12).",
            ),
        ),
        DriverLegalSection(
            "07",
            "Your rights under the Privacy Act 2020",
            listOf(
                "Access & export (Principle 6): download a complete copy of your driver account, vehicles, documents, trips, payouts, and support records anytime from Settings → Download my data.",
                "Correction (Principle 7): update your vehicle or documents directly in-app or message Driver Support. We respond to formal privacy requests within 20 working days.",
                "Deletion: requesting account deletion in Settings removes you from dispatch immediately, signs out all devices, and permanently erases personal details after 30 days.",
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
                    "Plain-language disclosure of what Nova Taxis Limited collects from drivers, who processes it, how long we keep it, and how to export or erase it.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }

        sectionsBeforeTables.forEach { DriverLegalCard(it) }

        DriverLegalTableCard(
            number = "04",
            title = "Who we share it with",
            intro = "Riders on your active trip see your first name, vehicle make/model/colour/plate, rating, and live location during the trip — never your personal phone number. Essential service providers:",
            rows = subProcessors,
        )

        DriverLegalCard(sectionsAfterTables[0])

        DriverLegalTableCard(
            number = "06",
            title = "How long we keep your data",
            intro = "We retain driver records only for as long as needed to operate the service or meet New Zealand statutory obligations:",
            rows = retentionRows,
        )

        DriverLegalCard(sectionsAfterTables[1])

        DriverLegalActionRow(
            icon = NovaIcons.Download,
            title = "Download my data",
            subtitle = "Preview and export your driver records as HTML or JSON",
            onClick = { nav.go(DataExport) },
        )
        DriverLegalActionRow(
            icon = NovaIcons.Msg,
            title = "Chat with Driver Support",
            subtitle = "Open an in-app privacy or account ticket",
            onClick = { nav.go(Support) },
        )
        DriverLegalActionRow(
            icon = NovaIcons.Phone,
            title = "Call $COMPANY_PHONE_DISPLAY",
            subtitle = COMPANY_EMAIL,
            onClick = { openUrl(COMPANY_PHONE_TEL) },
        )
        DriverLegalActionRow(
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
        DriverLegalSection(
            "01",
            "Who can use Nova",
            listOf(
                "You must be at least 18 years old and legally entitled to drive a passenger service vehicle in your operating region. By using Nova Driver, you agree to these Terms of Service.",
                "Nova Taxis Limited operates the technology platform connecting riders with independent licensed drivers.",
            ),
        ),
        DriverLegalSection(
            "02",
            "Your account",
            listOf(
                "Provide accurate contact, licence, and vehicle details and keep your login and passkeys secure. Each Nova account has a single role (driver or rider) and may not be shared or transferred.",
            ),
        ),
        DriverLegalSection(
            "03",
            "Bookings and fares",
            listOf(
                "Upfront fares are calculated from route distance, estimated duration, and live demand. When the actual route, stops, or waiting time change materially, the settled fare adjusts accordingly.",
            ),
        ),
        DriverLegalSection(
            "04",
            "Paying & driver payouts",
            listOf(
                "Card fares (less Nova's service fee) and 100% of rider tips are transferred to your verified Stripe Connect payout account automatically.",
                "On cash trips you keep the cash fare directly, and Nova's service fee is deducted from your upcoming card payouts.",
            ),
        ),
        DriverLegalSection(
            "05",
            "Riding with us",
            listOf(
                "Riders are required to wear seatbelts, treat drivers and vehicles with respect, and cover reasonable cleaning or repair costs if they cause mess or damage.",
            ),
        ),
        DriverLegalSection(
            "06",
            "Driving with Nova",
            listOf(
                "You drive as an independent contractor, not an employee of Nova Taxis Limited. You are responsible for your own tax, GST (if registered), ACC levies, and vehicle operating expenses.",
                "You must hold a valid driver licence, P-endorsement (where required), current vehicle registration, WoF/CoF, and commercial passenger insurance, and upload renewed documents promptly before expiry.",
                "Respect rider preferences shown on the trip card (including wheelchair accessibility and quiet ride requests).",
            ),
        ),
        DriverLegalSection(
            "07",
            "Safety and emergencies",
            listOf(
                "In an immediate emergency in New Zealand, call 111 (or your local emergency number) right away. You can trigger SOS in-app at any time to alert Nova's safety team.",
                "Unsafe driving, harassment, discrimination, or fraud results in immediate suspension or permanent deactivation.",
            ),
        ),
        DriverLegalSection(
            "08",
            "Lost property",
            listOf(
                "If a rider leaves an item in your vehicle, notify Driver Support promptly so we can coordinate a safe return.",
            ),
        ),
        DriverLegalSection(
            "09",
            "Our liability",
            listOf(
                "Nothing in these terms limits any non-excludable statutory rights under New Zealand law (including the Consumer Guarantees Act 1993 where applicable).",
                "To the extent permitted by law, Nova is not liable for indirect or consequential loss arising from network outages or events outside our reasonable control.",
            ),
        ),
        DriverLegalSection(
            "10",
            "Suspension and termination",
            listOf(
                "You may stop driving or delete your account at any time in Settings. Nova may pause or deactivate your driver access if required documents expire, safety standards are breached, or terms are violated.",
            ),
        ),
        DriverLegalSection(
            "11",
            "Privacy",
            listOf(
                "Our Privacy Policy explains how we collect, use, store, and delete your personal information under the New Zealand Privacy Act 2020.",
            ),
        ),
        DriverLegalSection(
            "12",
            "Changes to these terms",
            listOf(
                "We may update these terms as Nova evolves and will notify you of material changes in-app or by email.",
            ),
        ),
        DriverLegalSection(
            "13",
            "Governing law",
            listOf(
                "These terms are governed by the laws of New Zealand, and disputes are subject to the non-exclusive jurisdiction of the New Zealand courts.",
            ),
        ),
        DriverLegalSection(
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
                    "Driver contractor agreement, payout rules, 100% tips, compliance obligations, and safety standards.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }

        sections.forEach { DriverLegalCard(it) }

        DriverLegalActionRow(
            icon = NovaIcons.Msg,
            title = "Questions about driving with Nova?",
            subtitle = "Chat with Driver Support in-app",
            onClick = { nav.go(Support) },
        )
        DriverLegalActionRow(
            icon = NovaIcons.Phone,
            title = "Call $COMPANY_PHONE_DISPLAY",
            subtitle = COMPANY_EMAIL,
            onClick = { openUrl(COMPANY_PHONE_TEL) },
        )
    }
}

private data class DriverExportStats(
    val jsonText: String,
    val generatedAt: String,
    val sizeKb: Int,
    val tripsCount: Int,
    val vehiclesCount: Int,
    val docsCount: Int,
    val transfersCount: Int,
    val ticketsCount: Int,
)

private fun parseDriverExport(rawJson: String): DriverExportStats {
    val root = runCatching { Json.parseToJsonElement(rawJson).jsonObject }.getOrNull() ?: JsonObject(emptyMap())
    fun arrCount(key: String) = (root[key] as? JsonArray)?.size ?: 0
    val bytes = rawJson.toByteArray(Charsets.UTF_8).size
    val now = ZonedDateTime.now().format(DateTimeFormatter.ofPattern("d MMM yyyy, h:mm a"))
    return DriverExportStats(
        jsonText = rawJson,
        generatedAt = now,
        sizeKb = ((bytes + 1023) / 1024).coerceAtLeast(1),
        tripsCount = arrCount("driver_rides"),
        vehiclesCount = arrCount("vehicles"),
        docsCount = arrCount("documents"),
        transfersCount = arrCount("driver_transfers"),
        ticketsCount = arrCount("support_tickets"),
    )
}

private fun buildDriverHtmlReport(stats: DriverExportStats): String {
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
  <title>Nova Driver — Personal Data Export</title>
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
      <h1>Nova Driver — Personal Data Export</h1>
      <p class="meta">Prepared on ${stats.generatedAt} · Issued under New Zealand Privacy Act 2020 (Information Privacy Principle 6)</p>
      <p class="meta">$COMPANY_LEGAL · NZBN $COMPANY_NZBN · Company No. $COMPANY_NUMBER · $COMPANY_ADDRESS</p>
      <div class="grid">
        <div class="stat"><strong>${stats.tripsCount}</strong><span>Trips driven</span></div>
        <div class="stat"><strong>${stats.vehiclesCount}</strong><span>Vehicles</span></div>
        <div class="stat"><strong>${stats.docsCount}</strong><span>Documents</span></div>
        <div class="stat"><strong>${stats.transfersCount}</strong><span>Payout transfers</span></div>
        <div class="stat"><strong>${stats.ticketsCount}</strong><span>Support tickets</span></div>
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
    var stats by remember { mutableStateOf<DriverExportStats?>(null) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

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
                errorMsg = null
            }.onFailure {
                errorMsg = "Couldn't save the JSON file."
            }
        }
    }

    val saveHtmlLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/html")) { uri ->
        val current = stats ?: return@rememberLauncherForActivityResult
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            runCatching {
                val html = buildDriverHtmlReport(current)
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { it.write(html.toByteArray(Charsets.UTF_8)) }
                }
            }.onSuccess {
                statusMessage = "Readable HTML report saved to your device."
                errorMsg = null
            }.onFailure {
                errorMsg = "Couldn't save the HTML report."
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
                        Text("Your driver data copy", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold)
                        Text("NZ Privacy Act 2020 · Principle 6", style = MaterialTheme.typography.labelMedium)
                    }
                }
                Text(
                    "Export your driver profile, vehicles, uploaded compliance documents, trips driven, payout transfers, safety logs, and support tickets.",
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
                Text("What's included", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold)
                listOf(
                    "Driver account, licence metadata, and vehicle records",
                    "Compliance documents status and upload history",
                    "Trips driven, earnings, and Stripe payout transfers",
                    "Support tickets, notifications, and safety incident records",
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
                            errorMsg = null
                            statusMessage = null
                            runCatching { DriverApi.exportMyData() }
                                .onSuccess { raw -> stats = parseDriverExport(raw) }
                                .onFailure { e -> errorMsg = errorMessage(e) }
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
                    Box(Modifier.clip(CircleShape).background(NovaTheme.colors.cta).padding(horizontal = 10.dp, vertical = 4.dp)) {
                        Text("Verified", fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, color = NovaTheme.colors.onCta)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    DriverExportCountPill("${ready.tripsCount}", "Trips", Modifier.weight(1f))
                    DriverExportCountPill("${ready.vehiclesCount}", "Vehicles", Modifier.weight(1f))
                    DriverExportCountPill("${ready.docsCount}", "Docs", Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    DriverExportCountPill("${ready.transfersCount}", "Payouts", Modifier.weight(1f))
                    DriverExportCountPill("${ready.ticketsCount}", "Tickets", Modifier.weight(1f))
                    DriverExportCountPill("${ready.sizeKb} KB", "Size", Modifier.weight(1f))
                }
                NovaButton(
                    "Save readable HTML report",
                    leadingIcon = NovaIcons.Doc,
                    onClick = { saveHtmlLauncher.launch("nova-driver-data-${LocalDate.now()}.html") },
                )
                NovaTonalButton(
                    "Save machine-readable JSON",
                    leadingIcon = NovaIcons.Download,
                    onClick = { saveJsonLauncher.launch("nova-driver-data-${LocalDate.now()}.json") },
                )
                NovaOutlinedButton(
                    "Share export summary",
                    onClick = {
                        val summary = buildString {
                            appendLine("Nova Driver Personal Data Export (${ready.generatedAt})")
                            appendLine("Controller: $COMPANY_LEGAL (NZBN $COMPANY_NZBN)")
                            appendLine("Trips: ${ready.tripsCount} · Vehicles: ${ready.vehiclesCount} · Documents: ${ready.docsCount} · Payouts: ${ready.transfersCount} · Support tickets: ${ready.ticketsCount}")
                            appendLine("Size: ${ready.sizeKb} KB")
                        }
                        val intent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_SUBJECT, "Nova Driver — Personal Data Export")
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
        errorMsg?.let {
            Text(it, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = c.error, modifier = Modifier.padding(horizontal = 4.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DriverSupportScreen(nav: Navigator) {
    val c = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    var tickets by remember { mutableStateOf<List<DriverApi.SupportTicket>?>(null) }
    var activeTicket by remember { mutableStateOf<DriverApi.SupportTicket?>(null) }
    var messages by remember { mutableStateOf<List<DriverApi.SupportMessageRes>>(emptyList()) }
    var creatingNew by remember { mutableStateOf(false) }
    var category by remember { mutableStateOf("payouts") }
    var subject by remember { mutableStateOf("") }
    var firstMessage by remember { mutableStateOf("") }
    var replyText by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun loadTickets() {
        scope.launch {
            runCatching { DriverApi.supportTickets() }
                .onSuccess { tickets = it; error = null }
                .onFailure { error = errorMessage(it) }
        }
    }

    fun openTicket(t: DriverApi.SupportTicket) {
        activeTicket = t
        creatingNew = false
        scope.launch {
            busy = true
            runCatching { DriverApi.supportMessages(t.id) }
                .onSuccess { messages = it; error = null }
                .onFailure { error = errorMessage(it) }
            busy = false
        }
    }

    LaunchedEffect(Unit) { loadTickets() }

    val selected = activeTicket
    when {
        selected != null -> {
            SubPage(
                selected.subject.ifBlank { "Support ticket" },
                onBack = { activeTicket = null; loadTickets() },
                bottom = {
                    if (selected.status != "closed") {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            NovaTextField(
                                value = replyText,
                                onValueChange = { replyText = it },
                                label = "Message support",
                                modifier = Modifier.weight(1f),
                                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                            )
                            IconButton(
                                enabled = replyText.isNotBlank() && !busy,
                                onClick = {
                                    val body = replyText.trim()
                                    if (body.isEmpty()) return@IconButton
                                    scope.launch {
                                        busy = true
                                        error = null
                                        runCatching { DriverApi.sendSupportMessage(selected.id, body) }
                                            .onSuccess { sent ->
                                                replyText = ""
                                                messages = messages + sent
                                            }
                                            .onFailure { error = errorMessage(it) }
                                        busy = false
                                    }
                                },
                            ) {
                                Icon(NovaIcons.Send, "Send", tint = if (replyText.isNotBlank()) c.primary else c.onSurfaceVariant)
                            }
                        }
                    } else {
                        Text("This ticket is closed. Start a new conversation if you still need help.", fontSize = 13.sp, color = c.onSurfaceVariant)
                    }
                },
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(c.surfaceContainerHigh)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(selected.category.replace('_', ' ').replaceFirstChar { it.uppercase() }, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = c.onSurfaceVariant)
                    Text(selected.status.uppercase(), fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, color = c.primary)
                }
                error?.let { Text(it, fontSize = 13.sp, color = c.error) }
                if (busy && messages.isEmpty()) {
                    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { LoadingIndicator() }
                } else if (messages.isEmpty()) {
                    Text("No messages yet. Send a message below and Nova Support will reply here.", fontSize = 14.sp, color = c.onSurfaceVariant)
                } else {
                    messages.forEach { m ->
                        val mine = m.senderRole != "admin"
                        val time = runCatching {
                            Instant.parse(m.createdAt).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("d MMM, h:mm a"))
                        }.getOrNull()
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start,
                        ) {
                            Column(
                                Modifier
                                    .widthIn(max = 300.dp)
                                    .clip(RoundedCornerShape(20.dp))
                                    .background(if (mine) NovaTheme.colors.cta else c.surfaceContainerHigh)
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                if (!mine) {
                                    Text("Nova Support", fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, color = c.primary)
                                }
                                Text(m.body, fontSize = 15.sp, color = if (mine) NovaTheme.colors.onCta else c.onSurface)
                                time?.let {
                                    Text(
                                        it,
                                        fontSize = 11.sp,
                                        color = if (mine) NovaTheme.colors.onCta.copy(alpha = 0.72f) else c.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        creatingNew -> {
            val categories = listOf(
                "payouts" to "Earnings & payouts",
                "documents" to "Documents",
                "trip" to "Trip issue",
                "safety" to "Safety",
                "account" to "Account & privacy",
                "general" to "Other",
            )
            SubPage(
                "New support ticket",
                onBack = { creatingNew = false },
                bottom = {
                    error?.let { Text(it, fontSize = 13.sp, color = c.error) }
                    NovaButton(
                        if (busy) "Sending…" else "Start conversation",
                        enabled = subject.isNotBlank() && firstMessage.isNotBlank() && !busy,
                        onClick = {
                            scope.launch {
                                busy = true
                                error = null
                                runCatching {
                                    DriverApi.createSupportTicket(
                                        rideId = null,
                                        category = category,
                                        subject = subject.trim(),
                                        message = firstMessage.trim(),
                                    )
                                }.onSuccess { created ->
                                    subject = ""
                                    firstMessage = ""
                                    openTicket(created)
                                }.onFailure { error = errorMessage(it) }
                                busy = false
                            }
                        },
                    )
                },
            ) {
                Text("Topic", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = c.primary)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    categories.forEach { (key, label) ->
                        val on = category == key
                        FilterChip(
                            selected = on,
                            onClick = { category = key },
                            label = { Text(label, fontSize = 14.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = NovaTheme.colors.cta,
                                selectedLabelColor = NovaTheme.colors.onCta,
                            ),
                        )
                    }
                }
                NovaTextField(
                    value = subject,
                    onValueChange = { subject = it },
                    label = "Subject",
                    placeholder = "Short summary of your issue",
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                )
                NovaTextField(
                    value = firstMessage,
                    onValueChange = { firstMessage = it },
                    label = "How can we help?",
                    placeholder = "Share trip details, payout dates, or document questions",
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                )
            }
        }

        else -> {
            SubPage(
                "Support chat",
                onBack = { nav.back() },
                bottom = {
                    NovaButton(
                        "New support ticket",
                        leadingIcon = NovaIcons.Msg,
                        onClick = { creatingNew = true; error = null },
                    )
                },
            ) {
                error?.let { Text(it, fontSize = 14.sp, color = c.error) }
                val list = tickets
                when {
                    list == null && error == null -> Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { LoadingIndicator() }
                    list.isNullOrEmpty() -> {
                        Surface(shape = RoundedCornerShape(28.dp), color = c.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
                            Column(
                                Modifier.padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                ShapeBadge(NovaShape.Cookie, 72.dp, c.primaryContainer) {
                                    Icon(NovaIcons.Msg, null, tint = c.onPrimaryContainer, modifier = Modifier.size(32.dp))
                                }
                                Text("Message Nova Driver Support", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold)
                                Text(
                                    "Get help with payouts, document approvals, trips, or account questions directly in-app. Our Nova Desk team replies in real time.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = c.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    else -> {
                        Text("Your conversations", style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant, modifier = Modifier.padding(start = 4.dp))
                        SegmentedColumn {
                            list.forEachIndexed { i, t ->
                                val updated = runCatching {
                                    Instant.parse(t.updatedAt).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("d MMM, h:mm a"))
                                }.getOrNull()
                                NovaListItem(
                                    i,
                                    list.size,
                                    t.subject.ifBlank { t.category.replaceFirstChar { it.uppercase() } },
                                    supporting = listOfNotNull(t.status.replaceFirstChar { it.uppercase() }, updated).joinToString(" · "),
                                    leading = { Icon(NovaIcons.Msg, null, tint = c.primary) },
                                    trailing = { Icon(NovaIcons.Chev, null) },
                                    onClick = { openTicket(t) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DriverExportCountPill(value: String, label: String, modifier: Modifier = Modifier) {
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
private fun DriverLegalCard(section: DriverLegalSection) {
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
private fun DriverLegalTableCard(number: String, title: String, intro: String, rows: List<DriverTableRow>) {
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
private fun DriverLegalActionRow(
    icon: ImageVector,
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
