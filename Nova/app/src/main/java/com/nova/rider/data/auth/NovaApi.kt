package com.nova.rider.data.auth

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Backend base URL, from `nova.api.base.url` in local.properties (see app/build.gradle.kts). */
private const val API_BASE_URL = com.nova.rider.BuildConfig.API_BASE_URL

@Serializable
data class User(
    val id: String,
    @SerialName("phone_e164") val phone: String? = null,
    val email: String? = null,
    @SerialName("first_name") val firstName: String,
    @SerialName("last_name") val lastName: String = "",
    val role: String = "rider",
    @SerialName("phone_verified_at") val phoneVerifiedAt: String? = null,
    @SerialName("email_verified_at") val emailVerifiedAt: String? = null,
    @SerialName("created_at") val createdAt: String? = null,
)

/** Ride preferences stored on the server (dispatch and drivers use them). */
@Serializable
data class RiderSettings(
    @SerialName("wheelchair_access") val wheelchairAccess: Boolean = false,
    @SerialName("quiet_ride") val quietRide: Boolean = false,
    @SerialName("trip_location_only") val tripLocationOnly: Boolean = true,
)

/** One inbox entry. [kind] is trip / offer / account; [event] says what happened (icon choice). */
@Serializable
data class AppNotification(
    val id: String,
    val kind: String,
    val event: String,
    val title: String,
    val body: String = "",
    @SerialName("ride_id") val rideId: String? = null,
    /** Set when the ride was booked for this rider by someone else: opens TrackRide. */
    @SerialName("share_token") val shareToken: String? = null,
    @SerialName("read_at") val readAt: String? = null,
    @SerialName("created_at") val createdAt: String,
)

@Serializable
data class Session(
    @SerialName("access_token") val accessToken: String,
    @SerialName("refresh_token") val refreshToken: String,
    @SerialName("expires_in") val expiresIn: Long,
    val user: User,
)

@Serializable
data class SavedPlace(
    val id: String,
    val kind: String,
    val label: String,
    val address: String,
    val lat: Double? = null,
    val lng: Double? = null,
)

@Serializable
data class EmergencyContact(
    val id: String,
    val name: String,
    @SerialName("phone_e164") val phone: String,
    val relationship: String = "",
)

@Serializable
data class GeoPoint(val lat: Double, val lng: Double)

/** A free car near the rider. [id] is a daily token, not the driver's account. */
@Serializable
data class NearbyCar(
    val id: String,
    val lat: Double,
    val lng: Double,
    val heading: Double? = null,
    val products: List<String> = emptyList(),
)

@Serializable
data class NearbyCars(
    val cars: List<NearbyCar> = emptyList(),
    /** Ride type id -> estimated seconds for the nearest car of that type. */
    @SerialName("eta_seconds") val etaSeconds: Map<String, Long> = emptyMap(),
)

@Serializable
data class TripRating(
    val stars: Int,
    val tags: List<String> = emptyList(),
    val comment: String? = null,
    @SerialName("tip_cents") val tipCents: Long = 0,
    val currency: String = "",
)

/** One row in place search. Distance is straight-line from the rider, in metres. */
@Serializable
data class PlaceSuggestion(
    @SerialName("place_id") val placeId: String,
    @SerialName("primary_text") val primaryText: String,
    @SerialName("secondary_text") val secondaryText: String = "",
    @SerialName("distance_meters") val distanceMeters: Long? = null,
)

/** A resolved place with coordinates (from Place Details or reverse geocoding). */
@Serializable
data class GeoPlace(
    @SerialName("place_id") val placeId: String = "",
    val name: String,
    val address: String,
    val lat: Double,
    val lng: Double,
) {
    val point: GeoPoint get() = GeoPoint(lat, lng)
}

@Serializable
data class FareOption(
    @SerialName("product_id") val productId: String,
    val name: String,
    val seats: Int,
    val description: String = "",
    /** Price in the quote currency's minor units (cents). */
    @SerialName("fare_cents") val fareCents: Long,
)

@Serializable
data class OnboardingPreview(
    val country: String? = null,
    val currency: String? = null,
    val options: List<FareOption> = emptyList(),
)

@Serializable
data class RideQuote(
    @SerialName("quote_id") val quoteId: String,
    @SerialName("expires_in") val expiresIn: Long,
    val currency: String,
    @SerialName("distance_meters") val distanceMeters: Long,
    @SerialName("duration_seconds") val durationSeconds: Long,
    /** Google encoded polyline for the route line. */
    val polyline: String,
    @SerialName("surge_multiplier") val surgeMultiplier: Double = 1.0,
    val options: List<FareOption>,
)

@Serializable
data class RidePlace(val name: String, val address: String = "", val lat: Double, val lng: Double) {
    val point: GeoPoint get() = GeoPoint(lat, lng)
}

@Serializable
data class RideStop(val name: String, val lat: Double, val lng: Double) {
    val point: GeoPoint get() = GeoPoint(lat, lng)
}

/** Who a ride is for. [onNova] (server-set): they have a Nova account and got the ride in their app. */
@Serializable
data class Passenger(val name: String, val phone: String, @SerialName("on_nova") val onNova: Boolean = false)

/**
 * A booked ride as stored by the server. [status] is one of: scheduled, requested, accepted,
 * arriving, in_progress, completed, cancelled, no_drivers. Times are ISO-8601 UTC strings.
 */
