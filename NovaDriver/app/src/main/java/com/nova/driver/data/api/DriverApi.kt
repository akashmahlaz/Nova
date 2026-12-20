package com.nova.driver.data.api

import com.nova.driver.BuildConfig
import com.nova.driver.data.auth.AuthStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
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

/** Debug: this Mac's dev server. Release: production (see app/build.gradle.kts). */
const val API_BASE_URL = BuildConfig.API_BASE_URL

// ---------- models (field names match server/src/drivers.rs) ----------

@Serializable
data class User(
    val id: String,
    @SerialName("phone_e164") val phone: String? = null,
    val email: String? = null,
    @SerialName("first_name") val firstName: String,
    @SerialName("last_name") val lastName: String = "",
    @SerialName("created_at") val createdAt: String? = null,
) {
    val initials: String
        get() = listOf(firstName, lastName).mapNotNull { it.trim().firstOrNull()?.uppercaseChar() }.joinToString("").ifEmpty { "N" }
}

@Serializable
data class Session(
    @SerialName("access_token") val accessToken: String,
    @SerialName("refresh_token") val refreshToken: String,
    @SerialName("expires_in") val expiresIn: Long,
    val user: User,
)

/** status: pending (in review), approved (can drive), suspended. */
@Serializable
data class DriverProfile(
    val status: String,
    @SerialName("licence_number") val licenceNumber: String,
    @SerialName("licence_expiry") val licenceExpiry: String? = null,
    @SerialName("approved_at") val approvedAt: String? = null,
    /** Admin's message when the application was sent back or the account paused. */
    @SerialName("review_note") val reviewNote: String? = null,
    @SerialName("created_at") val createdAt: String,
)

@Serializable
data class Vehicle(
    val id: String,
    val make: String,
    val model: String,
    val color: String,
    val plate: String,
    val year: Int,
    val seats: Int,
    @SerialName("is_electric") val isElectric: Boolean = false,
    @SerialName("wheelchair_accessible") val wheelchairAccessible: Boolean = false,
) {
    val label: String get() = "$color $make $model"
}

@Serializable
data class DriverProduct(@SerialName("product_id") val productId: String, val name: String, val enabled: Boolean)

@Serializable
data class DriverMe(
    val user: User,
    val driver: DriverProfile? = null,
    val vehicle: Vehicle? = null,
    val products: List<DriverProduct> = emptyList(),
    val online: Boolean = false,
    val documents: List<DriverDocument> = emptyList(),
    val payout: PayoutSummary? = null,
    /** Destination filter in use (Uber "Destination mode"), and how many sets are left today. */
    val destination: DriverDestination? = null,
    @SerialName("destination_uses_left") val destinationUsesLeft: Int = 2,
) {
    /** Every required document is uploaded (in review) or verified. */
    val documentsReady: Boolean get() = documents.isNotEmpty() && documents.all { !it.required || it.status == "uploaded" || it.status == "verified" }
}

/** A required document and the latest upload of it. [status]: null, uploaded, verified, rejected. */
@Serializable
data class DriverDocument(
    val category: String,
    val name: String,
    val description: String = "",
    val required: Boolean = true,
    @SerialName("media_id") val mediaId: String? = null,
    val status: String? = null,
    @SerialName("rejection_reason") val rejectionReason: String? = null,
    @SerialName("uploaded_at") val uploadedAt: String? = null,
)

@Serializable
data class PayoutSummary(
    @SerialName("account_name") val accountName: String,
    @SerialName("account_last4") val accountLast4: String,
    @SerialName("gst_registered") val gstRegistered: Boolean = false,
    @SerialName("payout_schedule") val payoutSchedule: String = "daily",
)

@Serializable
data class DriverDestination(val name: String, val lat: Double, val lng: Double)

@Serializable
private data class DestinationRes(val destination: DriverDestination, @SerialName("uses_left") val usesLeft: Int)

/** One H3 cell where demand outpaces drivers; [boundary] is a ring of [lat, lng] pairs. */
@Serializable
data class SurgeCell(val cell: String, val multiplier: Double, val boundary: List<List<Double>> = emptyList())

@Serializable
private data class SurgeRes(val cells: List<SurgeCell> = emptyList())

/** One turn of the live route. [maneuver] uses Google Routes names (TURN_LEFT, ROUNDABOUT_RIGHT, ...). */
@Serializable
data class RouteStep(val instruction: String = "", @SerialName("distance_meters") val distanceMeters: Long = 0, val maneuver: String? = null)

/** Live route from the driver's last fix to the next stop ([target]: pickup or dropoff). */
@Serializable
data class RideRoute(
    val target: String,
    @SerialName("eta_seconds") val etaSeconds: Long,
    @SerialName("distance_meters") val distanceMeters: Long,
    val polyline: String = "",
    val steps: List<RouteStep> = emptyList(),
)

