package com.nova.admin.data

import com.nova.admin.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/** A failed call: [code] is the server's stable error code ("unauthorized", "invalid_code" ...). */
class ApiException(val code: String, val status: Int) : Exception(code)

/**
 * The Nova API, admin side. Every call carries the admin's bearer token; a 401 refreshes the
 * session once (refresh tokens rotate, so only one refresh runs at a time) and retries. If the
 * refresh is refused the session is cleared and the app returns to sign-in.
 */
object Api {
    val baseUrl: String = BuildConfig.API_BASE_URL.trimEnd('/')

    val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        coerceInputValues = true
        encodeDefaults = true
    }

    private val jsonType = "application/json; charset=utf-8".toMediaType()
    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()
    private val refreshLock = Mutex()

    // ---------- plumbing ----------

    private suspend fun raw(method: String, path: String, body: String?, auth: Boolean): String =
        withContext(Dispatchers.IO) {
            fun build(token: String?): Request {
                val b = Request.Builder().url(baseUrl + path).header("Accept", "application/json")
                if (token != null) b.header("Authorization", "Bearer $token")
                val rb = body?.toRequestBody(jsonType)
                    ?: if (method == "GET" || method == "DELETE") null else "".toRequestBody(jsonType)
                return b.method(method, rb).build()
            }
            var token = if (auth) SessionStore.session?.accessToken ?: throw ApiException("unauthorized", 401) else null
            repeat(2) { attempt ->
                val response = try {
                    http.newCall(build(token)).execute()
                } catch (e: IOException) {
                    throw ApiException("network", 0)
                }
                response.use { res ->
                    val text = res.body?.string().orEmpty()
                    if (res.isSuccessful) return@withContext text
                    if (res.code == 401 && auth && attempt == 0) {
                        token = refresh(token) ?: throw ApiException("unauthorized", 401)
                        return@use
                    }
                    throw ApiException(errorCode(text, res.code), res.code)
                }
            }
            throw ApiException("unauthorized", 401)
        }

    private fun errorCode(text: String, status: Int): String = runCatching {
        json.parseToJsonElement(text).jsonObject["error"]?.jsonPrimitive?.contentOrNull
    }.getOrNull() ?: "http_$status"

    /** Swaps the refresh token for a new session. Returns the new access token, or null when signed out. */
    private suspend fun refresh(staleToken: String?): String? = refreshLock.withLock {
        val current = SessionStore.session ?: return null
        // Another call refreshed while this one waited.
        if (current.accessToken != staleToken) return current.accessToken
        val body = buildJsonObject { put("refresh_token", current.refreshToken) }.toString()
        val request = Request.Builder().url("$baseUrl/v1/auth/refresh")
            .post(body.toRequestBody(jsonType)).build()
        val result = try {
            http.newCall(request).execute().use { res ->
                val text = res.body?.string().orEmpty()
                when {
                    res.isSuccessful -> json.decodeFromString(Session.serializer(), text)
                    res.code == 401 || res.code == 403 -> null
                    else -> throw ApiException(errorCode(text, res.code), res.code)
                }
            }
        } catch (e: IOException) {
            throw ApiException("network", 0)
        }
        if (result == null || result.user.role != "admin") {
            SessionStore.clear()
            return null
        }
        SessionStore.save(result)
        result.accessToken
    }

    private suspend fun <T> get(path: String, serializer: KSerializer<T>): T =
        json.decodeFromString(serializer, raw("GET", path, null, true))

    private suspend fun <B, T> send(method: String, path: String, body: B, bodySer: KSerializer<B>, serializer: KSerializer<T>, auth: Boolean = true): T =
        json.decodeFromString(serializer, raw(method, path, json.encodeToString(bodySer, body), auth))

    private suspend fun sendNoContent(method: String, path: String, body: JsonObject?) {
        raw(method, path, body?.toString(), true)
    }

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")

    // ---------- auth ----------

    @Serializable
    private data class OtpSend(val channel: String, val destination: String, val purpose: String = "login")

    @Serializable
    private data class OtpVerify(val channel: String, val destination: String, val purpose: String = "login", val code: String)

    @Serializable
    private data class Ok(val ok: Boolean = true)

    suspend fun sendCode(channel: String, destination: String) {
        raw("POST", "/v1/auth/otp/send", json.encodeToString(OtpSend.serializer(), OtpSend(channel, destination)), false)
    }

    /** Verifies the code. Refuses (and signs straight back out) any account that isn't an admin. */
    suspend fun verifyCode(channel: String, destination: String, code: String): Session {
        val session = send("POST", "/v1/auth/otp/verify", OtpVerify(channel, destination, code = code), OtpVerify.serializer(), Session.serializer(), auth = false)
        if (session.user.role != "admin") {
            runCatching {
                raw("POST", "/v1/auth/logout", buildJsonObject { put("refresh_token", session.refreshToken) }.toString(), false)
            }
            throw ApiException("not_admin", 403)
        }
        SessionStore.save(session)
        return session
    }

    suspend fun signOut() {
        val current = SessionStore.session
        SessionStore.clear()
        if (current != null) runCatching {
            raw("POST", "/v1/auth/logout", buildJsonObject { put("refresh_token", current.refreshToken) }.toString(), false)
        }
    }

    /** Registers this phone's FCM token so SOS, support and unmatched-trip alerts reach it when the app is closed. */
    suspend fun registerPushToken(token: String) =
        sendNoContent("POST", "/v1/push/token", buildJsonObject { put("token", token); put("kind", "admin") })

    // ---------- overview, people ----------

    suspend fun overview(days: Int = 14): AdminOverview = get("/v1/admin/overview?days=$days", AdminOverview.serializer())
    suspend fun users(): List<AdminUser> = get("/v1/admin/users", ListSerializer(AdminUser.serializer()))
    suspend fun audit(targetType: String? = null, targetId: String? = null, limit: Int = 100): List<AuditEntry> {
        val q = buildList {
            targetType?.let { add("target_type=${enc(it)}") }
            targetId?.let { add("target_id=${enc(it)}") }
            add("limit=$limit")
        }.joinToString("&")
        return get("/v1/admin/audit?$q", ListSerializer(AuditEntry.serializer()))
    }

    suspend fun deactivateUser(id: String, reason: String) =
        sendNoContent("POST", "/v1/admin/users/$id/deactivate", buildJsonObject { put("reason", reason) })

    suspend fun reactivateUser(id: String, reason: String) =
        sendNoContent("POST", "/v1/admin/users/$id/reactivate", buildJsonObject { put("reason", reason) })

    /** Changes a person's name, phone or email. Blank email clears it; null leaves a field as it is. */
    suspend fun updateUser(id: String, firstName: String?, lastName: String?, phone: String?, email: String?) =
        sendNoContent("PATCH", "/v1/admin/users/$id", buildJsonObject {
            firstName?.let { put("first_name", it) }
            lastName?.let { put("last_name", it) }
            phone?.let { put("phone_e164", it) }
            email?.let { put("email", it) }
        })

    suspend fun setRole(id: String, role: String) =
        sendNoContent("PATCH", "/v1/admin/users/$id/role", buildJsonObject { put("role", role) })

    @Serializable
    data class NewUser(
        @kotlinx.serialization.SerialName("first_name") val firstName: String,
        @kotlinx.serialization.SerialName("last_name") val lastName: String,
        val email: String? = null,
        @kotlinx.serialization.SerialName("phone_e164") val phone: String? = null,
        val role: String,
    )

    suspend fun createUser(user: NewUser): User = send("POST", "/v1/admin/users", user, NewUser.serializer(), User.serializer())

    // ---------- drivers ----------

    suspend fun drivers(): List<AdminDriver> = get("/v1/admin/drivers", ListSerializer(AdminDriver.serializer()))
    suspend fun driver(id: String): AdminDriverDetail = get("/v1/admin/drivers/$id", AdminDriverDetail.serializer())
    suspend fun setDriverStatus(id: String, status: String, note: String?) = sendNoContent(
        "PATCH", "/v1/admin/drivers/$id",
        buildJsonObject {
            put("status", status)
            put("note", note?.trim()?.ifEmpty { null }?.let { JsonPrimitive(it) } ?: kotlinx.serialization.json.JsonNull)
        },
    )

    suspend fun reviewMedia(id: String, verified: Boolean, reason: String?) = sendNoContent(
        "PATCH", "/v1/admin/media/$id",
        buildJsonObject {
            put("status", if (verified) "verified" else "rejected")
            put("rejection_reason", reason?.trim()?.ifEmpty { null }?.let { JsonPrimitive(it) } ?: kotlinx.serialization.json.JsonNull)
        },
    )

    // ---------- trips & dispatch ----------

    suspend fun rides(): List<AdminRide> = get("/v1/admin/rides", ListSerializer(AdminRide.serializer()))
    suspend fun ride(id: String): AdminRideDetail = get("/v1/admin/rides/$id", AdminRideDetail.serializer())

    @Serializable
    private data class AutocompleteReq(
        val input: String,
        @kotlinx.serialization.SerialName("session_token") val sessionToken: String,
        val near: LatLng? = null,
    )

    @Serializable
    private data class NearbyPlacesRes(val places: List<PlaceDetails> = emptyList())

    suspend fun searchPlaces(input: String, sessionToken: String, near: LatLng? = null): List<PlaceSuggestion> =
        send("POST", "/v1/geo/autocomplete", AutocompleteReq(input, sessionToken, near), AutocompleteReq.serializer(), PlaceSuggestions.serializer()).suggestions

    suspend fun placeDetails(placeId: String, sessionToken: String): PlaceDetails =
        get("/v1/geo/places/${enc(placeId)}?session_token=${enc(sessionToken)}", PlaceDetails.serializer())

    suspend fun reverseGeocode(lat: Double, lng: Double): PlaceDetails =
        get("/v1/geo/reverse?lat=$lat&lng=$lng", PlaceDetails.serializer())

    suspend fun nearbyPlaces(lat: Double, lng: Double): List<PlaceDetails> =
        get("/v1/geo/nearby?lat=$lat&lng=$lng", NearbyPlacesRes.serializer()).places

    suspend fun quote(pickup: LatLng, dropoff: LatLng): RideQuote =
        send("POST", "/v1/rides/quote", QuoteRequest(pickup, dropoff), QuoteRequest.serializer(), RideQuote.serializer())

    suspend fun dispatchDrivers(near: LatLng?, productId: String?): List<DispatchDriver> {
        val q = buildList {
            near?.let { add("lat=${it.lat}"); add("lng=${it.lng}") }
            productId?.let { add("product_id=${enc(it)}") }
        }.joinToString("&")
        return get("/v1/admin/dispatch/drivers" + if (q.isEmpty()) "" else "?$q", ListSerializer(DispatchDriver.serializer()))
    }

    suspend fun dispatch(request: DispatchRequest): DispatchResult =
        send("POST", "/v1/admin/dispatch", request, DispatchRequest.serializer(), DispatchResult.serializer())

    suspend fun cancelDispatch(rideId: String, reason: String): DispatchResult =
        json.decodeFromString(DispatchResult.serializer(), raw("POST", "/v1/admin/dispatch/$rideId/cancel", buildJsonObject { put("reason", reason) }.toString(), true))

    suspend fun reassign(rideId: String, driverId: String?, reason: String?): DispatchResult =
        json.decodeFromString(
            DispatchResult.serializer(),
            raw(
                "POST", "/v1/admin/rides/$rideId/reassign",
                buildJsonObject {
                    put("driver_id", driverId?.let { JsonPrimitive(it) } ?: kotlinx.serialization.json.JsonNull)
                    put("reason", reason?.let { JsonPrimitive(it) } ?: kotlinx.serialization.json.JsonNull)
                }.toString(),
                true,
            ),
        )

    // ---------- money ----------

    @Serializable
    data class PayoutRunResult(val attempted: Int, val succeeded: Int)

    suspend fun payments(): AdminPayments = get("/v1/admin/payments", AdminPayments.serializer())
    suspend fun runPayouts(): PayoutRunResult =
        json.decodeFromString(PayoutRunResult.serializer(), raw("POST", "/v1/admin/payments/payouts/run", null, true))
    suspend fun retryPayment(rideId: String) { raw("POST", "/v1/admin/payments/$rideId/retry", null, true) }

    /** Money back to the rider's card: [amountCents] (all that's left when null), optionally taking the driver's share back too. */
    suspend fun refund(rideId: String, amountCents: Long?, note: String, fromDriver: Boolean): RefundOutcome =
        json.decodeFromString(RefundOutcome.serializer(), raw("POST", "/v1/admin/payments/$rideId/refund", buildJsonObject {
            amountCents?.let { put("amount_cents", it) }
            put("note", note)
            put("from_driver", fromDriver)
        }.toString(), true))

    /** Lowers a finished card trip's fare; the server refunds what the rider paid above it. */
    suspend fun correctFare(rideId: String, fareCents: Long, note: String): RefundOutcome =
        json.decodeFromString(RefundOutcome.serializer(), raw("POST", "/v1/admin/rides/$rideId/fare", buildJsonObject {
            put("fare_cents", fareCents)
            put("note", note)
        }.toString(), true))

    /** What each driver owes Nova from cash trips, and the latest settlements. */
    suspend fun cash(): AdminCash = get("/v1/admin/cash", AdminCash.serializer())

    /** Records cash a driver paid Nova ([kind] "paid"), or lets it go ("waived"). */
    suspend fun settleCash(driverId: String, kind: String, amountCents: Long, currency: String, note: String): SettleOutcome =
        json.decodeFromString(SettleOutcome.serializer(), raw("POST", "/v1/admin/cash/$driverId/settle", buildJsonObject {
            put("kind", kind)
            put("amount_cents", amountCents)
            put("currency", currency)
            put("note", note)
        }.toString(), true))

    // ---------- support, lost property ----------

    suspend fun tickets(): List<AdminSupportTicket> = get("/v1/admin/support", ListSerializer(AdminSupportTicket.serializer()))
    suspend fun ticketMessages(id: String): List<AdminSupportMessage> = get("/v1/admin/support/$id", ListSerializer(AdminSupportMessage.serializer()))
    suspend fun replyTicket(id: String, body: String): AdminSupportMessage =
        json.decodeFromString(AdminSupportMessage.serializer(), raw("POST", "/v1/admin/support/$id/reply", buildJsonObject { put("body", body) }.toString(), true))
    suspend fun setTicketStatus(id: String, status: String) =
        sendNoContent("PATCH", "/v1/admin/support/$id", buildJsonObject { put("status", status) })

    suspend fun lostItems(): List<AdminLostItem> = get("/v1/admin/lost-items", ListSerializer(AdminLostItem.serializer()))
    suspend fun setLostItemStatus(id: String, status: String) =
        sendNoContent("PATCH", "/v1/admin/lost-items/$id", buildJsonObject { put("status", status) })

    // ---------- desk: calls, SOS, tell drivers ----------

    suspend fun calls(phone: String? = null, limit: Int = 100): List<DeskCall> =
        get("/v1/admin/calls?limit=$limit" + (phone?.let { "&phone=${enc(it)}" } ?: ""), ListSerializer(DeskCall.serializer()))

    suspend fun logCall(request: LogCallRequest): DeskCall =
        send("POST", "/v1/admin/calls", request, LogCallRequest.serializer(), DeskCall.serializer())

    suspend fun passengers(query: String = "", limit: Int = 60): List<Passenger> =
        get("/v1/admin/passengers?limit=$limit&q=${enc(query)}", ListSerializer(Passenger.serializer()))
    suspend fun matchPassengers(phones: List<String>): List<PassengerMatch> =
        if (phones.isEmpty()) emptyList()
        else send("POST", "/v1/admin/passengers/match", PassengerMatchRequest(phones.take(500)), PassengerMatchRequest.serializer(), ListSerializer(PassengerMatch.serializer()))
    suspend fun caller(phone: String): CallerInfo = get("/v1/admin/callers?phone=${enc(phone)}", CallerInfo.serializer())

    suspend fun sos(all: Boolean = false): List<SosIncident> =
        get("/v1/admin/sos" + if (all) "?status=all" else "", ListSerializer(SosIncident.serializer()))

    suspend fun closeSos(id: String, note: String) =
        sendNoContent("POST", "/v1/admin/sos/$id/close", buildJsonObject { put("note", note) })

    suspend fun broadcast(title: String, body: String, audience: String): Broadcast =
        json.decodeFromString(
            Broadcast.serializer(),
            raw("POST", "/v1/admin/broadcast", buildJsonObject { put("title", title); put("body", body); put("audience", audience) }.toString(), true),
        )

    suspend fun broadcasts(): List<Broadcast> = get("/v1/admin/broadcasts", ListSerializer(Broadcast.serializer()))

    // ---------- airport & taxi-rank queues ----------

    @Serializable
    data class QueueDriver(
        @kotlinx.serialization.SerialName("driver_id") val driverId: String,
        val name: String,
        val plate: String? = null,
        val vehicle: String? = null,
        val position: Int,
        @kotlinx.serialization.SerialName("joined_at") val joinedAt: String,
        @kotlinx.serialization.SerialName("wait_seconds") val waitSeconds: Long,
    )

    @Serializable
    data class QueueZone(
        val id: String,
        val name: String,
        val kind: String,
        val lat: Double,
        val lng: Double,
        @kotlinx.serialization.SerialName("radius_m") val radiusM: Int,
        val drivers: List<QueueDriver> = emptyList(),
    )

    suspend fun queues(): List<QueueZone> = get("/v1/admin/queues", ListSerializer(QueueZone.serializer()))

    suspend fun createQueue(name: String, kind: String, lat: Double, lng: Double, radiusM: Int): QueueZone =
        json.decodeFromString(
            QueueZone.serializer(),
            raw(
                "POST", "/v1/admin/queues",
                buildJsonObject {
                    put("name", name)
                    put("kind", kind)
                    put("lat", lat)
                    put("lng", lng)
                    put("radius_m", radiusM)
                }.toString(),
                true,
            ),
        )

    suspend fun deleteQueue(id: String) = sendNoContent("DELETE", "/v1/admin/queues/$id", null)
}

