package com.nova.admin.platform

import android.content.Context
import com.nova.admin.data.Api
import com.nova.admin.data.SessionStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * While the app is open, checks Nova every 15 s for new SOS alerts and keeps the Live Update
 * for every trip the desk is watching current. Trips are watched from when they're booked until
 * they end.
 */
object DeskWatcher {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var job: Job? = null
    private val seenSos = mutableSetOf<String>()
    private val watched = linkedSetOf<String>()

    private val alertUnassigned = mutableSetOf<String>()
    private val alerted = mutableSetOf<String>()

    fun watchTrip(rideId: String) { watched += rideId }
    fun unwatchTrip(rideId: String) { watched -= rideId }
    fun isWatching(rideId: String) = rideId in watched

    /** Alert the desk if no driver has taken [rideId] two minutes after it was booked. */
    fun alertIfUnassigned(rideId: String, on: Boolean) { if (on) { alertUnassigned += rideId; watched += rideId } else alertUnassigned -= rideId }
    fun alertsIfUnassigned(rideId: String) = rideId in alertUnassigned

    private var liveJob: Job? = null

    fun start(context: Context) {
        val app = context.applicationContext
        AdminLive.start()
        if (liveJob?.isActive != true) {
            liveJob = scope.launch {
                AdminLive.events.collect { ev ->
                    when (ev) {
                        is AdminWsEvent.Sos -> runCatching {
                            val open = Api.sos()
                            open.filter { it.id !in seenSos }.forEach { Notifier.showSos(app, it); seenSos += it.id }
                        }
                        is AdminWsEvent.SupportTicket -> Notifier.showDeskAlert(
                            app, "support-${ev.ticketId}",
                            ev.subject.ifBlank { "New support request" },
                            ev.body.ifBlank { "A rider opened a support chat." },
                            "feedback", ev.ticketId,
                        )
                        is AdminWsEvent.SupportMessage -> if (ev.senderRole == "user") {
                            Notifier.showDeskAlert(
                                app, "support-msg-${ev.ticketId}",
                                "New support message",
                                ev.body.ifBlank { "New message from rider." },
                                "feedback", ev.ticketId,
                            )
                        }
                        else -> {}
                    }
                }
            }
        }
        if (job?.isActive == true) return
        job = scope.launch {
            while (isActive) {
                if (SessionStore.session != null && Net.online) {
                    runCatching {
                        val open = Api.sos()
                        open.filter { it.id !in seenSos }.forEach { Notifier.showSos(app, it); seenSos += it.id }
                    }
                    for (id in watched.toList()) {
                        runCatching {
                            val ride = Api.ride(id)
                            Notifier.showTrip(app, ride)
                            val stuck = ride.status in listOf("no_drivers", "expired") ||
                                (ride.status == "requested" && ride.scheduledAt == null && com.nova.admin.data.Fmt.minutesSince(ride.createdAt) >= 2)
                            if (id in alertUnassigned && stuck && id !in alerted) {
                                alerted += id
                                Notifier.showDeskAlert(
                                    app, "unassigned-$id", "No driver has taken it yet",
                                    "${ride.pickupName} → ${ride.dropoffName} · tap to sort it", "trip", id,
                                )
                            }
                            if (ride.status !in listOf("requested", "no_drivers", "expired")) alertUnassigned -= id
                            if (ride.status in listOf("completed", "cancelled", "expired", "no_drivers")) watched -= id
                        }
                    }
                }
                delay(15_000)
            }
        }
    }

    fun stop() { job?.cancel(); job = null; liveJob?.cancel(); liveJob = null; AdminLive.stop() }
}
