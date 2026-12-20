package com.nova.admin.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// Shapes of the Nova API, mirrored from web/src/lib/api.ts and server/src/admin*.rs.
// Unknown fields are ignored (see Api.json), so the server can add fields without breaking the app.

@Serializable
data class User(
    val id: String,
    @SerialName("phone_e164") val phone: String? = null,
    val email: String? = null,
    @SerialName("first_name") val firstName: String = "",
    @SerialName("last_name") val lastName: String = "",
    val role: String = "rider",
    @SerialName("phone_verified_at") val phoneVerifiedAt: String? = null,
    @SerialName("email_verified_at") val emailVerifiedAt: String? = null,
    @SerialName("created_at") val createdAt: String? = null,
) {
    val name: String get() = "$firstName $lastName".trim().ifEmpty { email ?: phone ?: "Unnamed" }
}

@Serializable
data class Session(
    @SerialName("access_token") val accessToken: String,
    @SerialName("refresh_token") val refreshToken: String,
    @SerialName("expires_in") val expiresIn: Long = 900,
    val user: User,
)

@Serializable
data class AdminUser(
    val id: String,
    @SerialName("phone_e164") val phone: String? = null,
    val email: String? = null,
    @SerialName("first_name") val firstName: String = "",
    @SerialName("last_name") val lastName: String = "",
    val role: String = "rider",
    @SerialName("phone_verified_at") val phoneVerifiedAt: String? = null,
    @SerialName("email_verified_at") val emailVerifiedAt: String? = null,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("deactivated_at") val deactivatedAt: String? = null,
    @SerialName("deactivated_reason") val deactivatedReason: String? = null,
    @SerialName("rides_count") val ridesCount: Long = 0,
    @SerialName("has_driver_profile") val hasDriverProfile: Boolean = false,
) {
    val name: String get() = "$firstName $lastName".trim().ifEmpty { email ?: phone ?: "Unnamed" }
    val active: Boolean get() = deactivatedAt == null
}

@Serializable
data class AuditEntry(
    val id: String,
    @SerialName("admin_id") val adminId: String,
    @SerialName("admin_name") val adminName: String = "",
    val action: String,
    @SerialName("target_type") val targetType: String,
    @SerialName("target_id") val targetId: String,
    val summary: String = "",
    val reason: String? = null,
    @SerialName("created_at") val createdAt: String,
)

@Serializable
data class DailyRidePoint(
    val date: String,
    val day: String = "",
    val total: Long = 0,
    val completed: Long = 0,
    @SerialName("fare_cents") val fareCents: Long = 0,
)

@Serializable
data class AdminOverview(
    @SerialName("total_users") val totalUsers: Long = 0,
    @SerialName("rider_users") val riderUsers: Long = 0,
    @SerialName("driver_users") val driverUsers: Long = 0,
    @SerialName("admin_users") val adminUsers: Long = 0,
    @SerialName("total_drivers") val totalDrivers: Long = 0,
    @SerialName("pending_drivers") val pendingDrivers: Long = 0,
    @SerialName("approved_drivers") val approvedDrivers: Long = 0,
    @SerialName("suspended_drivers") val suspendedDrivers: Long = 0,
    @SerialName("total_rides") val totalRides: Long = 0,
    @SerialName("active_rides") val activeRides: Long = 0,
    @SerialName("completed_rides") val completedRides: Long = 0,
    @SerialName("cancelled_rides") val cancelledRides: Long = 0,
    @SerialName("scheduled_rides") val scheduledRides: Long = 0,
    @SerialName("gross_fare_cents") val grossFareCents: Long = 0,
    @SerialName("media_pending_review") val mediaPendingReview: Long = 0,
    @SerialName("online_drivers") val onlineDrivers: Long = 0,
    @SerialName("daily_rides") val dailyRides: List<DailyRidePoint> = emptyList(),
)

