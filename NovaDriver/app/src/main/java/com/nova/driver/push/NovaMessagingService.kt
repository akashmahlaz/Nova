package com.nova.driver.push

import android.app.PendingIntent
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.nova.driver.MainActivity
import com.nova.driver.R

/** Receives FCM messages when the driver app is in the foreground; background messages are shown by the system. */
class NovaMessagingService : FirebaseMessagingService() {
    override fun onNewToken(token: String) {
        com.nova.driver.data.push.PushRegistrar.upload(token)
    }

    override fun onMessageReceived(message: RemoteMessage) {
        val notification = message.notification ?: return
        val isOffer = message.data["event"] == "offer"
        // The request screen is already showing (it chimes and buzzes itself).
        if (isOffer && PushChannels.appVisible) return
        PushChannels.ensure(this)
        val intent = Intent(this, MainActivity::class.java)
        intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        message.data.forEach { (key, value) -> intent.putExtra("push_$key", value) }
        val contentIntent = PendingIntent.getActivity(
            this,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = NotificationCompat.Builder(this, if (isOffer) PushChannels.OFFERS else PushChannels.DRIVER)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(notification.title ?: getString(R.string.app_name))
            .setContentText(notification.body ?: "")
            .setContentIntent(contentIntent)
            .setAutoCancel(true)
            .setCategory(if (isOffer) NotificationCompat.CATEGORY_CALL else NotificationCompat.CATEGORY_STATUS)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
        // Offers and other updates get their own slot, so one doesn't replace the other.
        runCatching { NotificationManagerCompat.from(this).notify(if (isOffer) 1 else 0, builder.build()) }
    }
}
