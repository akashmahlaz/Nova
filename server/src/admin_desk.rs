//! Nova Desk: what the admin Android app needs beyond the dashboard's admin API.
//!
//! * Calls: the desk phone rings on the dispatcher's own phone. When a call ends the app logs it
//!   here (number, outcome, the trip it booked), and the Incoming screen looks the number up to
//!   show who is calling before anyone answers. Nothing is recorded; only these facts are kept.
//! * SOS: the safety feed for the desk (open first) and closing an incident with a note.
//! * Lost property: moving a report along (reported, contacted, returned, closed).
//! * Tell drivers: one message to every online or every approved driver, kept for the team.
//! * Reassign: moves a phone booking to another driver (or back to the open search).
//!
//! Every change is in the admin audit log. Only admins reach any of it (`require_admin`).

use axum::{
    extract::{Path, Query, State},
    http::{HeaderMap, StatusCode},
    routing::{get, patch, post},
    Json, Router,
};
use chrono::{DateTime, Utc};
use serde::{Deserialize, Serialize};
use sqlx::FromRow;
use uuid::Uuid;

use crate::{
    admin::{audit, require_admin},
    auth::canonical_phone,
    dispatch,
    drivers::ONLINE_KEY,
    error::ApiError,
    geo::rate_limit,
    AppState,
};

pub fn router() -> Router<AppState> {
    Router::new()
        .route("/v1/admin/calls", get(list_calls).post(log_call))
        .route("/v1/admin/callers", get(lookup_caller))
        .route("/v1/admin/passengers", get(search_passengers))
        .route("/v1/admin/passengers/match", post(match_passengers))
        .route("/v1/admin/sos", get(list_sos))
        .route("/v1/admin/sos/{id}/close", post(close_sos))
        .route("/v1/admin/lost-items/{id}", patch(update_lost_item))
        .route("/v1/admin/broadcast", post(broadcast))
        .route("/v1/admin/broadcasts", get(list_broadcasts))
        .route("/v1/admin/rides/{id}/reassign", post(reassign))
}

fn clean(text: &str, max: usize) -> String {
    text.trim().chars().take(max).collect()
}

/// Extracts the ISO country ID from an E.164 phone number.
pub(crate) fn phone_country_id(e164: &str) -> Option<phonenumber::country::Id> {
    phonenumber::parse(None, e164.trim()).ok()?.country().id()
}

/// Resolves the default phone region for local numbers without a `+` prefix:
/// uses the calling admin's own verified phone country, else optional `DEFAULT_PHONE_COUNTRY`.
pub(crate) async fn admin_phone_region(st: &AppState, admin_id: Uuid) -> Option<phonenumber::country::Id> {
    let phone: Option<String> = sqlx::query_scalar("SELECT phone_e164 FROM users WHERE id = $1")
        .bind(admin_id)
        .fetch_optional(&st.pool)
        .await
        .ok()
        .flatten();
    phone
        .as_deref()
        .and_then(phone_country_id)
        .or_else(|| {
            std::env::var("DEFAULT_PHONE_COUNTRY")
                .ok()
                .and_then(|s| s.trim().to_ascii_uppercase().parse::<phonenumber::country::Id>().ok())
        })
}

/// A caller's number as E.164. International numbers parse directly; local numbers without a `+`
/// prefix use `default_region` when available.
pub(crate) fn desk_phone(raw: &str, default_region: Option<phonenumber::country::Id>) -> Option<String> {
    canonical_phone(raw).or_else(|| {
        let region = default_region?;
        let number = phonenumber::parse(Some(region), raw.trim()).ok()?;
        number
            .is_valid()
            .then(|| number.format().mode(phonenumber::Mode::E164).to_string())
    })
}

fn valid_direction(value: &str) -> bool {
    matches!(value, "in" | "out")
}

fn valid_outcome(value: &str) -> bool {
    matches!(value, "booked" | "info" | "missed" | "dropped" | "other")
}

fn valid_lost_status(value: &str) -> bool {
    matches!(value, "reported" | "contacted" | "returned" | "closed")
}

fn valid_audience(value: &str) -> bool {
    matches!(value, "online" | "approved")
}

// ---------- calls ----------