/** Stripe Connect payouts: [transferred] is a list of [currency, minor units] sent so far. */
@Serializable
data class PayoutStatus(
    @SerialName("payouts_enabled") val payoutsEnabled: Boolean = false,
    val started: Boolean = false,
    val transferred: List<kotlinx.serialization.json.JsonArray> = emptyList(),
    /** Earned on card trips and tips but not sent yet, per currency. */
    val pending: List<kotlinx.serialization.json.JsonArray> = emptyList(),
) {
    val waiting: List<Pair<String, Long>> get() = pending.mapNotNull { row ->
        val cur = row.getOrNull(0)?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
        val cents = row.getOrNull(1)?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: return@mapNotNull null
        cur to cents
    }

    val totals: List<Pair<String, Long>> get() = transferred.mapNotNull { row ->
        val cur = row.getOrNull(0)?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
        val cents = row.getOrNull(1)?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: return@mapNotNull null
        cur to cents
    }
}

/** What the driver owes Nova from cash trips (Nova's fees on fares they kept), and what changed it. */
@Serializable
data class CashBalance(
    /** Per currency: [currency, cents]. Empty when nothing is owed. */
    val owed: List<kotlinx.serialization.json.JsonArray> = emptyList(),
    val lines: List<CashLine> = emptyList(),
) {
    val total: List<Pair<String, Long>> get() = owed.mapNotNull { row ->
        val cur = row.getOrNull(0)?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
        val cents = row.getOrNull(1)?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: return@mapNotNull null
        cur to cents
    }
}

@Serializable
data class CashLine(
    val at: String? = null,
    /** trip, payout, paid, waived or clawback. */
    val kind: String,
    val currency: String,
    /** Positive adds to what's owed; negative settles it. */
    @SerialName("amount_cents") val amountCents: Long,
    @SerialName("ride_id") val rideId: String? = null,
    /** Where a cash trip went. */
    val label: String? = null,
)

/** One STUN/TURN server for in-app calls. */
@Serializable
data class IceServerDto(val urls: List<String> = emptyList(), val username: String? = null, val credential: String? = null)

@Serializable
private data class IceRes(@SerialName("ice_servers") val iceServers: List<IceServerDto> = emptyList())

/** One chat message on a ride; [from] is "rider" or "driver". */
@Serializable
data class RideMessage(
    val id: String,
    val from: String,
    val text: String,
    @SerialName("sent_at") val sentAt: String? = null,
    @SerialName("read_at") val readAt: String? = null,
)

/** Place search (server proxies Google; the Places key never ships in the app). */
@Serializable
data class PlaceSuggestion(
    @SerialName("place_id") val placeId: String,
    @SerialName("primary_text") val primaryText: String,
    @SerialName("secondary_text") val secondaryText: String = "",
    @SerialName("distance_meters") val distanceMeters: Long? = null,
)

@Serializable
data class GeoPlace(@SerialName("place_id") val placeId: String = "", val name: String, val address: String = "", val lat: Double, val lng: Double)

@Serializable
data class DriverTrip(
    val id: String,
    val status: String,
    @SerialName("product_name") val productName: String,
    val currency: String,
    @SerialName("fare_cents") val fareCents: Long,
    /** The driver's own pay for the trip (fare less Nova's fee); null on older trips. */
    @SerialName("driver_earnings_cents") val driverEarningsCents: Long? = null,
    /** "actual" when the fare was repriced on the real trip instead of the upfront quote. */
    @SerialName("fare_basis") val fareBasis: String? = null,
    /** "cash" or "card"; null when the server doesn't send it. */
    @SerialName("payment_method") val paymentMethod: String? = null,
    @SerialName("distance_meters") val distanceMeters: Long,
    @SerialName("pickup_name") val pickupName: String,
    @SerialName("dropoff_name") val dropoffName: String,
    @SerialName("rider_name") val riderName: String,
    @SerialName("cancel_reason") val cancelReason: String? = null,
    @SerialName("ended_at") val endedAt: String? = null,
)

@Serializable
data class EarningPoint(@SerialName("completed_at") val completedAt: String, @SerialName("fare_cents") val fareCents: Long, val currency: String)

@Serializable
data class Earnings(
    val currency: String? = null,
    @SerialName("total_cents") val totalCents: Long = 0,
    val trips: Int = 0,
    @SerialName("online_seconds") val onlineSeconds: Long = 0,
    val rides: List<EarningPoint> = emptyList(),
)

/** Inbox entry (same inbox as the rider app: one Nova account). */
@Serializable
data class AppNotification(
    val id: String,
    val kind: String,
    val event: String,
    val title: String,
    val body: String = "",
    @SerialName("read_at") val readAt: String? = null,
    @SerialName("created_at") val createdAt: String,
)

@Serializable
private data class NotificationsRes(val notifications: List<AppNotification> = emptyList(), val unread: Int = 0)

@Serializable
private data class PresignRes(@SerialName("media_id") val mediaId: String, @SerialName("upload_url") val uploadUrl: String)

/** What a car needs for one ride type (server table ride_products). */
@Serializable
data class ProductRule(
    val id: String,
    val name: String,
    val seats: Int,
    @SerialName("requires_electric") val requiresElectric: Boolean = false,
    @SerialName("max_vehicle_age_years") val maxVehicleAgeYears: Int? = null,
) {
    fun allows(seats: Int, electric: Boolean, year: Int, thisYear: Int): Boolean =
        seats >= this.seats && (!requiresElectric || electric) && (maxVehicleAgeYears == null || year >= thisYear - maxVehicleAgeYears)
}

