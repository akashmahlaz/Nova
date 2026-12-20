package com.nova.admin.platform

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.content.ContextCompat
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.nova.admin.BubbleActivity
import com.nova.admin.LockCallActivity
import com.nova.admin.MainActivity
import com.nova.admin.R
import com.nova.admin.data.AdminRideDetail
import com.nova.admin.data.CallerInfo
import com.nova.admin.data.Fmt
import com.nova.admin.data.SosIncident

/**
 * Nova Desk notifications. See docs/admin-app/android-17.md.
 *  - calls: incoming caller card, full-screen on a locked phone (USE_FULL_SCREEN_INTENT), with a
 *    bubble so the booking floats over Maps.
 *  - trips: Live Updates for trips the desk booked. Promoted ongoing notifications (Android 16+),
 *    ProgressStyle on Android 16+, BigTextStyle before that.
 *  - sos: driver/rider SOS, high importance, bypasses Do Not Disturb when allowed.
 */
object Notifier {
    const val CH_CALLS = "calls"
    const val CH_TRIPS = "trips"
    const val CH_SOS = "sos"
    const val CH_DESK = "desk"
    private const val ID_CALL = 1001
    private const val ID_SOS_BASE = 3000
    private const val ID_TRIP_BASE = 2000
    const val EXTRA_ROUTE = "desk_route"
    const val EXTRA_PHONE = "desk_phone"
    const val EXTRA_ID = "desk_id"
    private const val SHORTCUT_CALL = "desk_call"

    // Notification extras for Live Updates (Android 16+). Written as extras so they compile and
    // are ignored on older Android: Notification.EXTRA_REQUEST_PROMOTED_ONGOING and the status
    // chip's short critical text.
    private const val EXTRA_PROMOTED = "android.requestPromotedOngoing"
    private const val EXTRA_SHORT_CRITICAL = "android.shortCriticalText"