#[derive(Serialize, FromRow)]
pub struct DeskCall {
    id: Uuid,
    admin_id: Uuid,
    admin_name: String,
    phone_e164: String,
    caller_name: Option<String>,
    direction: String,
    outcome: String,
    ride_id: Option<Uuid>,
    note: Option<String>,
    duration_seconds: Option<i32>,
    started_at: DateTime<Utc>,
}

const CALL_SELECT: &str = "SELECT c.id, c.admin_id, trim(concat(a.first_name, ' ', a.last_name)) AS admin_name,
        c.phone_e164, c.caller_name, c.direction, c.outcome, c.ride_id, c.note, c.duration_seconds, c.started_at
     FROM desk_calls c JOIN users a ON a.id = c.admin_id";

#[derive(Deserialize)]
pub struct CallsQuery {
    limit: Option<i64>,
    /// Only calls from or to this number.
    phone: Option<String>,
}

async fn list_calls(State(st): State<AppState>, headers: HeaderMap, Query(q): Query<CallsQuery>) -> Result<Json<Vec<DeskCall>>, ApiError> {
    let admin = require_admin(&st, &headers).await?;
    let limit = q.limit.unwrap_or(100).clamp(1, 300);
    let region = if q.phone.is_some() { admin_phone_region(&st, admin.id).await } else { None };
    let phone = q.phone.as_deref().and_then(|p| desk_phone(p, region));
    let rows = sqlx::query_as::<_, DeskCall>(&format!(
        "{CALL_SELECT} WHERE ($1::text IS NULL OR c.phone_e164 = $1) ORDER BY c.started_at DESC LIMIT $2"
    ))
    .bind(phone)
    .bind(limit)
    .fetch_all(&st.pool)
    .await?;
    Ok(Json(rows))
}

#[derive(Deserialize)]
pub struct LogCallReq {
    phone: String,
    caller_name: Option<String>,
    direction: String,
    outcome: String,
    ride_id: Option<Uuid>,
    note: Option<String>,
    duration_seconds: Option<i32>,
    started_at: Option<DateTime<Utc>>,
}

async fn log_call(State(st): State<AppState>, headers: HeaderMap, Json(req): Json<LogCallReq>) -> Result<Json<DeskCall>, ApiError> {
    let admin = require_admin(&st, &headers).await?;
    rate_limit(&st, "desk_call_log", admin.id, 120, 3600).await?;
    let region = admin_phone_region(&st, admin.id).await;
    let phone = desk_phone(&req.phone, region).ok_or(ApiError::BadRequest("invalid_phone"))?;
    if !valid_direction(&req.direction) {
        return Err(ApiError::BadRequest("invalid_direction"));
    }
    if !valid_outcome(&req.outcome) {
        return Err(ApiError::BadRequest("invalid_outcome"));
    }
    let name = req.caller_name.as_deref().map(|n| clean(n, 80)).filter(|n| !n.is_empty());
    let note = req.note.as_deref().map(|n| clean(n, 500)).filter(|n| !n.is_empty());
    let duration = req.duration_seconds.map(|d| d.clamp(0, 6 * 3600));
    let now = Utc::now();
    // A start time from the phone, but never in the future and never more than a day back.
    let started = req.started_at.filter(|at| *at <= now && *at > now - chrono::Duration::days(1)).unwrap_or(now);
    // Only a ride that exists is linked.
    let ride: Option<Uuid> = match req.ride_id {
        Some(id) => sqlx::query_scalar("SELECT id FROM rides WHERE id = $1").bind(id).fetch_optional(&st.pool).await?,
        None => None,
    };
    let id = Uuid::now_v7();
    sqlx::query(
        "INSERT INTO desk_calls (id, admin_id, phone_e164, caller_name, direction, outcome, ride_id, note, duration_seconds, started_at)
         VALUES ($1, $2, $3, $4, $5, $6, $7, $8, $9, $10)",
    )
    .bind(id)
    .bind(admin.id)
    .bind(&phone)
    .bind(name.as_deref())
    .bind(&req.direction)
    .bind(&req.outcome)
    .bind(ride)
    .bind(note.as_deref())
    .bind(duration)
    .bind(started)
    .execute(&st.pool)
    .await?;
    let row = sqlx::query_as::<_, DeskCall>(&format!("{CALL_SELECT} WHERE c.id = $1"))
        .bind(id)
        .fetch_one(&st.pool)
        .await?;
    Ok(Json(row))
}