@Serializable
data class Place(val name: String, val address: String = "", val lat: Double, val lng: Double)

@Serializable
data class RideStop(val name: String, val lat: Double, val lng: Double)

/** A ride offer waiting for the driver's answer. Money is in [currency] minor units. */
@Serializable
data class Offer(
    @SerialName("offer_id") val offerId: String,
    @SerialName("ride_id") val rideId: String,
    @SerialName("expires_in_ms") val expiresInMs: Long,
    @SerialName("product_name") val productName: String,
    val currency: String,
    @SerialName("fare_cents") val fareCents: Long,
    /** What the driver will be paid for this trip (Uber shows drivers their own pay, not the fare). */
    @SerialName("earnings_cents") val earningsCents: Long? = null,
    /** Routed drive time to the pickup, when the server sends it (else only the straight-line distance). */
    @SerialName("pickup_eta_seconds") val pickupEtaSeconds: Long? = null,
    @SerialName("pickup_distance_meters") val pickupDistanceMeters: Int,
    @SerialName("distance_meters") val distanceMeters: Long,
    @SerialName("duration_seconds") val durationSeconds: Long,
    val polyline: String = "",
    val pickup: Place,
    val dropoff: Place,
    @SerialName("stop_count") val stopCount: Int = 0,
    @SerialName("payment_method") val paymentMethod: String,
    @SerialName("rider_name") val riderName: String,
    /** How long this offer stays open; longer when the office sends a phone booking to this driver by name. */
    @SerialName("offer_seconds") val offerSeconds: Int = 15,
    /** Booked by the Nova office for someone who phoned in. */
    @SerialName("dispatched_by_admin") val dispatchedByAdmin: Boolean = false,
    @SerialName("dispatch_note") val dispatchNote: String? = null,
    @SerialName("needs_wheelchair") val needsWheelchair: Boolean = false,
    @SerialName("quiet_ride") val quietRide: Boolean = false,
)

/** status: accepted (driving to pickup), arriving (at pickup), in_progress, completed, cancelled. */
@Serializable
data class DriverRide(
    val id: String,
    val status: String,
    @SerialName("product_name") val productName: String,
    val currency: String,
    @SerialName("fare_cents") val fareCents: Long,
    @SerialName("distance_meters") val distanceMeters: Long,
    @SerialName("duration_seconds") val durationSeconds: Long,
    val polyline: String = "",
    val pickup: Place,
    val dropoff: Place,
    val stops: List<RideStop> = emptyList(),
    @SerialName("payment_method") val paymentMethod: String,
    @SerialName("rider_name") val riderName: String,
    @SerialName("rider_phone") val riderPhone: String? = null,
    @SerialName("booked_by") val bookedBy: String? = null,
    @SerialName("accepted_at") val acceptedAt: String? = null,
    @SerialName("arrived_at") val arrivedAt: String? = null,
    @SerialName("started_at") val startedAt: String? = null,
    @SerialName("completed_at") val completedAt: String? = null,
    /** Seconds at the pickup before a no-show cancel is allowed; set per ride by the server. */
    @SerialName("no_show_wait_secs") val noShowWaitSecs: Int = 300,
    @SerialName("wait_grace_secs") val waitGraceSecs: Int = 120,
    @SerialName("driver_earnings_cents") val driverEarningsCents: Long? = null,
    @SerialName("fare_basis") val fareBasis: String = "upfront",
    @SerialName("dispatched_by_admin") val dispatchedByAdmin: Boolean = false,
    @SerialName("dispatch_note") val dispatchNote: String? = null,
    /** Phone bookings have no trip PIN: the caller has no app to read one from. */
    @SerialName("pin_required") val pinRequired: Boolean = true,
    /** False when the caller of a phone booking has no Nova account: phone them instead. */
    @SerialName("chat_available") val chatAvailable: Boolean = true,
    @SerialName("needs_wheelchair") val needsWheelchair: Boolean = false,
    @SerialName("quiet_ride") val quietRide: Boolean = false,
) {
    val riderInitials: String get() = riderName.trim().split(' ').mapNotNull { it.firstOrNull()?.uppercaseChar() }.take(2).joinToString("").ifEmpty { "R" }
}

@Serializable
data class DriverState(val online: Boolean = false, val offer: Offer? = null, val ride: DriverRide? = null)

/** Stable error code from the server (`{"error": "..."}`), plus the retry hint when rate limited. */
class ApiException(val code: String, val retryAfterSeconds: Int? = null) : Exception(code)

data class SendOtpResult(val destinationHint: String, val resendIn: Int)

sealed interface VerifyResult {
    data class Proof(val token: String) : VerifyResult
    data class SignedIn(val session: Session) : VerifyResult
}

