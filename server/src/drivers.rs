//! Driver side: becoming a driver, the car, going online, and working a ride.
//!
//! A driver signs in with the same Nova account (phone/email OTP or passkey) and applies here.
//! An admin approves the application (`DRIVER_AUTO_APPROVE=true` skips that in development).
//!
//! Presence lives in Redis, not Postgres, because it changes every few seconds:
//!   * `nova:drivers:online`  GEO set of drivers available for offers (dispatch searches it)
//!   * `nova:driver:{id}:seen` heartbeat with a short TTL; no heartbeat = not really online
//!   * `nova:driver:{id}:loc`  last position, also kept while on a trip (riders see it)
//! The app sends `POST /v1/driver/location` every few seconds while online.
//!
//! Every ride change is a single conditional UPDATE (`WHERE status = ...`), so two taps, two
//! devices or a race with the rider cancelling can never move a ride twice.

use axum::{
    extract::{Path, State},
    http::HeaderMap,
    routing::{get, post, put},
    Json, Router,
};
use chrono::{DateTime, Datelike, NaiveDate, Utc};
use serde::{Deserialize, Serialize};
use serde_json::json;
use sqlx::FromRow;
use uuid::Uuid;

use crate::{
    auth::{load_user, require_user_id, verified_phone, User},
    dispatch,
    error::{is_unique_violation, ApiError},
    fare,
    geo::rate_limit,
    rides::RideStop,
    AppState,
};

pub(crate) const ONLINE_KEY: &str = "nova:drivers:online";
/// Heartbeat lifetime: how long a driver stays in the dispatch search set after their last GPS
/// report. The app reports every ~5 s, so this survives a few missed reports.
const SEEN_TTL_SECS: u64 = 45;
/// Being online is the driver's choice (an open row in `driver_shifts`), not the heartbeat: a
/// phone that loses signal or sleeps for a while stays online and is back in dispatch with its
/// next report. Only this long without any report ends the shift (never during a trip).
pub(crate) const QUIET_OFFLINE_MINS: i32 = 10;
/// How long a last-known position is shown to a rider after the driver's app goes quiet.
const LOC_TTL_SECS: u64 = 120;
const ACTIVE: &str = "('accepted', 'arriving', 'in_progress')";
/// A GPS fix implying more than this speed since the last one is a glitch or a spoofed position
/// and is dropped (200 km/h; small jumps are allowed for GPS noise).
const MAX_SPEED_MPS: f64 = 55.0;
const SPEED_CHECK_MIN_METERS: f64 = 500.0;

pub(crate) fn seen_key(driver: Uuid) -> String {
    format!("nova:driver:{driver}:seen")
}
pub(crate) fn loc_key(driver: Uuid) -> String {
    format!("nova:driver:{driver}:loc")
}

// ---------- live driver index (H3) ----------
//
// Redis GEO can answer "who is near", but every query is a geohash range scan over all online
// drivers. Dispatch and the rider's nearby-cars map ask that question constantly, so online
// drivers are also indexed into H3 cells: a search is a `grid_disk` around the point plus one
// `SUNION` over a few hundred cell sets — O(cells) with a fixed, small cell count, independent of
// how many drivers are online in the city.

/// Res 8 cells are ~0.8 km across (edge ~531 m): the 5 km rider search is 11 rings, and a
/// dispatch ring (0.8–10 km) needs 2–19. Res 9 would need 29+ rings for the same area.
pub(crate) const INDEX_RES: h3o::Resolution = h3o::Resolution::Eight;
/// Average edge length of a res-8 cell in metres, for turning a radius into ring counts.
pub(crate) const CELL_EDGE_M: f64 = 531.0;
/// Cell sets expire: a driver who moves on leaves their old cells behind for at most this long,
/// and every query still checks the driver's real position, so stale entries cost nothing but a
/// candidate slot.
const CELL_TTL_SECS: u64 = 900;

/// The H3 cell holding a position at the index resolution.
pub(crate) fn cell_of(lat: f64, lng: f64) -> Option<h3o::CellIndex> {
    h3o::LatLng::new(lat, lng).ok().map(|p| p.to_cell(INDEX_RES))
}

/// Redis set key for a cell: the drivers last seen inside it.
pub(crate) fn cell_key(cell: impl std::fmt::Display) -> String {
    format!("nova:h3:{cell}")
}

/// The cell a driver is currently indexed in, so moving on can remove them from the old one.
pub(crate) fn driver_cell_key(driver: Uuid) -> String {
    format!("nova:driver:{driver}:h3")
}

/// Rings needed to cover `km` from a cell centre (at least 1, so a tiny radius still checks the
/// driver's own cell).
pub(crate) fn rings_for(km: f64) -> u32 {
    ((km * 1000.0 / CELL_EDGE_M).ceil() as u32).max(1)
}

/// Cell set keys covering `km` around a point, for a `SUNION` nearby query.
pub(crate) fn nearby_cell_keys(lat: f64, lng: f64, km: f64) -> Option<Vec<String>> {
    let centre = cell_of(lat, lng)?;
    let cells: Vec<h3o::CellIndex> = centre.grid_disk(rings_for(km));
    Some(cells.into_iter().map(cell_key).collect())
}

pub fn router() -> Router<AppState> {
    Router::new()
        .route("/v1/driver/me", get(me))
        .route("/v1/driver/apply", post(apply))
        .route("/v1/driver/submit", post(submit))
        .route("/v1/driver/documents", get(documents))
        .route("/v1/driver/payout", put(set_payout))
        .route("/v1/driver/trips", get(trips))
        .route("/v1/driver/earnings", get(earnings))
        .route("/v1/driver/vehicle", put(set_vehicle))
        .route("/v1/driver/products", put(set_product).get(product_rules))
        .route("/v1/driver/online", post(go_online))
        .route("/v1/driver/offline", post(go_offline))
        .route("/v1/driver/location", post(location))
        .route("/v1/driver/state", get(state))
        .route("/v1/driver/offers/{id}/accept", post(accept))
        .route("/v1/driver/offers/{id}/decline", post(decline))
        .route("/v1/driver/rides/{id}/arrived", post(arrived))
        .route("/v1/driver/rides/{id}/start", post(start))
        .route("/v1/driver/rides/{id}/complete", post(complete))
        .route("/v1/driver/rides/{id}/cancel", post(cancel))
        .route("/v1/driver/rides/{id}/route", get(ride_route))
        .route("/v1/driver/surge", get(surge_map))
        .route("/v1/driver/quests", get(quests))
        .route("/v1/driver/destination", put(set_destination).delete(clear_destination))
}

// ---------- shapes ----------

#[derive(Serialize, FromRow)]
pub struct DriverProfile {
    status: String,
    licence_number: String,
    licence_expiry: Option<NaiveDate>,
    city: Option<String>,
    country_code: Option<String>,
    has_passenger_licence: bool,
    approved_at: Option<DateTime<Utc>>,
    review_note: Option<String>,
    created_at: DateTime<Utc>,
}

#[derive(Serialize, FromRow)]
pub struct Vehicle {
    id: Uuid,
    make: String,
    model: String,
    color: String,
    plate: String,
    year: i32,
    seats: i32,
    is_electric: bool,
    wheelchair_accessible: bool,
}

#[derive(Serialize, FromRow)]
pub struct DriverProduct {
    product_id: String,
    name: String,
    enabled: bool,
}

#[derive(Serialize)]
pub struct DriverMe {
    user: User,
    /// None until the user applies to drive.
    driver: Option<DriverProfile>,
    vehicle: Option<Vehicle>,
    /// Ride types the car qualifies for, with the driver's on/off choice.
    products: Vec<DriverProduct>,
    online: bool,
    /// Required documents and the latest upload of each.
    documents: Vec<DriverDocument>,
    /// Where earnings are paid (account number masked).
    payout: Option<PayoutSummary>,
    /// Destination filter, while set.
    destination: Option<Destination>,
    destination_uses_left: i64,
}

/// One required document and the driver's latest upload of it (photo in S3, see media.rs).
#[derive(Serialize, FromRow)]
pub struct DriverDocument {
    category: String,
    name: String,
    description: String,
    required: bool,
    media_id: Option<Uuid>,
    /// None (not uploaded), uploaded (in review), verified, rejected.
    status: Option<String>,
    rejection_reason: Option<String>,
    uploaded_at: Option<DateTime<Utc>>,
}

#[derive(Serialize, FromRow)]
pub struct PayoutSummary {
    account_name: String,
    /// Last 4 digits only; the full number never goes back to the phone.
    account_last4: String,
    gst_registered: bool,
    payout_schedule: String,
}

/// Latest non-pending upload per document type (pending = presigned but never uploaded).
pub(crate) const DOCUMENTS_SQL: &str = "SELECT t.category, t.name, t.description, t.required,
            m.id AS media_id, m.status, m.rejection_reason, m.created_at AS uploaded_at
     FROM driver_document_types t
     LEFT JOIN LATERAL (
        SELECT id, status, rejection_reason, created_at FROM media_objects
        WHERE owner_user_id = $1 AND category = t.category AND status <> 'pending'
        ORDER BY created_at DESC LIMIT 1
     ) m ON true
     ORDER BY t.sort_order";

pub(crate) async fn load_documents(st: &AppState, user: Uuid) -> Result<Vec<DriverDocument>, ApiError> {
    Ok(sqlx::query_as::<_, DriverDocument>(DOCUMENTS_SQL).bind(user).fetch_all(&st.pool).await?)
}

async fn payout_summary(st: &AppState, user: Uuid) -> Result<Option<PayoutSummary>, ApiError> {
    Ok(sqlx::query_as::<_, PayoutSummary>(
        "SELECT account_name, right(regexp_replace(account_number, '[^0-9A-Za-z]', '', 'g'), 4) AS account_last4,
                gst_registered, payout_schedule
         FROM driver_payout_accounts WHERE user_id = $1",
    )
    .bind(user)
    .fetch_optional(&st.pool)
    .await?)
}

#[derive(Serialize)]
pub struct Place {
    name: String,
    address: String,
    lat: f64,
    lng: f64,
}

/// A ride offer as the driver sees it while deciding.
#[derive(Serialize)]
pub struct Offer {
    offer_id: Uuid,
    ride_id: Uuid,
    /// Time left to answer, measured on the server so phone clock drift doesn't matter.
    expires_in_ms: i64,
    product_name: String,
    currency: String,
    fare_cents: i64,
    /// What the driver will earn (fare minus booking and service fees), shown upfront as Uber does.
    earnings_cents: i64,
    /// Straight-line distance from the driver to the pickup when offered.
    pickup_distance_meters: i32,
    /// Road time to the pickup (Google, with traffic) when offered; null if the lookup failed.
    pickup_eta_seconds: Option<i32>,
    distance_meters: i64,
    duration_seconds: i64,
    polyline: String,
    pickup: Place,
    dropoff: Place,
    stop_count: i64,
    payment_method: String,
    rider_name: String,
    /// Seconds the driver had to answer in all, for the countdown ring.
    offer_seconds: i64,
    /// A job Nova's office booked for someone who phoned in, not an app booking.
    dispatched_by_admin: bool,
    /// The office's note for the driver (gate code, ring on arrival, ...).
    dispatch_note: Option<String>,
    needs_wheelchair: bool,
    quiet_ride: bool,
}

#[derive(FromRow)]
struct OfferRow {
    offer_id: Uuid,
    ride_id: Uuid,
    expires_in_ms: i64,
    product_name: String,
    currency: String,
    fare_cents: i64,
    earnings_cents: Option<i64>,
    pickup_distance_meters: i32,
    pickup_eta_seconds: Option<i32>,
    distance_meters: i64,
    duration_seconds: i64,
    polyline: String,
    pickup_name: String,
    pickup_address: String,
    pickup_lat: f64,
    pickup_lng: f64,
    dropoff_name: String,
    dropoff_address: String,
    dropoff_lat: f64,
    dropoff_lng: f64,
    stop_count: i64,
    payment_method: String,
    rider_name: String,
    offer_seconds: i64,
    dispatched_by_admin: bool,
    dispatch_note: Option<String>,
    needs_wheelchair: bool,
    quiet_ride: bool,
}

