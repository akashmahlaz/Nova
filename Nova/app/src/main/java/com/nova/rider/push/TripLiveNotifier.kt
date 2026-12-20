package com.nova.rider.push

import android.Manifest
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.nova.rider.MainActivity
import com.nova.rider.R
import com.nova.rider.data.auth.Ride

/**
 * Android 16/17 Live Updates (progress-centric notification) for the rider's active trip.
 *
 * Uses `Notification.ProgressStyle` with Cobalt (pickup leg) and Coral (trip leg) segments,
 * milestone points at pickup and drop-off, and promoted status-bar chip on API 36+. Falls back
 * gracefully to an ongoing `BigTextStyle` notification on Android 8–15.
 */
object TripLiveNotifier {
    private const val NOTIFICATION_ID = 4201
    private const val EXTRA_PROMOTED = "android.requestPromotedOngoing"
    private const val EXTRA_SHORT_CRITICAL = "android.shortCriticalText"

    private fun canNotify(context: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    @Suppress("MissingPermission")
    fun sync(context: Context, ride: Ride?) {
        val nm = NotificationManagerCompat.from(context)
        if (ride == null || !ride.isActive) {
            nm.cancel(NOTIFICATION_ID)
            return
        }
        if (!canNotify(context)) return
        PushChannels.ensure(context)

        val driverName = ride.driver?.firstName?.takeIf { it.isNotBlank() } ?: "Your driver"
        val carInfo = ride.driver?.vehicle?.let { "${it.label} · ${it.plate}" }
        val pinSuffix = ride.tripPin?.takeIf { it.isNotBlank() && ride.status in setOf("accepted", "arriving") }
            ?.let { " · PIN $it" }
            .orEmpty()

        val title = when (ride.status) {
            "requested" -> "Finding your Nova driver"
            "accepted" -> "$driverName is on the way"
            "arriving" -> "$driverName has arrived"
            "in_progress" -> "Heading to ${ride.dropoff.name}"
            else -> "Your Nova ride"
        }
        val body = when (ride.status) {
            "requested" -> "${ride.pickup.name} → ${ride.dropoff.name}"
            "accepted", "arriving" -> listOfNotNull(carInfo, ride.pickup.name).joinToString(" · ") + pinSuffix
            "in_progress" -> listOfNotNull(carInfo, ride.dropoff.name).joinToString(" · ")
            else -> "${ride.pickup.name} → ${ride.dropoff.name}"
        }
        val chip = when (ride.status) {
            "requested" -> "Finding"
            "accepted" -> "On way"
            "arriving" -> "Arrived"
            "in_progress" -> "On trip"
            else -> null
        }

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("push_event", "live_trip")
            putExtra("push_ride_id", ride.id)
        }
        val contentIntent = PendingIntent.getActivity(
            context,
            NOTIFICATION_ID,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val extras = Bundle().apply {
            putBoolean(EXTRA_PROMOTED, true)
            if (chip != null) putString(EXTRA_SHORT_CRITICAL, chip)
        }

        val notification: Notification = if (Build.VERSION.SDK_INT >= 36) {
            val progress = when (ride.status) {
                "requested" -> 80
                "accepted" -> 280
                "arriving" -> 490
                "in_progress" -> 760
                else -> 0
            }
            val style = Notification.ProgressStyle()
                .setStyledByProgress(false)
                .setProgress(progress)
                .setProgressTrackerIcon(Icon.createWithResource(context, R.drawable.ic_stat_nova))
                .setProgressSegments(
                    listOf(
                        Notification.ProgressStyle.Segment(500).setColor(0xFF3549D6.toInt()),
                        Notification.ProgressStyle.Segment(500).setColor(0xFFA33B12.toInt()),
                    ),
                )
                .setProgressPoints(
                    listOf(
                        Notification.ProgressStyle.Point(500).setColor(0xFF3549D6.toInt()),
                        Notification.ProgressStyle.Point(1000).setColor(0xFFA33B12.toInt()),
                    ),
                )
            Notification.Builder(context, PushChannels.LIVE_TRIP)
                .setSmallIcon(R.drawable.ic_stat_nova)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(style)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(contentIntent)
                .addExtras(extras)
                .build()
        } else {
            NotificationCompat.Builder(context, PushChannels.LIVE_TRIP)
                .setSmallIcon(R.drawable.ic_stat_nova)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setCategory(NotificationCompat.CATEGORY_NAVIGATION)
                .setContentIntent(contentIntent)
                .addExtras(extras)
                .build()
        }
        runCatching { nm.notify(NOTIFICATION_ID, notification) }
    }
}