#[derive(Deserialize)]
pub struct CallerQuery {
    phone: String,
}

#[derive(Serialize, FromRow)]
pub struct CallerAccount {
    user_id: Uuid,
    name: String,
    role: String,
    deactivated: bool,
}

#[derive(Serialize, FromRow)]
pub struct CallerTrip {
    ride_id: Uuid,
    status: String,
    pickup_name: String,
    dropoff_name: String,
    fare_cents: i64,
    currency: String,
    created_at: DateTime<Utc>,
}

#[derive(Serialize)]
pub struct CallerInfo {
    phone_e164: String,
    /// The Nova account on this number, when there is one.
    account: Option<CallerAccount>,
    /// Trips for this number: booked by phone for it, or booked in the app by its account.
    trips_count: i64,
    recent_trips: Vec<CallerTrip>,
    /// Calls the desk logged from or to this number.
    calls_count: i64,
    last_call: Option<DeskCall>,
    /// Most used pickup, to offer first on the call sheet.
    usual_pickup: Option<String>,
    /// An open SOS from this number's account.
    open_sos: bool,
}

async fn lookup_caller(State(st): State<AppState>, headers: HeaderMap, Query(q): Query<CallerQuery>) -> Result<Json<CallerInfo>, ApiError> {
    let admin = require_admin(&st, &headers).await?;
    let region = admin_phone_region(&st, admin.id).await;
    let phone = desk_phone(&q.phone, region).ok_or(ApiError::BadRequest("invalid_phone"))?;
    let account = sqlx::query_as::<_, CallerAccount>(
        "SELECT id AS user_id, trim(concat(first_name, ' ', last_name)) AS name, role, deactivated_at IS NOT NULL AS deactivated
         FROM users WHERE phone_e164 = $1 AND deletion_requested_at IS NULL LIMIT 1",
    )
    .bind(&phone)
    .fetch_optional(&st.pool)
    .await?;
    let user = account.as_ref().map(|a| a.user_id);
    let trips_where = "(r.passenger_phone = $1 OR ($2::uuid IS NOT NULL AND (r.rider_id = $2 OR r.passenger_user_id = $2)))";
    let trips_count: i64 = sqlx::query_scalar(&format!("SELECT count(*) FROM rides r WHERE {trips_where}"))
        .bind(&phone)
        .bind(user)
        .fetch_one(&st.pool)
        .await?;
    let recent_trips = sqlx::query_as::<_, CallerTrip>(&format!(
        "SELECT r.id AS ride_id, r.status, r.pickup_name, r.dropoff_name, r.fare_cents::int8 AS fare_cents, r.currency, r.created_at
         FROM rides r WHERE {trips_where} ORDER BY r.created_at DESC LIMIT 5"
    ))
    .bind(&phone)
    .bind(user)
    .fetch_all(&st.pool)
    .await?;
    let usual_pickup: Option<String> = sqlx::query_scalar(&format!(
        "SELECT r.pickup_name FROM rides r WHERE {trips_where} GROUP BY r.pickup_name ORDER BY count(*) DESC, max(r.created_at) DESC LIMIT 1"
    ))
    .bind(&phone)
    .bind(user)
    .fetch_optional(&st.pool)
    .await?;
    let calls_count: i64 = sqlx::query_scalar("SELECT count(*) FROM desk_calls WHERE phone_e164 = $1")
        .bind(&phone)
        .fetch_one(&st.pool)
        .await?;
    let last_call = sqlx::query_as::<_, DeskCall>(&format!("{CALL_SELECT} WHERE c.phone_e164 = $1 ORDER BY c.started_at DESC LIMIT 1"))
        .bind(&phone)
        .fetch_optional(&st.pool)
        .await?;
    let open_sos: bool = match user {
        Some(u) => sqlx::query_scalar("SELECT EXISTS (SELECT 1 FROM safety_incidents WHERE user_id = $1 AND status = 'open')")
            .bind(u)
            .fetch_one(&st.pool)
            .await?,
        None => false,
    };
    Ok(Json(CallerInfo { phone_e164: phone, account, trips_count, recent_trips, calls_count, last_call, usual_pickup, open_sos }))
}