impl From<OfferRow> for Offer {
    fn from(r: OfferRow) -> Self {
        Offer {
            offer_id: r.offer_id,
            ride_id: r.ride_id,
            expires_in_ms: r.expires_in_ms.max(0),
            product_name: r.product_name,
            currency: r.currency,
            fare_cents: r.fare_cents,
            earnings_cents: r.earnings_cents.unwrap_or(r.fare_cents),
            pickup_distance_meters: r.pickup_distance_meters,
            pickup_eta_seconds: r.pickup_eta_seconds,
            distance_meters: r.distance_meters,
            duration_seconds: r.duration_seconds,
            polyline: r.polyline,
            pickup: Place { name: r.pickup_name, address: r.pickup_address, lat: r.pickup_lat, lng: r.pickup_lng },
            dropoff: Place { name: r.dropoff_name, address: r.dropoff_address, lat: r.dropoff_lat, lng: r.dropoff_lng },
            stop_count: r.stop_count,
            payment_method: r.payment_method,
            rider_name: r.rider_name,
            offer_seconds: r.offer_seconds.max(1),
            dispatched_by_admin: r.dispatched_by_admin,
            dispatch_note: r.dispatch_note,
            needs_wheelchair: r.needs_wheelchair,
            quiet_ride: r.quiet_ride,
        }
    }
}

/// The ride a driver is working (or just finished).
#[derive(Serialize)]
pub struct DriverRide {
    id: Uuid,
    status: String,
    product_name: String,
    currency: String,
    fare_cents: i64,
    distance_meters: i64,
    duration_seconds: i64,
    polyline: String,
    pickup: Place,
    dropoff: Place,
    stops: Vec<RideStop>,
    payment_method: String,
    /// Who to pick up: the passenger when booked for someone else, else the rider.
    rider_name: String,
    /// Contact number, only while the ride is active.
    rider_phone: Option<String>,
    /// Set when someone booked this ride for the person riding.
    booked_by: Option<String>,
    accepted_at: Option<DateTime<Utc>>,
    arrived_at: Option<DateTime<Utc>>,
    started_at: Option<DateTime<Utc>>,
    completed_at: Option<DateTime<Utc>>,
    /// Seconds at the pickup before the driver may cancel as a no-show (from the ride's card).
    no_show_wait_secs: i32,
    /// Seconds of free waiting before wait-time charges start.
    wait_grace_secs: i32,
    /// What the driver earned, once the trip is settled.
    driver_earnings_cents: Option<i64>,
    /// "upfront", or "actual" when the trip changed and was repriced.
    fare_basis: String,
    /// A job Nova's office booked for someone who phoned in.
    dispatched_by_admin: bool,
    dispatch_note: Option<String>,
    /// False when the passenger has no trip PIN to read out (phone bookings): start without one.
    pin_required: bool,
    /// False for a phone booking whose caller has no Nova account: in-app chat would reach no
    /// one but the office, so the driver phones them instead.
    chat_available: bool,
    needs_wheelchair: bool,
    quiet_ride: bool,
}

#[derive(FromRow)]
struct DriverRideRow {
    id: Uuid,
    status: String,
    product_name: String,
    currency: String,
    fare_cents: i64,
    distance_meters: i64,
    duration_seconds: i64,
    polyline: String,
    pickup_name: String,
    pickup_address: String,
    pickup_lat: f64,
    pickup_lng: f64,
    dropoff_name: String,
    dropoff_address: String,
    dropoff_lat: f64,
    dropoff_lng: f64,
    payment_method: String,
    rider_name: String,
    rider_phone: Option<String>,
    booked_by: Option<String>,
    accepted_at: Option<DateTime<Utc>>,
    arrived_at: Option<DateTime<Utc>>,
    started_at: Option<DateTime<Utc>>,
    completed_at: Option<DateTime<Utc>>,
    no_show_wait_secs: Option<i32>,
    wait_grace_secs: Option<i32>,
    driver_earnings_cents: Option<i64>,
    fare_basis: String,
    dispatched_by_admin: bool,
    dispatch_note: Option<String>,
    pin_required: bool,
    chat_available: bool,
    needs_wheelchair: bool,
    quiet_ride: bool,
}

#[derive(Serialize)]
pub struct DriverState {
    online: bool,
    /// The offer waiting for an answer, if any.
    offer: Option<Offer>,
    /// The ride being worked, if any.
    ride: Option<DriverRide>,
}

#[derive(Deserialize, Clone, Copy)]
pub struct LatLng {
    pub(crate) lat: f64,
    pub(crate) lng: f64,
    /// Direction of travel in degrees from north, when the phone knows it.
    #[serde(default)]
    pub(crate) heading: Option<f64>,
    /// Speed in m/s, when the phone knows it.
    #[serde(default)]
    pub(crate) speed: Option<f64>,
}

impl LatLng {
    fn check(&self) -> Result<(), ApiError> {
        let ok = self.lat.is_finite() && self.lng.is_finite() && self.lat.abs() <= 85.0 && self.lng.abs() <= 180.0;
        if ok { Ok(()) } else { Err(ApiError::BadRequest("invalid_location")) }
    }
}

// ---------- reads ----------

async fn driver_profile(st: &AppState, user: Uuid) -> Result<Option<DriverProfile>, ApiError> {
    Ok(sqlx::query_as::<_, DriverProfile>(
        "SELECT status, licence_number, licence_expiry, city, country_code, has_passenger_licence, approved_at, review_note, created_at FROM drivers WHERE user_id = $1",
    )
    .bind(user)
    .fetch_optional(&st.pool)
    .await?)
}

async fn active_vehicle(st: &AppState, user: Uuid) -> Result<Option<Vehicle>, ApiError> {
    Ok(sqlx::query_as::<_, Vehicle>(
        "SELECT id, make, model, color, plate, year, seats, is_electric, wheelchair_accessible
         FROM vehicles WHERE driver_id = $1 AND active",
    )
    .bind(user)
    .fetch_optional(&st.pool)
    .await?)
}

async fn products(st: &AppState, user: Uuid) -> Result<Vec<DriverProduct>, ApiError> {
    Ok(sqlx::query_as::<_, DriverProduct>(
        "SELECT dp.product_id, p.name, dp.enabled FROM driver_products dp
         JOIN ride_products p ON p.id = dp.product_id
         WHERE dp.driver_id = $1 ORDER BY p.sort_order",
    )
    .bind(user)
    .fetch_all(&st.pool)
    .await?)
}

async fn is_online(st: &AppState, user: Uuid) -> Result<bool, ApiError> {
    let mut redis = st.redis.clone();
    // Reporting right now: online for sure (the common case, no database read).
    if redis::cmd("EXISTS").arg(seen_key(user)).query_async::<bool>(&mut redis).await? {
        return Ok(true);
    }
    // Quiet for a moment (no signal, phone asleep): still online while the shift is open and the
    // last report is recent, or a trip is under way.
    Ok(sqlx::query_scalar(&format!(
        "SELECT EXISTS (SELECT 1 FROM driver_shifts s WHERE s.driver_id = $1 AND s.ended_at IS NULL
           AND (s.last_seen_at > now() - make_interval(mins => $2)
                OR EXISTS (SELECT 1 FROM rides r WHERE r.driver_id = $1 AND r.status IN {ACTIVE})))"
    ))
    .bind(user)
    .bind(QUIET_OFFLINE_MINS)
    .fetch_one(&st.pool)
    .await?)
}

/// Ends shifts whose app has been silent for `QUIET_OFFLINE_MINS` (phone off, app killed) and
/// tells the driver, so nobody believes they're online while getting no trips. Runs every minute.
pub(crate) fn spawn_quiet_offline_job(st: AppState) {
    tokio::spawn(async move {
        let mut tick = tokio::time::interval(std::time::Duration::from_secs(60));
        loop {
            tick.tick().await;
            let ended: Result<Vec<Uuid>, _> = sqlx::query_scalar(&format!(
                "UPDATE driver_shifts s SET ended_at = s.last_seen_at
                 WHERE s.ended_at IS NULL AND s.last_seen_at < now() - make_interval(mins => $1)
                   AND NOT EXISTS (SELECT 1 FROM rides r WHERE r.driver_id = s.driver_id AND r.status IN {ACTIVE})
                 RETURNING s.driver_id"
            ))
            .bind(QUIET_OFFLINE_MINS)
            .fetch_all(&st.pool)
            .await;
            let ended = match ended {
                Ok(ids) => ids,
                Err(err) => {
                    tracing::warn!(error = ?err, "quiet-offline sweep failed");
                    continue;
                }
            };
            for driver in ended {
                drop_presence(&st, driver).await;
                tracing::info!(%driver, "driver offline: app quiet");
                crate::account::notify(&st, driver, "driver", "account", "driver_auto_offline", "You're offline",
                    &format!("We didn't hear from your phone for {QUIET_OFFLINE_MINS} minutes, so we took you offline. Go online again when you're ready."), None).await;
                st.hub.send(driver, json!({ "type": "driver_status", "status": "offline" }));
            }
        }
    });
}

/// Takes a driver out of the dispatch search set at once.
pub(crate) async fn drop_presence(st: &AppState, driver: Uuid) {
    let mut redis = st.redis.clone();
    // Also drop their H3 cell entry, so a parked car doesn't linger on riders' maps.
    let indexed: Option<String> = redis::cmd("GET").arg(driver_cell_key(driver)).query_async(&mut redis).await.ok().flatten();
    let cell = match indexed {
        Some(cell) => Some(cell),
        None => last_location(st, driver).await.and_then(|(lat, lng)| cell_of(lat, lng)).map(|c| c.to_string()),
    };
    let mut pipe = redis::pipe();
    pipe.cmd("ZREM").arg(ONLINE_KEY).arg(driver.to_string()).ignore()
        .cmd("DEL").arg(seen_key(driver)).ignore()
        .cmd("DEL").arg(driver_cell_key(driver)).ignore();
    if let Some(cell) = cell {
        pipe.cmd("SREM").arg(cell_key(cell)).arg(driver.to_string()).ignore();
    }
    let _: Result<(), _> = pipe.query_async(&mut redis).await;
    crate::queues::leave_all(st, driver).await;
}

/// Ends a driver's open shift (offline, suspended, signed out of the driver role).
pub(crate) async fn end_shift(st: &AppState, driver: Uuid) {
    drop_presence(st, driver).await;
    shift_ended(st, driver).await;
}

/// One account, one role: only accounts with `users.role = 'driver'` use the driver API. A rider
/// or admin account signing in to the driver app is refused, so it can't also become a driver.
async fn require_driver(st: &AppState, headers: &HeaderMap) -> Result<Uuid, ApiError> {
    let user = require_user_id(st, headers)?;
    let role: Option<String> = sqlx::query_scalar("SELECT role FROM users WHERE id = $1")
        .bind(user)
        .fetch_optional(&st.pool)
        .await?;
    match role.as_deref() {
        Some("driver") => Ok(user),
        Some(_) => Err(ApiError::Forbidden("not_driver_account")),
        None => Err(ApiError::Unauthorized),
    }
}

async fn me(State(st): State<AppState>, headers: HeaderMap) -> Result<Json<DriverMe>, ApiError> {
    let user = require_driver(&st, &headers).await?;
    Ok(Json(load_me(&st, user).await?))
}

async fn load_me(st: &AppState, user: Uuid) -> Result<DriverMe, ApiError> {
    Ok(DriverMe {
        user: load_user(st, user).await?,
        driver: driver_profile(st, user).await?,
        vehicle: active_vehicle(st, user).await?,
        products: products(st, user).await?,
        online: is_online(st, user).await?,
        documents: load_documents(st, user).await?,
        payout: payout_summary(st, user).await?,
        destination: destination(st, user).await?,
        destination_uses_left: destination_uses_left(st, user).await?,
    })
}