    fun createChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannels(
            listOf(
                NotificationChannel(CH_CALLS, "Incoming calls", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Who is calling the Nova line, with their usual trip"
                },
                NotificationChannel(CH_TRIPS, "Live trips", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "Trips you booked, live in the status bar"
                    setSound(null, null)
                },
                NotificationChannel(CH_SOS, "SOS alerts", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "A driver or rider pressed SOS. Always loud."
                    setBypassDnd(true)
                },
                NotificationChannel(CH_DESK, "Desk alerts", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "New drivers, complaints and late pickups"
                },
            ),
        )
    }

    fun canNotify(context: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun canFullScreen(context: Context): Boolean =
        Build.VERSION.SDK_INT < 34 || context.getSystemService(NotificationManager::class.java)?.canUseFullScreenIntent() == true

    /** Android 14+: the user grants full-screen alerts on this settings page. */
    fun openFullScreenSettings(context: Context) {
        if (Build.VERSION.SDK_INT < 34) return
        open(context, Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, android.net.Uri.parse("package:${context.packageName}")))
    }

    /** Android 16+: the page where the user allows Live Updates for this app. */
    fun openLiveUpdateSettings(context: Context) {
        val intent = Intent("android.settings.APP_NOTIFICATION_PROMOTION_SETTINGS")
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        if (!open(context, intent)) {
            open(context, Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
        }
    }

    /** Whether Android will promote our ongoing trip notifications to Live Updates. */
    fun canPromote(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < 36) return false
        val nm = context.getSystemService(NotificationManager::class.java) ?: return false
        // NotificationManager.canPostPromotedNotifications() (Android 16). Looked up at run time
        // so the app also builds against SDKs that don't expose it.
        return runCatching { NotificationManager::class.java.getMethod("canPostPromotedNotifications").invoke(nm) as Boolean }
            .getOrDefault(true)
    }

    private fun open(context: Context, intent: Intent): Boolean = try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true
    } catch (_: ActivityNotFoundException) { false }

    fun openApp(context: Context, route: String, id: String? = null, phone: String? = null, request: Int = 0): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(EXTRA_ROUTE, route).putExtra(EXTRA_ID, id).putExtra(EXTRA_PHONE, phone)
        return PendingIntent.getActivity(context, request, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    @Suppress("MissingPermission")
    private fun post(context: Context, id: Int, notification: Notification) {
        if (!canNotify(context)) return
        NotificationManagerCompat.from(context).notify(id, notification)
    }

    fun cancel(context: Context, id: Int) = NotificationManagerCompat.from(context).cancel(id)

    // ---------- incoming call ----------

    fun showIncomingCall(context: Context, phone: String, info: CallerInfo?) {
        Ringing.start(phone, info)
        val name = info?.account?.name?.takeIf { it.isNotBlank() } ?: "New caller"
        val usual = info?.recentTrips?.firstOrNull()?.let { "Usually ${it.pickupName} → ${it.dropoffName}" }
            ?: if (info?.known == true) "${info.tripsCount} trips" else "Never called before"
        val full = Intent(context, LockCallActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION)
            .putExtra(EXTRA_PHONE, phone).putExtra(LockCallActivity.EXTRA_NAME, name).putExtra(LockCallActivity.EXTRA_USUAL, usual)
        val fullPending = PendingIntent.getActivity(context, 11, full, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val open = openApp(context, "incoming", phone = phone, request = 12)

        val person = Person.Builder().setName(name).setKey(phone).setImportant(true).build()
        val icon = IconCompat.createWithResource(context, R.drawable.ic_stat_desk)
        // A long-lived shortcut makes the call a conversation, which Android needs for a bubble.
        ShortcutManagerCompat.pushDynamicShortcut(
            context,
            ShortcutInfoCompat.Builder(context, SHORTCUT_CALL)
                .setShortLabel("Nova Desk call")
                .setLongLived(true)
                .setIcon(icon)
                .setPerson(person)
                .setIntent(Intent(context, MainActivity::class.java).setAction(Intent.ACTION_VIEW))
                .build(),
        )
        val bubbleIntent = PendingIntent.getActivity(
            context, 13, Intent(context, BubbleActivity::class.java).putExtra(EXTRA_PHONE, phone),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
        )
        val bubble = NotificationCompat.BubbleMetadata.Builder(bubbleIntent, icon)
            .setDesiredHeight(560)
            .setSuppressNotification(false)
            .build()

        val me = Person.Builder().setName("Nova Desk").build()
        val n = NotificationCompat.Builder(context, CH_CALLS)
            .setSmallIcon(R.drawable.ic_stat_desk)
            .setContentTitle(name)
            .setContentText("${Fmt.phone(phone)} · $usual")
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setShortcutId(SHORTCUT_CALL)
            .setStyle(
                NotificationCompat.MessagingStyle(me)
                    .addMessage("${Fmt.phone(phone)} is ringing the Nova line. $usual", System.currentTimeMillis(), person),
            )
            .setBubbleMetadata(bubble)
            .setContentIntent(open)
            .setFullScreenIntent(fullPending, true)
            .setAutoCancel(true)
            .setTimeoutAfter(90_000)
            .addAction(0, "Book a trip", open)
            .build()
        post(context, ID_CALL, n)
    }

    fun clearIncomingCall(context: Context) { Ringing.clear(); cancel(context, ID_CALL) }

    // ---------- live trip (Live Updates) ----------

    fun showTrip(context: Context, ride: AdminRideDetail) {
        val id = ID_TRIP_BASE + (ride.id.hashCode() and 0x3ff)
        if (ride.status in listOf("completed", "cancelled", "expired", "no_drivers")) {
            cancel(context, id); return
        }
        val driver = ride.driverName?.let { Fmt.firstName(it) }
        val rider = Fmt.firstName(ride.callerName)
        val title = when (ride.status) {
            "requested" -> "Finding a driver for $rider"
            "accepted" -> "$driver is on the way to $rider"
            "arriving" -> "$driver is outside for $rider"
            "in_progress" -> "$rider is in $driver's car"
            else -> "Trip for $rider"
        }
        val text = "${ride.pickupName} → ${ride.dropoffName}" + (ride.vehicle?.let { " · $it" } ?: "")
        val chip = when (ride.status) {
            "requested" -> "Finding"
            "accepted" -> "On way"
            "arriving" -> "Outside"
            "in_progress" -> "In car"
            else -> null
        }
        val open = openApp(context, "trip", id = ride.id, request = id)
        val extras = Bundle().apply {
            putBoolean(EXTRA_PROMOTED, true)
            if (chip != null) putString(EXTRA_SHORT_CRITICAL, chip)
        }
        val n: Notification = if (Build.VERSION.SDK_INT >= 36) {
            // Progress-centric notification: one segment per leg, points at pickup and drop-off.
            val progress = when (ride.status) { "requested" -> 0; "accepted" -> 250; "arriving" -> 480; "in_progress" -> 750; else -> 0 }
            val style = Notification.ProgressStyle()
                .setStyledByProgress(false)
                .setProgress(progress)
                .setProgressTrackerIcon(Icon.createWithResource(context, R.drawable.ic_stat_car))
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
            Notification.Builder(context, CH_TRIPS)
                .setSmallIcon(R.drawable.ic_stat_car)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(style)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(open)
                .addExtras(extras)
                .build()
        } else {
            NotificationCompat.Builder(context, CH_TRIPS)
                .setSmallIcon(R.drawable.ic_stat_car)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(open)
                .addExtras(extras)
                .build()
        }
        post(context, id, n)
    }

    // ---------- SOS ----------

    fun showSos(context: Context, sos: SosIncident) {
        val id = ID_SOS_BASE + (sos.id.hashCode() and 0x3ff)
        val who = if (sos.role == "driver") "Driver" else "Rider"
        val open = openApp(context, "sos", id = sos.id, request = id)
        val n = NotificationCompat.Builder(context, CH_SOS)
            .setSmallIcon(R.drawable.ic_stat_desk)
            .setContentTitle("$who SOS: ${sos.userName.ifBlank { "unknown" }}")
            .setContentText("Pressed SOS ${Fmt.ago(sos.createdAt)}. Tap to help.")
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setContentIntent(open)
            .setFullScreenIntent(open, true)
            .setOngoing(true)
            .build()
        post(context, id, n)
    }

    fun clearSos(context: Context, sosId: String) = cancel(context, ID_SOS_BASE + (sosId.hashCode() and 0x3ff))

    fun showDeskAlert(context: Context, key: String, title: String, body: String, route: String, id: String? = null) {
        val nid = 4000 + (key.hashCode() and 0x3ff)
        val n = NotificationCompat.Builder(context, CH_DESK)
            .setSmallIcon(R.drawable.ic_stat_desk)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openApp(context, route, id = id, request = nid))
            .build()
        post(context, nid, n)
    }
}