// ---------- passenger directory (booking for someone) ----------

#[derive(Deserialize)]
pub struct PassengerQuery {
    q: Option<String>,
    limit: Option<i64>,
}

/// One person a dispatcher can book for: a Nova rider account (`kind = "account"`) or someone
/// who was booked by phone before and has no account (`kind = "guest"`).
#[derive(Serialize, FromRow)]
pub struct Passenger {
    kind: String,
    user_id: Option<Uuid>,
    name: String,
    phone_e164: Option<String>,
    email: Option<String>,
    trips_count: i64,
    last_trip_at: Option<DateTime<Utc>>,
    usual_pickup: Option<String>,
}

const PASSENGER_SELECT: &str = "
WITH accounts AS (
    SELECT 'account'::text AS kind, u.id AS user_id,
           trim(concat(u.first_name, ' ', u.last_name)) AS name, u.phone_e164, u.email::text AS email,
           (SELECT count(*) FROM rides r WHERE r.rider_id = u.id OR r.passenger_user_id = u.id) AS trips_count,
           (SELECT max(r.created_at) FROM rides r WHERE r.rider_id = u.id OR r.passenger_user_id = u.id) AS last_trip_at,
           (SELECT r.pickup_name FROM rides r WHERE r.rider_id = u.id OR r.passenger_user_id = u.id
             GROUP BY r.pickup_name ORDER BY count(*) DESC, max(r.created_at) DESC LIMIT 1) AS usual_pickup,
           u.created_at AS seen_at
    FROM users u
    WHERE u.role = 'rider' AND u.deactivated_at IS NULL AND u.deletion_requested_at IS NULL
),
guests AS (
    SELECT 'guest'::text AS kind, NULL::uuid AS user_id,
           coalesce((array_agg(r.passenger_name ORDER BY r.created_at DESC) FILTER (WHERE coalesce(r.passenger_name, '') <> ''))[1], '') AS name,
           r.passenger_phone AS phone_e164, NULL::text AS email,
           count(*) AS trips_count, max(r.created_at) AS last_trip_at,
           mode() WITHIN GROUP (ORDER BY r.pickup_name) AS usual_pickup,
           max(r.created_at) AS seen_at
    FROM rides r
    WHERE r.passenger_phone IS NOT NULL AND r.passenger_user_id IS NULL
      AND NOT EXISTS (SELECT 1 FROM users u WHERE u.phone_e164 = r.passenger_phone)
    GROUP BY r.passenger_phone
),
everyone AS (SELECT * FROM accounts UNION ALL SELECT * FROM guests)
SELECT kind, user_id, name, phone_e164, email, trips_count, last_trip_at, usual_pickup FROM everyone";

/// Searches Nova rider accounts and past phone passengers by name, phone digits or email.
/// With no query it returns the most recently active people first.
async fn search_passengers(State(st): State<AppState>, headers: HeaderMap, Query(q): Query<PassengerQuery>) -> Result<Json<Vec<Passenger>>, ApiError> {
    require_admin(&st, &headers).await?;
    let limit = q.limit.unwrap_or(60).clamp(1, 200);
    let text = clean(q.q.as_deref().unwrap_or(""), 60);
    let digits: String = text.chars().filter(|c| c.is_ascii_digit()).collect();
    let like = format!("%{}%", text.to_lowercase());
    let digits_like = if digits.len() >= 3 { Some(format!("%{digits}%")) } else { None };
    let rows = sqlx::query_as::<_, Passenger>(&format!(
        "{PASSENGER_SELECT}
         WHERE $1 = '%%'
            OR lower(name) LIKE $1
            OR lower(coalesce(email, '')) LIKE $1
            OR ($2::text IS NOT NULL AND regexp_replace(coalesce(phone_e164, ''), '[^0-9]', '', 'g') LIKE $2)
         ORDER BY last_trip_at DESC NULLS LAST, seen_at DESC
         LIMIT $3"
    ))
    .bind(&like)
    .bind(digits_like)
    .bind(limit)
    .fetch_all(&st.pool)
    .await?;
    Ok(Json(rows))
}

