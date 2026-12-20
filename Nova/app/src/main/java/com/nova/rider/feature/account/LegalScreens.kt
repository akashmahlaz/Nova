package com.nova.rider.feature.account

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nova.designsystem.components.NovaShape
import com.nova.designsystem.components.ShapeBadge
import com.nova.designsystem.icons.NovaIcons
import com.nova.rider.data.AppConfigStore
import com.nova.rider.navigation.Navigator
import com.nova.rider.navigation.SupportTopicChat

private data class LegalSection(
    val number: String,
    val title: String,
    val paragraphs: List<String>,
)

@Composable
fun PrivacyPolicyScreen(nav: Navigator) {
    val c = MaterialTheme.colorScheme
    val context = LocalContext.current
    val sections = listOf(
        LegalSection(
            "01",
            "Who we are",
            listOf(
                "Nova Taxis Limited operates the Nova Rider, Nova Driver, and Nova Desk apps. We follow the New Zealand Privacy Act 2020 and applicable local privacy laws wherever you ride.",
                "For any privacy question, correction request, or complaint, contact our Privacy Officer directly through Nova Support or at privacy@novataxis.co.nz.",
            ),
        ),
        LegalSection(
            "02",
            "What we collect",
            listOf(
                "Account details: your name, verified phone number, email address, saved places (Home, Work, custom places), emergency contacts, and ride preferences (wheelchair-accessible vehicle, quiet ride, and location preference).",
                "Trip & location data: pickup, stops, drop-off, route, distance, duration, fare breakdown, and GPS location while booking or during an active trip. When 'Location only during trips' is enabled, Nova does not collect background location after drop-off.",
                "Payments: handled directly by Stripe. Nova never sees or stores your full card number or CVC — only the card brand, last four digits, expiry, and payment status.",
                "Safety & support: SOS incident logs, support messages, lost-item reports, and any photos you attach. Optional in-trip audio recordings stay encrypted on your phone and are never uploaded unless you choose to share them.",
            ),
        ),
        LegalSection(
            "03",
            "How we use your data",
            listOf(
                "To match you with nearby drivers, calculate transparent upfront fares, route trips accurately, process payments and tips, and send real-time trip updates and receipts.",
                "To keep riders and drivers safe — including live trip sharing with your trusted contacts, SOS escalation to our safety team, fraud prevention, and resolving lost items or fare disputes.",
                "We never sell your personal information or share it with third-party data brokers or ad networks.",
            ),
        ),
        LegalSection(
            "04",
            "Who we share it with",
            listOf(
                "Your assigned driver sees your first name, pickup/drop-off points, and ride preferences (such as wheelchair access or quiet ride) — never your personal phone number.",
                "Essential infrastructure partners: Stripe (payments), Google Maps Platform (routes & places), Firebase Cloud Messaging (push alerts), and Twilio/Resend (verification codes & receipts).",
                "Emergency services or law enforcement only when you trigger SOS or when legally required by a valid order.",
            ),
        ),
        LegalSection(
            "05",
            "Retention, export & account deletion",
            listOf(
                "You can export a complete machine-readable JSON copy of your account, trips, saved places, contacts, support tickets, promos, and notifications at any time from Settings → Download my data.",
                "When you request account deletion in Settings, every active session is signed out immediately, push notifications stop at once, and scheduled rides are cancelled.",
                "Your personal details (name, phone, email, saved places, emergency contacts, passkeys, support chats, and trip addresses) are permanently erased after a 30-day grace period. Signing back in within 30 days cancels the deletion.",
                "De-identified financial and tax records (fare totals and payment timestamps without your name or addresses) are retained for 7 years solely to meet statutory tax and accounting obligations.",
            ),
        ),
        LegalSection(
            "06",
            "Your rights",
            listOf(
                "You have the right to access, correct, export, or delete your personal information at any time.",
                "If you are unhappy with how we handle a privacy concern, you can also raise it with the Office of the Privacy Commissioner (privacy.org.nz) or your local data protection authority.",
            ),
        ),
    )

    SubPage(
        "Privacy policy",
        onBack = { nav.back() },
        actions = {
            AppConfigStore.privacyUrl?.let { url ->
                TextButton(onClick = {
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                }) { Text("Web") }
            }
        },
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = c.primaryContainer,
            contentColor = c.onPrimaryContainer,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                Modifier.padding(18.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                ShapeBadge(NovaShape.Cookie, 52.dp, c.primary) {
                    Icon(NovaIcons.Shield, null, tint = c.onPrimary, modifier = Modifier.size(24.dp))
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("Your privacy, in plain language", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold)
                    Text("No ad tracking, no data selling, full export & 30-day deletion built right into Settings.", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        sections.forEach { section -> LegalCard(section) }
        Surface(
            onClick = { nav.go(SupportTopicChat("Privacy & data request")) },
            shape = RoundedCornerShape(20.dp),
            color = c.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(NovaIcons.Msg, null, tint = c.primary)
                Column(Modifier.weight(1f)) {
                    Text("Questions about your data?", fontSize = 15.sp, fontWeight = FontWeight.ExtraBold, color = c.onSurface)
                    Text("Message Nova Support directly in-app", fontSize = 13.sp, color = c.onSurfaceVariant)
                }
                Icon(NovaIcons.Chev, null, tint = c.onSurfaceVariant)
            }
        }
    }
}

@Composable
fun TermsOfServiceScreen(nav: Navigator) {
    val c = MaterialTheme.colorScheme
    val context = LocalContext.current
    val sections = listOf(
        LegalSection(
            "01",
            "Using Nova",
            listOf(
                "By creating an account or booking a trip on Nova, you agree to these terms. You must be at least 18 years old (or have a parent or guardian's permission where permitted by law) and provide accurate contact information.",
                "Nova connects riders with independent licensed drivers and transport operators. Each driver is responsible for maintaining their licence, vehicle registration, roadworthiness, and insurance.",
            ),
        ),
        LegalSection(
            "02",
            "Fares, payments & tips",
            listOf(
                "Before you book, Nova shows an upfront fare estimate in your local trip currency based on distance, estimated time, and any live demand adjustment.",
                "If the route, stops, or wait time change significantly during the trip, the final settled fare reflects the actual distance, time, and applicable waiting fees.",
                "Card payments are processed automatically via Stripe when the trip completes. Optional tips go 100% to your driver. If a card charge is declined, you can settle the balance in-app before booking your next ride.",
            ),
        ),
        LegalSection(
            "03",
            "Cancellations & waiting time",
            listOf(
                "You can cancel for free before a driver is assigned or within the grace window after acceptance. A small cancellation fee may apply if a driver has already travelled to your pickup or waited past the grace period.",
                "Drivers who cancel without a valid reason are tracked for reliability; if your driver cancels, Nova automatically searches for the next closest driver.",
            ),
        ),
        LegalSection(
            "04",
            "Rider conduct & safety",
            listOf(
                "Treat drivers and vehicles with respect. Wear your seatbelt at all times, follow local laws, and do not smoke, vape, or carry illegal or hazardous items in a vehicle.",
                "You are responsible for reasonable cleaning or repair costs if damage or mess occurs during your trip. Threatening, abusive, or unsafe behaviour results in immediate account suspension.",
            ),
        ),
        LegalSection(
            "05",
            "Lost items & disputes",
            listOf(
                "If you leave something in a vehicle, report it from Help → Lost items as soon as possible. We notify the driver immediately and coordinate return, though Nova and drivers cannot guarantee recovery of unattended items.",
                "If you believe a fare or fee is incorrect, contact Nova Support within 14 days of the trip for a prompt review.",
            ),
        ),
        LegalSection(
            "06",
            "Liability & governing law",
            listOf(
                "Nothing in these terms limits your statutory consumer rights under the Consumer Guarantees Act 1993, Fair Trading Act 1986, or equivalent mandatory consumer protection laws in your jurisdiction.",
                "We may update these terms as Nova grows; continued use of the app after notice means you accept the updated terms.",
            ),
        ),
    )

    SubPage(
        "Terms of service",
        onBack = { nav.back() },
        actions = {
            AppConfigStore.termsUrl?.let { url ->
                TextButton(onClick = {
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                }) { Text("Web") }
            }
        },
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = c.tertiaryContainer,
            contentColor = c.onTertiaryContainer,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                Modifier.padding(18.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                ShapeBadge(NovaShape.Sunny, 52.dp, c.tertiary) {
                    Icon(NovaIcons.Doc, null, tint = c.onTertiary, modifier = Modifier.size(24.dp))
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("Fair, transparent ride terms", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold)
                    Text("Clear upfront fares, 100% tips to drivers, and full consumer protection.", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        sections.forEach { section -> LegalCard(section) }
        Surface(
            onClick = { nav.go(SupportTopicChat("Terms & fare question")) },
            shape = RoundedCornerShape(20.dp),
            color = c.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(NovaIcons.Msg, null, tint = c.primary)
                Column(Modifier.weight(1f)) {
                    Text("Need help with a trip or policy?", fontSize = 15.sp, fontWeight = FontWeight.ExtraBold, color = c.onSurface)
                    Text("Chat with Nova Support", fontSize = 13.sp, color = c.onSurfaceVariant)
                }
                Icon(NovaIcons.Chev, null, tint = c.onSurfaceVariant)
            }
        }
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
