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

    fun watchTrip(rideId: String) { watched += rideId }

    fun start(context: Context) {
        if (job?.isActive == true) return
        val app = context.applicationContext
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
                            if (ride.status in listOf("completed", "cancelled", "expired", "no_drivers")) watched -= id
                        }
                    }
                }
                delay(15_000)
            }
        }
    }

    fun stop() { job?.cancel(); job = null }
}