@Serializable
data class AdminRide(
    val id: String,
    @SerialName("rider_id") val riderId: String? = null,
    @SerialName("driver_id") val driverId: String? = null,
    val status: String,
    @SerialName("product_id") val productId: String = "",
    @SerialName("rider_name") val riderName: String? = null,
    @SerialName("driver_name") val driverName: String? = null,
    @SerialName("pickup_name") val pickupName: String = "",
    @SerialName("dropoff_name") val dropoffName: String = "",
    val currency: String = "",
    @SerialName("fare_cents") val fareCents: Long = 0,
    @SerialName("distance_meters") val distanceMeters: Long = 0,
    @SerialName("duration_seconds") val durationSeconds: Long = 0,
    @SerialName("payment_method") val paymentMethod: String = "",
    @SerialName("created_at") val createdAt: String = "",
    val dispatched: Boolean = false,
    @SerialName("scheduled_at") val scheduledAt: String? = null,
    @SerialName("arrived_at") val arrivedAt: String? = null,
)

@Serializable
data class AdminRideDetail(
    val id: String,
    val status: String,
    @SerialName("product_id") val productId: String = "",
    @SerialName("rider_id") val riderId: String? = null,
    @SerialName("rider_name") val riderName: String = "",
    @SerialName("rider_phone") val riderPhone: String? = null,
    @SerialName("passenger_name") val passengerName: String? = null,
    @SerialName("passenger_phone") val passengerPhone: String? = null,
    @SerialName("dispatched_by_name") val dispatchedByName: String? = null,
    @SerialName("assigned_driver_name") val assignedDriverName: String? = null,
    @SerialName("dispatch_note") val dispatchNote: String? = null,
    @SerialName("driver_id") val driverId: String? = null,
    @SerialName("driver_name") val driverName: String? = null,
    @SerialName("driver_phone") val driverPhone: String? = null,
    val vehicle: String? = null,
    @SerialName("pickup_name") val pickupName: String = "",
    @SerialName("pickup_address") val pickupAddress: String = "",
    @SerialName("pickup_lat") val pickupLat: Double = 0.0,
    @SerialName("pickup_lng") val pickupLng: Double = 0.0,
    @SerialName("dropoff_name") val dropoffName: String = "",
    @SerialName("dropoff_address") val dropoffAddress: String = "",
    @SerialName("dropoff_lat") val dropoffLat: Double = 0.0,
    @SerialName("dropoff_lng") val dropoffLng: Double = 0.0,
    val polyline: String = "",
    @SerialName("driver_lat") val driverLat: Double? = null,
    @SerialName("driver_lng") val driverLng: Double? = null,
    @SerialName("driver_heading") val driverHeading: Double? = null,
    @SerialName("driver_distance_remaining_m") val driverDistanceRemainingM: Int? = null,
    @SerialName("driver_eta_seconds") val driverEtaSeconds: Long? = null,
    val currency: String = "",
    @SerialName("fare_cents") val fareCents: Long = 0,
    @SerialName("surge_multiplier") val surgeMultiplier: Double = 1.0,
    @SerialName("distance_meters") val distanceMeters: Long = 0,
    @SerialName("duration_seconds") val durationSeconds: Long = 0,
    @SerialName("payment_method") val paymentMethod: String = "",
    @SerialName("cancel_reason") val cancelReason: String? = null,
    @SerialName("scheduled_at") val scheduledAt: String? = null,
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("accepted_at") val acceptedAt: String? = null,
    @SerialName("arrived_at") val arrivedAt: String? = null,
    @SerialName("started_at") val startedAt: String? = null,
    @SerialName("completed_at") val completedAt: String? = null,
    @SerialName("ended_at") val endedAt: String? = null,
    @SerialName("offers_sent") val offersSent: Long = 0,
    @SerialName("offers_declined") val offersDeclined: Long = 0,
    @SerialName("upfront_fare_cents") val upfrontFareCents: Long? = null,
    @SerialName("fare_basis") val fareBasis: String = "",
    @SerialName("fare_change_reason") val fareChangeReason: String? = null,
    @SerialName("wait_fee_cents") val waitFeeCents: Long = 0,
    @SerialName("cancel_fee_cents") val cancelFeeCents: Long = 0,
    @SerialName("service_fee_cents") val serviceFeeCents: Long? = null,
    @SerialName("driver_earnings_cents") val driverEarningsCents: Long? = null,
) {
    val isDispatched: Boolean get() = dispatchedByName != null
    val callerName: String get() = passengerName ?: riderName
    val callerPhone: String? get() = passengerPhone ?: riderPhone
}

