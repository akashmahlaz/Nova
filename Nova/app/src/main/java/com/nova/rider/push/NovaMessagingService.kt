package com.nova.rider.push

import android.app.PendingIntent
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.nova.rider.MainActivity
import com.nova.rider.R

/** Receives FCM messages when the app is in the foreground; background messages are shown by the system. */
class NovaMessagingService : FirebaseMessagingService() {
    // Server FCM HTTP v1 payload (server/src/push.rs) targets "token"; keep onNewToken until server migrates to FID.
    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override fun onNewToken(token: String) {
        com.nova.rider.data.push.PushRegistrar.upload(token)
    }

    override fun onMessageReceived(message: RemoteMessage) {
        val notification = message.notification ?: return
        val event = message.data["event"]
        // Incoming call screen is already ringing on screen when the app is visible.
        if (event == "incoming_call" && PushChannels.appVisible) return
        PushChannels.ensure(this)
        val (channel, category, slotId) = when (event) {
            "incoming_call" -> Triple(PushChannels.CALLS, NotificationCompat.CATEGORY_CALL, 2)
            "missed_call" -> Triple(PushChannels.CALLS, NotificationCompat.CATEGORY_MISSED_CALL, 2)
            "chat_message" -> Triple(PushChannels.MESSAGES, NotificationCompat.CATEGORY_MESSAGE, 3)
            else -> {
                val entity = message.data["ride_id"] ?: event.orEmpty()
                val dynamicSlot = 1000 + ("$event:$entity".hashCode() and 0x3ff)
                Triple(PushChannels.RIDER, NotificationCompat.CATEGORY_STATUS, dynamicSlot)
            }
        }
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            message.data.forEach { (key, value) -> putExtra("push_$key", value) }
        }
        val contentIntent = PendingIntent.getActivity(
            this,
            slotId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val body = notification.body.orEmpty()
        val builder = NotificationCompat.Builder(this, channel)
            .setSmallIcon(R.drawable.ic_stat_nova)
            .setContentTitle(notification.title ?: getString(R.string.app_name))
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(contentIntent)
            .setAutoCancel(true)
            .setCategory(category)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
        runCatching { NotificationManagerCompat.from(this).notify(slotId, builder.build()) }
    }
}