#[derive(Deserialize)]
pub struct MatchReq {
    phones: Vec<String>,
}

#[derive(Serialize)]
pub struct PassengerMatch {
    /// The number exactly as the phone sent it, so the app can map results back to its rows.
    raw: String,
    #[serde(flatten)]
    passenger: Passenger,
}

/// Matches numbers from the dispatcher's call log or contacts against Nova accounts and past
/// phone passengers. Numbers that match nobody are left out.
async fn match_passengers(State(st): State<AppState>, headers: HeaderMap, Json(req): Json<MatchReq>) -> Result<Json<Vec<PassengerMatch>>, ApiError> {
    let admin = require_admin(&st, &headers).await?;
    let region = admin_phone_region(&st, admin.id).await;
    let mut raws = Vec::new();
    let mut e164s = Vec::new();
    for raw in req.phones.iter().take(500) {
        if let Some(p) = desk_phone(raw, region) {
            raws.push(raw.clone());
            e164s.push(p);
        }
    }
    if e164s.is_empty() {
        return Ok(Json(Vec::new()));
    }
    let mut unique = e164s.clone();
    unique.sort();
    unique.dedup();
    let rows = sqlx::query_as::<_, Passenger>(&format!(
        "{PASSENGER_SELECT} WHERE phone_e164 = ANY($1) ORDER BY (kind = 'account') DESC"
    ))
    .bind(&unique)
    .fetch_all(&st.pool)
    .await?;
    let mut out = Vec::new();
    for (raw, e164) in raws.into_iter().zip(e164s) {
        if let Some(p) = rows.iter().find(|p| p.phone_e164.as_deref() == Some(e164.as_str())) {
            out.push(PassengerMatch {
                raw,
                passenger: Passenger {
                    kind: p.kind.clone(),
                    user_id: p.user_id,
                    name: p.name.clone(),
                    phone_e164: p.phone_e164.clone(),
                    email: p.email.clone(),
                    trips_count: p.trips_count,
                    last_trip_at: p.last_trip_at,
                    usual_pickup: p.usual_pickup.clone(),
                },
            });
        }
    }
    Ok(Json(out))
}

// ---------- SOS ----------

#[derive(Serialize, FromRow)]
pub struct SosIncident {
    id: Uuid,
    user_id: Uuid,
    user_name: String,
    user_phone: Option<String>,
    role: String,
    ride_id: Option<Uuid>,
    lat: Option<f64>,
    lng: Option<f64>,
    status: String,
    created_at: DateTime<Utc>,
    resolved_at: Option<DateTime<Utc>>,
    resolved_by_name: Option<String>,
    resolution_note: Option<String>,
}

#[derive(Deserialize)]
pub struct SosQuery {
    /// "open" (default) or "all".
    status: Option<String>,
}

async fn list_sos(State(st): State<AppState>, headers: HeaderMap, Query(q): Query<SosQuery>) -> Result<Json<Vec<SosIncident>>, ApiError> {
    require_admin(&st, &headers).await?;
    let open_only = q.status.as_deref() != Some("all");
    let rows = sqlx::query_as::<_, SosIncident>(
        "SELECT s.id, s.user_id, trim(concat(u.first_name, ' ', u.last_name)) AS user_name, u.phone_e164 AS user_phone,
                s.role, s.ride_id,
                CASE WHEN s.location IS NOT NULL THEN ST_Y(s.location::geometry) END AS lat,
                CASE WHEN s.location IS NOT NULL THEN ST_X(s.location::geometry) END AS lng,
                s.status, s.created_at, s.resolved_at,
                (SELECT trim(concat(x.first_name, ' ', x.last_name)) FROM users x WHERE x.id = s.resolved_by) AS resolved_by_name,
                s.resolution_note
         FROM safety_incidents s JOIN users u ON u.id = s.user_id
         WHERE (NOT $1 OR s.status = 'open')
         ORDER BY (s.status = 'open') DESC, s.created_at DESC
         LIMIT 100",
    )
    .bind(open_only)
    .fetch_all(&st.pool)
    .await?;
    Ok(Json(rows))
}

#[derive(Deserialize)]
pub struct CloseSosReq {
    note: String,
}

