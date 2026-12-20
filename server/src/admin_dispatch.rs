//! Manual dispatch: someone phones Nova's office, an admin books the ride for them on the
//! dashboard and sends it to a driver.
//!
//! The caller usually has no Nova account, so the ride is "booked for someone else": the admin is
//! the rider of record (`rides.rider_id`, plus `dispatched_by`), the caller is the passenger
//! (`passenger_name` / `passenger_phone`, linked to their account when their verified number has
//! one). Fare and route come from a normal quote the admin takes on the dashboard, so the price is
//! the one the app would show. The caller pays the driver in cash, so no card is held, and there's
//! no trip PIN (they have no app to read it from).
//!
//! The admin can pick a driver: dispatch offers the job to them first, for longer than a normal
//! offer. If they pass, dispatch either searches nearby as usual or ends the request, as the admin
//! chose. Every dispatch and cancel is in the admin audit log.

use axum::{
    extract::{Path, Query, State},
    http::HeaderMap,
    routing::{get, post},
    Json, Router,
};
use chrono::{DateTime, Duration, Utc};
use serde::{Deserialize, Serialize};
use sqlx::FromRow;
use uuid::Uuid;

use crate::{
    admin::{audit, require_admin},
    admin_desk::{admin_phone_region, desk_phone},
    dispatch,
    drivers::{self, ONLINE_KEY},
    error::{is_unique_violation, ApiError},
    geo::{consume_quote, load_quote, rate_limit},
    AppState,
};

const SCHEDULE_MAX_DAYS: i64 = 30;
/// Online drivers listed for the admin to choose from.
const MAX_DRIVERS: usize = 60;

pub fn router() -> Router<AppState> {
    Router::new()
        .route("/v1/admin/dispatch", post(create))
        .route("/v1/admin/dispatch/drivers", get(drivers_for_dispatch))
        .route("/v1/admin/dispatch/{id}/cancel", post(cancel))
}

fn clean(text: &str, max: usize) -> String {
    text.trim().chars().take(max).collect()
}

/// A caller's number as E.164. International numbers parse directly; local numbers without a `+`
/// prefix use the calling admin's phone region when available.
fn caller_phone(raw: &str, default_region: Option<phonenumber::country::Id>) -> Option<String> {
    desk_phone(raw, default_region)
}

// ---------- drivers to choose from ----------

#[derive(Deserialize)]
pub struct DriversQuery {
    /// Pickup, to sort by distance.
    lat: Option<f64>,
    lng: Option<f64>,
    /// Only drivers taking this ride type are marked `can_take`.
    product_id: Option<String>,
}

#[derive(Serialize)]
pub struct DispatchDriver {
    id: Uuid,
    name: String,
    phone: Option<String>,
    vehicle: Option<String>,
    plate: Option<String>,
    wheelchair_accessible: bool,
    products: Vec<String>,
    /// Straight-line distance to the pickup, when both are known.
    distance_meters: Option<i32>,
    /// Latest known position of the driver (Redis live fix, or latest ride trail point).
    lat: Option<f64>,
    lng: Option<f64>,
    heading: Option<f64>,
    /// Active ride ID if currently on a trip.
    active_ride_id: Option<Uuid>,
    /// On a trip right now.
    on_trip: bool,
    /// Deciding another offer right now.
    deciding: bool,
    /// Takes the requested ride type (true when none was given).
    can_take: bool,
}

#[derive(FromRow)]
struct DriverRow {
    id: Uuid,
    name: String,
    phone: Option<String>,
    vehicle: Option<String>,
    plate: Option<String>,
    wheelchair_accessible: bool,
    products: Vec<String>,
    active_ride_id: Option<Uuid>,
    on_trip: bool,
    deciding: bool,
    track_lat: Option<f64>,
    track_lng: Option<f64>,
}

