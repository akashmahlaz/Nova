package com.nova.admin.platform

import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

/**
 * FCM for Nova Desk. With the app closed the system shows the server's notification itself
 * (channels "sos" and "desk"); this runs when the app is open, where the desk watcher already
 * raises SOS and trip alerts, so only alerts it doesn't cover are shown here.
 */
class DeskMessagingService : FirebaseMessagingService() {
    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override fun onNewToken(token: String) = DeskPush.upload(token)

    override fun onMessageReceived(message: RemoteMessage) {
        val data = message.data
        val title = message.notification?.title ?: return
        val body = message.notification?.body.orEmpty()
        when (data["event"]) {
            "driver_submitted" -> {
                val driverId = data["driver_id"]?.takeIf { it.isNotBlank() }
                Notifier.showDeskAlert(
                    this,
                    "driver-${driverId ?: "new"}",
                    title,
                    body,
                    if (driverId != null) "driver" else "approvals",
                    driverId,
                )
            }
            "support_ticket" -> Notifier.showDeskAlert(this, "ticket-${data["ticket_id"]}", title, body, "inbox")
            "lost_item" -> Notifier.showDeskAlert(
                this,
                "lost-${data["lost_item_id"] ?: data["ride_id"] ?: "new"}",
                title,
                body,
                "lost_property",
            )
            "no_drivers" -> data["ride_id"]?.let { Notifier.showDeskAlert(this, "unassigned-$it", title, body, "trip", it) }
            // "sos": DeskWatcher shows it with the full-screen alarm within 15 seconds.
            else -> Unit
        }
    }
}
