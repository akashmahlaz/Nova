package com.nova.admin

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.nova.admin.data.*
import com.nova.admin.feature.isLive
import com.nova.admin.feature.needsDriver
import com.nova.admin.platform.Notifier
import com.nova.admin.ui.components.*
import com.nova.admin.ui.theme.DeskTheme
import com.nova.admin.ui.theme.scheme
import com.nova.admin.ui.theme.type

/**
 * 52 · The floating bubble: who's calling, the booking in progress and live trips, small enough
 * to sit over the phone app while you talk. Tapping anything opens the full desk.
 */
class BubbleActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SessionStore.init(applicationContext)
        DeskPrefs.init(applicationContext)
        val phone = intent.getStringExtra(Notifier.EXTRA_PHONE)
        setContent { DeskTheme { Bubble(phone) { route, id, p -> open(route, id, p) } } }
    }

    private fun open(route: String, id: String?, phone: String?) {
        startActivity(
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(Notifier.EXTRA_ROUTE, route).putExtra(Notifier.EXTRA_ID, id).putExtra(Notifier.EXTRA_PHONE, phone),
        )
    }
}

@Composable
private fun Bubble(phone: String?, open: (String, String?, String?) -> Unit) {
    val caller = rememberLoad(phone) { phone?.let { Api.caller(it) } }
    val rides = rememberLoad(pollMs = 10_000) { Api.rides().filter { it.isLive() || it.needsDriver() } }
    Surface(Modifier.fillMaxSize(), color = scheme.surface) {
        PageList(PaddingValues(top = 12.dp)) {
            if (SessionStore.session == null) { item { EmptyState("Sign in to Nova Desk first") }; return@PageList }
            if (phone != null) item {
                val c = caller.data
                RowCard(c?.account?.name ?: Fmt.phone(phone), listOfNotNull(Fmt.phone(phone), c?.usualPickup?.let { "Usually $it" }).joinToString(" · "),
                    overline = "ON THE LINE", leading = { Avatar(c?.account?.name ?: "?", 40) }, container = scheme.primaryContainer,
                    onClick = { open("incoming", null, phone) })
            }
            if (CallDraft.active) item {
                RowCard("Booking in progress", listOfNotNull(CallDraft.pickup?.name, CallDraft.dropoff?.name).joinToString(" → ").ifBlank { "Not finished" },
                    onClick = { open("draft", null, null) })
            }
            item { Text("Live trips", style = type.labelLargeEmphasized, color = scheme.onSurfaceVariant) }
            items(rides.data.orEmpty().take(6), key = { it.id }) { r ->
                RowCard(r.riderName ?: "Rider", "${r.pickupName} → ${r.dropoffName}", trailing = { Pill(Fmt.status(r.status), rideTone(r.status)) },
                    onClick = { open("trip", r.id, null) })
            }
        }
    }
}