@Serializable
data class AdminDriver(
    @SerialName("user_id") val userId: String,
    @SerialName("first_name") val firstName: String = "",
    @SerialName("last_name") val lastName: String = "",
    @SerialName("phone_e164") val phone: String? = null,
    val status: String = "pending",
    @SerialName("licence_number") val licenceNumber: String? = null,
    @SerialName("licence_expiry") val licenceExpiry: String? = null,
    val vehicle: String? = null,
    @SerialName("submitted_at") val submittedAt: String? = null,
    @SerialName("docs_ready") val docsReady: Long = 0,
    @SerialName("docs_required") val docsRequired: Long = 0,
    @SerialName("created_at") val createdAt: String? = null,
) {
    val name: String get() = "$firstName $lastName".trim().ifEmpty { "Unnamed driver" }
}

@Serializable
data class DriverCore(
    @SerialName("user_id") val userId: String = "",
    @SerialName("first_name") val firstName: String = "",
    @SerialName("last_name") val lastName: String = "",
    @SerialName("phone_e164") val phone: String? = null,
    val email: String? = null,
    val status: String = "pending",
    @SerialName("licence_number") val licenceNumber: String? = null,
    @SerialName("licence_expiry") val licenceExpiry: String? = null,
    @SerialName("review_note") val reviewNote: String? = null,
    @SerialName("submitted_at") val submittedAt: String? = null,
) {
    val name: String get() = "$firstName $lastName".trim().ifEmpty { "Unnamed driver" }
}

@Serializable
data class DriverVehicle(
    val make: String = "",
    val model: String = "",
    val color: String = "",
    val plate: String = "",
    val year: Int? = null,
    val seats: Int? = null,
    @SerialName("is_electric") val isElectric: Boolean = false,
    @SerialName("wheelchair_accessible") val wheelchairAccessible: Boolean = false,
)

@Serializable
data class AdminDriverDoc(
    val category: String,
    val name: String = "",
    val description: String = "",
    val required: Boolean = false,
    @SerialName("media_id") val mediaId: String? = null,
    val status: String? = null,
    @SerialName("rejection_reason") val rejectionReason: String? = null,
    @SerialName("uploaded_at") val uploadedAt: String? = null,
    @SerialName("content_type") val contentType: String? = null,
    @SerialName("view_url") val viewUrl: String? = null,
)

@Serializable
data class AdminDriverDetail(
    val driver: DriverCore = DriverCore(),
    val vehicle: DriverVehicle? = null,
    val products: List<String> = emptyList(),
    val documents: List<AdminDriverDoc> = emptyList(),
    @SerialName("completed_trips") val completedTrips: Long = 0,
    @SerialName("ready_for_approval") val readyForApproval: Boolean = false,
)

@Serializable
data class PlaceSuggestion(
    @SerialName("place_id") val placeId: String,
    @SerialName("primary_text") val primaryText: String,
    @SerialName("secondary_text") val secondaryText: String = "",
    @SerialName("distance_meters") val distanceMeters: Long? = null,
)

@Serializable
data class PlaceSuggestions(val suggestions: List<PlaceSuggestion> = emptyList())

@Serializable
data class PlaceDetails(
    @SerialName("place_id") val placeId: String = "",
    val name: String,
    val address: String = "",
    val lat: Double,
    val lng: Double,
)

@Serializable
data class LatLng(val lat: Double, val lng: Double)

@Serializable
data class FareOption(
    @SerialName("product_id") val productId: String,
    val name: String,
    val seats: Int = 4,
    val description: String = "",
    @SerialName("fare_cents") val fareCents: Long,
)

@Serializable
data class RideQuote(
    @SerialName("quote_id") val quoteId: String,
    @SerialName("expires_in") val expiresIn: Long = 300,
    val currency: String = "",
    @SerialName("distance_meters") val distanceMeters: Long = 0,
    @SerialName("duration_seconds") val durationSeconds: Long = 0,
    val polyline: String = "",
    @SerialName("surge_multiplier") val surgeMultiplier: Double = 1.0,
    val options: List<FareOption> = emptyList(),
)