/// Approved drivers who are online or currently on an active trip, nearest to the pickup first.
async fn drivers_for_dispatch(
    State(st): State<AppState>,
    headers: HeaderMap,
    Query(q): Query<DriversQuery>,
) -> Result<Json<Vec<DispatchDriver>>, ApiError> {
    require_admin(&st, &headers).await?;
    let pickup = match (q.lat, q.lng) {
        (Some(lat), Some(lng)) if lat.is_finite() && lng.is_finite() && lat.abs() <= 85.0 && lng.abs() <= 180.0 => Some((lat, lng)),
        _ => None,
    };

    let mut redis = st.redis.clone();
    let members: Vec<String> = redis::cmd("ZRANGE").arg(ONLINE_KEY).arg(0).arg(-1).query_async(&mut redis).await?;
    let redis_ids: Vec<Uuid> = members.iter().filter_map(|m| Uuid::parse_str(m).ok()).collect();

    // Include approved drivers on an active trip or with an open recent shift so a brief
    // heartbeat gap (e.g. background navigation) or going offline-for-new-offers mid-trip
    // never hides an active driver from the admin map and Drivers screen.
    let db_active_ids: Vec<Uuid> = sqlx::query_scalar(
        "SELECT d.user_id
         FROM drivers d
         WHERE d.status = 'approved'
           AND (
             EXISTS (SELECT 1 FROM rides r WHERE r.driver_id = d.user_id AND r.status IN ('accepted', 'arriving', 'in_progress'))
             OR EXISTS (SELECT 1 FROM driver_shifts s WHERE s.driver_id = d.user_id AND s.ended_at IS NULL
                        AND s.last_seen_at > now() - make_interval(mins => $1))
           )",
    )
    .bind(drivers::QUIET_OFFLINE_MINS)
    .fetch_all(&st.pool)
    .await?;

    let db_set: std::collections::HashSet<Uuid> = db_active_ids.iter().copied().collect();
    let mut candidate_ids: Vec<Uuid> = Vec::with_capacity(redis_ids.len() + db_active_ids.len());
    let mut seen_union: std::collections::HashSet<Uuid> = std::collections::HashSet::new();
    for id in redis_ids.into_iter().chain(db_active_ids.into_iter()) {
        if seen_union.insert(id) {
            candidate_ids.push(id);
        }
    }
    if candidate_ids.is_empty() {
        return Ok(Json(Vec::new()));
    }

    let mut check = redis::pipe();
    for id in &candidate_ids {
        check.cmd("EXISTS").arg(drivers::seen_key(*id));
        check.cmd("GET").arg(drivers::loc_key(*id));
    }
    let replies: Vec<redis::Value> = check.query_async(&mut redis).await?;
    let mut live: Vec<(Uuid, Option<(f64, f64)>, Option<f64>)> = Vec::new();
    for (i, id) in candidate_ids.iter().enumerate() {
        let alive: bool = redis::from_redis_value(replies[i * 2].clone()).unwrap_or(false);
        if !alive && !db_set.contains(id) {
            continue;
        }
        let raw: Option<String> = redis::from_redis_value(replies[i * 2 + 1].clone()).unwrap_or(None);
        let pos = raw.as_deref().and_then(drivers::lat_lng_of);
        let heading = raw.as_deref().and_then(drivers::heading_of);
        live.push((*id, pos, heading));
    }
    if live.is_empty() {
        return Ok(Json(Vec::new()));
    }
    let live_ids: Vec<Uuid> = live.iter().map(|(id, _, _)| *id).collect();

    let rows = sqlx::query_as::<_, DriverRow>(
        "SELECT d.user_id AS id, trim(concat(u.first_name, ' ', u.last_name)) AS name, u.phone_e164 AS phone,
                CASE WHEN v.id IS NOT NULL THEN concat_ws(' ', v.color, v.make, v.model) END AS vehicle,
                v.plate, COALESCE(v.wheelchair_accessible, false) AS wheelchair_accessible,
                COALESCE((SELECT array_agg(dp.product_id ORDER BY dp.product_id) FROM driver_products dp
                          WHERE dp.driver_id = d.user_id AND dp.enabled), '{}') AS products,
                (SELECT r.id FROM rides r WHERE r.driver_id = d.user_id AND r.status IN ('accepted', 'arriving', 'in_progress')
                 ORDER BY r.created_at DESC LIMIT 1) AS active_ride_id,
                EXISTS (SELECT 1 FROM rides r WHERE r.driver_id = d.user_id AND r.status IN ('accepted', 'arriving', 'in_progress')) AS on_trip,
                EXISTS (SELECT 1 FROM ride_offers o WHERE o.driver_id = d.user_id AND o.response IS NULL AND o.expires_at > now()) AS deciding,
                (SELECT ST_Y(t.location::geometry) FROM ride_track_points t
                 JOIN rides r2 ON r2.id = t.ride_id
                 WHERE r2.driver_id = d.user_id AND r2.status IN ('accepted', 'arriving', 'in_progress')
                 ORDER BY t.recorded_at DESC LIMIT 1) AS track_lat,
                (SELECT ST_X(t.location::geometry) FROM ride_track_points t
                 JOIN rides r2 ON r2.id = t.ride_id
                 WHERE r2.driver_id = d.user_id AND r2.status IN ('accepted', 'arriving', 'in_progress')
                 ORDER BY t.recorded_at DESC LIMIT 1) AS track_lng
         FROM drivers d
         JOIN users u ON u.id = d.user_id AND u.deletion_requested_at IS NULL
         LEFT JOIN vehicles v ON v.driver_id = d.user_id AND v.active
         WHERE d.user_id = ANY($1) AND d.status = 'approved'",
    )
    .bind(&live_ids)
    .fetch_all(&st.pool)
    .await?;

    let mut out: Vec<DispatchDriver> = live
        .into_iter()
        .filter_map(|(id, pos, heading)| {
            let r = rows.iter().find(|r| r.id == id)?;
            let resolved_pos = pos.or_else(|| r.track_lat.zip(r.track_lng));
            let distance = match (pickup, resolved_pos) {
                (Some(p), Some(at)) => Some(drivers::haversine_m(p, at).round() as i32),
                _ => None,
            };
            let can_take = r.vehicle.is_some()
                && q.product_id.as_deref().is_none_or(|p| r.products.iter().any(|x| x == p));
            Some(DispatchDriver {
                id,
                name: r.name.clone(),
                phone: r.phone.clone(),
                vehicle: r.vehicle.clone(),
                plate: r.plate.clone(),
                wheelchair_accessible: r.wheelchair_accessible,
                products: r.products.clone(),
                distance_meters: distance,
                lat: resolved_pos.map(|p| p.0),
                lng: resolved_pos.map(|p| p.1),
                heading,
                active_ride_id: r.active_ride_id,
                on_trip: r.on_trip,
                deciding: r.deciding,
                can_take,
            })
        })
        .collect();
    out.sort_by_key(|d| d.distance_meters.unwrap_or(i32::MAX));
    out.truncate(MAX_DRIVERS);
    Ok(Json(out))
}