@Serializable
data class Ride(
    val id: String,
    val status: String,
    @SerialName("product_id") val productId: String,
    @SerialName("product_name") val productName: String,
    val currency: String,
    @SerialName("fare_cents") val fareCents: Long,
    @SerialName("distance_meters") val distanceMeters: Long,
    @SerialName("duration_seconds") val durationSeconds: Long,
    val polyline: String = "",
    /** Public live-tracking link: opens Nova if installed, the web page otherwise. */
    @SerialName("track_url") val trackUrl: String = "",
    val pickup: RidePlace,
    val dropoff: RidePlace,
    val stops: List<RideStop> = emptyList(),
    @SerialName("payment_method") val paymentMethod: String,
    val passenger: Passenger? = null,
    /** Set once a driver accepts (live [RideDriver.location] while the ride is active). */
    val driver: RideDriver? = null,
    /** 4-digit code the rider tells the driver at pickup. Only while the ride is active. */
    @SerialName("trip_pin") val tripPin: String? = null,
    @SerialName("scheduled_at") val scheduledAt: String? = null,
    @SerialName("requested_at") val requestedAt: String? = null,
    @SerialName("accepted_at") val acceptedAt: String? = null,
    @SerialName("arrived_at") val arrivedAt: String? = null,
    @SerialName("started_at") val startedAt: String? = null,
    @SerialName("ended_at") val endedAt: String? = null,
    @SerialName("cancel_reason") val cancelReason: String? = null,
    @SerialName("created_at") val createdAt: String,
    /** The price the rider agreed to at booking. [fareCents] is what they paid in the end. */
    @SerialName("upfront_fare_cents") val upfrontFareCents: Long? = null,
    /** "upfront" (the agreed price held) or "actual" (repriced on measured time and distance). */
    @SerialName("fare_basis") val fareBasis: String = "upfront",
    /** Why an "actual" fare replaced the upfront one: "ended_away" or "longer_trip". */
    @SerialName("fare_change_reason") val fareChangeReason: String? = null,
    /** Charged for the driver's wait at pickup after the free minutes. */
    @SerialName("wait_fee_cents") val waitFeeCents: Long = 0,
    /** Charged when the rider cancelled late or didn't show up. */
    @SerialName("cancel_fee_cents") val cancelFeeCents: Long = 0,
    /** Tip added by the rider after the trip (100% goes to the driver). */
    @SerialName("tip_cents") val tipCents: Long = 0,
    /** Free cancellation ends at this instant (ISO-8601); null when no driver is assigned yet. */
    @SerialName("cancel_free_until") val cancelFreeUntil: String? = null,
    /** What cancelling would cost once the free window has passed. */
    @SerialName("cancel_fee_preview_cents") val cancelFeePreviewCents: Long? = null,
    @SerialName("needs_wheelchair") val needsWheelchair: Boolean = false,
    @SerialName("quiet_ride") val quietRide: Boolean = false,
) {
    /** Waiting for or riding with a driver (one at a time per rider). */
    val isActive: Boolean get() = status in setOf("requested", "accepted", "arriving", "in_progress")
}

@Serializable
data class RideVehicle(val make: String, val model: String, val color: String, val plate: String) {
    /** "White Toyota Prius". */
    val label: String get() = "$color $make $model"
}

/** The driver on a ride, as the rider sees them. */
@Serializable
data class RideDriver(
    @SerialName("first_name") val firstName: String,
    val phone: String? = null,
    val vehicle: RideVehicle,
    val location: GeoPoint? = null,
) {
    val initials: String get() = firstName.trim().take(1).uppercase().ifEmpty { "D" }
}

/** A ride someone else booked with this rider as the passenger (read-only for them). */
@Serializable
data class RideForMe(
    val id: String,
    val status: String,
    @SerialName("product_name") val productName: String,
    @SerialName("booker_name") val bookerName: String,
    @SerialName("pickup_name") val pickupName: String,
    @SerialName("dropoff_name") val dropoffName: String,
    @SerialName("scheduled_at") val scheduledAt: String? = null,
    @SerialName("requested_at") val requestedAt: String? = null,
    @SerialName("created_at") val createdAt: String,
    @SerialName("share_token") val shareToken: String,
)

data class SendOtpResult(val destinationHint: String, val resendIn: Int)

/** Sign-up verifies return a proof; login verifies return a session. */
sealed interface VerifyResult {
    data class Proof(val token: String) : VerifyResult
    data class SignedIn(val session: Session) : VerifyResult
}

/** Stable error code from the server (see `server/src/error.rs`) plus the retry hint when rate limited. */
class ApiException(val code: String, val retryAfterSeconds: Int? = null) : Exception(code)

/** Thin HTTP client for the Nova auth API. Blocking IO runs on [Dispatchers.IO]. */
object NovaApi {
    private val prettyJson = Json { ignoreUnknownKeys = true; prettyPrint = true }
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun sendOtp(channel: String, destination: String, purpose: String): SendOtpResult = withContext(Dispatchers.IO) {
        val body = buildJsonObject {
            put("channel", channel)
            put("destination", destination)
            put("purpose", purpose)
        }
        val res = request("POST", "/v1/auth/otp/send", body)
        SendOtpResult(
            destinationHint = res.str("destination_hint"),
            resendIn = res.getValue("resend_in").jsonPrimitive.content.toInt(),
        )
    }

    suspend fun verifyOtp(channel: String, destination: String, purpose: String, code: String): VerifyResult = withContext(Dispatchers.IO) {
        val body = buildJsonObject {
            put("channel", channel)
            put("destination", destination)
            put("purpose", purpose)
            put("code", code)
        }
        val res = request("POST", "/v1/auth/otp/verify", body)
        if (res.containsKey("otp_proof")) {
            VerifyResult.Proof(res.str("otp_proof"))
        } else {
            VerifyResult.SignedIn(res.toSession())
        }
    }

    suspend fun signup(
        firstName: String,
        lastName: String,
        phoneProof: String? = null,
        emailProof: String? = null,
        phone: String? = null,
        email: String? = null,
    ): Session = withContext(Dispatchers.IO) {
        val body = buildJsonObject {
            put("first_name", firstName)
            put("last_name", lastName)
            phoneProof?.takeIf { it.isNotBlank() }?.let { put("phone_proof", it) }
            emailProof?.takeIf { it.isNotBlank() }?.let { put("email_proof", it) }
            phone?.takeIf { it.isNotBlank() }?.let { put("phone", it) }
            email?.takeIf { it.isNotBlank() }?.let { put("email", it) }
        }
        request("POST", "/v1/auth/signup", body).toSession()
    }

