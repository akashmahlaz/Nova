package com.nova.rider.push

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context

/** Notification channel for rider push notifications; must match the server channel id. */
object PushChannels {
    const val RIDER = "nova_rider_updates"

    fun ensure(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (manager.getNotificationChannel(RIDER) == null) {
            manager.createNotificationChannel(
                NotificationChannel(RIDER, "Nova updates", NotificationManager.IMPORTANCE_HIGH),
            )
        }
    }
}