async fn open_offer(st: &AppState, driver: Uuid) -> Result<Option<Offer>, ApiError> {
    let row = sqlx::query_as::<_, OfferRow>(
        "SELECT o.id AS offer_id, o.ride_id,
                (extract(epoch FROM o.expires_at - now()) * 1000)::bigint AS expires_in_ms,
                p.name AS product_name, r.currency, r.fare_cents, o.distance_meters AS pickup_distance_meters, o.pickup_eta_seconds,
                (SELECT round(greatest(r.fare_cents - c.booking_fee_cents, 0) * (10000 - c.service_fee_bps) / 10000.0)::bigint
                 FROM ride_rate_cards c WHERE c.ride_id = r.id) AS earnings_cents,
                r.distance_meters, r.duration_seconds, r.polyline,
                r.pickup_name, r.pickup_address, r.pickup_lat, r.pickup_lng,
                r.dropoff_name, r.dropoff_address, r.dropoff_lat, r.dropoff_lng,
                (SELECT count(*) FROM ride_stops s WHERE s.ride_id = r.id) AS stop_count,
                r.payment_method, COALESCE(r.passenger_name, u.first_name) AS rider_name,
                greatest(round(extract(epoch FROM o.expires_at - o.offered_at)), 1)::bigint AS offer_seconds,
                r.dispatched_by IS NOT NULL AS dispatched_by_admin, r.dispatch_note,
                r.needs_wheelchair, r.quiet_ride
         FROM ride_offers o
         JOIN rides r ON r.id = o.ride_id
         JOIN ride_products p ON p.id = r.product_id
         JOIN users u ON u.id = r.rider_id
         WHERE o.driver_id = $1 AND o.response IS NULL AND o.expires_at > now() AND r.status = 'requested'
         ORDER BY o.offered_at DESC LIMIT 1",
    )
    .bind(driver)
    .fetch_optional(&st.pool)
    .await?;
    Ok(row.map(Offer::from))
}

/// One offer as pushed over the live socket (same shape as in `GET /v1/driver/state`).
pub(crate) async fn offer_event(st: &AppState, driver: Uuid) -> Option<serde_json::Value> {
    match open_offer(st, driver).await {
        Ok(Some(offer)) => Some(json!({ "type": "offer", "offer": offer })),
        _ => None,
    }
}

/// The driver's active ride, or a specific ride of theirs when `id` is given (any status).
async fn driver_ride(st: &AppState, driver: Uuid, id: Option<Uuid>) -> Result<Option<DriverRide>, ApiError> {
    let row = sqlx::query_as::<_, DriverRideRow>(&format!(
        "SELECT r.id, r.status, p.name AS product_name, r.currency, r.fare_cents, r.distance_meters,
                r.duration_seconds, r.polyline,
                r.pickup_name, r.pickup_address, r.pickup_lat, r.pickup_lng,
                r.dropoff_name, r.dropoff_address, r.dropoff_lat, r.dropoff_lng, r.payment_method,
                COALESCE(r.passenger_name, u.first_name) AS rider_name,
                CASE WHEN r.status IN {ACTIVE} THEN
                    CASE WHEN r.passenger_phone IS NOT NULL THEN r.passenger_phone
                         WHEN u.phone_verified_at IS NOT NULL THEN u.phone_e164 END
                END AS rider_phone,
                CASE WHEN r.dispatched_by IS NOT NULL THEN 'Nova dispatch'
                     WHEN r.passenger_name IS NOT NULL THEN u.first_name END AS booked_by,
                r.accepted_at, r.arrived_at, r.started_at, r.completed_at,
                c.no_show_wait_secs, c.wait_grace_secs,
                r.driver_earnings_cents, r.fare_basis,
                r.dispatched_by IS NOT NULL AS dispatched_by_admin, r.dispatch_note,
                r.trip_pin IS NOT NULL AS pin_required,
                (r.dispatched_by IS NULL OR r.passenger_user_id IS NOT NULL) AS chat_available,
                r.needs_wheelchair, r.quiet_ride
         FROM rides r
         JOIN ride_products p ON p.id = r.product_id
         JOIN users u ON u.id = r.rider_id
         LEFT JOIN ride_rate_cards c ON c.ride_id = r.id
         WHERE r.driver_id = $1 AND (($2::uuid IS NULL AND r.status IN {ACTIVE}) OR r.id = $2)
         LIMIT 1"
    ))
    .bind(driver)
    .bind(id)
    .fetch_optional(&st.pool)
    .await?;
    let Some(r) = row else { return Ok(None) };
    let stops = sqlx::query_as::<_, (String, f64, f64)>(
        "SELECT name, lat, lng FROM ride_stops WHERE ride_id = $1 ORDER BY stop_order",
    )
    .bind(r.id)
    .fetch_all(&st.pool)
    .await?
    .into_iter()
    .map(|(name, lat, lng)| RideStop { name, lat, lng })
    .collect();
    Ok(Some(DriverRide {
        id: r.id,
        status: r.status,
        product_name: r.product_name,
        currency: r.currency,
        fare_cents: r.fare_cents,
        distance_meters: r.distance_meters,
        duration_seconds: r.duration_seconds,
        polyline: r.polyline,
        pickup: Place { name: r.pickup_name, address: r.pickup_address, lat: r.pickup_lat, lng: r.pickup_lng },
        dropoff: Place { name: r.dropoff_name, address: r.dropoff_address, lat: r.dropoff_lat, lng: r.dropoff_lng },
        stops,
        payment_method: r.payment_method,
        rider_name: r.rider_name,
        rider_phone: r.rider_phone,
        booked_by: r.booked_by,
        accepted_at: r.accepted_at,
        arrived_at: r.arrived_at,
        started_at: r.started_at,
        completed_at: r.completed_at,
        no_show_wait_secs: r.no_show_wait_secs.unwrap_or(300),
        wait_grace_secs: r.wait_grace_secs.unwrap_or(120),
        driver_earnings_cents: r.driver_earnings_cents,
        fare_basis: r.fare_basis,
        dispatched_by_admin: r.dispatched_by_admin,
        dispatch_note: r.dispatch_note,
        pin_required: r.pin_required,
        chat_available: r.chat_available,
        needs_wheelchair: r.needs_wheelchair,
        quiet_ride: r.quiet_ride,
    }))
}

/// What the driver app shows: online or not, an offer to answer, the ride in progress.
/// The app reads this on start, on every socket (re)connect, and as a slow fallback poll.
async fn state(State(st): State<AppState>, headers: HeaderMap) -> Result<Json<DriverState>, ApiError> {
    let driver = require_driver(&st, &headers).await?;
    Ok(Json(load_state(&st, driver).await?))
}

async fn load_state(st: &AppState, driver: Uuid) -> Result<DriverState, ApiError> {
    Ok(DriverState {
        online: is_online(st, driver).await?,
        offer: open_offer(st, driver).await?,
        ride: driver_ride(st, driver, None).await?,
    })
}

/// Last reported position of a driver, for the rider's map.
pub(crate) async fn last_location(st: &AppState, driver: Uuid) -> Option<(f64, f64)> {
    let mut redis = st.redis.clone();
    let raw: Option<String> = redis::cmd("GET").arg(loc_key(driver)).query_async(&mut redis).await.ok()?;
    let raw = raw?;
    let mut parts = raw.split(',');
    let lat = parts.next()?.parse().ok()?;
    let lng = parts.next()?.parse().ok()?;
    Some((lat, lng))
}

/// Last fix with its time in unix milliseconds (older values have no time).
pub(crate) async fn last_fix(st: &AppState, driver: Uuid) -> Option<(f64, f64, Option<i64>)> {
    let mut redis = st.redis.clone();
    let raw: Option<String> = redis::cmd("GET").arg(loc_key(driver)).query_async(&mut redis).await.ok()?;
    let raw = raw?;
    let mut parts = raw.split(',');
    let lat = parts.next()?.parse().ok()?;
    let lng = parts.next()?.parse().ok()?;
    Some((lat, lng, parts.next().and_then(|t| t.parse().ok())))
}

/// The heading stored with a position ("lat,lng,ms,heading"), if the phone sent one.
pub(crate) fn heading_of(raw: &str) -> Option<f64> {
    raw.split(',').nth(3).and_then(|h| h.parse().ok())
}

/// The coordinates in a stored position ("lat,lng,ms[,heading]").
pub(crate) fn lat_lng_of(raw: &str) -> Option<(f64, f64)> {
    let mut parts = raw.split(',');
    let lat = parts.next()?.parse().ok()?;
    let lng = parts.next()?.parse().ok()?;
    Some((lat, lng))
}

/// Great-circle distance in metres (for the speed check and nearby searches; trip distances use
/// PostGIS).
pub(crate) fn haversine_m(a: (f64, f64), b: (f64, f64)) -> f64 {
    let (la1, lo1, la2, lo2) = (a.0.to_radians(), a.1.to_radians(), b.0.to_radians(), b.1.to_radians());
    let h = ((la2 - la1) / 2.0).sin().powi(2) + la1.cos() * la2.cos() * ((lo2 - lo1) / 2.0).sin().powi(2);
    2.0 * 6_371_000.0 * h.sqrt().asin()
}

/// Free drivers among `ids`: app still reporting and not on a ride. Supply for surge.
pub(crate) async fn count_free(st: &AppState, ids: &[String]) -> Result<i64, ApiError> {
    if ids.is_empty() {
        return Ok(0);
    }
    let mut redis = st.redis.clone();
    let mut check = redis::pipe();
    for id in ids {
        check.cmd("EXISTS").arg(format!("nova:driver:{id}:seen"));
    }
    let alive: Vec<bool> = check.query_async(&mut redis).await?;
    let alive: Vec<Uuid> = ids.iter().zip(alive).filter(|(_, ok)| *ok).filter_map(|(id, _)| Uuid::parse_str(id).ok()).collect();
    if alive.is_empty() {
        return Ok(0);
    }
    Ok(sqlx::query_scalar(&format!(
        "SELECT count(*) FROM unnest($1::uuid[]) AS d(id)
         WHERE NOT EXISTS (SELECT 1 FROM rides r WHERE r.driver_id = d.id AND r.status IN {ACTIVE})"
    ))
    .bind(&alive)
    .fetch_one(&st.pool)
    .await?)
}

/// The driver's current position, or `location_required` when the app hasn't reported one in
/// the last two minutes. Arrived, no-show and drop-off are checked against it.
/// Where the driver is now, for checks that money depends on (arrived, no-show, drop-off). The
/// fix must be recent: an old one could be from anywhere, so the app is asked for a fresh one.
async fn current_position(st: &AppState, driver: Uuid) -> Result<(f64, f64), ApiError> {
    const MAX_AGE_MS: i64 = 60_000;
    match last_fix(st, driver).await {
        Some((lat, lng, Some(at_ms))) if Utc::now().timestamp_millis() - at_ms <= MAX_AGE_MS => Ok((lat, lng)),
        _ => Err(ApiError::Conflict("location_required")),
    }
}

// ---------- applying and the car ----------

#[derive(Deserialize)]
pub struct ApplyReq {
    licence_number: String,
    licence_expiry: Option<NaiveDate>,
    city: Option<String>,
    country_code: Option<String>,
    has_passenger_licence: Option<bool>,
}

/// Starts (or updates, while still pending) a driver application.
async fn apply(State(st): State<AppState>, headers: HeaderMap, Json(req): Json<ApplyReq>) -> Result<Json<DriverMe>, ApiError> {
    let user = require_driver(&st, &headers).await?;
    rate_limit(&st, "driver_apply", user, 10, 3600).await?;
    // Riders and support need to reach a driver: a verified phone is required.
    if verified_phone(&st, user).await.is_none() {
        return Err(ApiError::BadRequest("phone_required"));
    }
    let licence: String = req.licence_number.trim().to_uppercase();
    if !(4..=20).contains(&licence.len()) || !licence.chars().all(|c| c.is_ascii_alphanumeric() || c == '-') {
        return Err(ApiError::BadRequest("invalid_licence"));
    }
    if req.licence_expiry.is_some_and(|d| d < Utc::now().date_naive()) {
        return Err(ApiError::BadRequest("licence_expired"));
    }
    let city = req.city.as_deref().map(str::trim).filter(|s| !s.is_empty()).map(|s| s.chars().take(100).collect::<String>());
    let country_code = req
        .country_code
        .as_deref()
        .map(str::trim)
        .filter(|c| c.len() == 2 && c.chars().all(|ch| ch.is_ascii_alphabetic()))
        .map(|c| c.to_ascii_uppercase());
    let has_passenger_licence = req.has_passenger_licence.unwrap_or(false);
    sqlx::query(
        "INSERT INTO drivers (user_id, licence_number, licence_expiry, city, country_code, has_passenger_licence, status)
         VALUES ($1, $2, $3, $4, $5, $6, 'pending')
         ON CONFLICT (user_id) DO UPDATE SET
            licence_number = EXCLUDED.licence_number,
            licence_expiry = EXCLUDED.licence_expiry,
            city = COALESCE(EXCLUDED.city, drivers.city),
            country_code = COALESCE(EXCLUDED.country_code, drivers.country_code),
            has_passenger_licence = EXCLUDED.has_passenger_licence,
            updated_at = now()
         WHERE drivers.status = 'pending'",
    )
    .bind(user)
    .bind(&licence)
    .bind(req.licence_expiry)
    .bind(city)
    .bind(country_code)
    .bind(has_passenger_licence)
    .execute(&st.pool)
    .await?;
    tracing::info!(%user, "driver application saved");
    Ok(Json(load_me(&st, user).await?))
}

