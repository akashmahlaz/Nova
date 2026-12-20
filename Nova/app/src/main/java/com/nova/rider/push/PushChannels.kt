package com.nova.rider.push

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context

/** Notification channels for rider push notifications; ids must match the server's (push.rs). */
object PushChannels {
    const val RIDER = "nova_rider_updates"
    const val MESSAGES = "nova_rider_messages"
    const val CALLS = "nova_rider_calls"
    const val LIVE_TRIP = "nova_rider_live_trip"

    /** True while the app is on screen (set by MainActivity). */
    @Volatile var appVisible: Boolean = false

    fun ensure(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (manager.getNotificationChannel(RIDER) == null) {
            manager.createNotificationChannel(
                NotificationChannel(RIDER, "Trip & account updates", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Driver arrival, trip status, receipts, and account alerts."
                    enableVibration(true)
                },
            )
        }
        if (manager.getNotificationChannel(LIVE_TRIP) == null) {
            manager.createNotificationChannel(
                NotificationChannel(LIVE_TRIP, "Live trip progress", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "Ongoing progress bar for your active Nova ride."
                    setSound(null, null)
                },
            )
        }
        if (manager.getNotificationChannel(MESSAGES) == null) {
            manager.createNotificationChannel(
                NotificationChannel(MESSAGES, "Driver messages", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "In-trip chat messages from your driver."
                    enableVibration(true)
                },
            )
        }
        if (manager.getNotificationChannel(CALLS) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CALLS, "Calls", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Incoming and missed calls from your driver."
                    enableVibration(true)
                },
            )
        }
    }
}
