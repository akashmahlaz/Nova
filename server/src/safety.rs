//! Things that look after people outside a normal trip:
//!
//! * `POST /v1/safety/sos`: SOS pressed in either app. The app opens the phone's dialer with the
//!   local emergency number; this records the incident (who, which trip, where) for the safety
//!   team and logs it loudly. `POST /v1/safety/sos/{id}/safe` closes it from the app.
//! * `POST /v1/launch-waitlist`: a rider outside every service area asks to be told when Nova
//!   launches there. Opening a service area (admin) notifies everyone waiting inside it.
//! * `POST /v1/surge/watch`: "Notify me when fares drop". Kept 30 minutes in Redis; a job checks
//!   every minute and notifies once the pickup's surge is back to normal.

use axum::{
    extract::{Path, State},
    http::{HeaderMap, StatusCode},
    routing::post,
    Json, Router,
};
use redis::AsyncCommands;
use serde::{Deserialize, Serialize};
use uuid::Uuid;

use crate::{auth::require_user_id, error::ApiError, geo::rate_limit, AppState};

const WATCH_TTL_SECS: u64 = 1800;
const WATCH_SET: &str = "nova:surge_watch";
/// Surge at or under this counts as "fares are back to normal".
const NORMAL_SURGE: f64 = 1.05;

pub fn router() -> Router<AppState> {
    Router::new()
        .route("/v1/safety/sos", post(sos))
        .route("/v1/safety/sos/{id}/safe", post(sos_safe))
        .route("/v1/launch-waitlist", post(join_waitlist))
        .route("/v1/surge/watch", post(watch_surge).delete(unwatch_surge))
}

#[derive(Deserialize)]
pub struct SosReq {
    ride_id: Option<Uuid>,
    lat: Option<f64>,
    lng: Option<f64>,
}

#[derive(Serialize)]
pub struct SosRes {
    id: Uuid,
}

fn valid(lat: f64, lng: f64) -> bool {
    lat.is_finite() && lng.is_finite() && (-90.0..=90.0).contains(&lat) && (-180.0..=180.0).contains(&lng)
}

async fn sos(State(st): State<AppState>, headers: HeaderMap, Json(req): Json<SosReq>) -> Result<Json<SosRes>, ApiError> {
    let user = require_user_id(&st, &headers)?;
    rate_limit(&st, "sos", user, 10, 3600).await?;
    let role: String = sqlx::query_scalar("SELECT CASE WHEN role = 'driver' THEN 'driver' ELSE 'rider' END FROM users WHERE id = $1")
        .bind(user)
        .fetch_one(&st.pool)
        .await?;
    // Only a trip this person is on is linked.
    let ride: Option<Uuid> = match req.ride_id {
        Some(id) => sqlx::query_scalar("SELECT id FROM rides WHERE id = $1 AND (rider_id = $2 OR driver_id = $2 OR passenger_user_id = $2)")
            .bind(id)
            .bind(user)
            .fetch_optional(&st.pool)
            .await?,
        None => None,
    };
    let (lat, lng) = match (req.lat, req.lng) {
        (Some(a), Some(b)) if valid(a, b) => (Some(a), Some(b)),
        _ => (None, None),
    };
    let id = Uuid::now_v7();
    sqlx::query(
        "INSERT INTO safety_incidents (id, user_id, role, ride_id, location)
         VALUES ($1, $2, $3, $4, CASE WHEN $5::float8 IS NULL THEN NULL ELSE ST_SetSRID(ST_MakePoint($6, $5), 4326)::geography END)",
    )
    .bind(id)
    .bind(user)
    .bind(&role)
    .bind(ride)
    .bind(lat)
    .bind(lng)
    .execute(&st.pool)
    .await?;
    tracing::error!(incident = %id, %user, role, ride = ?ride, lat, lng, "SOS pressed");
    st.hub.broadcast_admins(serde_json::json!({
        "type": "sos",
        "id": id,
        "user_id": user,
        "role": role,
        "ride_id": ride,
        "lat": lat,
        "lng": lng,
    }));
    crate::push::notify_admins(
        &st, crate::push::DESK_SOS, format!("SOS from a {role}"),
        if ride.is_some() { "Pressed during a trip. Open Nova Desk now.".into() } else { "Open Nova Desk now.".into() },
        vec![("event".into(), "sos".into()), ("incident_id".into(), id.to_string())],
    );
    Ok(Json(SosRes { id }))
}

async fn sos_safe(State(st): State<AppState>, headers: HeaderMap, Path(id): Path<Uuid>) -> Result<StatusCode, ApiError> {
    let user = require_user_id(&st, &headers)?;
    sqlx::query("UPDATE safety_incidents SET status = 'safe', resolved_at = now() WHERE id = $1 AND user_id = $2 AND status = 'open'")
        .bind(id)
        .bind(user)
        .execute(&st.pool)
        .await?;
    st.hub.broadcast_admins(serde_json::json!({ "type": "sos_safe", "id": id }));
    tracing::warn!(incident = %id, %user, "SOS marked safe by the user");
    Ok(StatusCode::NO_CONTENT)
}

#[derive(Deserialize)]
pub struct PointReq {
    lat: f64,
    lng: f64,
}