/// Sends the application for review once everything is in: car, every required document
/// uploaded, payout details. `DRIVER_AUTO_APPROVE=true` (development) approves on the spot.
async fn submit(State(st): State<AppState>, headers: HeaderMap) -> Result<Json<DriverMe>, ApiError> {
    let user = require_driver(&st, &headers).await?;
    rate_limit(&st, "driver_submit", user, 20, 3600).await?;
    let me = load_me(&st, user).await?;
    let Some(driver) = &me.driver else { return Err(ApiError::Conflict("not_a_driver")) };
    if me.vehicle.is_none() {
        return Err(ApiError::Conflict("vehicle_required"));
    }
    let missing = me.documents.iter().any(|d| d.required && !matches!(d.status.as_deref(), Some("uploaded" | "verified")));
    if missing {
        return Err(ApiError::Conflict("documents_missing"));
    }
    if me.payout.is_none() {
        return Err(ApiError::Conflict("payout_required"));
    }
    if driver.status == "pending" {
        let auto = st.cfg.driver_auto_approve;
        sqlx::query(
            "UPDATE drivers SET submitted_at = now(), updated_at = now(),
                    status = CASE WHEN $2 THEN 'approved' ELSE status END,
                    approved_at = CASE WHEN $2 THEN now() ELSE approved_at END
             WHERE user_id = $1 AND status = 'pending'",
        )
        .bind(user)
        .bind(auto)
        .execute(&st.pool)
        .await?;
        if auto {
            sqlx::query(
                "UPDATE media_objects SET status = 'verified', reviewed_at = now(), updated_at = now()
                 WHERE owner_user_id = $1 AND status = 'uploaded'
                   AND category IN (SELECT category FROM driver_document_types)",
            )
            .bind(user)
            .execute(&st.pool)
            .await?;
        }
        tracing::info!(%user, auto_approved = auto, "driver application submitted");

        let first_name = me.user.first_name.trim();
        let greeting_name = if first_name.is_empty() { "Driver" } else { first_name };
        let full_name = format!("{} {}", me.user.first_name.trim(), me.user.last_name.trim())
            .trim()
            .to_string();
        let full_name = if full_name.is_empty() { "New driver".to_string() } else { full_name };
        let vehicle_summary = me.vehicle.as_ref().map(|v| {
            format!("{} {} {} {} · {}", v.year, v.color, v.make, v.model, v.plate)
        });
        let doc_count = me
            .documents
            .iter()
            .filter(|d| matches!(d.status.as_deref(), Some("uploaded" | "verified")))
            .count();

        if auto {
            crate::account::notify(
                &st,
                user,
                "driver",
                "account",
                "driver_approved",
                &format!("Welcome to Nova, {greeting_name}!"),
                "You're officially approved to drive. Open Nova Driver and go online whenever you're ready.",
                None,
            )
            .await;
            crate::email::spawn_driver_approved_welcome(
                &st,
                me.user.email.clone(),
                greeting_name,
                vehicle_summary.as_deref(),
            );
        } else {
            let admin_body = match (&vehicle_summary, driver.city.as_deref().filter(|c| !c.trim().is_empty())) {
                (Some(v), Some(city)) => format!("{v} · {city} — ready for review."),
                (Some(v), None) => format!("{v} — ready for review."),
                (None, Some(city)) => format!("{city} — ready for review."),
                (None, None) => "All required documents uploaded and ready for review.".to_string(),
            };
            crate::push::notify_admins(
                &st,
                crate::push::DESK,
                format!("New driver application: {full_name}"),
                admin_body,
                vec![
                    ("event".into(), "driver_submitted".into()),
                    ("driver_id".into(), user.to_string()),
                ],
            );
            crate::account::notify(
                &st,
                user,
                "driver",
                "account",
                "driver_submitted",
                &format!("Application received, {greeting_name}"),
                "Thanks for applying to drive with Nova. Our team is reviewing your documents and will notify you as soon as you're approved.",
                None,
            )
            .await;
            crate::email::spawn_driver_application_received(
                &st,
                me.user.email.clone(),
                greeting_name,
                vehicle_summary.as_deref(),
                doc_count,
            );
        }
    }
    Ok(Json(load_me(&st, user).await?))
}

async fn documents(State(st): State<AppState>, headers: HeaderMap) -> Result<Json<Vec<DriverDocument>>, ApiError> {
    let user = require_driver(&st, &headers).await?;
    Ok(Json(load_documents(&st, user).await?))
}

#[derive(Deserialize)]
pub struct PayoutReq {
    account_name: String,
    account_number: String,
    #[serde(default)]
    tax_number: String,
    #[serde(default)]
    gst_registered: bool,
    payout_schedule: String,
}

/// Saves where earnings are paid. Bank formats differ by country, so this checks shape only
/// (letters, digits, spaces and dashes; 6-34 characters covers local numbers and IBANs).
async fn set_payout(State(st): State<AppState>, headers: HeaderMap, Json(req): Json<PayoutReq>) -> Result<Json<DriverMe>, ApiError> {
    let user = require_driver(&st, &headers).await?;
    rate_limit(&st, "driver_payout", user, 20, 3600).await?;
    let name: String = req.account_name.split_whitespace().collect::<Vec<_>>().join(" ");
    if name.is_empty() || name.chars().count() > 80 {
        return Err(ApiError::BadRequest("invalid_account_name"));
    }
    let number = req.account_number.trim().to_uppercase();
    let compact: String = number.chars().filter(|c| c.is_ascii_alphanumeric()).collect();
    if !(6..=34).contains(&compact.len()) || !number.chars().all(|c| c.is_ascii_alphanumeric() || c == ' ' || c == '-') {
        return Err(ApiError::BadRequest("invalid_account_number"));
    }
    let tax = req.tax_number.trim().to_string();
    if tax.len() > 20 || !tax.chars().all(|c| c.is_ascii_alphanumeric() || c == ' ' || c == '-') {
        return Err(ApiError::BadRequest("invalid_tax_number"));
    }
    if !matches!(req.payout_schedule.as_str(), "daily" | "weekly" | "instant") {
        return Err(ApiError::BadRequest("invalid_payout_schedule"));
    }
    sqlx::query(
        "INSERT INTO driver_payout_accounts (user_id, account_name, account_number, tax_number, gst_registered, payout_schedule)
         VALUES ($1, $2, $3, $4, $5, $6)
         ON CONFLICT (user_id) DO UPDATE SET
            account_name = EXCLUDED.account_name, account_number = EXCLUDED.account_number,
            tax_number = EXCLUDED.tax_number, gst_registered = EXCLUDED.gst_registered,
            payout_schedule = EXCLUDED.payout_schedule, updated_at = now()",
    )
    .bind(user)
    .bind(&name)
    .bind(&number)
    .bind(&tax)
    .bind(req.gst_registered)
    .bind(&req.payout_schedule)
    .execute(&st.pool)
    .await?;
    Ok(Json(load_me(&st, user).await?))
}

// ---------- trips and earnings ----------

#[derive(Serialize, FromRow)]
pub struct DriverTrip {
    id: Uuid,
    status: String,
    product_name: String,
    currency: String,
    fare_cents: i64,
    /// The driver's share (fare minus booking and service fees, plus long pickup pay), or a
    /// cancellation fee's share. NULL for trips settled before earnings were recorded.
    driver_earnings_cents: Option<i64>,
    distance_meters: i64,
    pickup_name: String,
    dropoff_name: String,
    rider_name: String,
    cancel_reason: Option<String>,
    accepted_at: Option<DateTime<Utc>>,
    started_at: Option<DateTime<Utc>>,
    ended_at: Option<DateTime<Utc>>,
}

#[derive(Deserialize)]
pub struct RangeQuery {
    /// Inclusive start, exclusive end (the app sends local midnights as UTC instants).
    from: Option<DateTime<Utc>>,
    to: Option<DateTime<Utc>>,
    limit: Option<i64>,
}

const TRIP_SELECT: &str = "SELECT r.id, r.status, p.name AS product_name, r.currency, r.fare_cents, r.driver_earnings_cents, r.distance_meters,
        r.pickup_name, r.dropoff_name, COALESCE(r.passenger_name, u.first_name) AS rider_name,
        r.cancel_reason, r.accepted_at, r.started_at, COALESCE(r.ended_at, r.completed_at) AS ended_at
     FROM rides r JOIN ride_products p ON p.id = r.product_id JOIN users u ON u.id = r.rider_id";

/// Finished trips (completed or cancelled after accepting), newest first.
async fn trips(State(st): State<AppState>, headers: HeaderMap, axum::extract::Query(q): axum::extract::Query<RangeQuery>) -> Result<Json<Vec<DriverTrip>>, ApiError> {
    let driver = require_driver(&st, &headers).await?;
    let rows = sqlx::query_as::<_, DriverTrip>(&format!(
        "{TRIP_SELECT}
         WHERE r.driver_id = $1 AND r.status IN ('completed', 'cancelled')
           AND ($2::timestamptz IS NULL OR COALESCE(r.ended_at, r.completed_at) >= $2)
           AND ($3::timestamptz IS NULL OR COALESCE(r.ended_at, r.completed_at) < $3)
         ORDER BY COALESCE(r.ended_at, r.completed_at) DESC NULLS LAST LIMIT $4"
    ))
    .bind(driver)
    .bind(q.from)
    .bind(q.to)
    .bind(q.limit.unwrap_or(50).clamp(1, 500))
    .fetch_all(&st.pool)
    .await?;
    Ok(Json(rows))
}

#[derive(Serialize)]
pub struct Earnings {
    /// Currency of the driver's most recent trip in the range (one driver works one area).
    currency: Option<String>,
    total_cents: i64,
    trips: i64,
    online_seconds: i64,
    /// Completed trips in the range, for the app to chart by hour/day/week in local time.
    rides: Vec<EarningPoint>,
}

#[derive(Serialize, FromRow)]
pub struct EarningPoint {
    completed_at: DateTime<Utc>,
    fare_cents: i64,
    currency: String,
}

/// Driver earnings in [from, to) — completed trips plus any cancellation/no-show fees earned
/// (tips are already included in `driver_earnings_cents`) — along with hours online.
async fn earnings(State(st): State<AppState>, headers: HeaderMap, axum::extract::Query(q): axum::extract::Query<RangeQuery>) -> Result<Json<Earnings>, ApiError> {
    let driver = require_driver(&st, &headers).await?;
    let from = q.from.unwrap_or_else(|| Utc::now() - chrono::Duration::days(1));
    let to = q.to.unwrap_or_else(Utc::now);
    if to <= from || to - from > chrono::Duration::days(62) {
        return Err(ApiError::BadRequest("invalid_range"));
    }
    let rides = sqlx::query_as::<_, EarningPoint>(
        "SELECT COALESCE(completed_at, ended_at) AS completed_at,
                COALESCE(driver_earnings_cents, fare_cents) AS fare_cents,
                currency
         FROM rides
         WHERE driver_id = $1
           AND (
                (status = 'completed' AND completed_at >= $2 AND completed_at < $3)
                OR (status = 'cancelled' AND COALESCE(driver_earnings_cents, 0) > 0 AND ended_at >= $2 AND ended_at < $3)
           )
         ORDER BY COALESCE(completed_at, ended_at)",
    )
    .bind(driver)
    .bind(from)
    .bind(to)
    .fetch_all(&st.pool)
    .await?;
    let currency = rides.last().map(|r| r.currency.clone());
    let total_cents = rides.iter().filter(|r| Some(&r.currency) == currency.as_ref()).map(|r| r.fare_cents).sum();
    // Overlap of each shift with the range; open shifts count up to their last heartbeat.
    let online_seconds: i64 = sqlx::query_scalar(
        "SELECT COALESCE(sum(extract(epoch FROM least(COALESCE(ended_at, last_seen_at), $3) - greatest(started_at, $2))), 0)::bigint
         FROM driver_shifts
         WHERE driver_id = $1 AND started_at < $3 AND COALESCE(ended_at, last_seen_at) > $2",
    )
    .bind(driver)
    .bind(from)
    .bind(to)
    .fetch_one(&st.pool)
    .await?;
    Ok(Json(Earnings { currency, total_cents, trips: rides.len() as i64, online_seconds, rides }))
}