    suspend fun refresh(refreshToken: String): Session = withContext(Dispatchers.IO) {
        request("POST", "/v1/auth/refresh", buildJsonObject { put("refresh_token", refreshToken) }).toSession()
    }

    suspend fun logout(refreshToken: String) = withContext(Dispatchers.IO) {
        request("POST", "/v1/auth/logout", buildJsonObject { put("refresh_token", refreshToken) })
        Unit
    }

    // ---------- passkeys ----------

    /** Authenticated: returns the WebAuthn creation challenge as a JSON string for Credential Manager. */
    suspend fun passkeyRegisterOptions(): String = withContext(Dispatchers.IO) {
        val res = requestAuth("POST", "/v1/auth/passkey/register/options", null)
        (res["publicKey"]?.jsonObject ?: res).toString()
    }

    /** Authenticated: sends the credential produced by `createPasskey()` back to the server. */
    suspend fun passkeyRegisterVerify(credential: String) = withContext(Dispatchers.IO) {
        requestAuth(
            "POST",
            "/v1/auth/passkey/register/verify",
            buildJsonObject { put("credential", credential) },
        )
        Unit
    }

    /** Returns the assertion challenge plus the opaque state token the client must echo back. */
    suspend fun passkeyLoginOptions(): Pair<String, String> = withContext(Dispatchers.IO) {
        val res = request("POST", "/v1/auth/passkey/login/options", null)
        val raw = res.getValue("options").jsonObject
        val options = (raw["publicKey"]?.jsonObject ?: raw).toString()
        val token = res.str("state_token")
        options to token
    }

    /** Sends the assertion produced by `getPasskey()` back to the server; returns a session. */
    suspend fun passkeyLoginVerify(credential: String, stateToken: String): Session = withContext(Dispatchers.IO) {
        val body = buildJsonObject {
            put("credential", credential)
            put("state_token", stateToken)
        }
        request("POST", "/v1/auth/passkey/login/verify", body).toSession()
    }

    // ---------- profile, saved places & emergency contacts ----------

    suspend fun updateProfile(firstName: String, lastName: String): User = withContext(Dispatchers.IO) {
        val body = buildJsonObject {
            put("first_name", firstName)
            put("last_name", lastName)
        }
        val res = requestAuth("PATCH", "/v1/me", body)
        json.decodeFromJsonElement(User.serializer(), res)
    }

    suspend fun verifyContact(otpProof: String): User = withContext(Dispatchers.IO) {
        val res = requestAuth("POST", "/v1/me/verify-contact", buildJsonObject { put("otp_proof", otpProof) })
        json.decodeFromJsonElement(User.serializer(), res)
    }

    suspend fun listPlaces(): List<SavedPlace> = withContext(Dispatchers.IO) {
        val res = requestAuthElement("GET", "/v1/places", null)
        json.decodeFromJsonElement(ListSerializer(SavedPlace.serializer()), res)
    }

    suspend fun savePlace(kind: String, label: String, address: String, lat: Double? = null, lng: Double? = null): SavedPlace = withContext(Dispatchers.IO) {
        val body = buildJsonObject {
            put("kind", kind)
            put("label", label)
            put("address", address)
            lat?.let { put("lat", it) }
            lng?.let { put("lng", it) }
        }
        val res = requestAuth("POST", "/v1/places", body)
        json.decodeFromJsonElement(SavedPlace.serializer(), res)
    }

    suspend fun updatePlace(id: String, label: String, address: String, lat: Double?, lng: Double?): SavedPlace = withContext(Dispatchers.IO) {
        val body = buildJsonObject {
            put("label", label)
            put("address", address)
            lat?.let { put("lat", it) }
            lng?.let { put("lng", it) }
        }
        json.decodeFromJsonElement(SavedPlace.serializer(), requestAuth("PATCH", "/v1/places/$id", body))
    }

    suspend fun deletePlace(id: String) = withContext(Dispatchers.IO) {
        requestAuthElement("DELETE", "/v1/places/$id", null)
        Unit
    }

    suspend fun listEmergencyContacts(): List<EmergencyContact> = withContext(Dispatchers.IO) {
        val res = requestAuthElement("GET", "/v1/emergency-contacts", null)
        json.decodeFromJsonElement(ListSerializer(EmergencyContact.serializer()), res)
    }

    suspend fun addEmergencyContact(name: String, phone: String, relationship: String = ""): EmergencyContact = withContext(Dispatchers.IO) {
        val body = buildJsonObject {
            put("name", name)
            put("phone", phone)
            put("relationship", relationship)
        }
        val res = requestAuth("POST", "/v1/emergency-contacts", body)
        json.decodeFromJsonElement(EmergencyContact.serializer(), res)
    }

    suspend fun deleteEmergencyContact(id: String) = withContext(Dispatchers.IO) {
        requestAuthElement("DELETE", "/v1/emergency-contacts/$id", null)
        Unit
    }

    // ---------- geo & pricing (server proxies Google; the Places/Routes key never ships in the app) ----------

    /** One call per debounced keystroke. Reuse [sessionToken] for the whole search, then drop it. */
    suspend fun autocomplete(input: String, sessionToken: String, near: GeoPoint?): List<PlaceSuggestion> = withContext(Dispatchers.IO) {
        val body = buildJsonObject {
            put("input", input)
            put("session_token", sessionToken)
            near?.let { put("near", buildJsonObject { put("lat", it.lat); put("lng", it.lng) }) }
        }
        val res = requestAuth("POST", "/v1/geo/autocomplete", body)
        json.decodeFromJsonElement(ListSerializer(PlaceSuggestion.serializer()), res.getValue("suggestions"))
    }