/** HTTP client for the Nova API (same server and accounts as the rider app). */
object DriverApi {
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }

    // ---------- sign-in (shared Nova accounts) ----------

    suspend fun sendOtp(phone: String, purpose: String): SendOtpResult = io {
        val res = request("POST", "/v1/auth/otp/send", buildJsonObject {
            put("channel", "phone"); put("destination", phone); put("purpose", purpose)
        }, auth = false).jsonObject
        SendOtpResult(res.str("destination_hint"), res.getValue("resend_in").jsonPrimitive.content.toInt())
    }

    suspend fun verifyOtp(phone: String, purpose: String, code: String): VerifyResult = io {
        val res = request("POST", "/v1/auth/otp/verify", buildJsonObject {
            put("channel", "phone"); put("destination", phone); put("purpose", purpose); put("code", code)
        }, auth = false).jsonObject
        if (res.containsKey("otp_proof")) VerifyResult.Proof(res.str("otp_proof")) else VerifyResult.SignedIn(res.decode(Session.serializer()))
    }

    suspend fun signup(firstName: String, lastName: String, phone: String, phoneProof: String): Session = io {
        request("POST", "/v1/auth/signup", buildJsonObject {
            put("first_name", firstName); put("last_name", lastName); put("phone", phone); put("phone_proof", phoneProof); put("role", "driver")
        }, auth = false).jsonObject.decode(Session.serializer())
    }

    /** Registers this device's FCM token for push notifications (server stores it per user/kind). */
    fun registerPushToken(token: String, kind: String) {
        request("POST", "/v1/push/token", buildJsonObject {
            put("token", token)
            put("kind", kind)
        })
    }

    /** Removes this device's FCM token on logout so another driver on this phone doesn't receive it. */
    fun unregisterPushToken(token: String, kind: String) {
        request("DELETE", "/v1/push/token", buildJsonObject {
            put("token", token)
            put("kind", kind)
        })
    }

    suspend fun logout(refreshToken: String) = io {
        request("POST", "/v1/auth/logout", buildJsonObject { put("refresh_token", refreshToken) }, auth = false)
        Unit
    }

    /** Schedules account deletion; the server revokes every session. */
    suspend fun requestDeletion(): DeletionRequest = io { request("POST", "/v1/me/delete").decode(DeletionRequest.serializer()) }

    /** Everything the server holds about this driver, as pretty-printed JSON (NZ Privacy Act 2020 Principle 6). */
    suspend fun exportMyData(): String = io {
        val pretty = Json { ignoreUnknownKeys = true; prettyPrint = true }
        pretty.encodeToString(JsonElement.serializer(), request("GET", "/v1/me/export"))
    }

    // ---------- support tickets (in-app driver support chat) ----------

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

    suspend fun supportTickets(): List<SupportTicket> = io {
        json.decodeFromJsonElement(ListSerializer(SupportTicket.serializer()), request("GET", "/v1/support/tickets"))
    }

    suspend fun createSupportTicket(rideId: String?, category: String, subject: String, message: String? = null): SupportTicket = io {
        request("POST", "/v1/support/tickets", buildJsonObject {
            rideId?.let { put("ride_id", it) }
            put("category", category)
            put("subject", subject)
            message?.let { put("message", it) }
        }).decode(SupportTicket.serializer())
    }

    suspend fun supportMessages(ticketId: String): List<SupportMessageRes> = io {
        json.decodeFromJsonElement(ListSerializer(SupportMessageRes.serializer()), request("GET", "/v1/support/tickets/${enc(ticketId)}/messages"))
    }

    suspend fun sendSupportMessage(ticketId: String, body: String): SupportMessageRes = io {
        request("POST", "/v1/support/tickets/${enc(ticketId)}/messages", buildJsonObject {
            put("body", body)
        }).decode(SupportMessageRes.serializer())
    }

    // ---------- passkeys (same server and accounts as the rider app) ----------

    /** Signed in: the WebAuthn creation options (the `publicKey` part) for Credential Manager. */
    suspend fun passkeyRegisterOptions(): String = io {
        val res = request("POST", "/v1/auth/passkey/register/options").jsonObject
        (res["publicKey"]?.jsonObject ?: res).toString()
    }

    suspend fun passkeyRegisterVerify(credential: String) = io {
        request("POST", "/v1/auth/passkey/register/verify", buildJsonObject { put("credential", credential) }); Unit
    }

    /** The assertion options plus the state token to echo back. */
    suspend fun passkeyLoginOptions(): Pair<String, String> = io {
        val res = request("POST", "/v1/auth/passkey/login/options", auth = false).jsonObject
        val raw = res.getValue("options").jsonObject
        (raw["publicKey"]?.jsonObject ?: raw).toString() to res.str("state_token")
    }

    suspend fun passkeyLoginVerify(credential: String, stateToken: String): Session = io {
        request("POST", "/v1/auth/passkey/login/verify", buildJsonObject { put("credential", credential); put("state_token", stateToken) }, auth = false)
            .decode(Session.serializer())
    }

    // ---------- driver account ----------

    suspend fun me(): DriverMe = io { request("GET", "/v1/driver/me").decode(DriverMe.serializer()) }

    @Serializable
    data class CityOption(
        val name: String,
        val region: String = "",
        @SerialName("country_code") val countryCode: String = "",
    )

    suspend fun cities(
        country: String,
        query: String = "",
        lat: Double? = null,
        lng: Double? = null,
        countryName: String? = null,
    ): List<CityOption> = io {
        val params = buildList {
            if (country.isNotBlank()) add("country=${enc(country)}")
            if (!countryName.isNullOrBlank()) add("country_name=${enc(countryName)}")
            if (query.isNotBlank()) add("q=${enc(query)}")
            if (lat != null && lng != null) {
                add("lat=$lat")
                add("lng=$lng")
            }
        }.joinToString("&")
        val path = if (params.isEmpty()) "/v1/geo/cities" else "/v1/geo/cities?$params"
        val res = request("GET", path, auth = false).jsonObject
        json.decodeFromJsonElement(
            kotlinx.serialization.builtins.ListSerializer(CityOption.serializer()),
            res.getValue("cities"),
        )
    }

    suspend fun apply(
        licenceNumber: String,
        licenceExpiry: String?,
        city: String? = null,
        countryCode: String? = null,
        hasPassengerLicence: Boolean = false,
    ): DriverMe = io {
        request("POST", "/v1/driver/apply", buildJsonObject {
            put("licence_number", licenceNumber)
            licenceExpiry?.let { put("licence_expiry", it) }
            city?.takeIf { it.isNotBlank() }?.let { put("city", it) }
            countryCode?.takeIf { it.isNotBlank() }?.let { put("country_code", it) }
            put("has_passenger_licence", hasPassengerLicence)
        }).decode(DriverMe.serializer())
    }

    suspend fun setVehicle(make: String, model: String, color: String, plate: String, year: Int, seats: Int, electric: Boolean, wheelchair: Boolean): DriverMe = io {
        request("PUT", "/v1/driver/vehicle", buildJsonObject {
            put("make", make); put("model", model); put("color", color); put("plate", plate)
            put("year", year); put("seats", seats); put("is_electric", electric); put("wheelchair_accessible", wheelchair)
        }).decode(DriverMe.serializer())
    }

    /** Sends the application for review (server checks car, documents and payout are all in). */
    suspend fun submit(): DriverMe = io { request("POST", "/v1/driver/submit").decode(DriverMe.serializer()) }

    suspend fun setPayout(accountName: String, accountNumber: String, taxNumber: String, gst: Boolean, schedule: String): DriverMe = io {
        request("PUT", "/v1/driver/payout", buildJsonObject {
            put("account_name", accountName); put("account_number", accountNumber); put("tax_number", taxNumber)
            put("gst_registered", gst); put("payout_schedule", schedule)
        }).decode(DriverMe.serializer())
    }

    suspend fun setProduct(productId: String, enabled: Boolean): DriverMe = io {
        request("PUT", "/v1/driver/products", buildJsonObject { put("product_id", productId); put("enabled", enabled) }).decode(DriverMe.serializer())
    }

    suspend fun trips(from: String? = null, to: String? = null, limit: Int = 50): List<DriverTrip> = io {
        val q = listOfNotNull(from?.let { "from=${enc(it)}" }, to?.let { "to=${enc(it)}" }, "limit=$limit").joinToString("&")
        json.decodeFromJsonElement(ListSerializer(DriverTrip.serializer()), request("GET", "/v1/driver/trips?$q"))
    }

    suspend fun earnings(from: String, to: String): Earnings = io {
        request("GET", "/v1/driver/earnings?from=${enc(from)}&to=${enc(to)}").decode(Earnings.serializer())
    }

    suspend fun notifications(): Pair<List<AppNotification>, Int> = io {
        val res = request("GET", "/v1/notifications?limit=50").decode(NotificationsRes.serializer())
        res.notifications to res.unread
    }

    suspend fun markAllRead() = io { request("POST", "/v1/notifications/read-all"); Unit }

    /**
     * Uploads one document photo straight to S3: the server hands out a 5-minute signed PUT URL
     * (the file never passes through our API), then confirms the object landed.
     */
    suspend fun uploadDocument(category: String, bytes: ByteArray, contentType: String, fileName: String) = io {
        val presign = request("POST", "/v1/media/presign-upload", buildJsonObject {
            put("category", category); put("content_type", contentType); put("file_name", fileName)
        }).decode(PresignRes.serializer())
        val conn = (URL(presign.uploadUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "PUT"
            doOutput = true
            connectTimeout = 15_000
            readTimeout = 60_000
            setRequestProperty("Content-Type", contentType)
            setFixedLengthStreamingMode(bytes.size)
        }
        try {
            conn.outputStream.use { it.write(bytes) }
            if (conn.responseCode !in 200..299) throw ApiException("upload_failed")
        } catch (e: IOException) {
            throw ApiException("network_error")
        } finally {
            conn.disconnect()
        }
        request("POST", "/v1/media/${presign.mediaId}/confirm")
        Unit
    }

    private fun enc(v: String) = java.net.URLEncoder.encode(v, Charsets.UTF_8)

    suspend fun productRules(): List<ProductRule> = io {
        json.decodeFromJsonElement(ListSerializer(ProductRule.serializer()), request("GET", "/v1/driver/products", auth = false))
    }

    // ---------- shift ----------

    suspend fun state(): DriverState = io { request("GET", "/v1/driver/state").decode(DriverState.serializer()) }

    suspend fun goOnline(lat: Double, lng: Double): DriverState = io {
        request("POST", "/v1/driver/online", latLng(lat, lng)).decode(DriverState.serializer())
    }

    suspend fun goOffline(): DriverState = io { request("POST", "/v1/driver/offline").decode(DriverState.serializer()) }

    /** Heartbeat + position (+ heading in degrees and speed in m/s when the fix has them). Returns whether the server still has this driver online. */
    suspend fun location(lat: Double, lng: Double, heading: Float? = null, speed: Float? = null): Boolean = io {
        val body = buildJsonObject {
            put("lat", lat); put("lng", lng)
            heading?.let { put("heading", it) }
            speed?.let { put("speed", it) }
        }
        request("POST", "/v1/driver/location", body).jsonObject["online"]?.jsonPrimitive?.content == "true"
    }

    /** Surge cells (above 1.0x) within ~6 km of the driver. */
    @Serializable
    data class DriverQuest(
        val id: String,
        val title: String,
        val description: String = "",
        @SerialName("target_trips") val targetTrips: Int,
        @SerialName("completed_trips") val completedTrips: Long = 0,
        @SerialName("bonus_cents") val bonusCents: Long,
        val currency: String,
        @SerialName("ends_at") val endsAt: String = "",
    )

    suspend fun quests(): List<DriverQuest> = io {
        json.decodeFromJsonElement(ListSerializer(DriverQuest.serializer()), request("GET", "/v1/driver/quests"))
    }

    suspend fun surge(lat: Double, lng: Double): List<SurgeCell> = io {
        request("GET", "/v1/driver/surge?lat=$lat&lng=$lng").decode(SurgeRes.serializer()).cells
    }

    /** Sets the destination filter. Returns it with the sets left today. */
    suspend fun setDestination(name: String, lat: Double, lng: Double): Pair<DriverDestination, Int> = io {
        val res = request("PUT", "/v1/driver/destination", buildJsonObject { put("lat", lat); put("lng", lng); put("name", name) }).decode(DestinationRes.serializer())
        res.destination to res.usesLeft
    }

    suspend fun clearDestination() = io { request("DELETE", "/v1/driver/destination"); Unit }

    /** Live route from the driver's last GPS fix to the ride's next stop. */
    suspend fun rideRoute(rideId: String): RideRoute = io { request("GET", "/v1/driver/rides/$rideId/route").decode(RideRoute.serializer()) }

    /** Stripe-hosted onboarding link (identity + bank), opened in the browser. */
    suspend fun payoutOnboardUrl(): String = io { request("POST", "/v1/driver/payouts/onboard").jsonObject.str("url") }

    suspend fun payoutStatus(): PayoutStatus = io { request("GET", "/v1/driver/payouts/status").decode(PayoutStatus.serializer()) }

    /** The driver's cash balance with Nova. */
    suspend fun cashBalance(): CashBalance = io { request("GET", "/v1/driver/cash").decode(CashBalance.serializer()) }

    /** STUN/TURN servers for a WebRTC call. */
    suspend fun iceServers(): List<IceServerDto> = io { request("GET", "/v1/calls/ice-servers").decode(IceRes.serializer()).iceServers }

    /** Chat history, oldest first (also marks the rider's messages read). */
    suspend fun messages(rideId: String): List<RideMessage> = io {
        json.decodeFromJsonElement(ListSerializer(RideMessage.serializer()), request("GET", "/v1/rides/$rideId/messages"))
    }

    suspend fun sendMessage(rideId: String, text: String): RideMessage = io {
        request("POST", "/v1/rides/$rideId/messages", buildJsonObject { put("text", text) }).decode(RideMessage.serializer())
    }

    /** Rates the rider after a completed trip (once per trip). */
    suspend fun rateRider(rideId: String, stars: Int, tags: List<String>) = io {
        request("POST", "/v1/rides/$rideId/rating", buildJsonObject {
            put("stars", stars)
            put("tags", kotlinx.serialization.json.JsonArray(tags.map { kotlinx.serialization.json.JsonPrimitive(it) }))
        })
        Unit
    }

    /** The driver's own average over their last 500 rated trips; null average before the first. */
    suspend fun myRating(): MyRating = io { request("GET", "/v1/me/rating").decode(MyRating.serializer()) }

    /** One call per debounced keystroke; reuse [sessionToken] for the whole search. */
    suspend fun autocomplete(input: String, sessionToken: String, lat: Double?, lng: Double?): List<PlaceSuggestion> = io {
        val body = buildJsonObject {
            put("input", input); put("session_token", sessionToken)
            if (lat != null && lng != null) put("near", buildJsonObject { put("lat", lat); put("lng", lng) })
        }
        json.decodeFromJsonElement(ListSerializer(PlaceSuggestion.serializer()), request("POST", "/v1/geo/autocomplete", body).jsonObject.getValue("suggestions"))
    }

    suspend fun placeDetails(placeId: String, sessionToken: String): GeoPlace = io {
        request("GET", "/v1/geo/places/${enc(placeId)}?session_token=${enc(sessionToken)}").decode(GeoPlace.serializer())
    }

    suspend fun accept(offerId: String): DriverRide = io { request("POST", "/v1/driver/offers/$offerId/accept").decode(DriverRide.serializer()) }

    suspend fun decline(offerId: String): DriverState = io { request("POST", "/v1/driver/offers/$offerId/decline").decode(DriverState.serializer()) }

    suspend fun arrived(rideId: String): DriverRide = io { request("POST", "/v1/driver/rides/$rideId/arrived").decode(DriverRide.serializer()) }

    suspend fun start(rideId: String, pin: String): DriverRide = io {
        request("POST", "/v1/driver/rides/$rideId/start", buildJsonObject { put("pin", pin) }).decode(DriverRide.serializer())
    }

    /** [reason] is required when the trip ends away from the destination (see EndEarlySheet). */
    suspend fun complete(rideId: String, reason: String? = null): DriverRide = io {
        request("POST", "/v1/driver/rides/$rideId/complete", buildJsonObject { reason?.let { put("reason", it) } }).decode(DriverRide.serializer())
    }

    suspend fun cancel(rideId: String, reason: String): DriverState = io {
        request("POST", "/v1/driver/rides/$rideId/cancel", buildJsonObject { put("reason", reason) }).decode(DriverState.serializer())
    }

    /** Emergency services contact + incident for an SOS on a trip. Returns the incident id. */
    suspend fun sos(rideId: String?, lat: Double?, lng: Double?): String = io {
        val body = buildJsonObject {
            rideId?.let { put("ride_id", it) }
            if (lat != null) put("lat", lat)
            if (lng != null) put("lng", lng)
        }
        val res = request("POST", "/v1/safety/sos", body).jsonObject
        res["id"]?.jsonPrimitive?.contentOrNull ?: "unknown"
    }

    suspend fun sosSafe(id: String) = io { request("POST", "/v1/safety/sos/$id/safe", buildJsonObject {}) }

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
    ): MediaItem = io {
        val presign = request(
            "POST",
            "/v1/media/presign-upload",
            buildJsonObject {
                put("category", category)
                put("content_type", contentType)
                put("file_name", fileName)
            },
        ).decode(PresignUploadRes.serializer())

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
        request("POST", "/v1/media/${presign.mediaId}/confirm").decode(MediaItem.serializer())
    }

    suspend fun listMyMedia(): List<MediaItem> = io {
        json.decodeFromJsonElement(ListSerializer(MediaItem.serializer()), request("GET", "/v1/media/mine"))
    }

    // ---------- public app config ----------

    @Serializable
    data class AppConfig(
        @SerialName("support_phone") val supportPhone: String = "",
        @SerialName("support_email") val supportEmail: String = "",
        @SerialName("privacy_url") val privacyUrl: String = "",
        @SerialName("terms_url") val termsUrl: String = "",
        @SerialName("min_rider_version") val minRiderVersion: String = "",
        @SerialName("min_driver_version") val minDriverVersion: String = "",
    )

    @Serializable
    data class DeletionRequest(@SerialName("delete_after") val deleteAfter: String)

    suspend fun appConfig(): DriverApi.AppConfig = io { request("GET", "/v1/config", null).decode(AppConfig.serializer()) }

    // ---------- plumbing ----------

    private fun latLng(lat: Double, lng: Double) = buildJsonObject { put("lat", lat); put("lng", lng) }

    private suspend fun <T> io(block: () -> T): T = withContext(Dispatchers.IO) { block() }

    private fun <T> JsonElement.decode(serializer: kotlinx.serialization.KSerializer<T>): T = json.decodeFromJsonElement(serializer, this)

    private fun JsonObject.str(key: String): String = getValue(key).jsonPrimitive.content

    /** Authenticated calls refresh the access token once on 401 (synchronized, so rotation can't race). */
    private fun request(method: String, path: String, body: JsonObject? = null, auth: Boolean = true): JsonElement {
        if (!auth) return execute(method, path, body, null)
        val current = AuthStore.session ?: throw ApiException("unauthorized")
        return try {
            execute(method, path, body, current.accessToken)
        } catch (e: ApiException) {
            if (e.code != "unauthorized" && e.code != "http_401") throw e
            execute(method, path, body, refreshLocked(current).accessToken)
        }
    }

    /** A fresh access token (used by the live socket too). */
    fun freshAccessToken(): String? {
        val current = AuthStore.session ?: return null
        return runCatching { refreshLocked(current).accessToken }.getOrNull()
    }

    private fun refreshLocked(expired: Session): Session = synchronized(this) {
        val latest = AuthStore.session
        if (latest != null && latest.accessToken != expired.accessToken) return latest
        try {
            val next = execute("POST", "/v1/auth/refresh", buildJsonObject { put("refresh_token", expired.refreshToken) }, null)
                .decode(Session.serializer())
            AuthStore.saveSession(next)
            next
        } catch (e: ApiException) {
            if (e.code == "unauthorized" || e.code == "http_401") AuthStore.clearSession()
            throw e
        }
    }

    private fun execute(method: String, path: String, body: JsonObject?, bearer: String?): JsonElement {
        val fullUrl = API_BASE_URL + path
        val conn = (URL(fullUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 10_000
            readTimeout = 15_000
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Accept-Language", java.util.Locale.getDefault().toLanguageTag())
            if (bearer != null) setRequestProperty("Authorization", "Bearer $bearer")
        }
        try {
            if (body != null) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json")
                conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            }
            val code = conn.responseCode
            val text = (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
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
            android.util.Log.e("DriverApi", "Timeout connecting to $fullUrl", e)
            throw ApiException("server_timeout")
        } catch (e: java.net.ConnectException) {
            android.util.Log.e("DriverApi", "Server unreachable at $fullUrl", e)
            throw ApiException("server_unreachable")
        } catch (e: javax.net.ssl.SSLException) {
            android.util.Log.e("DriverApi", "TLS error connecting to $fullUrl", e)
            throw ApiException("server_unreachable")
        } catch (e: IOException) {
            android.util.Log.e("DriverApi", "Network error connecting to $fullUrl", e)
            throw ApiException("network_error")
        } finally {
            conn.disconnect()
        }
    }
}