// ---------- shifts (hours online) ----------

async fn shift_started(st: &AppState, driver: Uuid) {
    // Close a shift whose app went quiet, then open one unless a live one exists.
    let res = sqlx::query(
        "WITH stale AS (
            UPDATE driver_shifts SET ended_at = last_seen_at
            WHERE driver_id = $1 AND ended_at IS NULL AND last_seen_at < now() - make_interval(mins => $3)
         )
         INSERT INTO driver_shifts (id, driver_id) SELECT $2, $1
         WHERE NOT EXISTS (SELECT 1 FROM driver_shifts WHERE driver_id = $1 AND ended_at IS NULL AND last_seen_at >= now() - make_interval(mins => $3))
         ON CONFLICT DO NOTHING",
    )
    .bind(driver)
    .bind(Uuid::now_v7())
    .bind(QUIET_OFFLINE_MINS)
    .execute(&st.pool)
    .await;
    if let Err(err) = res {
        tracing::warn!(error = ?err, %driver, "could not start shift");
    }
}

async fn shift_seen(st: &AppState, driver: Uuid) {
    // At most one write every 30 s per driver, not one per GPS fix.
    let _ = sqlx::query(
        "UPDATE driver_shifts SET last_seen_at = now()
         WHERE driver_id = $1 AND ended_at IS NULL AND last_seen_at < now() - interval '30 seconds'",
    )
    .bind(driver)
    .execute(&st.pool)
    .await;
}

async fn shift_ended(st: &AppState, driver: Uuid) {
    let _ = sqlx::query("UPDATE driver_shifts SET ended_at = now(), last_seen_at = now() WHERE driver_id = $1 AND ended_at IS NULL")
        .bind(driver)
        .execute(&st.pool)
        .await;
}

#[derive(Deserialize)]
pub struct VehicleReq {
    make: String,
    model: String,
    color: String,
    plate: String,
    year: i32,
    seats: i32,
    #[serde(default)]
    is_electric: bool,
    #[serde(default)]
    wheelchair_accessible: bool,
}

fn text(value: &str, max: usize) -> Result<String, ApiError> {
    let v: String = value.split_whitespace().collect::<Vec<_>>().join(" ");
    if v.is_empty() || v.chars().count() > max {
        return Err(ApiError::BadRequest("invalid_vehicle"));
    }
    Ok(v)
}

/// Sets the driver's car. A change retires the old row (rides keep their car) and recomputes
/// which ride types the driver can take.
async fn set_vehicle(State(st): State<AppState>, headers: HeaderMap, Json(req): Json<VehicleReq>) -> Result<Json<DriverMe>, ApiError> {
    let user = require_driver(&st, &headers).await?;
    rate_limit(&st, "driver_vehicle", user, 20, 3600).await?;
    let make = text(&req.make, 40)?;
    let model = text(&req.model, 40)?;
    let color = text(&req.color, 20)?;
    let plate: String = req.plate.trim().to_uppercase();
    if !(2..=10).contains(&plate.len()) || !plate.chars().all(|c| c.is_ascii_alphanumeric() || c == ' ' || c == '-') {
        return Err(ApiError::BadRequest("invalid_plate"));
    }
    let this_year = Utc::now().year();
    if !(1990..=this_year + 1).contains(&req.year) {
        return Err(ApiError::BadRequest("invalid_year"));
    }
    if !(1..=8).contains(&req.seats) {
        return Err(ApiError::BadRequest("invalid_seats"));
    }

    let mut tx = st.pool.begin().await?;
    let status: Option<String> = sqlx::query_scalar("SELECT status FROM drivers WHERE user_id = $1 FOR UPDATE")
        .bind(user)
        .fetch_optional(&mut *tx)
        .await?;
    if status.is_none() {
        return Err(ApiError::Conflict("not_a_driver"));
    }
    let busy: bool = sqlx::query_scalar(&format!(
        "SELECT EXISTS (SELECT 1 FROM rides WHERE driver_id = $1 AND status IN {ACTIVE})"
    ))
    .bind(user)
    .fetch_one(&mut *tx)
    .await?;
    if busy {
        return Err(ApiError::Conflict("ride_in_progress"));
    }
    sqlx::query("UPDATE vehicles SET active = false, retired_at = now() WHERE driver_id = $1 AND active")
        .bind(user)
        .execute(&mut *tx)
        .await?;
    let inserted = sqlx::query(
        "INSERT INTO vehicles (id, driver_id, make, model, color, plate, year, seats, is_electric, wheelchair_accessible)
         VALUES ($1, $2, $3, $4, $5, $6, $7, $8, $9, $10)",
    )
    .bind(Uuid::now_v7())
    .bind(user)
    .bind(&make)
    .bind(&model)
    .bind(&color)
    .bind(&plate)
    .bind(req.year)
    .bind(req.seats)
    .bind(req.is_electric)
    .bind(req.wheelchair_accessible)
    .execute(&mut *tx)
    .await;
    if let Err(err) = inserted {
        return Err(if is_unique_violation(&err) { ApiError::Conflict("plate_in_use") } else { err.into() });
    }
    // Ride types: seats, electric and age rules come from ride_products (data, not code).
    let eligible = "p.seats <= $2 AND (NOT p.requires_electric OR $3)
                    AND (p.max_vehicle_age_years IS NULL OR $4 >= extract(year FROM now())::int - p.max_vehicle_age_years)";
    sqlx::query(&format!(
        "DELETE FROM driver_products dp USING ride_products p
         WHERE dp.product_id = p.id AND dp.driver_id = $1 AND NOT ({eligible})"
    ))
    .bind(user)
    .bind(req.seats)
    .bind(req.is_electric)
    .bind(req.year)
    .execute(&mut *tx)
    .await?;
    sqlx::query(&format!(
        "INSERT INTO driver_products (driver_id, product_id)
         SELECT $1, p.id FROM ride_products p WHERE {eligible}
         ON CONFLICT DO NOTHING"
    ))
    .bind(user)
    .bind(req.seats)
    .bind(req.is_electric)
    .bind(req.year)
    .execute(&mut *tx)
    .await?;
    tx.commit().await?;
    Ok(Json(load_me(&st, user).await?))
}

#[derive(Deserialize)]
pub struct ProductReq {
    product_id: String,
    enabled: bool,
}

/// Turns one ride type on or off (only types the car qualifies for exist here).
async fn set_product(State(st): State<AppState>, headers: HeaderMap, Json(req): Json<ProductReq>) -> Result<Json<DriverMe>, ApiError> {
    let user = require_driver(&st, &headers).await?;
    let done = sqlx::query("UPDATE driver_products SET enabled = $3 WHERE driver_id = $1 AND product_id = $2")
        .bind(user)
        .bind(&req.product_id)
        .bind(req.enabled)
        .execute(&st.pool)
        .await?;
    if done.rows_affected() == 0 {
        return Err(ApiError::BadRequest("invalid_product"));
    }
    Ok(Json(load_me(&st, user).await?))
}

#[derive(Serialize, FromRow)]
pub struct ProductRule {
    id: String,
    name: String,
    seats: i32,
    requires_electric: bool,
    max_vehicle_age_years: Option<i32>,
}

/// What a car needs for each ride type, so the app can preview eligibility while typing.
async fn product_rules(State(st): State<AppState>) -> Result<Json<Vec<ProductRule>>, ApiError> {
    Ok(Json(sqlx::query_as::<_, ProductRule>(
        "SELECT id, name, seats, requires_electric, max_vehicle_age_years FROM ride_products ORDER BY sort_order",
    )
    .fetch_all(&st.pool)
    .await?))
}

// ---------- presence ----------

async fn record_position(st: &AppState, driver: Uuid, at: &LatLng, available: bool) -> Result<(), ApiError> {
    let mut redis = st.redis.clone();
    let mut pipe = redis::pipe();
    let now_ms = Utc::now().timestamp_millis();
    // "lat,lng,ms[,heading]": the heading turns the car icon on riders' maps.
    let heading = at.heading.filter(|h| h.is_finite() && (0.0..=360.0).contains(h)).map(|h| format!(",{h:.0}")).unwrap_or_default();
    pipe.cmd("SET").arg(loc_key(driver)).arg(format!("{},{},{now_ms}{heading}", at.lat, at.lng)).arg("EX").arg(LOC_TTL_SECS).ignore();
    if available {
        pipe.cmd("GEOADD").arg(ONLINE_KEY).arg(at.lng).arg(at.lat).arg(driver.to_string()).ignore();
        pipe.cmd("SET").arg(seen_key(driver)).arg("1").arg("EX").arg(SEEN_TTL_SECS).ignore();
        // H3 index for O(1) nearby queries (nearby.rs, dispatch.rs). A driver sits in exactly one
        // cell set: crossing into a new cell removes them from the old one, so the candidate set
        // stays one entry per driver instead of one per cell driven through today.
        if let Some(cell) = cell_of(at.lat, at.lng) {
            let cell = cell.to_string();
            let previous: Option<String> = redis::cmd("GET").arg(driver_cell_key(driver)).query_async(&mut redis).await.ok().flatten();
            let key = cell_key(&cell);
            pipe.cmd("SADD").arg(&key).arg(driver.to_string()).ignore();
            pipe.cmd("EXPIRE").arg(&key).arg(CELL_TTL_SECS).ignore();
            pipe.cmd("SET").arg(driver_cell_key(driver)).arg(&cell).arg("EX").arg(CELL_TTL_SECS).ignore();
            if let Some(prev) = previous.filter(|p| *p != cell) {
                pipe.cmd("SREM").arg(cell_key(prev)).arg(driver.to_string()).ignore();
            }
        }
    }
    let _: () = pipe.query_async(&mut redis).await?;
    Ok(())
}

async fn go_online(State(st): State<AppState>, headers: HeaderMap, Json(at): Json<LatLng>) -> Result<Json<DriverState>, ApiError> {
    let driver = require_driver(&st, &headers).await?;
    // Account deletion has been requested: they may still sign in during the grace period,
    // but they must not rejoin dispatch.
    let deletion_pending: bool = sqlx::query_scalar(
        "SELECT deletion_requested_at IS NOT NULL FROM users WHERE id = $1",
    )
    .bind(driver)
    .fetch_one(&st.pool)
    .await?;
    if deletion_pending {
        return Err(ApiError::Conflict("account_deletion_pending"));
    }
    at.check()?;
    rate_limit(&st, "driver_online", driver, 60, 3600).await?;
    match driver_profile(&st, driver).await? {
        None => return Err(ApiError::Conflict("not_a_driver")),
        Some(p) if p.status == "pending" => return Err(ApiError::Conflict("driver_pending")),
        Some(p) if p.status == "suspended" => return Err(ApiError::Conflict("driver_suspended")),
        Some(_) => {}
    }
    if active_vehicle(&st, driver).await?.is_none() {
        return Err(ApiError::Conflict("vehicle_required"));
    }
    if !products(&st, driver).await?.iter().any(|p| p.enabled) {
        return Err(ApiError::Conflict("no_ride_types"));
    }
    record_position(&st, driver, &at, true).await?;
    shift_started(&st, driver).await;
    crate::queues::sync_driver(&st, driver, at.lat, at.lng, true).await;
    tracing::info!(%driver, "driver online");
    // Rides already waiting nearby get a chance at this driver right away.
    dispatch::wake_all(&st);
    Ok(Json(load_state(&st, driver).await?))
}

async fn go_offline(State(st): State<AppState>, headers: HeaderMap) -> Result<Json<DriverState>, ApiError> {
    let driver = require_driver(&st, &headers).await?;
    drop_presence(&st, driver).await;
    // An offer they can no longer see is declined now, so the rider isn't left waiting on it.
    let declined: Vec<Uuid> = sqlx::query_scalar(
        "UPDATE ride_offers SET response = 'declined', responded_at = now()
         WHERE driver_id = $1 AND response IS NULL RETURNING ride_id",
    )
    .bind(driver)
    .fetch_all(&st.pool)
    .await?;
    for ride in declined {
        st.dispatch.wake(ride);
    }
    shift_ended(&st, driver).await;
    tracing::info!(%driver, "driver offline");
    Ok(Json(load_state(&st, driver).await?))
}

