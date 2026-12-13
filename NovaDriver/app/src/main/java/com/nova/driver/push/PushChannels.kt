package com.nova.driver.push

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context

/** Notification channel for driver push notifications; must match the server channel id. */
object PushChannels {
    const val DRIVER = "nova_driver_updates"

    fun ensure(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (manager.getNotificationChannel(DRIVER) == null) {
            manager.createNotificationChannel(
                NotificationChannel(DRIVER, "Nova updates", NotificationManager.IMPORTANCE_HIGH),
            )
        }
    }
}