// ---------- create ----------

#[derive(Deserialize)]
pub struct DispatchReq {
    /// From `POST /v1/rides/quote`, taken by this admin.
    quote_id: Uuid,
    product_id: String,
    pickup_name: String,
    #[serde(default)]
    pickup_address: String,
    dropoff_name: String,
    #[serde(default)]
    dropoff_address: String,
    #[serde(default)]
    stop_names: Vec<String>,
    /// The caller. Phone is optional when booking for an existing Nova rider (`passenger_user_id` or `passenger_email`).
    passenger_name: String,
    #[serde(default)]
    passenger_phone: Option<String>,
    #[serde(default)]
    passenger_email: Option<String>,
    #[serde(default)]
    passenger_user_id: Option<Uuid>,
    /// Later pickup; absent = now.
    scheduled_at: Option<DateTime<Utc>>,
    /// Shown to the driver.
    note: Option<String>,
    /// Offer it to this driver first.
    driver_id: Option<Uuid>,
    /// If the chosen driver passes, find the nearest driver instead of ending the request.
    #[serde(default = "yes")]
    fallback: bool,
    #[serde(default)]
    wheelchair: bool,
}

fn yes() -> bool {
    true
}

#[derive(Serialize)]
pub struct DispatchRes {
    ride_id: Uuid,
    status: String,
    notified_in_app: bool,
    notified_email: Option<String>,
    track_url: Option<String>,
}