/// Heartbeat + position. Keeps an online driver in the search set; during a ride it feeds the
/// rider's map even if the driver went offline for new offers.
/// HTTP fallback for location; the live socket carries the same pings (see hub.rs).
async fn location(State(st): State<AppState>, headers: HeaderMap, Json(at): Json<LatLng>) -> Result<Json<serde_json::Value>, ApiError> {
    let driver = require_driver(&st, &headers).await?;
    let online = ingest_location(&st, driver, at).await?;
    Ok(Json(json!({ "online": online })))
}

/// One GPS fix from a driver's app, over the socket or HTTP. Rejects impossible jumps, keeps
/// the latest position for dispatch, adds it to the active ride's trail, and pushes it to the
/// rider's map. Returns whether the driver is online.
pub(crate) async fn ingest_location(st: &AppState, driver: Uuid, at: LatLng) -> Result<bool, ApiError> {
    at.check()?;
    rate_limit(st, "driver_location", driver, 120, 60).await?;
    if let Some((lat, lng, Some(at_ms))) = last_fix(st, driver).await {
        let metres = haversine_m((lat, lng), (at.lat, at.lng));
        let secs = ((Utc::now().timestamp_millis() - at_ms) as f64 / 1000.0).max(1.0);
        if metres > SPEED_CHECK_MIN_METERS && metres / secs > MAX_SPEED_MPS {
            tracing::warn!(%driver, metres, secs, "dropped implausible location");
            return Err(ApiError::BadRequest("implausible_location"));
        }
    }
    let online = is_online(st, driver).await?;
    record_position(st, driver, &at, online).await?;
    if online {
        shift_seen(st, driver).await;
    }
    let on_trip = track(st, driver, &at).await;
    crate::queues::sync_driver(st, driver, at.lat, at.lng, online && !on_trip).await;
    Ok(online)
}

/// The ride a driver is working: id, rider, optional co-passenger, status.
type ActiveRide = (Uuid, Uuid, Option<Uuid>, String);

/// Adds a fix to the trail of the ride the driver is working and sends it to the rider.
///
/// The fix is map-matched onto the live route first (see `geo::matcher`): riders see the car on
/// the road it is driving, not wherever the phone's GPS drifted to. Off-route fixes (a car park,
/// a wrong turn) are kept where they really are, so the map never lies about the car's position.
async fn track(st: &AppState, driver: Uuid, at: &LatLng) -> bool {
    // Reaching the destination ends the destination filter, as on Uber.
    let _ = sqlx::query(
        "UPDATE drivers SET destination = NULL, destination_name = NULL, destination_set_at = NULL
         WHERE user_id = $1 AND destination IS NOT NULL
           AND ST_DWithin(destination, ST_SetSRID(ST_MakePoint($3, $2), 4326)::geography, 1000)",
    )
    .bind(driver)
    .bind(at.lat)
    .bind(at.lng)
    .execute(&st.pool)
    .await;

    let ride: Result<Option<ActiveRide>, _> = sqlx::query_as(&format!(
        "SELECT id, rider_id, passenger_user_id, status FROM rides
         WHERE driver_id = $1 AND status IN {ACTIVE} LIMIT 1"
    ))
    .bind(driver)
    .fetch_optional(&st.pool)
    .await;
    let (ride, rider, passenger, status) = match ride {
        Ok(Some(row)) => row,
        Ok(None) => return false,
        Err(err) => {
            tracing::warn!(error = ?err, %driver, "could not load the active ride for a location ping");
            return false;
        }
    };

    let (lat, lng) = matched_fix(st, ride, at).await;
    let phase = if status == "in_progress" { "on_trip" } else { "to_pickup" };
    if let Err(err) = sqlx::query(
        "INSERT INTO ride_track_points (ride_id, phase, location)
         VALUES ($1, $2, ST_SetSRID(ST_MakePoint($4, $3), 4326)::geography)
         ON CONFLICT DO NOTHING",
    )
    .bind(ride)
    .bind(phase)
    .bind(lat)
    .bind(lng)
    .execute(&st.pool)
    .await
    {
        tracing::warn!(error = ?err, %driver, "could not record trail point");
    }

    let eta = cached_eta(st, ride, driver, at, &status).await;
    let heading = at.heading.filter(|h| h.is_finite());
    let event = json!({
        "type": "driver_location", "ride_id": ride, "status": status, "lat": lat, "lng": lng,
        "heading": heading, "speed": at.speed.filter(|v| v.is_finite() && *v >= 0.0),
        "eta_seconds": eta.map(|e| e.0), "remaining_meters": eta.map(|e| e.1),
    });
    for user in std::iter::once(rider).chain(passenger) {
        st.hub.send(user, event.clone());
    }
    true
}

/// The fix pulled onto the live route to the next stop, when one is cached and the car is within
/// [MATCH_RADIUS_M] of it. Falls back to the raw fix.
const MATCH_RADIUS_M: f64 = 60.0;

async fn matched_fix(st: &AppState, ride: Uuid, at: &LatLng) -> (f64, f64) {
    let mut redis = st.redis.clone();
    let encoded: Option<String> = redis::cmd("GET").arg(route_key(ride)).query_async(&mut redis).await.ok().flatten();
    let Some(encoded) = encoded.filter(|e| !e.is_empty()) else { return (at.lat, at.lng) };
    let route = crate::geo::matcher::geometry(&encoded);
    crate::geo::matcher::snap((at.lat, at.lng), &route, MATCH_RADIUS_M).unwrap_or((at.lat, at.lng))
}

// ---------- live ETA, route, surge map, destination ----------

/// Live ETA is re-routed with Google at most this often per ride (each call is billed).
const ETA_TTL_SECS: u64 = 30;

fn eta_key(ride: Uuid) -> String {
    format!("nova:ride:{ride}:eta")
}

/// The live route polyline to the ride's next stop, cached so every GPS ping can be map-matched
/// without another Google call. Refreshed with the ETA (see [refresh_eta]).
fn route_key(ride: Uuid) -> String {
    format!("nova:ride:{ride}:route")
}

/// Where the driver is heading next: the pickup until the trip starts, then the destination.
async fn next_stop(st: &AppState, ride: Uuid) -> Result<(&'static str, f64, f64), ApiError> {
    let (status, plat, plng, dlat, dlng): (String, f64, f64, f64, f64) = sqlx::query_as(
        "SELECT status, pickup_lat, pickup_lng, dropoff_lat, dropoff_lng FROM rides WHERE id = $1",
    )
    .bind(ride)
    .fetch_one(&st.pool)
    .await?;
    Ok(if status == "in_progress" { ("dropoff", dlat, dlng) } else { ("pickup", plat, plng) })
}

/// The last computed (seconds, metres) to the next stop. When it's stale, a fresh one is
/// computed in the background and goes out with the next ping, so pings never wait on Google.
async fn cached_eta(st: &AppState, ride: Uuid, driver: Uuid, at: &LatLng, status: &str) -> Option<(i64, i64)> {
    let mut redis = st.redis.clone();
    let raw: Option<String> = redis::cmd("GET").arg(eta_key(ride)).query_async(&mut redis).await.ok().flatten();
    let parsed = raw.as_deref().and_then(|r| r.split_once(',')).and_then(|(a, b)| Some((a.parse().ok()?, b.parse().ok()?)));
    if parsed.is_none() || status == "arriving" {
        // Claim the refresh so a burst of pings starts one Google call, not many.
        let claimed: bool = redis::cmd("SET").arg(format!("{}:lock", eta_key(ride))).arg("1").arg("NX").arg("EX").arg(ETA_TTL_SECS)
            .query_async::<Option<String>>(&mut redis).await.ok().flatten().is_some();
        if claimed && status != "arriving" {
            let st = st.clone();
            let origin = crate::geo::google::LatLng { lat: at.lat, lng: at.lng };
            tokio::spawn(async move {
                let _ = refresh_eta(&st, ride, driver, origin, None).await;
            });
        }
    }
    parsed
}

async fn refresh_eta(
    st: &AppState,
    ride: Uuid,
    _driver: Uuid,
    origin: crate::geo::google::LatLng,
    language: Option<&str>,
) -> Result<crate::geo::google::Navigation, ApiError> {
    let key = crate::geo::maps_key(st)?;
    let (_, lat, lng) = next_stop(st, ride).await?;
    let nav = crate::geo::google::navigation_route(&st.http, key, origin, crate::geo::google::LatLng { lat, lng }, language).await?;
    let mut redis = st.redis.clone();
    let _: () = redis::pipe()
        .cmd("SET").arg(eta_key(ride)).arg(format!("{},{}", nav.route.duration_seconds, nav.route.distance_meters))
            .arg("EX").arg(ETA_TTL_SECS * 2).ignore()
        // Keep the route geometry too: pings are map-matched onto it before riders see them.
        .cmd("SET").arg(route_key(ride)).arg(&nav.route.encoded_polyline)
            .arg("EX").arg(ETA_TTL_SECS * 2).ignore()
        .query_async(&mut redis)
        .await?;
    Ok(nav)
}

#[derive(Serialize)]
pub struct RideRoute {
    target: &'static str,
    eta_seconds: i64,
    distance_meters: i64,
    polyline: String,
    steps: Vec<crate::geo::google::Step>,
}

/// Turn-by-turn from the driver's last fix to the next stop (pickup, then destination).
async fn ride_route(State(st): State<AppState>, headers: HeaderMap, Path(id): Path<Uuid>) -> Result<Json<RideRoute>, ApiError> {
    let driver = require_driver(&st, &headers).await?;
    rate_limit(&st, "driver_route", driver, 30, 60).await?;
    let mine: bool = sqlx::query_scalar(&format!("SELECT EXISTS (SELECT 1 FROM rides WHERE id = $1 AND driver_id = $2 AND status IN {ACTIVE})"))
        .bind(id)
        .bind(driver)
        .fetch_one(&st.pool)
        .await?;
    if !mine {
        return Err(ApiError::NotFound("ride_not_found"));
    }
    let (lat, lng) = current_position(&st, driver).await?;
    let (target, _, _) = next_stop(&st, id).await?;
    let lang = headers
        .get(axum::http::header::ACCEPT_LANGUAGE)
        .and_then(|v| v.to_str().ok())
        .and_then(|s| s.split(',').next())
        .and_then(|s| s.split(';').next())
        .map(str::trim)
        .filter(|s| !s.is_empty());
    let nav = refresh_eta(&st, id, driver, crate::geo::google::LatLng { lat, lng }, lang).await?;
    Ok(Json(RideRoute {
        target,
        eta_seconds: nav.route.duration_seconds,
        distance_meters: nav.route.distance_meters,
        polyline: nav.route.encoded_polyline,
        steps: nav.steps,
    }))
}

#[derive(Serialize, FromRow)]
pub struct DriverQuest {
    id: Uuid,
    title: String,
    description: String,
    target_trips: i32,
    completed_trips: i64,
    bonus_cents: i32,
    currency: String,
    ends_at: String,
}

async fn quests(State(st): State<AppState>, headers: HeaderMap) -> Result<Json<Vec<DriverQuest>>, ApiError> {
    let driver = require_driver(&st, &headers).await?;
    let rows = sqlx::query_as::<_, DriverQuest>(
        "SELECT q.id, q.title, q.description, q.target_trips,
                (SELECT count(*) FROM rides r
                 WHERE r.driver_id = $1 AND r.status = 'completed'
                   AND r.completed_at >= q.starts_at AND r.completed_at <= q.ends_at) AS completed_trips,
                q.bonus_cents, q.currency, q.ends_at::text
         FROM quests q
         WHERE q.active AND q.ends_at > now()
         ORDER BY q.ends_at ASC",
    )
    .bind(driver)
    .fetch_all(&st.pool)
    .await?;
    Ok(Json(rows))
}

#[derive(Deserialize)]
pub struct NearQuery {
    lat: f64,
    lng: f64,
}

#[derive(Serialize)]
pub struct SurgeCell {
    cell: String,
    multiplier: f64,
    /// Hexagon corners as [lat, lng], for drawing.
    boundary: Vec<[f64; 2]>,
}