@Serializable
data class QuoteRequest(val pickup: LatLng, val dropoff: LatLng, val stops: List<LatLng> = emptyList())

@Serializable
data class DispatchDriver(
    val id: String,
    val name: String = "",
    val phone: String? = null,
    val vehicle: String? = null,
    val plate: String? = null,
    @SerialName("wheelchair_accessible") val wheelchairAccessible: Boolean = false,
    val products: List<String> = emptyList(),
    @SerialName("distance_meters") val distanceMeters: Long? = null,
    val lat: Double? = null,
    val lng: Double? = null,
    val heading: Double? = null,
    @SerialName("active_ride_id") val activeRideId: String? = null,
    @SerialName("on_trip") val onTrip: Boolean = false,
    val deciding: Boolean = false,
    @SerialName("can_take") val canTake: Boolean = true,
) {
    val free: Boolean get() = canTake && !onTrip && !deciding
}

@Serializable
data class DispatchRequest(
    @SerialName("quote_id") val quoteId: String,
    @SerialName("product_id") val productId: String,
    @SerialName("pickup_name") val pickupName: String,
    @SerialName("pickup_address") val pickupAddress: String = "",
    @SerialName("dropoff_name") val dropoffName: String,
    @SerialName("dropoff_address") val dropoffAddress: String = "",
    @SerialName("passenger_name") val passengerName: String,
    @SerialName("passenger_phone") val passengerPhone: String? = null,
    @SerialName("passenger_user_id") val passengerUserId: String? = null,
    @SerialName("passenger_email") val passengerEmail: String? = null,
    @SerialName("scheduled_at") val scheduledAt: String? = null,
    val note: String? = null,
    @SerialName("driver_id") val driverId: String? = null,
    val fallback: Boolean = true,
    val wheelchair: Boolean = false,
)

@Serializable
data class DispatchResult(
    @SerialName("ride_id") val rideId: String,
    val status: String,
    @SerialName("notified_in_app") val notifiedInApp: Boolean = false,
    @SerialName("notified_email") val notifiedEmail: String? = null,
    @SerialName("track_url") val trackUrl: String? = null,
)

@Serializable
data class AdminPaymentTotals(
    val currency: String = "",
    @SerialName("charged_cents") val chargedCents: Long = 0,
    @SerialName("tips_cents") val tipsCents: Long = 0,
    @SerialName("service_fee_cents") val serviceFeeCents: Long = 0,
    @SerialName("owed_by_riders_cents") val owedByRidersCents: Long = 0,
    @SerialName("sent_to_drivers_cents") val sentToDriversCents: Long = 0,
    @SerialName("waiting_setup_cents") val waitingSetupCents: Long = 0,
    @SerialName("waiting_payment_cents") val waitingPaymentCents: Long = 0,
    val trips: Long = 0,
)

@Serializable
data class AdminTripMoney(
    @SerialName("ride_id") val rideId: String,
    @SerialName("ended_at") val endedAt: String? = null,
    val status: String = "",
    val currency: String = "",
    @SerialName("rider_name") val riderName: String = "",
    @SerialName("driver_name") val driverName: String? = null,
    @SerialName("dropoff_name") val dropoffName: String = "",
    @SerialName("fare_cents") val fareCents: Long = 0,
    @SerialName("charged_cents") val chargedCents: Long = 0,
    @SerialName("tip_cents") val tipCents: Long = 0,
    @SerialName("driver_share_cents") val driverShareCents: Long = 0,
    @SerialName("sent_cents") val sentCents: Long = 0,
    @SerialName("rider_state") val riderState: String = "none",
    @SerialName("driver_state") val driverState: String = "nothing_due",
    @SerialName("failure_code") val failureCode: String? = null,
)

