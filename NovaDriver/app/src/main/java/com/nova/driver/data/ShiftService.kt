package com.nova.driver.data

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.nova.driver.MainActivity
import com.nova.driver.R

/**
 * Keeps the shift alive while the driver is online or on a trip, the way Uber's "You're online"
 * notification does. Without it Android stops GPS and the socket a minute after the app leaves
 * the screen (Maps open, screen off), the server stops hearing from the phone, and trips stop.
 *
 * The work itself stays in DriverStore; this service only holds the app in the foreground with
 * the `location` type and shows the ongoing notification. DriverStore starts it with the live
 * loop and stops it with the loop.
 */
class ShiftService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val text = intent?.getStringExtra(EXTRA_TEXT) ?: "Looking for trips near you"
        val notification = notification(this, intent?.getStringExtra(EXTRA_TITLE) ?: "You're online", text)
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0
        val started = runCatching { ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type) }
        if (started.isFailure) stopSelf()
        // Killed by the system: don't restart on our own. The app re-reads the shift when opened.
        return START_NOT_STICKY
    }

    companion object {
        private const val CHANNEL = "shift"
        private const val NOTIFICATION_ID = 42
        private const val EXTRA_TITLE = "title"
        private const val EXTRA_TEXT = "text"

        /** Starts or updates the ongoing notification. Safe to call repeatedly. */
        fun show(context: Context, title: String, text: String) {
            ensureChannel(context)
            val intent = Intent(context, ShiftService::class.java).putExtra(EXTRA_TITLE, title).putExtra(EXTRA_TEXT, text)
            // Android 12+ refuses to start a foreground service from the background; the next
            // call made while the app is on screen starts it.
            runCatching { ContextCompat.startForegroundService(context, intent) }
        }

        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, ShiftService::class.java)) }
        }

        private fun ensureChannel(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val manager = context.getSystemService(NotificationManager::class.java)
            if (manager.getNotificationChannel(CHANNEL) != null) return
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, "Online status", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Shows while you're online or on a trip"
                    setShowBadge(false)
                },
            )
        }

        private fun notification(context: Context, title: String, text: String): Notification {
            val open = PendingIntent.getActivity(
                context, 0,
                Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            return NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_online)
                .setContentTitle(title)
                .setContentText(text)
                .setContentIntent(open)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setSilent(true)
                .setCategory(NotificationCompat.CATEGORY_SERVICE)
                .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
                .build()
        }
    }
}