async fn close_sos(
    State(st): State<AppState>,
    headers: HeaderMap,
    Path(id): Path<Uuid>,
    Json(req): Json<CloseSosReq>,
) -> Result<StatusCode, ApiError> {
    let admin = require_admin(&st, &headers).await?;
    let note = clean(&req.note, 500);
    if note.chars().count() < 3 {
        return Err(ApiError::BadRequest("reason_required"));
    }
    let res = sqlx::query(
        "UPDATE safety_incidents SET status = 'closed', resolved_at = now(), resolved_by = $2, resolution_note = $3
         WHERE id = $1 AND status = 'open'",
    )
    .bind(id)
    .bind(admin.id)
    .bind(&note)
    .execute(&st.pool)
    .await?;
    if res.rows_affected() == 0 {
        let exists: bool = sqlx::query_scalar("SELECT EXISTS (SELECT 1 FROM safety_incidents WHERE id = $1)")
            .bind(id)
            .fetch_one(&st.pool)
            .await?;
        return Err(if exists { ApiError::Conflict("sos_not_open") } else { ApiError::NotFound("sos_not_found") });
    }
    tracing::warn!(incident = %id, admin = %admin.id, "SOS closed by the desk");
    audit(&st, admin.id, "sos.close", "safety_incident", id, "Closed an SOS", Some(&note)).await;
    Ok(StatusCode::NO_CONTENT)
}

// ---------- lost property ----------

#[derive(Deserialize)]
pub struct LostItemReq {
    status: String,
}

async fn update_lost_item(
    State(st): State<AppState>,
    headers: HeaderMap,
    Path(id): Path<Uuid>,
    Json(req): Json<LostItemReq>,
) -> Result<StatusCode, ApiError> {
    let admin = require_admin(&st, &headers).await?;
    if !valid_lost_status(&req.status) {
        return Err(ApiError::BadRequest("invalid_status"));
    }
    let res = sqlx::query("UPDATE lost_item_reports SET status = $2 WHERE id = $1")
        .bind(id)
        .bind(&req.status)
        .execute(&st.pool)
        .await?;
    if res.rows_affected() == 0 {
        return Err(ApiError::NotFound("lost_item_not_found"));
    }
    audit(&st, admin.id, "lost_item.status", "lost_item", id, &format!("Marked a lost item {}", req.status), None).await;
    Ok(StatusCode::NO_CONTENT)
}

// ---------- tell drivers ----------

#[derive(Deserialize)]
pub struct BroadcastReq {
    title: String,
    body: String,
    /// "online": drivers whose app is online now. "approved": every approved driver.
    audience: String,
}

#[derive(Serialize, FromRow)]
pub struct Broadcast {
    id: Uuid,
    admin_name: String,
    audience: String,
    title: String,
    body: String,
    recipients: i32,
    created_at: DateTime<Utc>,
}