async fn create(
    State(st): State<AppState>,
    headers: HeaderMap,
    Json(req): Json<DispatchReq>,
) -> Result<Json<DispatchRes>, ApiError> {
    let admin = require_admin(&st, &headers).await?;
    rate_limit(&st, "admin_dispatch", admin.id, 30, 60).await?;

    let pickup_name = clean(&req.pickup_name, 200);
    let dropoff_name = clean(&req.dropoff_name, 200);
    if pickup_name.is_empty() || dropoff_name.is_empty() {
        return Err(ApiError::BadRequest("invalid_place"));
    }
    let passenger_name = clean(&req.passenger_name, 80);
    if passenger_name.is_empty() {
        return Err(ApiError::BadRequest("invalid_passenger_name"));
    }
    let region = admin_phone_region(&st, admin.id).await;
    let raw_phone = req.passenger_phone.as_deref().map(str::trim).filter(|s| !s.is_empty());
    let passenger_phone = match raw_phone {
        Some(raw) => Some(caller_phone(raw, region).ok_or(ApiError::BadRequest("invalid_phone"))?),
        None => None,
    };
    let passenger_email = req.passenger_email.as_deref().map(str::trim).filter(|s| s.contains('@')).map(|s| s.to_ascii_lowercase());
    if passenger_phone.is_none() && passenger_email.is_none() && req.passenger_user_id.is_none() {
        return Err(ApiError::BadRequest("invalid_phone"));
    }
    let note = req.note.as_deref().map(|n| clean(n, 500)).filter(|n| !n.is_empty());

    let now = Utc::now();
    // A time already gone is a typo, not "now": sending a driver straight away would surprise.
    // Allow a minute for the form sitting open; within the next few minutes is simply "now".
    if req.scheduled_at.is_some_and(|at| at < now - Duration::minutes(1)) {
        return Err(ApiError::BadRequest("schedule_in_past"));
    }
    let scheduled_at = req.scheduled_at.filter(|at| *at > now + Duration::minutes(5));
    if let Some(at) = scheduled_at {
        if at > now + Duration::days(SCHEDULE_MAX_DAYS) {
            return Err(ApiError::BadRequest("schedule_too_far"));
        }
    }

    let quote = load_quote(&st, admin.id, req.quote_id).await?;
    let option = quote
        .options
        .iter()
        .find(|o| o.product_id == req.product_id)
        .ok_or(ApiError::BadRequest("invalid_product"))?;

    // The chosen driver must be able to take this ride type at all; whether they're free is
    // dispatch's call when the job goes out.
    let driver_name: Option<String> = match req.driver_id {
        None => None,
        Some(driver) => {
            let name: Option<String> = sqlx::query_scalar(
                "SELECT trim(concat(u.first_name, ' ', u.last_name))
                 FROM drivers d
                 JOIN users u ON u.id = d.user_id AND u.deletion_requested_at IS NULL
                 JOIN vehicles v ON v.driver_id = d.user_id AND v.active
                 JOIN driver_products dp ON dp.driver_id = d.user_id AND dp.product_id = $2 AND dp.enabled
                 WHERE d.user_id = $1 AND d.status = 'approved' AND d.user_id <> $3
                   AND (NOT $4 OR v.wheelchair_accessible)
                 LIMIT 1",
            )
            .bind(driver)
            .bind(&option.product_id)
            .bind(admin.id)
            .bind(req.wheelchair)
            .fetch_optional(&st.pool)
            .await?;
            Some(name.ok_or(ApiError::BadRequest("driver_cannot_take_ride"))?)
        }
    };

    let stops: Vec<(String, f64, f64)> = quote
        .stops
        .iter()
        .enumerate()
        .map(|(i, p)| {
            let name = req.stop_names.get(i).map(|n| clean(n, 200)).filter(|n| !n.is_empty()).unwrap_or_else(|| format!("Stop {}", i + 1));
            (name, p.lat, p.lng)
        })
        .collect();

    // Resolve any matching Nova rider account BEFORE inserting the ride so passenger_user_id is
    // present from the first instant (no race with dispatch::spawn / live WebSocket events).
    let linked: Option<(Uuid, Option<String>, Option<String>)> = if let Some(uid) = req.passenger_user_id.filter(|&u| u != admin.id) {
        sqlx::query_as("SELECT id, phone_e164, email FROM users WHERE id = $1 AND deletion_requested_at IS NULL")
            .bind(uid)
            .fetch_optional(&st.pool)
            .await
            .ok()
            .flatten()
    } else if let Some(ref phone) = passenger_phone {
        sqlx::query_as(
            "SELECT id, phone_e164, email FROM users
             WHERE phone_e164 = $1 AND deletion_requested_at IS NULL AND id <> $2
             ORDER BY (phone_verified_at IS NOT NULL) DESC, created_at ASC LIMIT 1",
        )
        .bind(phone)
        .bind(admin.id)
        .fetch_optional(&st.pool)
        .await
        .ok()
        .flatten()
    } else if let Some(ref email) = passenger_email {
        sqlx::query_as(
            "SELECT id, phone_e164, email FROM users
             WHERE lower(email) = $1 AND deletion_requested_at IS NULL AND id <> $2
             ORDER BY (email_verified_at IS NOT NULL) DESC, created_at ASC LIMIT 1",
        )
        .bind(email)
        .bind(admin.id)
        .fetch_optional(&st.pool)
        .await
        .ok()
        .flatten()
    } else {
        None
    };
    let linked_user_id = linked.as_ref().map(|(uid, _, _)| *uid);
    let resolved_phone = passenger_phone.or_else(|| linked.as_ref().and_then(|(_, p, _)| p.clone()));
    let resolved_email = passenger_email.or_else(|| linked.as_ref().and_then(|(_, _, e)| e.clone()));

    let id = Uuid::now_v7();
    let share_token = Uuid::new_v4().simple().to_string();
    let track_url = format!("{}/track/{share_token}", st.cfg.public_web_url.trim_end_matches('/'));
    let status = if scheduled_at.is_some() { "scheduled" } else { "requested" };

    let mut tx = st.pool.begin().await?;
    let inserted = sqlx::query(
        "INSERT INTO rides (
            id, share_token, rider_id, quote_id, product_id, status,
            pickup_name, pickup_address, pickup_lat, pickup_lng, pickup,
            dropoff_name, dropoff_address, dropoff_lat, dropoff_lng,
            currency, fare_cents, upfront_fare_cents, surge_multiplier, distance_meters, duration_seconds, polyline,
            payment_method, passenger_name, passenger_phone, passenger_user_id, scheduled_at, requested_at, trip_pin,
            dispatched_by, assigned_driver_id, dispatch_fallback, dispatch_note, needs_wheelchair)
         VALUES ($1, $2, $3, $4, $5, $6,
            $7, $8, $9, $10, ST_SetSRID(ST_MakePoint($10, $9), 4326)::geography,
            $11, $12, $13, $14,
            $15, $16, $16, $17, $18, $19, $20,
            'cash', $21, $22, $23, $24, CASE WHEN $6 = 'requested' THEN now() END, NULL,
            $3, $25, $26, $27, $28)",
    )
    .bind(id)
    .bind(&share_token)
    .bind(admin.id)
    .bind(req.quote_id)
    .bind(&option.product_id)
    .bind(status)
    .bind(&pickup_name)
    .bind(clean(&req.pickup_address, 300))
    .bind(quote.pickup.lat)
    .bind(quote.pickup.lng)
    .bind(&dropoff_name)
    .bind(clean(&req.dropoff_address, 300))
    .bind(quote.dropoff.lat)
    .bind(quote.dropoff.lng)
    .bind(&quote.currency)
    .bind(option.fare_cents)
    .bind(quote.surge_multiplier)
    .bind(quote.distance_meters)
    .bind(quote.duration_seconds)
    .bind(&quote.polyline)
    .bind(&passenger_name)
    .bind(resolved_phone.as_deref())
    .bind(linked_user_id)
    .bind(scheduled_at)
    .bind(req.driver_id)
    .bind(req.fallback)
    .bind(note.as_deref())
    .bind(req.wheelchair)
    .execute(&mut *tx)
    .await;
    if let Err(err) = inserted {
        if is_unique_violation(&err) {
            return Err(ApiError::Conflict("quote_already_booked"));
        }
        return Err(err.into());
    }
    // The rate card this ride is settled on, fixed at booking (same as an app booking).
    if let Some((_, rule)) = quote.geo_rules.iter().find(|(p, _)| *p == option.product_id) {
        crate::fare::snapshot_geo(&mut *tx, id, *rule).await?;
    } else {
        crate::fare::snapshot(&mut *tx, id).await?;
    }
    for (idx, (name, lat, lng)) in stops.iter().enumerate() {
        sqlx::query("INSERT INTO ride_stops (ride_id, stop_order, name, lat, lng) VALUES ($1, $2, $3, $4, $5)")
            .bind(id)
            .bind(idx as i16)
            .bind(name)
            .bind(lat)
            .bind(lng)
            .execute(&mut *tx)
            .await?;
    }
    tx.commit().await?;
    // The ride exists now; a Redis hiccup must not turn it into an error the admin retries.
    // The quote also runs out by itself, and the ride insert already refuses a reused quote.
    if let Err(err) = consume_quote(&st, req.quote_id).await {
        tracing::warn!(error = ?err, ride = %id, "could not clear the used quote");
    }

    tracing::info!(ride = %id, admin = %admin.id, status, assigned = ?req.driver_id, linked_user = ?linked_user_id, "ride dispatched by admin");
    if status == "requested" {
        dispatch::spawn(&st, id);
    }

    // Channel 1: In-app notification + FCM push + live WebSocket update for linked Nova riders.
    if let Some(uid) = linked_user_id {
        let title = if scheduled_at.is_some() {
            "Nova scheduled a ride for you".to_string()
        } else {
            "Nova booked you a ride".to_string()
        };
        let body = format!("{} · {} to {}", option.name, clean(&pickup_name, 60), clean(&dropoff_name, 60));
        crate::account::notify(&st, uid, "rider", "trip", "booked_for_you", &title, &body, Some(id)).await;
        dispatch::tell_riders(&st, id, status, None).await;
    }
    // Channel 2: Branded transactional email with live tracking link.
    if let Some(ref email) = resolved_email {
        crate::email::spawn_ride_booked(
            &st,
            email.clone(),
            passenger_name.clone(),
            option.name.clone(),
            pickup_name.clone(),
            dropoff_name.clone(),
            track_url.clone(),
        );
    }

    let to = match &driver_name {
        Some(name) => format!(", sent to {name}"),
        None => String::new(),
    };
    let summary = format!("Dispatched a {} for {passenger_name} from {pickup_name} to {dropoff_name}{to}", option.name);
    audit(&st, admin.id, "ride.dispatch", "ride", id, &summary, note.as_deref()).await;

    Ok(Json(DispatchRes {
        ride_id: id,
        status: status.to_string(),
        notified_in_app: linked_user_id.is_some(),
        notified_email: resolved_email,
        track_url: Some(track_url),
    }))
}