/// Busy hexagons around the driver, for the heatmap: every cell within ~6 km whose surge is
/// above 1.0, with its outline. Same values riders are quoted with.
async fn surge_map(State(st): State<AppState>, headers: HeaderMap, axum::extract::Query(q): axum::extract::Query<NearQuery>) -> Result<Json<serde_json::Value>, ApiError> {
    let driver = require_driver(&st, &headers).await?;
    rate_limit(&st, "driver_surge", driver, 30, 60).await?;
    let centre = crate::geo::pricing::cell_for(q.lat, q.lng).ok_or(ApiError::BadRequest("invalid_location"))?;
    // Res-8 cells are ~0.8 km apart, so 7 rings reach about 6 km.
    let cells: Vec<h3o::CellIndex> = centre.grid_disk(7);
    let keys: Vec<String> = cells.iter().map(|c| format!("nova:surge:{c}")).collect();
    let mut redis = st.redis.clone();
    let values: Vec<Option<String>> = redis::cmd("MGET").arg(&keys).query_async(&mut redis).await?;
    let out: Vec<SurgeCell> = cells
        .into_iter()
        .zip(values)
        .filter_map(|(cell, v)| {
            let m: f64 = v?.parse().ok()?;
            (m > 1.0).then(|| SurgeCell {
                cell: cell.to_string(),
                multiplier: m,
                boundary: cell.boundary().iter().map(|ll| [ll.lat(), ll.lng()]).collect(),
            })
        })
        .collect();
    Ok(Json(json!({ "cells": out })))
}

#[derive(Serialize, FromRow)]
pub struct Destination {
    name: String,
    lat: f64,
    lng: f64,
}

async fn destination(st: &AppState, driver: Uuid) -> Result<Option<Destination>, ApiError> {
    Ok(sqlx::query_as::<_, Destination>(
        "SELECT destination_name AS name, ST_Y(destination::geometry) AS lat, ST_X(destination::geometry) AS lng
         FROM drivers WHERE user_id = $1 AND destination IS NOT NULL",
    )
    .bind(driver)
    .fetch_optional(&st.pool)
    .await?)
}

/// Destination sets left today: the limit of the pricing rule covering the driver (2 by default),
/// counted from local midnight in that rule's timezone.
async fn destination_uses_left(st: &AppState, driver: Uuid) -> Result<i64, ApiError> {
    let here = last_location(st, driver).await;
    let (limit, tz): (i32, String) = match here {
        Some((lat, lng)) => match crate::geo_pricing::market_at(st, crate::geo::google::LatLng { lat, lng }).await? {
            Some(market) => (market.destination_uses_per_day, market.timezone),
            None => (2, "UTC".into()),
        },
        None => (2, "UTC".into()),
    };
    let used: i64 = sqlx::query_scalar(
        "SELECT count(*) FROM driver_destination_uses
         WHERE driver_id = $1 AND used_at >= (date_trunc('day', now() AT TIME ZONE $2) AT TIME ZONE $2)",
    )
    .bind(driver)
    .bind(&tz)
    .fetch_one(&st.pool)
    .await?;
    Ok((limit as i64 - used).max(0))
}

#[derive(Deserialize)]
pub struct DestinationReq {
    lat: f64,
    lng: f64,
    name: String,
}

async fn set_destination(State(st): State<AppState>, headers: HeaderMap, Json(req): Json<DestinationReq>) -> Result<Json<serde_json::Value>, ApiError> {
    let driver = require_driver(&st, &headers).await?;
    LatLng { lat: req.lat, lng: req.lng, heading: None, speed: None }.check()?;
    if !is_online(&st, driver).await? {
        return Err(ApiError::Conflict("not_online"));
    }
    let name: String = req.name.trim().chars().take(120).collect();
    if name.is_empty() {
        return Err(ApiError::BadRequest("invalid_place"));
    }
    if destination_uses_left(&st, driver).await? == 0 {
        return Err(ApiError::Conflict("destination_limit"));
    }
    let mut tx = st.pool.begin().await?;
    sqlx::query(
        "UPDATE drivers SET destination = ST_SetSRID(ST_MakePoint($3, $2), 4326)::geography, destination_name = $4,
                destination_set_at = now(), updated_at = now()
         WHERE user_id = $1",
    )
    .bind(driver)
    .bind(req.lat)
    .bind(req.lng)
    .bind(&name)
    .execute(&mut *tx)
    .await?;
    sqlx::query(
        "INSERT INTO driver_destination_uses (id, driver_id, name, location)
         VALUES ($1, $2, $3, ST_SetSRID(ST_MakePoint($5, $4), 4326)::geography)",
    )
    .bind(Uuid::now_v7())
    .bind(driver)
    .bind(&name)
    .bind(req.lat)
    .bind(req.lng)
    .execute(&mut *tx)
    .await?;
    tx.commit().await?;
    Ok(Json(json!({
        "destination": destination(&st, driver).await?,
        "uses_left": destination_uses_left(&st, driver).await?,
    })))
}

async fn clear_destination(State(st): State<AppState>, headers: HeaderMap) -> Result<axum::http::StatusCode, ApiError> {
    let driver = require_driver(&st, &headers).await?;
    sqlx::query("UPDATE drivers SET destination = NULL, destination_name = NULL, destination_set_at = NULL, updated_at = now() WHERE user_id = $1")
        .bind(driver)
        .execute(&st.pool)
        .await?;
    Ok(axum::http::StatusCode::NO_CONTENT)
}

// ---------- offers ----------

async fn accept(State(st): State<AppState>, headers: HeaderMap, Path(offer): Path<Uuid>) -> Result<Json<DriverRide>, ApiError> {
    let driver = require_driver(&st, &headers).await?;
    let mut tx = st.pool.begin().await?;
    let ride: Option<Uuid> = sqlx::query_scalar(
        "UPDATE ride_offers SET response = 'accepted', responded_at = now()
         WHERE id = $1 AND driver_id = $2 AND response IS NULL AND expires_at > now()
         RETURNING ride_id",
    )
    .bind(offer)
    .bind(driver)
    .fetch_optional(&mut *tx)
    .await?;
    let Some(ride) = ride else {
        return Err(ApiError::Conflict("offer_expired"));
    };
    let assigned = sqlx::query(
        "UPDATE rides SET status = 'accepted', driver_id = $2, accepted_at = now(), updated_at = now(),
                vehicle_id = (SELECT id FROM vehicles WHERE driver_id = $2 AND active)
         WHERE id = $1 AND status = 'requested'",
    )
    .bind(ride)
    .bind(driver)
    .execute(&mut *tx)
    .await;
    let assigned = match assigned {
        Ok(done) => done.rows_affected() == 1,
        Err(err) if is_unique_violation(&err) => {
            return Err(ApiError::Conflict("ride_in_progress"));
        }
        Err(err) => return Err(err.into()),
    };
    if !assigned {
        // The rider cancelled (or the request timed out) a moment before the tap.
        drop(tx);
        sqlx::query("UPDATE ride_offers SET response = 'withdrawn', responded_at = now() WHERE id = $1 AND response IS NULL")
            .bind(offer)
            .execute(&st.pool)
            .await?;
        st.dispatch.wake(ride);
        return Err(ApiError::Conflict("ride_unavailable"));
    }
    tx.commit().await?;
    crate::queues::leave_all(&st, driver).await;
    st.dispatch.wake(ride);
    tracing::info!(%ride, %driver, "ride accepted");

    let (name, car): (String, String) = sqlx::query_as(
        "SELECT u.first_name, concat_ws(' ', v.color, v.make, v.model) || ' · ' || v.plate
         FROM users u JOIN vehicles v ON v.driver_id = u.id AND v.active WHERE u.id = $1",
    )
    .bind(driver)
    .fetch_one(&st.pool)
    .await
    .unwrap_or_else(|_| ("Your driver".into(), String::new()));
    dispatch::tell_riders(&st, ride, "accepted", Some(("driver_assigned", format!("{name} is on the way"), car))).await;
    driver_ride(&st, driver, Some(ride)).await?.map(Json).ok_or(ApiError::Internal)
}

async fn decline(State(st): State<AppState>, headers: HeaderMap, Path(offer): Path<Uuid>) -> Result<Json<DriverState>, ApiError> {
    let driver = require_driver(&st, &headers).await?;
    let ride: Option<Uuid> = sqlx::query_scalar(
        "UPDATE ride_offers SET response = 'declined', responded_at = now()
         WHERE id = $1 AND driver_id = $2 AND response IS NULL RETURNING ride_id",
    )
    .bind(offer)
    .bind(driver)
    .fetch_optional(&st.pool)
    .await?;
    if let Some(ride) = ride {
        st.dispatch.wake(ride);
    }
    Ok(Json(load_state(&st, driver).await?))
}

// ---------- working the ride ----------

/// Runs one status change for the driver's ride, or says why it can't happen.
async fn step(st: &AppState, driver: Uuid, ride: Uuid, sql: &str) -> Result<DriverRide, ApiError> {
    let moved = sqlx::query(sql).bind(ride).bind(driver).execute(&st.pool).await?.rows_affected() == 1;
    let current = driver_ride(st, driver, Some(ride)).await?.ok_or(ApiError::NotFound("ride_not_found"))?;
    if !moved {
        return Err(ApiError::Conflict(if current.status == "cancelled" { "ride_cancelled" } else { "invalid_ride_state" }));
    }
    Ok(current)
}

/// How far the driver is from the ride's pickup and destination, by PostGIS on the spheroid.
async fn distances(st: &AppState, ride: Uuid, driver: Uuid, at: (f64, f64)) -> Result<(i32, i32), ApiError> {
    sqlx::query_as(
        "SELECT ST_Distance(r.pickup, p.g)::int,
                ST_Distance(ST_SetSRID(ST_MakePoint(r.dropoff_lng, r.dropoff_lat), 4326)::geography, p.g)::int
         FROM rides r, (SELECT ST_SetSRID(ST_MakePoint($4, $3), 4326)::geography AS g) p
         WHERE r.id = $1 AND r.driver_id = $2",
    )
    .bind(ride)
    .bind(driver)
    .bind(at.0)
    .bind(at.1)
    .fetch_optional(&st.pool)
    .await?
    .ok_or(ApiError::NotFound("ride_not_found"))
}

