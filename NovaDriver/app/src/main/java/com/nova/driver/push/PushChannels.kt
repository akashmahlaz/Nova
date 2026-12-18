package com.nova.driver.push

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context

/** Notification channels for driver push notifications; ids must match the server's (push.rs). */
object PushChannels {
    const val DRIVER = "nova_driver_updates"
    /** New trip requests: loud and separate, so a driver can keep them on while muting the rest. */
    const val OFFERS = "nova_driver_offers"
    const val MESSAGES = "nova_driver_messages"
    const val CALLS = "nova_driver_calls"

    /** True while the app is on screen (set by MainActivity). */
    @Volatile var appVisible: Boolean = false

    fun ensure(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (manager.getNotificationChannel(DRIVER) == null) {
            manager.createNotificationChannel(
                NotificationChannel(DRIVER, "Nova updates", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Account, document, and trip status updates."
                    enableVibration(true)
                },
            )
        }
        if (manager.getNotificationChannel(OFFERS) == null) {
            manager.createNotificationChannel(
                NotificationChannel(OFFERS, "Trip requests", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "A rider wants a trip. Answer before the timer runs out."
                    enableVibration(true)
                },
            )
        }
        if (manager.getNotificationChannel(MESSAGES) == null) {
            manager.createNotificationChannel(
                NotificationChannel(MESSAGES, "Rider messages", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "In-trip chat messages from your rider."
                    enableVibration(true)
                },
            )
        }
        if (manager.getNotificationChannel(CALLS) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CALLS, "Calls", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Incoming and missed calls from your rider."
                    enableVibration(true)
                },
            )
        }
    }
}