// ---------- cancel ----------

#[derive(Deserialize, Default)]
pub struct CancelReq {
    reason: Option<String>,
}

/// Cancels a phone booking (the caller rang back, or it was booked by mistake). No fee: the caller
/// pays cash and was never charged. Only rides an admin dispatched can be cancelled here.
async fn cancel(
    State(st): State<AppState>,
    headers: HeaderMap,
    Path(id): Path<Uuid>,
    body: Option<Json<CancelReq>>,
) -> Result<Json<DispatchRes>, ApiError> {
    let admin = require_admin(&st, &headers).await?;
    let reason = body.and_then(|Json(b)| b.reason).map(|r| clean(&r, 200)).filter(|r| !r.is_empty());
    let updated: Option<(Option<Uuid>, Option<String>, String)> = sqlx::query_as(
        "UPDATE rides SET status = 'cancelled', cancel_reason = 'dispatcher_cancelled', ended_at = now(), updated_at = now()
         WHERE id = $1 AND dispatched_by IS NOT NULL AND status IN ('scheduled', 'requested', 'accepted', 'arriving')
         RETURNING driver_id, passenger_name, dropoff_name",
    )
    .bind(id)
    .fetch_optional(&st.pool)
    .await?;
    let Some((driver, passenger, dropoff)) = updated else {
        let exists: Option<Option<Uuid>> = sqlx::query_scalar("SELECT dispatched_by FROM rides WHERE id = $1")
            .bind(id)
            .fetch_optional(&st.pool)
            .await?;
        return Err(match exists {
            None | Some(None) => ApiError::NotFound("ride_not_found"),
            Some(Some(_)) => ApiError::Conflict("ride_not_cancellable"),
        });
    };
    crate::payments::spawn_settle(&st, id);
    dispatch::rider_cancelled(&st, id, driver).await;
    dispatch::tell_riders(&st, id, "cancelled", Some(("ride_cancelled", "Your ride was cancelled".into(),
        format!("The ride to {dropoff} booked for you was cancelled")))).await;
    let summary = format!("Cancelled the phone booking for {} to {dropoff}", passenger.unwrap_or_else(|| "a caller".into()));
    audit(&st, admin.id, "ride.dispatch_cancel", "ride", id, &summary, reason.as_deref()).await;
    Ok(Json(DispatchRes {
        ride_id: id,
        status: "cancelled".into(),
        notified_in_app: false,
        notified_email: None,
        track_url: None,
    }))
}

#[cfg(test)]
mod tests {
    use super::caller_phone;

    #[test]
    fn reads_international_and_local_numbers() {
        assert_eq!(caller_phone("+91 98765 43210", None).as_deref(), Some("+919876543210"));
        assert_eq!(caller_phone("+64 21 123 4567", None).as_deref(), Some("+64211234567"));
        assert_eq!(caller_phone("+61 412 345 678", None).as_deref(), Some("+61412345678"));
        assert_eq!(caller_phone("021 123 4567", Some(phonenumber::country::Id::NZ)).as_deref(), Some("+64211234567"));
        assert_eq!(caller_phone("98765 43210", Some(phonenumber::country::Id::IN)).as_deref(), Some("+919876543210"));
        assert_eq!(caller_phone("12", None).as_deref(), None);
    }
}