@Serializable
data class AdminDriverOwed(
    @SerialName("driver_id") val driverId: String,
    val name: String = "",
    @SerialName("payouts_enabled") val payoutsEnabled: Boolean = false,
    @SerialName("setup_started") val setupStarted: Boolean = false,
    val currency: String = "",
    @SerialName("waiting_cents") val waitingCents: Long = 0,
    @SerialName("sent_cents") val sentCents: Long = 0,
)

@Serializable
data class BalanceLine(
    val currency: String = "",
    @SerialName("available_cents") val availableCents: Long = 0,
    @SerialName("pending_cents") val pendingCents: Long = 0,
)

@Serializable
data class AdminPayments(
    @SerialName("stripe_enabled") val stripeEnabled: Boolean = false,
    val totals: List<AdminPaymentTotals> = emptyList(),
    val balance: List<BalanceLine> = emptyList(),
    val trips: List<AdminTripMoney> = emptyList(),
    val drivers: List<AdminDriverOwed> = emptyList(),
)

@Serializable
data class AdminSupportTicket(
    val id: String,
    @SerialName("user_id") val userId: String = "",
    @SerialName("user_name") val userName: String = "",
    @SerialName("user_contact") val userContact: String = "",
    @SerialName("ride_id") val rideId: String? = null,
    val category: String = "",
    val subject: String = "",
    val status: String = "open",
    @SerialName("message_count") val messageCount: Long = 0,
    @SerialName("last_message") val lastMessage: String? = null,
    @SerialName("updated_at") val updatedAt: String = "",
)

@Serializable
data class AdminSupportMessage(
    val id: String,
    @SerialName("sender_role") val senderRole: String = "user",
    val body: String = "",
    @SerialName("media_id") val mediaId: String? = null,
    @SerialName("created_at") val createdAt: String = "",
)

@Serializable
data class AdminLostItem(
    val id: String,
    @SerialName("ride_id") val rideId: String = "",
    @SerialName("reporter_name") val reporterName: String = "",
    @SerialName("driver_name") val driverName: String? = null,
    @SerialName("item_kind") val itemKind: String = "",
    val description: String = "",
    val status: String = "reported",
    @SerialName("created_at") val createdAt: String = "",
)

// ---- Nova Desk endpoints (server/src/admin_desk.rs) ----

@Serializable
data class DeskCall(
    val id: String,
    @SerialName("admin_id") val adminId: String = "",
    @SerialName("admin_name") val adminName: String = "",
    @SerialName("phone_e164") val phone: String,
    @SerialName("caller_name") val callerName: String? = null,
    val direction: String = "in",
    val outcome: String = "other",
    @SerialName("ride_id") val rideId: String? = null,
    val note: String? = null,
    @SerialName("duration_seconds") val durationSeconds: Int? = null,
    @SerialName("started_at") val startedAt: String = "",
)

@Serializable
data class LogCallRequest(
    val phone: String,
    @SerialName("caller_name") val callerName: String? = null,
    val direction: String,
    val outcome: String,
    @SerialName("ride_id") val rideId: String? = null,
    val note: String? = null,
    @SerialName("duration_seconds") val durationSeconds: Int? = null,
    @SerialName("started_at") val startedAt: String? = null,
)

@Serializable
data class CallerAccount(
    @SerialName("user_id") val userId: String,
    val name: String = "",
    val role: String = "rider",
    val deactivated: Boolean = false,
)

@Serializable
data class CallerTrip(
    @SerialName("ride_id") val rideId: String,
    val status: String = "",
    @SerialName("pickup_name") val pickupName: String = "",
    @SerialName("dropoff_name") val dropoffName: String = "",
    @SerialName("fare_cents") val fareCents: Long = 0,
    val currency: String = "",
    @SerialName("created_at") val createdAt: String = "",
)

@Serializable
data class CallerInfo(
    @SerialName("phone_e164") val phone: String,
    val account: CallerAccount? = null,
    @SerialName("trips_count") val tripsCount: Long = 0,
    @SerialName("recent_trips") val recentTrips: List<CallerTrip> = emptyList(),
    @SerialName("calls_count") val callsCount: Long = 0,
    @SerialName("last_call") val lastCall: DeskCall? = null,
    @SerialName("usual_pickup") val usualPickup: String? = null,
    @SerialName("open_sos") val openSos: Boolean = false,
) {
    val known: Boolean get() = account != null || tripsCount > 0 || callsCount > 0
}