    /** Resolves a suggestion to coordinates. Passing the same [sessionToken] closes Google's billing session. */
    suspend fun placeDetails(placeId: String, sessionToken: String?): GeoPlace = withContext(Dispatchers.IO) {
        val query = sessionToken?.let { "?session_token=${encode(it)}" }.orEmpty()
        json.decodeFromJsonElement(GeoPlace.serializer(), requestAuth("GET", "/v1/geo/places/${encode(placeId)}$query", null))
    }

    /** Street address under a map pin. */
    suspend fun reverseGeocode(at: GeoPoint): GeoPlace = withContext(Dispatchers.IO) {
        json.decodeFromJsonElement(GeoPlace.serializer(), requestAuth("GET", "/v1/geo/reverse?lat=${at.lat}&lng=${at.lng}", null))
    }

    /** Closest landmark places around [at], nearest first (zero-typing suggestions). */
    suspend fun nearby(at: GeoPoint): List<GeoPlace> = withContext(Dispatchers.IO) {
        val res = requestAuth("GET", "/v1/geo/nearby?lat=${at.lat}&lng=${at.lng}", null)
        json.decodeFromJsonElement(ListSerializer(GeoPlace.serializer()), res.getValue("places"))
    }

    /** Upfront prices for every ride type, locked server side for [RideQuote.expiresIn] seconds. */
    suspend fun quote(pickup: GeoPoint, dropoff: GeoPoint, stops: List<GeoPoint> = emptyList()): RideQuote = withContext(Dispatchers.IO) {
        fun GeoPoint.json() = buildJsonObject { put("lat", lat); put("lng", lng) }
        val body = buildJsonObject {
            put("pickup", pickup.json())
            put("dropoff", dropoff.json())
            put("stops", kotlinx.serialization.json.JsonArray(stops.map { it.json() }))
        }
        json.decodeFromJsonElement(RideQuote.serializer(), requestAuth("POST", "/v1/rides/quote", body))
    }

    /** Public sample-fare preview for onboarding, computed from live server pricing for [country]. */
    suspend fun onboardingPreview(country: String): OnboardingPreview = withContext(Dispatchers.IO) {
        val q = if (country.isBlank()) "" else "?country=${encode(country)}"
        json.decodeFromJsonElement(OnboardingPreview.serializer(), request("GET", "/v1/geo/onboarding-preview$q", null))
    }

    /** Free cars around [at] for the home map, and the nearest car's minutes per ride type. */
    suspend fun nearbyCars(at: GeoPoint): NearbyCars = withContext(Dispatchers.IO) {
        json.decodeFromJsonElement(NearbyCars.serializer(), requestAuth("GET", "/v1/drivers/nearby?lat=${at.lat}&lng=${at.lng}", null))
    }

    /** Rates the driver after a completed trip, with an optional tip that goes to them in full. */
    suspend fun rateTrip(rideId: String, stars: Int, tags: List<String>, comment: String?, tipCents: Long): TripRating = withContext(Dispatchers.IO) {
        val body = buildJsonObject {
            put("stars", stars)
            put("tags", kotlinx.serialization.json.JsonArray(tags.map { kotlinx.serialization.json.JsonPrimitive(it) }))
            comment?.takeIf { it.isNotBlank() }?.let { put("comment", it) }
            put("tip_cents", tipCents)
        }
        json.decodeFromJsonElement(TripRating.serializer(), requestAuth("POST", "/v1/rides/${encode(rideId)}/rating", body))
    }

    /** What the rider already sent for this trip, or null. */
    suspend fun myTripRating(rideId: String): TripRating? = withContext(Dispatchers.IO) {
        val res = requestAuthElement("GET", "/v1/rides/${encode(rideId)}/rating", null)
        if (res is kotlinx.serialization.json.JsonNull) null else json.decodeFromJsonElement(TripRating.serializer(), res)
    }

    // ---------- account ----------

    suspend fun riderSettings(): RiderSettings = withContext(Dispatchers.IO) {
        json.decodeFromJsonElement(RiderSettings.serializer(), requestAuth("GET", "/v1/me/settings", null))
    }

    suspend fun saveRiderSettings(settings: RiderSettings): RiderSettings = withContext(Dispatchers.IO) {
        val body = json.encodeToJsonElement(RiderSettings.serializer(), settings).jsonObject
        json.decodeFromJsonElement(RiderSettings.serializer(), requestAuth("PUT", "/v1/me/settings", body))
    }

    /** Newest first, plus the unread count for the badge. */
    suspend fun notifications(before: String? = null): Pair<List<AppNotification>, Int> = withContext(Dispatchers.IO) {
        val query = before?.let { "?before=${encode(it)}" }.orEmpty()
        val res = requestAuth("GET", "/v1/notifications$query", null)
        json.decodeFromJsonElement(ListSerializer(AppNotification.serializer()), res.getValue("notifications")) to
            res.getValue("unread").jsonPrimitive.content.toInt()
    }

    suspend fun markAllNotificationsRead() = withContext(Dispatchers.IO) {
        requestAuthElement("POST", "/v1/notifications/read-all", null)
        Unit
    }

    /** Everything the server holds about the rider, as pretty-printed JSON text. */
    suspend fun exportMyData(): String = withContext(Dispatchers.IO) {
        val doc = requestAuthElement("GET", "/v1/me/export", null)
        prettyJson.encodeToString(JsonElement.serializer(), doc)
    }

    /** Schedules account deletion; returns the ISO date after which it's permanent. */
    suspend fun requestAccountDeletion(): String = withContext(Dispatchers.IO) {
        requestAuth("POST", "/v1/me/delete", null).str("delete_after")
    }

    // ---------- rides ----------

