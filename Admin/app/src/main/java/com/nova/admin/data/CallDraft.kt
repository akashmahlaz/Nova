package com.nova.admin.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.UUID

/**
 * The booking being taken on the current call. One draft at a time, kept in memory so it
 * survives rotation, a foldable unfolding and moving between screens. If the call drops before
 * the trip is sent, the draft stays and Call dropped offers to finish it.
 */
object CallDraft {
    var callerName by mutableStateOf("")
    var callerPhone by mutableStateOf("")
    /** Optional email address for email confirmation & live tracking link. */
    var passengerEmail by mutableStateOf("")
    /** Linked Nova Rider account ID when booking for an existing Nova user (phone not required). */
    var passengerUserId by mutableStateOf<String?>(null)
    /** Optional person who called in on behalf of the passenger (e.g. hotel desk, family member). */
    var bookedByName by mutableStateOf("")
    var caller by mutableStateOf<CallerInfo?>(null)
    var callStartedAt by mutableStateOf(0L)
    var pickup by mutableStateOf<PlaceDetails?>(null)
    var dropoff by mutableStateOf<PlaceDetails?>(null)
    var quote by mutableStateOf<RideQuote?>(null)
    var quotedAt by mutableStateOf(0L)
    var productId by mutableStateOf<String?>(null)
    var note by mutableStateOf("")
    var wheelchair by mutableStateOf(false)
    var scheduledAt by mutableStateOf<java.time.ZonedDateTime?>(null)
    var driverId by mutableStateOf<String?>(null)
    var rideId by mutableStateOf<String?>(null)
    /** Delivery summary returned by POST /v1/admin/dispatch (in-app, email, tracking link). */
    var lastDispatchResult by mutableStateOf<DispatchResult?>(null)
    var placesSession by mutableStateOf(UUID.randomUUID().toString())
    /** Place names to search first, from "book their usual". */
    var seedPickup by mutableStateOf("")
    var seedDropoff by mutableStateOf("")
    var dropped by mutableStateOf(false)
    var droppedAt by mutableStateOf(0L)
    /** Dispatcher's current GPS position (kept across drafts to bias place search & auto-fill pickup). */
    var deviceLocation by mutableStateOf<LatLng?>(null)
    /** Cached nearest landmarks around [deviceLocation] for instant zero-typing suggestions. */
    var nearbyPlaces by mutableStateOf<List<PlaceDetails>>(emptyList())

    /** True when the passenger can be reached by at least one channel (Nova app, email, or phone). */
    val hasContact: Boolean
        get() = callerPhone.isNotBlank() || passengerUserId != null || passengerEmail.isNotBlank() || caller?.account != null

    val active: Boolean get() = hasContact || pickup != null || dropoff != null
    val option: FareOption? get() = quote?.options?.firstOrNull { it.productId == productId }

    /** How many of caller, pickup, drop-off, ride the draft has. */
    val filled: Int get() = listOf(hasContact, pickup != null, dropoff != null, productId != null).count { it }

    fun startCall(phone: String, name: String = "") {
        reset()
        callerPhone = phone
        callerName = name
        callStartedAt = System.currentTimeMillis()
    }

    /** Starts a manual desk booking without faking an active phone call. */
    fun startBooking(
        phone: String = "",
        name: String = "",
        bookedBy: String = "",
        userId: String? = null,
        email: String = "",
    ) {
        reset()
        callerPhone = phone
        callerName = name
        bookedByName = bookedBy
        passengerUserId = userId?.takeIf { it.isNotBlank() }
        passengerEmail = email.trim()
        callStartedAt = 0L
    }

    fun newPlacesSession() { placesSession = UUID.randomUUID().toString() }

    fun reset() {
        callerName = ""; callerPhone = ""; passengerEmail = ""; passengerUserId = null
        bookedByName = ""; caller = null; callStartedAt = 0L
        pickup = null; dropoff = null; quote = null; quotedAt = 0L; productId = null
        note = ""; wheelchair = false; scheduledAt = null; driverId = null; rideId = null
        lastDispatchResult = null
        dropped = false; droppedAt = 0L; seedPickup = ""; seedDropoff = ""
        newPlacesSession()
    }

    /** Seconds the held price has left (0 when there is none). */
    fun quoteSecondsLeft(now: Long = System.currentTimeMillis()): Long {
        val q = quote ?: return 0
        return (q.expiresIn - (now - quotedAt) / 1000).coerceAtLeast(0)
    }
}