/** A short, human sentence for an error code, for snackbars and inline errors. */
fun Throwable.friendly(): String {
    val code = (this as? ApiException)?.code ?: return "Something went wrong. Try again."
    return when (code) {
        "network" -> "No connection to Nova. Check the internet and try again."
        "unauthorized" -> "Your session ended. Sign in again."
        "not_admin" -> "This account isn't a Nova Desk account. Ask an admin to invite you."
        "invalid_code", "code_invalid" -> "That code didn't match. Check it and try again."
        "code_expired" -> "That code has expired. Send a new one."
        "too_many_requests" -> "Too many tries. Wait a minute and try again."
        "invalid_phone" -> "That phone number doesn't look right."
        "outside_service_area" -> "Nova isn't available at this pickup yet. No active prices cover it."
        "driver_cannot_take_ride" -> "That driver can't take this ride type."
        "quote_expired", "quote_not_found" -> "The price ran out. Get a new price and send again."
        "quote_already_booked" -> "This trip was already sent."
        "ride_not_cancellable" -> "This trip can't be cancelled any more."
        "ride_not_reassignable" -> "This trip can't be moved now."
        "reason_required" -> "Add a short reason (3 letters or more)."
        "message_required" -> "Write a title and a message."
        "schedule_in_past" -> "That time has passed. Pick a later time."
        "nothing_to_refund" -> "Nothing left to refund on this trip."
        "refund_too_large" -> "That's more than is left to refund on this trip."
        "fare_can_only_go_down" -> "The new fare has to be lower than the old one."
        "cash_trip" -> "This was a cash trip, so there's no card to refund."
        "more_than_owed" -> "That's more than this driver owes for cash trips."
        "invalid_amount" -> "Enter an amount above zero."
        "trip_not_finished" -> "The trip has to be finished first."
        "note_required" -> "Add a short note saying why."
        "payments_unavailable" -> "Card payments aren't switched on for Nova yet."
        "payments_failed" -> "Stripe didn't take it. Try again in a minute."
        else -> "Nova said: ${code.replace('_', ' ')}."
    }
}