async fn broadcast(State(st): State<AppState>, headers: HeaderMap, Json(req): Json<BroadcastReq>) -> Result<Json<Broadcast>, ApiError> {
    let admin = require_admin(&st, &headers).await?;
    rate_limit(&st, "desk_broadcast", admin.id, 10, 3600).await?;
    let title = clean(&req.title, 80);
    let body = clean(&req.body, 400);
    if title.is_empty() || body.is_empty() {
        return Err(ApiError::BadRequest("message_required"));
    }
    if !valid_audience(&req.audience) {
        return Err(ApiError::BadRequest("invalid_audience"));
    }
    let online: Option<Vec<Uuid>> = if req.audience == "online" {
        let mut redis = st.redis.clone();
        let members: Vec<String> = redis::cmd("ZRANGE").arg(ONLINE_KEY).arg(0).arg(-1).query_async(&mut redis).await?;
        Some(members.iter().filter_map(|m| Uuid::parse_str(m).ok()).collect())
    } else {
        None
    };
    let drivers: Vec<Uuid> = sqlx::query_scalar(
        "SELECT d.user_id FROM drivers d JOIN users u ON u.id = d.user_id
         WHERE d.status = 'approved' AND u.deletion_requested_at IS NULL AND u.deactivated_at IS NULL
           AND ($1::uuid[] IS NULL OR d.user_id = ANY($1))",
    )
    .bind(online.as_deref())
    .fetch_all(&st.pool)
    .await?;
    let id = Uuid::now_v7();
    sqlx::query(
        "INSERT INTO desk_broadcasts (id, admin_id, audience, title, body, recipients) VALUES ($1, $2, $3, $4, $5, $6)",
    )
    .bind(id)
    .bind(admin.id)
    .bind(&req.audience)
    .bind(&title)
    .bind(&body)
    .bind(drivers.len() as i32)
    .execute(&st.pool)
    .await?;
    // Inbox entry plus push for each driver, in the background: a big fleet must not hold the
    // request open, and one failed push must not stop the rest.
    let fan_out = st.clone();
    let (t, b) = (title.clone(), body.clone());
    tokio::spawn(async move {
        for driver in drivers {
            crate::account::notify(&fan_out, driver, "driver", "account", "desk_broadcast", &t, &b, None).await;
        }
    });
    audit(&st, admin.id, "drivers.broadcast", "broadcast", id, &format!("Told {} drivers: {title}", req.audience), None).await;
    let row = sqlx::query_as::<_, Broadcast>(
        "SELECT b.id, trim(concat(a.first_name, ' ', a.last_name)) AS admin_name, b.audience, b.title, b.body, b.recipients, b.created_at
         FROM desk_broadcasts b JOIN users a ON a.id = b.admin_id WHERE b.id = $1",
    )
    .bind(id)
    .fetch_one(&st.pool)
    .await?;
    Ok(Json(row))
}

async fn list_broadcasts(State(st): State<AppState>, headers: HeaderMap) -> Result<Json<Vec<Broadcast>>, ApiError> {
    require_admin(&st, &headers).await?;
    let rows = sqlx::query_as::<_, Broadcast>(
        "SELECT b.id, trim(concat(a.first_name, ' ', a.last_name)) AS admin_name, b.audience, b.title, b.body, b.recipients, b.created_at
         FROM desk_broadcasts b JOIN users a ON a.id = b.admin_id ORDER BY b.created_at DESC LIMIT 50",
    )
    .fetch_all(&st.pool)
    .await?;
    Ok(Json(rows))
}

// ---------- reassign ----------

#[derive(Deserialize)]
pub struct ReassignReq {
    /// Offer it to this driver first; absent = back to the usual nearest-driver search.
    driver_id: Option<Uuid>,
    reason: Option<String>,
}

#[derive(Serialize)]
pub struct ReassignRes {
    ride_id: Uuid,
    status: String,
}