/** Someone a dispatcher can book for: a Nova rider account or a past phone-only passenger. */
@Serializable
data class Passenger(
    val kind: String = "account",
    @SerialName("user_id") val userId: String? = null,
    val name: String = "",
    @SerialName("phone_e164") val phone: String? = null,
    val email: String? = null,
    @SerialName("trips_count") val tripsCount: Long = 0,
    @SerialName("last_trip_at") val lastTripAt: String? = null,
    @SerialName("usual_pickup") val usualPickup: String? = null,
) {
    val isAccount: Boolean get() = kind == "account"
    val displayName: String get() = name.ifBlank { email ?: phone ?: "Unnamed" }
}

@Serializable
data class PassengerMatchRequest(val phones: List<String>)

@Serializable
data class PassengerMatch(
    val raw: String,
    val kind: String = "account",
    @SerialName("user_id") val userId: String? = null,
    val name: String = "",
    @SerialName("phone_e164") val phone: String? = null,
    val email: String? = null,
    @SerialName("trips_count") val tripsCount: Long = 0,
    @SerialName("last_trip_at") val lastTripAt: String? = null,
    @SerialName("usual_pickup") val usualPickup: String? = null,
) {
    fun toPassenger() = Passenger(kind, userId, name, phone, email, tripsCount, lastTripAt, usualPickup)
}

@Serializable
data class SosIncident(
    val id: String,
    @SerialName("user_id") val userId: String = "",
    @SerialName("user_name") val userName: String = "",
    @SerialName("user_phone") val userPhone: String? = null,
    val role: String = "rider",
    @SerialName("ride_id") val rideId: String? = null,
    val lat: Double? = null,
    val lng: Double? = null,
    val status: String = "open",
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("resolved_at") val resolvedAt: String? = null,
    @SerialName("resolved_by_name") val resolvedByName: String? = null,
    @SerialName("resolution_note") val resolutionNote: String? = null,
)

@Serializable
data class Broadcast(
    val id: String,
    @SerialName("admin_name") val adminName: String = "",
    val audience: String = "online",
    val title: String = "",
    val body: String = "",
    val recipients: Int = 0,
    @SerialName("created_at") val createdAt: String = "",
)

/** What each driver owes Nova from cash trips (Nova's fees on fares they kept). */
@Serializable
data class AdminCash(
    val drivers: List<CashDriver> = emptyList(),
    val recent: List<CashSettlement> = emptyList(),
)

@Serializable
data class CashDriver(
    @SerialName("driver_id") val driverId: String,
    val name: String = "",
    val phone: String? = null,
    val currency: String = "",
    val trips: Int = 0,
    @SerialName("owed_cents") val owedCents: Long = 0,
    @SerialName("settled_cents") val settledCents: Long = 0,
    @SerialName("balance_cents") val balanceCents: Long = 0,
    @SerialName("last_settled_at") val lastSettledAt: String? = null,
    @SerialName("payouts_enabled") val payoutsEnabled: Boolean = false,
)

@Serializable
data class CashSettlement(
    val id: String,
    @SerialName("driver_id") val driverId: String,
    @SerialName("driver_name") val driverName: String = "",
    /** payout, paid, waived or clawback. */
    val kind: String,
    val currency: String = "",
    @SerialName("amount_cents") val amountCents: Long = 0,
    @SerialName("ride_id") val rideId: String? = null,
    val note: String? = null,
    @SerialName("admin_name") val adminName: String? = null,
    @SerialName("created_at") val createdAt: String? = null,
)

@Serializable
data class SettleOutcome(
    val currency: String = "",
    @SerialName("balance_cents") val balanceCents: Long = 0,
)

@Serializable
data class RefundOutcome(
    val currency: String = "",
    @SerialName("refunded_cents") val refundedCents: Long = 0,
    @SerialName("pending_cents") val pendingCents: Long = 0,
    @SerialName("failed_cents") val failedCents: Long = 0,
    @SerialName("driver_cents") val driverCents: Long = 0,
)