/// Arrived only counts at the pickup: the GPS fix must be within the area's arrival radius
/// (320 m by default, Uber's 0.2 mi). The wait-time grace and the no-show clock start here.
async fn arrived(State(st): State<AppState>, headers: HeaderMap, Path(id): Path<Uuid>) -> Result<Json<DriverRide>, ApiError> {
    let driver = require_driver(&st, &headers).await?;
    let at = current_position(&st, driver).await?;
    let (to_pickup, _) = distances(&st, id, driver, at).await?;
    let card = fare::card(&st.pool, id).await?;
    if to_pickup > card.arrive_radius_m {
        return Err(ApiError::Conflict("not_at_pickup"));
    }
    let ride = step(&st, driver, id, &format!(
        "UPDATE rides SET status = 'arriving', arrived_at = now(), arrived_distance_m = {to_pickup}, updated_at = now()
         WHERE id = $1 AND driver_id = $2 AND status = 'accepted'")).await?;
    let name = first_name(&st, driver).await;
    dispatch::tell_riders(&st, id, "arriving", Some(("driver_arrived", format!("{name} has arrived"),
        format!("Meet them at {}", ride.pickup.name)))).await;
    Ok(Json(ride))
}

#[derive(Deserialize, Default)]
pub struct StartReq {
    pin: Option<String>,
}

/// Starts the trip once the rider's 4-digit PIN matches (rides from before PINs need none).
async fn start(
    State(st): State<AppState>,
    headers: HeaderMap,
    Path(id): Path<Uuid>,
    body: Option<Json<StartReq>>,
) -> Result<Json<DriverRide>, ApiError> {
    let driver = require_driver(&st, &headers).await?;
    // Ten tries an hour: enough for typos, far too few to guess 1 in 10,000.
    rate_limit(&st, "trip_pin", driver, 10, 3600).await?;
    let pin = body.and_then(|Json(b)| b.pin).unwrap_or_default();
    let expected: Option<Option<String>> = sqlx::query_scalar("SELECT trip_pin FROM rides WHERE id = $1 AND driver_id = $2")
        .bind(id)
        .bind(driver)
        .fetch_optional(&st.pool)
        .await?;
    match expected {
        None => return Err(ApiError::NotFound("ride_not_found")),
        Some(Some(expected)) if expected != pin.trim() => return Err(ApiError::BadRequest("wrong_pin")),
        Some(_) => {}
    }
    let ride = step(&st, driver, id,
        "UPDATE rides SET status = 'in_progress', started_at = now(), updated_at = now(),
                arrived_at = COALESCE(arrived_at, now())
         WHERE id = $1 AND driver_id = $2 AND status IN ('accepted', 'arriving')").await?;
    dispatch::tell_riders(&st, id, "in_progress", None).await;
    Ok(Json(ride))
}

/// Measured facts of a trip in progress, for settling it at drop-off.
#[derive(FromRow)]
struct TripFacts {
    upfront_cents: i64,
    surge: f64,
    route_meters: i64,
    route_seconds: i64,
    trip_seconds: i64,
    wait_seconds: i64,
    pickup_seconds: i64,
    trail_points: i64,
    trail_meters: i64,
    pickup_meters: i64,
    straight_meters: i64,
    dropoff_meters: i64,
}

/// Ends the trip where the driver is. The driver may end anywhere (a rider can ask to get out
/// early), but the fare follows what happened: the upfront price holds when the trip ends at the
/// destination as planned, and is recomputed on actual time and distance when it ends away from
/// the destination or runs much longer (Uber's rule). Wait time is added; the driver's
/// earnings and the service fee are fixed here.
#[derive(Deserialize, Default)]
pub struct CompleteReq {
    /// Why the trip ends away from the destination; required then (see `early_end_reason`).
    reason: Option<String>,
}

/// What a driver may give for ending a trip before the destination.
fn early_end_reason(reason: Option<&str>) -> Option<&'static str> {
    match reason? {
        "rider_requested" => Some("rider_requested"),
        "rider_left" => Some("rider_left"),
        "safety" => Some("safety"),
        "vehicle_issue" => Some("vehicle_issue"),
        "road_closed" => Some("road_closed"),
        _ => None,
    }
}

async fn complete(
    State(st): State<AppState>,
    headers: HeaderMap,
    Path(id): Path<Uuid>,
    body: Option<Json<CompleteReq>>,
) -> Result<Json<DriverRide>, ApiError> {
    let driver = require_driver(&st, &headers).await?;
    let at = current_position(&st, driver).await?;
    let card = fare::card(&st.pool, id).await?;
    let reason = early_end_reason(body.as_ref().and_then(|Json(b)| b.reason.as_deref()));
    // The end point closes the trail, so the measured line reaches where the trip ended.
    track(&st, driver, &LatLng { lat: at.0, lng: at.1, heading: None, speed: None }).await;
    let facts = sqlx::query_as::<_, TripFacts>(
        "WITH p AS (SELECT ST_SetSRID(ST_MakePoint($4, $3), 4326)::geography AS g),
              t AS (SELECT phase, count(*) AS n,
                           COALESCE(ST_Length(ST_MakeLine(location::geometry ORDER BY recorded_at)::geography), 0) AS m
                    FROM ride_track_points WHERE ride_id = $1 GROUP BY phase)
         SELECT COALESCE(r.upfront_fare_cents, r.fare_cents) AS upfront_cents, r.surge_multiplier AS surge,
                r.distance_meters AS route_meters, r.duration_seconds AS route_seconds,
                extract(epoch FROM now() - r.started_at)::bigint AS trip_seconds,
                COALESCE(extract(epoch FROM r.started_at - r.arrived_at), 0)::bigint AS wait_seconds,
                COALESCE(extract(epoch FROM r.arrived_at - r.accepted_at), 0)::bigint AS pickup_seconds,
                COALESCE((SELECT n FROM t WHERE phase = 'on_trip'), 0) AS trail_points,
                COALESCE((SELECT m FROM t WHERE phase = 'on_trip'), 0)::bigint AS trail_meters,
                COALESCE((SELECT m FROM t WHERE phase = 'to_pickup'), 0)::bigint AS pickup_meters,
                ST_Distance(r.pickup, p.g)::bigint AS straight_meters,
                ST_Distance(ST_SetSRID(ST_MakePoint(r.dropoff_lng, r.dropoff_lat), 4326)::geography, p.g)::bigint AS dropoff_meters
         FROM rides r, p
         WHERE r.id = $1 AND r.driver_id = $2 AND r.status = 'in_progress'",
    )
    .bind(id)
    .bind(driver)
    .bind(at.0)
    .bind(at.1)
    .fetch_optional(&st.pool)
    .await?;
    let Some(f) = facts else {
        let current = driver_ride(&st, driver, Some(id)).await?.ok_or(ApiError::NotFound("ride_not_found"))?;
        return Err(ApiError::Conflict(if current.status == "cancelled" { "ride_cancelled" } else { "invalid_ride_state" }));
    };
    // Verified by GPS: at the destination the trip just ends. Away from it the driver must say
    // why (the app asks), the rider is told, and the fare follows the distance actually driven.
    let away = f.dropoff_meters > card.dropoff_radius_m as i64;
    if away && reason.is_none() {
        return Err(ApiError::Conflict("end_reason_required"));
    }
    let reason = if away { reason } else { None };
    // A sparse trail (app in the background, no signal) under-measures, so never use less than
    // the straight line from pickup to where the trip ended.
    let actual_meters = if f.trail_points >= 2 { f.trail_meters.max(f.straight_meters) } else { f.straight_meters };
    let trip = fare::Trip {
        upfront_cents: f.upfront_cents,
        surge: f.surge,
        route_meters: f.route_meters,
        route_seconds: f.route_seconds,
        actual_meters,
        actual_seconds: f.trip_seconds,
        dropoff_distance_m: f.dropoff_meters,
        wait_seconds: f.wait_seconds,
        pickup_seconds: f.pickup_seconds,
        pickup_meters: f.pickup_meters,
    };
    let money = fare::settle(&card, &trip);
    let moved = sqlx::query(
        "UPDATE rides SET status = 'completed', completed_at = now(), ended_at = now(), updated_at = now(),
                fare_cents = $3, fare_basis = $4, fare_change_reason = $5,
                actual_distance_meters = $6, actual_duration_seconds = $7, wait_seconds = $8,
                wait_fee_cents = $9, long_pickup_cents = $10, service_fee_cents = $11, driver_earnings_cents = $12,
                dropoff_distance_m = $13, ended_at_point = ST_SetSRID(ST_MakePoint($15, $14), 4326)::geography,
                early_end_reason = $16
         WHERE id = $1 AND driver_id = $2 AND status = 'in_progress'",
    )
    .bind(id)
    .bind(driver)
    .bind(money.fare_cents)
    .bind(money.basis)
    .bind(money.reason)
    .bind(actual_meters)
    .bind(f.trip_seconds)
    .bind(f.wait_seconds)
    .bind(money.wait_fee_cents)
    .bind(money.long_pickup_cents)
    .bind(money.service_fee_cents)
    .bind(money.driver_earnings_cents)
    .bind(f.dropoff_meters.min(i32::MAX as i64) as i32)
    .bind(at.0)
    .bind(at.1)
    .bind(reason)
    .execute(&st.pool)
    .await?
    .rows_affected() == 1;
    let ride = driver_ride(&st, driver, Some(id)).await?.ok_or(ApiError::NotFound("ride_not_found"))?;
    if !moved {
        return Err(ApiError::Conflict("invalid_ride_state"));
    }
    crate::payments::spawn_settle(&st, id);
    let name = first_name(&st, driver).await;
    let body = match money.reason {
        Some("ended_away") => {
            let why = match reason {
                Some("rider_requested") => " at your request",
                Some("rider_left") => " when you got out",
                Some("safety") => " for safety",
                Some("vehicle_issue") => " because of a problem with the car",
                Some("road_closed") => " because the road was closed",
                _ => "",
            };
            format!("{} with {name}. The trip ended before {}{why}, so the fare is for the distance and time travelled. Not right? Report it from the trip in Activity.", ride.product_name, ride.dropoff.name)
        }
        Some(_) => format!("{} to {} with {name}. The trip took much longer than planned, so the fare is for the actual distance and time.", ride.product_name, ride.dropoff.name),
        None => format!("{} to {} with {name}", ride.product_name, ride.dropoff.name),
    };
    dispatch::tell_riders(&st, id, "completed", Some(("ride_completed", "You've arrived".into(), body))).await;
    tracing::info!(ride = %id, %driver, fare = money.fare_cents, basis = money.basis, reason = ?money.reason, "ride completed");
    Ok(Json(ride))
}

#[derive(Deserialize, Default)]
pub struct CancelReq {
    reason: Option<String>,
}

/// The driver can't make it (before pickup only). The ride goes back to dispatch for another
/// driver instead of being lost; this driver isn't offered it again (ride_offers remembers).
/// With reason `no_show` (after the card's no-show wait, still at the pickup) the ride ends
/// instead and the rider pays the no-show fee.
async fn cancel(
    State(st): State<AppState>,
    headers: HeaderMap,
    Path(id): Path<Uuid>,
    body: Option<Json<CancelReq>>,
) -> Result<Json<DriverState>, ApiError> {
    let driver = require_driver(&st, &headers).await?;
    rate_limit(&st, "driver_cancel", driver, 10, 3600).await?;
    let reason = body.and_then(|Json(b)| b.reason).map(|r| r.trim().chars().take(200).collect::<String>());
    if reason.as_deref() == Some("no_show") {
        // A no-show needs the driver still at the pickup after the full wait, by GPS.
        let at = current_position(&st, driver).await?;
        let (to_pickup, _) = distances(&st, id, driver, at).await?;
        let card = fare::card(&st.pool, id).await?;
        if to_pickup > card.arrive_radius_m {
            return Err(ApiError::Conflict("not_at_pickup"));
        }
        let upfront: i64 = sqlx::query_scalar("SELECT COALESCE(upfront_fare_cents, fare_cents) FROM rides WHERE id = $1")
            .bind(id)
            .fetch_one(&st.pool)
            .await?;
        let (fee, service, earned) = fare::cancellation(&card, upfront);
        let ended: Option<String> = sqlx::query_scalar(
            "UPDATE rides SET status = 'cancelled', cancel_reason = 'rider_no_show', ended_at = now(), updated_at = now(),
                    cancel_fee_cents = $4, service_fee_cents = $5, driver_earnings_cents = $6
             WHERE id = $1 AND driver_id = $2 AND status = 'arriving'
               AND arrived_at <= now() - make_interval(secs => $3)
             RETURNING pickup_name",
        )
        .bind(id)
        .bind(driver)
        .bind(card.no_show_wait_secs as f64)
        .bind(fee)
        .bind(service)
        .bind(earned)
        .fetch_optional(&st.pool)
        .await?;
        let Some(pickup) = ended else {
            return Err(ApiError::Conflict("no_show_too_early"));
        };
        tracing::info!(ride = %id, %driver, "rider no-show");
        crate::payments::spawn_settle(&st, id);
        let name = first_name(&st, driver).await;
        dispatch::tell_riders(&st, id, "cancelled", Some(("rider_no_show", "Your driver couldn't find you".into(),
            format!("{name} waited {} min at {pickup}, so the trip was cancelled and a no-show fee applies.", card.no_show_wait_secs / 60)))).await;
        return Ok(Json(load_state(&st, driver).await?));
    }
    let moved = sqlx::query(
        "UPDATE rides SET status = 'requested', driver_id = NULL, vehicle_id = NULL,
                accepted_at = NULL, arrived_at = NULL, requested_at = now(), updated_at = now()
         WHERE id = $1 AND driver_id = $2 AND status IN ('accepted', 'arriving')",
    )
    .bind(id)
    .bind(driver)
    .execute(&st.pool)
    .await?
    .rows_affected() == 1;
    if !moved {
        return Err(ApiError::Conflict("invalid_ride_state"));
    }
    tracing::info!(ride = %id, %driver, reason = reason.as_deref().unwrap_or(""), "driver cancelled; redispatching");
    let name = first_name(&st, driver).await;
    dispatch::tell_riders(&st, id, "requested", Some(("driver_cancelled", "Finding you another driver".into(),
        format!("{name} couldn't make it. We're matching you with someone nearby.")))).await;
    dispatch::spawn(&st, id);
    Ok(Json(load_state(&st, driver).await?))
}

async fn first_name(st: &AppState, user: Uuid) -> String {
    sqlx::query_scalar("SELECT first_name FROM users WHERE id = $1")
        .bind(user)
        .fetch_one(&st.pool)
        .await
        .unwrap_or_else(|_| "Your driver".into())
}