    /**
     * Books [productId] from a locked quote. The server takes price and route from the quote, so
     * only display names and choices are sent. [scheduledAt] (ISO-8601 UTC) books for later.
     */
    suspend fun bookRide(
        quoteId: String,
        productId: String,
        paymentMethod: String,
        pickup: GeoPlace,
        dropoff: GeoPlace,
        stopNames: List<String>,
        scheduledAt: String? = null,
        passenger: Passenger? = null,
        wheelchairAccess: Boolean? = null,
        quietRide: Boolean? = null,
    ): Ride = withContext(Dispatchers.IO) {
        val body = buildJsonObject {
            put("quote_id", quoteId)
            put("product_id", productId)
            put("payment_method", paymentMethod)
            put("pickup_name", pickup.name)
            put("pickup_address", pickup.address)
            put("dropoff_name", dropoff.name)
            put("dropoff_address", dropoff.address)
            put("stop_names", kotlinx.serialization.json.JsonArray(stopNames.map { kotlinx.serialization.json.JsonPrimitive(it) }))
            scheduledAt?.let { put("scheduled_at", it) }
            passenger?.let { put("passenger", buildJsonObject { put("name", it.name); put("phone", it.phone) }) }
            wheelchairAccess?.let { put("wheelchair_access", it) }
            quietRide?.let { put("quiet_ride", it) }
        }
        json.decodeFromJsonElement(Ride.serializer(), requestAuth("POST", "/v1/rides", body))
    }

    suspend fun ride(id: String): Ride = withContext(Dispatchers.IO) {
        json.decodeFromJsonElement(Ride.serializer(), requestAuth("GET", "/v1/rides/${encode(id)}", null))
    }

    /** The ride in progress, if any (to resume after the app restarts). */
    suspend fun activeRide(): Ride? = withContext(Dispatchers.IO) {
        val res = requestAuth("GET", "/v1/rides/active", null)
        res["ride"]?.takeIf { it !is kotlinx.serialization.json.JsonNull }?.let { json.decodeFromJsonElement(Ride.serializer(), it) }
    }

    /** Newest first. Pass the last ride's createdAt as [before] for the next page. */
    suspend fun rides(before: String? = null, limit: Int = 20): List<Ride> = withContext(Dispatchers.IO) {
        val query = buildString {
            append("?limit=").append(limit)
            before?.let { append("&before=").append(encode(it)) }
        }
        val res = requestAuth("GET", "/v1/rides$query", null)
        json.decodeFromJsonElement(ListSerializer(Ride.serializer()), res.getValue("rides"))
    }

    /** Rides other people booked for this rider (last 30 days, newest first). */
    suspend fun ridesForMe(): List<RideForMe> = withContext(Dispatchers.IO) {
        val res = requestAuth("GET", "/v1/rides/for-me", null)
        json.decodeFromJsonElement(ListSerializer(RideForMe.serializer()), res.getValue("rides"))
    }

    /** People this rider booked for before, most recent first. */
    suspend fun recentPassengers(): List<Passenger> = withContext(Dispatchers.IO) {
        val res = requestAuth("GET", "/v1/rides/passengers", null)
        json.decodeFromJsonElement(ListSerializer(Passenger.serializer()), res.getValue("passengers"))
    }

    /** Of these contact-number hashes (SHA-256 of E.164), the ones that are Nova riders. */
    suspend fun matchContacts(hashes: List<String>): List<String> = withContext(Dispatchers.IO) {
        val body = buildJsonObject { put("hashes", kotlinx.serialization.json.JsonArray(hashes.map { kotlinx.serialization.json.JsonPrimitive(it) })) }
        val res = requestAuth("POST", "/v1/contacts/match", body)
        json.decodeFromJsonElement(ListSerializer(String.serializer()), res.getValue("on_nova"))
    }

    suspend fun cancelRide(id: String, reason: String? = null): Ride = withContext(Dispatchers.IO) {
        val body = buildJsonObject { reason?.let { put("reason", it) } }
        json.decodeFromJsonElement(Ride.serializer(), requestAuth("POST", "/v1/rides/${encode(id)}/cancel", body))
    }

    /** One in-trip chat message. [from] is "rider" or "driver". */
    @Serializable
    data class ChatMessage(
        val id: String,
        val from: String,
        val text: String,
        @SerialName("sent_at") val sentAt: String,
        @SerialName("read_at") val readAt: String? = null,
    )

    /** The ride's conversation, oldest first. Reading it marks the driver's messages read. */
    suspend fun rideMessages(rideId: String): List<ChatMessage> = withContext(Dispatchers.IO) {
        json.decodeFromJsonElement(ListSerializer(ChatMessage.serializer()), requestAuthElement("GET", "/v1/rides/${encode(rideId)}/messages", null))
    }

    /** Sends [text] (1–1000 chars) to the driver. `chat_closed` unless a driver is on the ride. */
    suspend fun sendRideMessage(rideId: String, text: String): ChatMessage = withContext(Dispatchers.IO) {
        json.decodeFromJsonElement(ChatMessage.serializer(), requestAuth("POST", "/v1/rides/${encode(rideId)}/messages", buildJsonObject { put("text", text) }))
    }

    @Serializable
    data class TrackedRide(
        val status: String,
        @SerialName("product_name") val productName: String,
        @SerialName("booker_name") val bookerName: String,
        @SerialName("passenger_name") val passengerName: String? = null,
        val pickup: RidePlace,
        val dropoff: RidePlace,
        val stops: List<RideStop> = emptyList(),
        val polyline: String = "",
        @SerialName("distance_meters") val distanceMeters: Long = 0,
        @SerialName("duration_seconds") val durationSeconds: Long = 0,
        @SerialName("scheduled_at") val scheduledAt: String? = null,
        @SerialName("requested_at") val requestedAt: String? = null,
        @SerialName("ended_at") val endedAt: String? = null,
    )

    /** Public ride-tracking lookup for "For someone" SMS App Links (works even before sign-in). */
    suspend fun trackRide(token: String): TrackedRide = withContext(Dispatchers.IO) {
        val res = executeRequest("GET", "/v1/track/${encode(token)}", null, bearerToken = null).jsonObject
        json.decodeFromJsonElement(TrackedRide.serializer(), res)
    }

    // ---------- signed S3 media ----------