async fn join_waitlist(State(st): State<AppState>, headers: HeaderMap, Json(at): Json<PointReq>) -> Result<StatusCode, ApiError> {
    let user = require_user_id(&st, &headers)?;
    rate_limit(&st, "launch_waitlist", user, 10, 3600).await?;
    if !valid(at.lat, at.lng) {
        return Err(ApiError::BadRequest("invalid_location"));
    }
    sqlx::query(
        "INSERT INTO launch_waitlist (user_id, location) VALUES ($1, ST_SetSRID(ST_MakePoint($3, $2), 4326)::geography)
         ON CONFLICT (user_id) DO UPDATE SET location = EXCLUDED.location, created_at = now(), notified_at = NULL",
    )
    .bind(user)
    .bind(at.lat)
    .bind(at.lng)
    .execute(&st.pool)
    .await?;
    Ok(StatusCode::NO_CONTENT)
}

/// Notifies waitlisted riders when an admin activates prices for a place or H3 zones.
pub(crate) fn notify_launch_for_rule(
    st: AppState,
    place_name: String,
    bounds: Option<crate::geo::google::GeoBounds>,
    zones: Vec<String>,
) {
    tokio::spawn(async move {
        let mut notified: Vec<Uuid> = Vec::new();
        if let Some(b) = bounds {
            match sqlx::query_scalar::<_, Uuid>(
                "UPDATE launch_waitlist
                 SET notified_at = now()
                 WHERE notified_at IS NULL
                   AND ST_Intersects(location::geometry, ST_MakeEnvelope($1, $2, $3, $4, 4326))
                 RETURNING user_id",
            )
            .bind(b.west)
            .bind(b.south)
            .bind(b.east)
            .bind(b.north)
            .fetch_all(&st.pool)
            .await
            {
                Ok(ids) => notified.extend(ids),
                Err(err) => tracing::warn!(error = ?err, place = %place_name, "launch waitlist bounds notify failed"),
            }
        } else if !zones.is_empty() {
            for z in zones {
                let Ok(cell) = z.parse::<h3o::CellIndex>() else { continue };
                let center = h3o::LatLng::from(cell);
                match sqlx::query_scalar::<_, Uuid>(
                    "UPDATE launch_waitlist
                     SET notified_at = now()
                     WHERE notified_at IS NULL
                       AND ST_DWithin(location, ST_SetSRID(ST_MakePoint($2, $1), 4326)::geography, 2600)
                     RETURNING user_id",
                )
                .bind(center.lat())
                .bind(center.lng())
                .fetch_all(&st.pool)
                .await
                {
                    Ok(ids) => notified.extend(ids),
                    Err(err) => tracing::warn!(error = ?err, zone = %z, "launch waitlist zone notify failed"),
                }
            }
        }
        for user in notified {
            crate::account::notify(
                &st,
                user,
                "rider",
                "account",
                "launched_here",
                &format!("Nova is now in {place_name}"),
                "You can book rides where you are. Open Nova to get a price.",
                None,
            )
            .await;
        }
    });
}

async fn watch_surge(State(st): State<AppState>, headers: HeaderMap, Json(at): Json<PointReq>) -> Result<StatusCode, ApiError> {
    let user = require_user_id(&st, &headers)?;
    rate_limit(&st, "surge_watch", user, 10, 3600).await?;
    if !valid(at.lat, at.lng) {
        return Err(ApiError::BadRequest("invalid_location"));
    }
    let mut redis = st.redis.clone();
    let _: () = redis::pipe()
        .set_ex(format!("{WATCH_SET}:{user}"), format!("{},{}", at.lat, at.lng), WATCH_TTL_SECS).ignore()
        .sadd(WATCH_SET, user.to_string()).ignore()
        .query_async(&mut redis)
        .await?;
    Ok(StatusCode::NO_CONTENT)
}

async fn unwatch_surge(State(st): State<AppState>, headers: HeaderMap) -> Result<StatusCode, ApiError> {
    let user = require_user_id(&st, &headers)?;
    let mut redis = st.redis.clone();
    let _: () = redis::pipe()
        .del(format!("{WATCH_SET}:{user}")).ignore()
        .srem(WATCH_SET, user.to_string()).ignore()
        .query_async(&mut redis)
        .await?;
    Ok(StatusCode::NO_CONTENT)
}

/// Every minute: notifies watchers whose pickup is back to normal fares, and forgets watches
/// that expired.
pub fn spawn_surge_watch_job(st: AppState) {
    tokio::spawn(async move {
        let mut tick = tokio::time::interval(std::time::Duration::from_secs(60));
        loop {
            tick.tick().await;
            let mut redis = st.redis.clone();
            let users: Vec<String> = redis.smembers(WATCH_SET).await.unwrap_or_default();
            for user in users {
                let key = format!("{WATCH_SET}:{user}");
                let at: Option<String> = redis.get(&key).await.unwrap_or(None);
                let Some((lat, lng)) = at.as_deref().and_then(|v| v.split_once(',')).and_then(|(a, b)| Some((a.parse::<f64>().ok()?, b.parse::<f64>().ok()?))) else {
                    let _: Result<(), _> = redis.srem(WATCH_SET, &user).await;
                    continue;
                };
                let Some(cell) = crate::geo::pricing::cell_for(lat, lng) else { continue };
                let surge = crate::geo::pricing::surge_multiplier(&mut redis, cell).await.unwrap_or(1.0);
                if surge > NORMAL_SURGE {
                    continue;
                }
                let _: Result<(), _> = redis::pipe().del(&key).ignore().srem(WATCH_SET, &user).ignore().query_async(&mut redis).await;
                if let Ok(id) = Uuid::parse_str(&user) {
                    crate::account::notify(&st, id, "rider", "trip", "fares_dropped", "Fares are back to normal", "Prices near your pickup have come down. Book now to get the lower fare.", None).await;
                    st.hub.send(id, serde_json::json!({ "type": "fares_dropped" }));
                }
            }
        }
    });
}