/** Short, human messages for server error codes. */
fun errorMessage(error: Throwable): String = when ((error as? ApiException)?.code) {
    "invalid_phone" -> "Enter a valid mobile number."
    "invalid_code" -> "That code isn't right. Check it and try again."
    "code_expired" -> "That code has expired. Send a new one."
    "code_not_found" -> "Send a new code to continue."
    "too_many_attempts" -> "Too many wrong codes. Send a new one."
    "account_not_found" -> "No Nova account for this number yet. Sign up to drive."
    "already_registered" -> "This number already has a Nova account. If you drive with Nova, sign in instead. A rider account can't be used to drive, so use another number."
    "not_driver_account" -> "This number is a Nova rider account. One account can have only one role, so use a different number to drive."
    "too_many_requests" -> (error as? ApiException)?.retryAfterSeconds?.let { "Please wait ${it}s and try again." } ?: "Too many tries. Wait a moment."
    "sms_not_configured", "sms_failed" -> "We couldn't send the code. Try again shortly."
    "phone_required" -> "Add a verified mobile number to drive."
    "invalid_licence" -> "Check your licence number (4–20 letters or digits)."
    "licence_expired" -> "That licence has expired."
    "invalid_vehicle" -> "Fill in the car's make, model and colour."
    "invalid_plate" -> "Check the plate (2–10 letters or digits)."
    "invalid_year" -> "Check the car's year."
    "plate_in_use" -> "That plate is already registered to another driver."
    "not_a_driver" -> "Finish your driver application first."
    "driver_pending" -> "Your application is still in review."
    "driver_suspended" -> "Your account is paused. Contact driver support."
    "vehicle_required" -> "Add your car before going online."
    "no_ride_types" -> "Turn on at least one ride type."
    "invalid_location" -> "We couldn't get your location."
    "offer_expired" -> "That request expired."
    "ride_unavailable" -> "The rider cancelled that request."
    "ride_in_progress" -> "Finish your current trip first."
    "ride_cancelled" -> "The rider cancelled this trip."
    "invalid_ride_state" -> "This trip has moved on. Refreshing…"
    "no_show_too_early" -> "Wait the full free time at the pickup first."
    "not_at_pickup" -> "You're not at the pickup yet. Get within a few hundred metres, then try again."
    "location_required" -> "We can't see your location. Turn on location and wait a moment, then try again."
    "implausible_location" -> "Your GPS jumped. Wait for a steady signal."
    "passkey_challenge_expired" -> "That took too long. Try the passkey again."
    "passkey_invalid", "passkey_options_failed" -> "That passkey didn't work. Log in with your number instead."
    "no_passkey" -> "No Nova passkey on this phone yet. Log in with your number, then add one in Settings."
    "passkey_unavailable" -> "Passkeys aren't available on this phone right now. Log in with your number."
    "payments_unavailable" -> "Payouts aren't available yet."
    "connect_not_enabled" -> "Stripe Connect isn't enabled on this server's Stripe account yet. Enable Connect in Stripe Dashboard."
    "payout_country_unsupported" -> "Payouts aren't supported for your phone's country on this Stripe account. Contact support."
    "payout_return_url_invalid" -> "The server's PUBLIC_WEB_URL must be a valid HTTPS URL for Stripe onboarding."
    "payments_failed" -> "Stripe couldn't complete payout setup. Try again in a moment."
    "chat_closed" -> "Chat is closed for this trip."
    "empty_message" -> "Type a message first."
    "destination_limit" -> "You've used both destination filters for today. They reset at midnight."
    "not_online" -> "Go online first, then set a destination."
    "documents_missing" -> "Upload every required document first."
    "payout_required" -> "Add your bank details first."
    "invalid_account_name" -> "Enter the name on the bank account."
    "invalid_account_number" -> "Check the account number."
    "invalid_tax_number" -> "Check your tax number."
    "invalid_content_type" -> "Use a photo (JPG or PNG) or a PDF."
    "upload_failed" -> "The upload didn't finish. Try again."
    "s3_unavailable" -> "Document uploads are unavailable right now. Try again shortly."
    "end_reason_required" -> "You're not at the drop-off yet. Choose why the trip is ending here."
    "wrong_pin" -> "That PIN doesn't match. Ask the rider to check their app."
    "unauthorized" -> "Please sign in again."
    "server_timeout" -> "The server took too long to respond. Try again."
    "server_unreachable" -> "Couldn't reach Nova's servers. Try again shortly."
    "network_error" -> "No connection. Check your internet and try again."
    else -> "Something went wrong. Try again."
}

@kotlinx.serialization.Serializable
data class MyRating(val average: Double? = null, val count: Long = 0)