    @Serializable
    data class PresignUploadRes(
        @SerialName("media_id") val mediaId: String,
        val bucket: String,
        @SerialName("object_key") val objectKey: String,
        @SerialName("upload_url") val uploadUrl: String,
        @SerialName("expires_in") val expiresIn: Long,
    )

    @Serializable
    data class MediaItem(
        val id: String,
        @SerialName("object_key") val objectKey: String,
        val category: String,
        @SerialName("file_name") val fileName: String,
        @SerialName("content_type") val contentType: String,
        @SerialName("size_bytes") val sizeBytes: Long,
        val status: String,
        @SerialName("rejection_reason") val rejectionReason: String? = null,
        @SerialName("view_url") val viewUrl: String,
        @SerialName("created_at") val createdAt: String,
    )

    suspend fun uploadMedia(
        category: String,
        contentType: String,
        fileName: String,
        bytes: ByteArray,
    ): MediaItem = withContext(Dispatchers.IO) {
        val presign = json.decodeFromJsonElement(
            PresignUploadRes.serializer(),
            requestAuth(
                "POST",
                "/v1/media/presign-upload",
                buildJsonObject {
                    put("category", category)
                    put("content_type", contentType)
                    put("file_name", fileName)
                },
            ),
        )
        val conn = (URL(presign.uploadUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "PUT"
            connectTimeout = 15_000
            readTimeout = 30_000
            doOutput = true
            setRequestProperty("Content-Type", contentType)
            setFixedLengthStreamingMode(bytes.size)
        }
        try {
            conn.outputStream.use { it.write(bytes) }
            if (conn.responseCode !in 200..299) {
                throw ApiException("s3_upload_failed_${conn.responseCode}")
            }
        } finally {
            conn.disconnect()
        }
        json.decodeFromJsonElement(
            MediaItem.serializer(),
            requestAuth("POST", "/v1/media/${encode(presign.mediaId)}/confirm", null),
        )
    }

    suspend fun listMyMedia(): List<MediaItem> = withContext(Dispatchers.IO) {
        json.decodeFromJsonElement(
            kotlinx.serialization.builtins.ListSerializer(MediaItem.serializer()),
            requestAuthElement("GET", "/v1/media/mine", null),
        )
    }

    // ---------- payments (Stripe cards; cash needs nothing) ----------

    @Serializable
    data class PaymentsConfig(
        val enabled: Boolean = false,
        @SerialName("publishable_key") val publishableKey: String? = null,
        @SerialName("all_currencies") val allCurrencies: Boolean = false,
        /** Lowercase ISO 4217 codes cards can be charged in, or ["*"] for all active currencies. */
        val currencies: List<String> = emptyList(),
    )

    @Serializable
    data class PaymentsSetup(
        @SerialName("publishable_key") val publishableKey: String,
        @SerialName("customer_id") val customerId: String,
        @SerialName("customer_session_client_secret") val customerSessionClientSecret: String,
        @SerialName("setup_intent_client_secret") val setupIntentClientSecret: String,
    )

    @Serializable
    data class SavedCard(
        val id: String,
        val brand: String,
        val last4: String,
        @SerialName("exp_month") val expMonth: Int = 0,
        @SerialName("exp_year") val expYear: Int = 0,
    )

    /** Public, non-user settings (support number, legal pages). See server/src/meta.rs. */
    @Serializable
    data class AppConfig(
        @SerialName("support_phone") val supportPhone: String = "",
        @SerialName("support_email") val supportEmail: String = "",
        @SerialName("privacy_url") val privacyUrl: String = "",
        @SerialName("terms_url") val termsUrl: String = "",
        @SerialName("min_rider_version") val minRiderVersion: String = "",
    )

    suspend fun appConfig(): AppConfig = withContext(Dispatchers.IO) {
        json.decodeFromJsonElement(AppConfig.serializer(), request("GET", "/v1/config", null))
    }

    suspend fun paymentsConfig(): PaymentsConfig = withContext(Dispatchers.IO) {
        json.decodeFromJsonElement(PaymentsConfig.serializer(), requestAuthElement("GET", "/v1/payments/config", null))
    }

    /** A Stripe customer session + SetupIntent for PaymentSheet (add or remove a card). */
    suspend fun paymentsSetup(): PaymentsSetup = withContext(Dispatchers.IO) {
        json.decodeFromJsonElement(PaymentsSetup.serializer(), requestAuth("POST", "/v1/payments/setup", buildJsonObject {}))
    }

    /** Saved cards; the server charges the newest one. Accepts a bare list or `{"methods": [...]}`. */
    suspend fun paymentMethods(): List<SavedCard> = withContext(Dispatchers.IO) {
        val res = requestAuthElement("GET", "/v1/payments/methods", null)
        val list = (res as? JsonObject)?.let { it["methods"] ?: it["cards"] } ?: res
        json.decodeFromJsonElement(ListSerializer(SavedCard.serializer()), list)
    }

    suspend fun removePaymentMethod(id: String) = withContext(Dispatchers.IO) {
        requestAuthElement("DELETE", "/v1/payments/methods/${encode(id)}", null)
        Unit
    }

    // ---------- money owed after a declined card ----------

    @Serializable
    data class Due(
        @SerialName("ride_id") val rideId: String,
        @SerialName("amount_cents") val amountCents: Long,
        val currency: String,
        @SerialName("failure_code") val failureCode: String? = null,
        @SerialName("dropoff_name") val dropoffName: String = "",
        @SerialName("ended_at") val endedAt: String? = null,
    )

    @Serializable
    data class DueIntent(
        @SerialName("publishable_key") val publishableKey: String,
        @SerialName("customer_id") val customerId: String,
        @SerialName("customer_session_client_secret") val customerSessionClientSecret: String,
        @SerialName("payment_intent_client_secret") val paymentIntentClientSecret: String,
        @SerialName("amount_cents") val amountCents: Long,
        val currency: String,
    )

    /** Trips whose card was declined and still need paying (empty when Stripe is off). */
    suspend fun paymentsDue(): List<Due> = withContext(Dispatchers.IO) {
        json.decodeFromJsonElement(ListSerializer(Due.serializer()), requestAuth("GET", "/v1/payments/due", null).getValue("due"))
    }

    /** A PaymentIntent for what [rideId] still owes, to confirm in PaymentSheet. */
    suspend fun dueIntent(rideId: String): DueIntent = withContext(Dispatchers.IO) {
        json.decodeFromJsonElement(DueIntent.serializer(), requestAuth("POST", "/v1/payments/due/${encode(rideId)}/intent", buildJsonObject {}))
    }

    /** After PaymentSheet: the server reads the payment from Stripe; returns what's still due. */
    suspend fun checkDue(rideId: String): List<Due> = withContext(Dispatchers.IO) {
        json.decodeFromJsonElement(ListSerializer(Due.serializer()), requestAuth("POST", "/v1/payments/due/${encode(rideId)}/check", buildJsonObject {}).getValue("due"))
    }

    // ---------- safety, launch waitlist, fare-drop alerts ----------

    /** Records an SOS for the safety team; returns the incident id. */
    suspend fun sos(rideId: String?, lat: Double?, lng: Double?): String = withContext(Dispatchers.IO) {
        requestAuth("POST", "/v1/safety/sos", buildJsonObject {
            rideId?.let { put("ride_id", it) }
            if (lat != null && lng != null) { put("lat", lat); put("lng", lng) }
        }).getValue("id").jsonPrimitive.content
    }

    suspend fun sosSafe(id: String) = withContext(Dispatchers.IO) {
        requestAuthElement("POST", "/v1/safety/sos/${encode(id)}/safe", buildJsonObject {})
        Unit
    }

    /** "Notify me when Nova launches here" for a point outside every service area. */
    suspend fun joinLaunchWaitlist(lat: Double, lng: Double) = withContext(Dispatchers.IO) {
        requestAuthElement("POST", "/v1/launch-waitlist", buildJsonObject { put("lat", lat); put("lng", lng) })
        Unit
    }

    /** "Notify me when fares drop" near [lat],[lng] (kept for 30 minutes). */
    suspend fun watchSurge(lat: Double, lng: Double) = withContext(Dispatchers.IO) {
        requestAuthElement("POST", "/v1/surge/watch", buildJsonObject { put("lat", lat); put("lng", lng) })
        Unit
    }

    // ---------- support, promos, referrals ----------

    @Serializable
    data class SupportTicket(
        val id: String,
        @SerialName("ride_id") val rideId: String? = null,
        val category: String = "general",
        val subject: String = "",
        val status: String = "open",
        @SerialName("updated_at") val updatedAt: String = "",
    )

    @Serializable
    data class SupportMessageRes(
        val id: String,
        @SerialName("sender_role") val senderRole: String,
        val body: String = "",
        @SerialName("media_id") val mediaId: String? = null,
        @SerialName("created_at") val createdAt: String = "",
    )

    @Serializable
    data class PromoRedeemRes(
        val code: String,
        val title: String,
        @SerialName("discount_cents") val discountCents: Int,
        val currency: String,
    )

    suspend fun supportTickets(): List<SupportTicket> = withContext(Dispatchers.IO) {
        json.decodeFromJsonElement(ListSerializer(SupportTicket.serializer()), requestAuthElement("GET", "/v1/support/tickets", null))
    }

    suspend fun createSupportTicket(rideId: String?, category: String, subject: String, message: String? = null, mediaId: String? = null): SupportTicket =
        withContext(Dispatchers.IO) {
            val res = requestAuth("POST", "/v1/support/tickets", buildJsonObject {
                rideId?.let { put("ride_id", it) }
                put("category", category)
                put("subject", subject)
                message?.let { put("message", it) }
                mediaId?.let { put("media_id", it) }
            })
            json.decodeFromJsonElement(SupportTicket.serializer(), res)
        }

    suspend fun supportMessages(ticketId: String): List<SupportMessageRes> = withContext(Dispatchers.IO) {
        json.decodeFromJsonElement(
            ListSerializer(SupportMessageRes.serializer()),
            requestAuthElement("GET", "/v1/support/tickets/${encode(ticketId)}/messages", null),
        )
    }

    suspend fun sendSupportMessage(ticketId: String, body: String, mediaId: String? = null): SupportMessageRes =
        withContext(Dispatchers.IO) {
            val res = requestAuth("POST", "/v1/support/tickets/${encode(ticketId)}/messages", buildJsonObject {
                put("body", body)
                mediaId?.let { put("media_id", it) }
            })
            json.decodeFromJsonElement(SupportMessageRes.serializer(), res)
        }

    suspend fun reportLostItem(rideId: String, kind: String, description: String): String = withContext(Dispatchers.IO) {
        requestAuth("POST", "/v1/rides/${encode(rideId)}/lost-item", buildJsonObject {
            put("item_kind", kind)
            put("description", description)
        }).getValue("ticket_id").jsonPrimitive.content
    }

    @Serializable
    data class MyPromo(
        val code: String,
        val title: String,
        val description: String = "",
        @SerialName("discount_cents") val discountCents: Int,
        val currency: String,
        @SerialName("redeemed_at") val redeemedAt: String = "",
        val active: Boolean = true,
        val expired: Boolean = false,
    )

    @Serializable
    data class MyReferral(
        @SerialName("my_code") val myCode: String,
        @SerialName("applied_code") val appliedCode: String? = null,
        @SerialName("referred_count") val referredCount: Long = 0,
    )

    suspend fun redeemPromo(code: String): PromoRedeemRes = withContext(Dispatchers.IO) {
        val res = requestAuth("POST", "/v1/promos/redeem", buildJsonObject { put("code", code) })
        json.decodeFromJsonElement(PromoRedeemRes.serializer(), res)
    }

    suspend fun myPromos(): List<MyPromo> = withContext(Dispatchers.IO) {
        json.decodeFromJsonElement(ListSerializer(MyPromo.serializer()), requestAuthElement("GET", "/v1/promos/mine", null))
    }

    suspend fun myReferral(): MyReferral = withContext(Dispatchers.IO) {
        json.decodeFromJsonElement(MyReferral.serializer(), requestAuth("GET", "/v1/me/referral", null))
    }

    suspend fun applyReferral(code: String) = withContext(Dispatchers.IO) {
        requestAuth("POST", "/v1/me/referral", buildJsonObject { put("code", code) })
        Unit
    }

    // ---------- in-app calls ----------

    @Serializable
    data class IceServer(val urls: List<String>, val username: String? = null, val credential: String? = null)

    suspend fun iceServers(): List<IceServer> = withContext(Dispatchers.IO) {
        val res = requestAuth("GET", "/v1/calls/ice-servers", null)
        json.decodeFromJsonElement(ListSerializer(IceServer.serializer()), res.getValue("ice_servers"))
    }

    /** Server origin, for the live socket (`/v1/ws`). */
    val baseUrl: String get() = API_BASE_URL

    /** Token for the live socket; null when signed out. */
    fun accessToken(): String? = AuthStore.session?.accessToken

    /** Registers this device's FCM token for push notifications (server stores it per user/kind). */
    fun registerPushToken(token: String, kind: String) {
        requestAuth("POST", "/v1/push/token", buildJsonObject {
            put("token", token)
            put("kind", kind)
        })
    }

    /** Removes this device's FCM token on logout so the next user on this phone doesn't receive it. */
    fun unregisterPushToken(token: String, kind: String) {
        requestAuth("DELETE", "/v1/push/token", buildJsonObject {
            put("token", token)
            put("kind", kind)
        })
    }

    /** Rotates the session after the server rejected [accessToken]. Blocking: call off the main thread. */
    fun refreshAccessToken(): String? {
        val current = AuthStore.session ?: return null
        return runCatching { refreshSessionLocked(current).accessToken }.getOrNull()
    }

    private fun encode(value: String): String = java.net.URLEncoder.encode(value, Charsets.UTF_8)

    private fun JsonObject.toSession(): Session = json.decodeFromJsonElement(Session.serializer(), this)

    private fun requestAuth(method: String, path: String, body: JsonObject?): JsonObject =
        requestAuthElement(method, path, body).jsonObject

    /**
     * Authenticated request with automatic one-shot token refresh on 401.
     * Synchronized around refresh so concurrent expired requests don't race and revoke rotated tokens.
     */
    private fun requestAuthElement(method: String, path: String, body: JsonObject?): JsonElement {
        val current = AuthStore.session
        return try {
            executeRequest(method, path, body, bearerToken = current?.accessToken)
        } catch (e: ApiException) {
            if ((e.code != "unauthorized" && e.code != "http_401") || current == null) throw e
            val refreshed = refreshSessionLocked(current)
            executeRequest(method, path, body, bearerToken = refreshed.accessToken)
        }
    }

    private fun refreshSessionLocked(expiredSession: Session): Session = synchronized(this) {
        val latest = AuthStore.session
        if (latest != null && latest.accessToken != expiredSession.accessToken) {
            return latest
        }
        return try {
            val next = executeRequest(
                "POST",
                "/v1/auth/refresh",
                buildJsonObject { put("refresh_token", expiredSession.refreshToken) },
                bearerToken = null,
            ).jsonObject.toSession()
            AuthStore.saveSession(next)
            next
        } catch (e: ApiException) {
            if (e.code == "http_401" || e.code == "unauthorized") {
                AuthStore.clearSession()
            }
            throw e
        }
    }

    private fun JsonObject.str(key: String): String = getValue(key).jsonPrimitive.content

    private fun request(method: String, path: String, body: JsonObject?): JsonObject =
        executeRequest(method, path, body, bearerToken = null).jsonObject

    private fun executeRequest(method: String, path: String, body: JsonObject?, bearerToken: String?): JsonElement {
        val fullUrl = API_BASE_URL + path
        if (com.nova.rider.BuildConfig.DEBUG) {
            android.util.Log.d("NovaApi", "--> $method $fullUrl body=$body")
        }
        val conn = (URL(fullUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 10_000
            readTimeout = 15_000
            setRequestProperty("Accept", "application/json")
            if (bearerToken != null) {
                setRequestProperty("Authorization", "Bearer $bearerToken")
            }
        }
        try {
            if (body != null) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json")
                conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (com.nova.rider.BuildConfig.DEBUG) {
                android.util.Log.d("NovaApi", "<-- $code $fullUrl response: $text")
            }
            val parsed = if (text.isBlank()) {
                JsonObject(emptyMap())
            } else {
                runCatching { json.parseToJsonElement(text) }.getOrElse {
                    if (code in 200..299) throw ApiException("invalid_response") else JsonObject(emptyMap())
                }
            }
            if (code !in 200..299) {
                val error = runCatching { parsed.jsonObject["error"]?.jsonPrimitive?.contentOrNull }.getOrNull() ?: "http_$code"
                throw ApiException(error, conn.getHeaderField("Retry-After")?.toIntOrNull())
            }
            return parsed
        } catch (e: java.net.SocketTimeoutException) {
            android.util.Log.e("NovaApi", "Timeout connecting to $fullUrl", e)
            throw ApiException("server_timeout")
        } catch (e: java.net.ConnectException) {
            android.util.Log.e("NovaApi", "Server unreachable at $fullUrl", e)
            throw ApiException("server_unreachable")
        } catch (e: javax.net.ssl.SSLException) {
            android.util.Log.e("NovaApi", "TLS error connecting to $fullUrl", e)
            throw ApiException("server_unreachable")
        } catch (e: IOException) {
            android.util.Log.e("NovaApi", "Network error connecting to $fullUrl", e)
            throw ApiException("network_error")
        } finally {
            conn.disconnect()
        }
    }
}