/// Moves a phone booking that hasn't started yet to another driver. The current driver (if one
/// accepted) is told the job was taken off them, open offers are withdrawn, and dispatch starts
/// again with the chosen driver asked first.
async fn reassign(
    State(st): State<AppState>,
    headers: HeaderMap,
    Path(id): Path<Uuid>,
    Json(req): Json<ReassignReq>,
) -> Result<Json<ReassignRes>, ApiError> {
    let admin = require_admin(&st, &headers).await?;
    rate_limit(&st, "admin_dispatch", admin.id, 30, 60).await?;
    let reason = req.reason.as_deref().map(|r| clean(r, 200)).filter(|r| !r.is_empty());

    let ride: Option<(String, Option<Uuid>, bool, String, Option<String>)> = sqlx::query_as(
        "SELECT product_id, driver_id, needs_wheelchair, status, passenger_name FROM rides WHERE id = $1 AND dispatched_by IS NOT NULL",
    )
    .bind(id)
    .fetch_optional(&st.pool)
    .await?;
    let Some((product, old_driver, wheelchair, status, passenger)) = ride else {
        return Err(ApiError::NotFound("ride_not_found"));
    };
    if !matches!(status.as_str(), "requested" | "accepted" | "arriving" | "no_drivers" | "expired") {
        return Err(ApiError::Conflict("ride_not_reassignable"));
    }
    let new_name: Option<String> = match req.driver_id {
        None => None,
        Some(driver) => {
            if Some(driver) == old_driver {
                return Err(ApiError::BadRequest("same_driver"));
            }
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
            .bind(&product)
            .bind(admin.id)
            .bind(wheelchair)
            .fetch_optional(&st.pool)
            .await?;
            Some(name.ok_or(ApiError::BadRequest("driver_cannot_take_ride"))?)
        }
    };

    let mut tx = st.pool.begin().await?;
    let moved = sqlx::query(
        "UPDATE rides SET status = 'requested', driver_id = NULL, vehicle_id = NULL, accepted_at = NULL, arrived_at = NULL,
                ended_at = NULL, cancel_reason = NULL,
                requested_at = now(), assigned_driver_id = $2,
                dispatch_fallback = CASE WHEN $2::uuid IS NULL THEN true ELSE dispatch_fallback END,
                dispatch_fallback_at = NULL, updated_at = now()
         WHERE id = $1 AND dispatched_by IS NOT NULL
           AND status IN ('requested', 'accepted', 'arriving', 'no_drivers', 'expired')",
    )
    .bind(id)
    .bind(req.driver_id)
    .execute(&mut *tx)
    .await?
    .rows_affected()
        == 1;
    if !moved {
        return Err(ApiError::Conflict("ride_not_reassignable"));
    }
    // Clear prior offer history so the chosen driver (or all nearby drivers when resending to
    // everyone / reviving an unmatched trip) can be asked afresh.
    if let Some(driver) = req.driver_id {
        if matches!(status.as_str(), "no_drivers" | "expired") {
            sqlx::query("DELETE FROM ride_offers WHERE ride_id = $1")
                .bind(id)
                .execute(&mut *tx)
                .await?;
        } else {
            sqlx::query("DELETE FROM ride_offers WHERE ride_id = $1 AND driver_id = $2")
                .bind(id)
                .bind(driver)
                .execute(&mut *tx)
                .await?;
        }
    } else {
        sqlx::query("DELETE FROM ride_offers WHERE ride_id = $1")
            .bind(id)
            .execute(&mut *tx)
            .await?;
    }
    tx.commit().await?;

    // Withdraw open offers and tell the driver who had it that it's gone.
    dispatch::rider_cancelled(&st, id, old_driver).await;
    dispatch::tell_riders(&st, id, "requested", None).await;
    dispatch::spawn(&st, id);

    let to = match &new_name {
        Some(name) => format!("to {name}"),
        None => "to the nearest driver".to_string(),
    };
    let summary = format!("Reassigned the phone booking for {} {to}", passenger.unwrap_or_else(|| "a caller".into()));
    audit(&st, admin.id, "ride.reassign", "ride", id, &summary, reason.as_deref()).await;
    Ok(Json(ReassignRes { ride_id: id, status: "requested".into() }))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn reads_desk_numbers() {
        assert_eq!(desk_phone("+91 98765 43210", None).as_deref(), Some("+919876543210"));
        assert_eq!(desk_phone("+64 21 123 4567", None).as_deref(), Some("+64211234567"));
        assert_eq!(desk_phone("98765 43210", Some(phonenumber::country::Id::IN)).as_deref(), Some("+919876543210"));
        assert_eq!(desk_phone("021 123 4567", Some(phonenumber::country::Id::NZ)).as_deref(), Some("+64211234567"));
        assert_eq!(desk_phone("021 123 4567", None).as_deref(), None);
        assert_eq!(desk_phone("12", None).as_deref(), None);
        assert_eq!(desk_phone("", None).as_deref(), None);
    }

    #[test]
    fn checks_call_fields() {
        assert!(valid_direction("in") && valid_direction("out"));
        assert!(!valid_direction("inbound"));
        for ok in ["booked", "info", "missed", "dropped", "other"] {
            assert!(valid_outcome(ok));
        }
        assert!(!valid_outcome("recorded"));
    }

    #[test]
    fn checks_status_and_audience() {
        for ok in ["reported", "contacted", "returned", "closed"] {
            assert!(valid_lost_status(ok));
        }
        assert!(!valid_lost_status("lost"));
        assert!(valid_audience("online") && valid_audience("approved"));
        assert!(!valid_audience("riders"));
    }

    #[test]
    fn cleans_and_caps_text() {
        assert_eq!(clean("  hello  ", 10), "hello");
        assert_eq!(clean("abcdef", 3), "abc");
        assert_eq!(clean("ā€ē", 2), "ā€");
    }
}
