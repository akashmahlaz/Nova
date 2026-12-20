//! Geofenced airport & taxi-rank FIFO driver queues.
//!
//! Online, idle drivers who enter an active queue zone are automatically placed at the back of
//! its FIFO queue; leaving the geofence, going offline, or accepting a ride removes them.
//! Active zones are cached in memory (60s TTL, invalidated on create/delete) so drivers outside
//! all zones skip Postgres completely on every GPS fix, and dispatch checks FIFO priority first.

use std::sync::{OnceLock, RwLock};
use std::time::{Duration, Instant};

use axum::{
    extract::{Path, State},
    http::{HeaderMap, StatusCode},
    routing::{delete, get},
    Json, Router,
};
use chrono::{DateTime, Utc};
use dashmap::DashSet;
use serde::{Deserialize, Serialize};
use sqlx::FromRow;
use uuid::Uuid;

use crate::{
    admin::{audit, require_admin},
    drivers::haversine_m,
    error::ApiError,
    AppState,
};

const ZONE_CACHE_TTL: Duration = Duration::from_secs(60);

#[derive(Clone, Debug)]
struct CachedZone {
    id: Uuid,
    lat: f64,
    lng: f64,
    radius_m: i32,
}

struct ZoneCache {
    loaded_at: Instant,
    zones: Vec<CachedZone>,
}

static ZONE_CACHE: OnceLock<RwLock<Option<ZoneCache>>> = OnceLock::new();
static QUEUED_DRIVERS: OnceLock<DashSet<Uuid>> = OnceLock::new();

fn zone_cache() -> &'static RwLock<Option<ZoneCache>> {
    ZONE_CACHE.get_or_init(|| RwLock::new(None))
}

fn queued_drivers() -> &'static DashSet<Uuid> {
    QUEUED_DRIVERS.get_or_init(DashSet::new)
}

fn invalidate_zone_cache() {
    if let Ok(mut guard) = zone_cache().write() {
        *guard = None;
    }
}

async fn cached_zones(st: &AppState) -> Vec<CachedZone> {
    if let Ok(guard) = zone_cache().read() {
        if let Some(cache) = guard.as_ref() {
            if cache.loaded_at.elapsed() < ZONE_CACHE_TTL {
                return cache.zones.clone();
            }
        }
    }
    let rows: Vec<(Uuid, f64, f64, i32)> = match sqlx::query_as(
        "SELECT id, lat, lng, radius_m FROM queue_zones WHERE active",
    )
    .fetch_all(&st.pool)
    .await
    {
        Ok(r) => r,
        Err(err) => {
            tracing::warn!(error = ?err, "failed to load queue zones for cache");
            return Vec::new();
        }
    };
    let zones: Vec<CachedZone> = rows
        .into_iter()
        .map(|(id, lat, lng, radius_m)| CachedZone { id, lat, lng, radius_m })
        .collect();
    if let Ok(mut guard) = zone_cache().write() {
        *guard = Some(ZoneCache {
            loaded_at: Instant::now(),
            zones: zones.clone(),
        });
    }
    zones
}

fn matching_zone_ids(zones: &[CachedZone], lat: f64, lng: f64) -> Vec<Uuid> {
    zones
        .iter()
        .filter(|z| haversine_m((z.lat, z.lng), (lat, lng)) <= z.radius_m as f64)
        .map(|z| z.id)
        .collect()
}

pub fn router() -> Router<AppState> {
    Router::new()
        .route("/v1/admin/queues", get(list_queues).post(create_queue))
        .route("/v1/admin/queues/{id}", delete(delete_queue))
}

#[derive(Serialize)]
pub struct QueueZoneView {
    pub id: Uuid,
    pub name: String,
    pub kind: String,
    pub lat: f64,
    pub lng: f64,
    pub radius_m: i32,
    pub drivers: Vec<QueueDriverView>,
}

#[derive(Serialize)]
pub struct QueueDriverView {
    pub driver_id: Uuid,
    pub name: String,
    pub plate: Option<String>,
    pub vehicle: Option<String>,
    pub position: usize,
    pub joined_at: DateTime<Utc>,
    pub wait_seconds: i64,
}

#[derive(FromRow)]
struct ZoneRow {
    id: Uuid,
    name: String,
    kind: String,
    lat: f64,
    lng: f64,
    radius_m: i32,
}

#[derive(FromRow)]
struct EntryRow {
    zone_id: Uuid,
    driver_id: Uuid,
    name: String,
    plate: Option<String>,
    vehicle: Option<String>,
    joined_at: DateTime<Utc>,
    wait_seconds: i64,
}

/// `GET /v1/admin/queues`: active queue zones with their current FIFO driver lineups.
async fn list_queues(
    State(st): State<AppState>,
    headers: HeaderMap,
) -> Result<Json<Vec<QueueZoneView>>, ApiError> {
    require_admin(&st, &headers).await?;

    // Prune drivers whose location pings went quiet.
    let _ = sqlx::query("DELETE FROM queue_entries WHERE last_seen < now() - interval '2 minutes'")
        .execute(&st.pool)
        .await;

    let zones: Vec<ZoneRow> = sqlx::query_as(
        "SELECT id, name, kind, lat, lng, radius_m
         FROM queue_zones
         WHERE active
         ORDER BY name ASC",
    )
    .fetch_all(&st.pool)
    .await?;

    let entries: Vec<EntryRow> = sqlx::query_as(
        "SELECT e.zone_id, e.driver_id,
                trim(concat_ws(' ', u.first_name, u.last_name)) AS name,
                v.plate,
                NULLIF(trim(concat_ws(' ', v.color, v.make, v.model)), '') AS vehicle,
                e.joined_at,
                GREATEST(extract(epoch FROM now() - e.joined_at)::bigint, 0) AS wait_seconds
         FROM queue_entries e
         JOIN users u ON u.id = e.driver_id
         LEFT JOIN vehicles v ON v.driver_id = e.driver_id AND v.active
         ORDER BY e.zone_id, e.joined_at ASC",
    )
    .fetch_all(&st.pool)
    .await?;

    let mut out = Vec::with_capacity(zones.len());
    for z in zones {
        let mut drivers = Vec::new();
        for e in entries.iter().filter(|e| e.zone_id == z.id) {
            let pos = drivers.len() + 1;
            drivers.push(QueueDriverView {
                driver_id: e.driver_id,
                name: if e.name.is_empty() { "Driver".into() } else { e.name.clone() },
                plate: e.plate.clone(),
                vehicle: e.vehicle.clone(),
                position: pos,
                joined_at: e.joined_at,
                wait_seconds: e.wait_seconds,
            });
        }
        out.push(QueueZoneView {
            id: z.id,
            name: z.name,
            kind: z.kind,
            lat: z.lat,
            lng: z.lng,
            radius_m: z.radius_m,
            drivers,
        });
    }

    Ok(Json(out))
}

#[derive(Deserialize)]
pub struct CreateQueueReq {
    name: String,
    #[serde(default = "default_kind")]
    kind: String,
    lat: f64,
    lng: f64,
    #[serde(default = "default_radius")]
    radius_m: i32,
}

fn default_kind() -> String {
    "rank".into()
}
fn default_radius() -> i32 {
    300
}

/// `POST /v1/admin/queues`: creates a new geofenced airport or taxi-rank queue zone.
async fn create_queue(
    State(st): State<AppState>,
    headers: HeaderMap,
    Json(req): Json<CreateQueueReq>,
) -> Result<(StatusCode, Json<QueueZoneView>), ApiError> {
    let admin = require_admin(&st, &headers).await?;
    let name: String = req.name.split_whitespace().collect::<Vec<_>>().join(" ");
    if name.is_empty() || name.chars().count() > 80 {
        return Err(ApiError::BadRequest("invalid_queue_name"));
    }
    if !matches!(req.kind.as_str(), "airport" | "rank" | "event" | "station") {
        return Err(ApiError::BadRequest("invalid_queue_kind"));
    }
    if !req.lat.is_finite() || !req.lng.is_finite() || req.lat.abs() > 85.0 || req.lng.abs() > 180.0 {
        return Err(ApiError::BadRequest("invalid_location"));
    }
    let radius_m = req.radius_m.clamp(50, 5000);
    let id = Uuid::now_v7();

    sqlx::query(
        "INSERT INTO queue_zones (id, name, kind, lat, lng, radius_m)
         VALUES ($1, $2, $3, $4, $5, $6)",
    )
    .bind(id)
    .bind(&name)
    .bind(&req.kind)
    .bind(req.lat)
    .bind(req.lng)
    .bind(radius_m)
    .execute(&st.pool)
    .await?;
    invalidate_zone_cache();

    audit(
        &st,
        admin.id,
        "queue.created",
        "queue_zone",
        id,
        &format!("Created {} queue \"{name}\" ({radius_m} m)", req.kind),
        None,
    )
    .await;

    Ok((
        StatusCode::CREATED,
        Json(QueueZoneView {
            id,
            name,
            kind: req.kind,
            lat: req.lat,
            lng: req.lng,
            radius_m,
            drivers: Vec::new(),
        }),
    ))
}

/// `DELETE /v1/admin/queues/{id}`: removes a queue zone and its current lineup.
async fn delete_queue(
    State(st): State<AppState>,
    headers: HeaderMap,
    Path(id): Path<Uuid>,
) -> Result<StatusCode, ApiError> {
    let admin = require_admin(&st, &headers).await?;
    let name: Option<String> = sqlx::query_scalar(
        "DELETE FROM queue_zones WHERE id = $1 RETURNING name",
    )
    .bind(id)
    .fetch_optional(&st.pool)
    .await?;
    let Some(name) = name else {
        return Err(ApiError::NotFound("queue_not_found"));
    };
    invalidate_zone_cache();
    audit(
        &st,
        admin.id,
        "queue.deleted",
        "queue_zone",
        id,
        &format!("Removed queue \"{name}\""),
        None,
    )
    .await;
    Ok(StatusCode::NO_CONTENT)
}

/// Updates a driver's membership in all active geofenced queues based on their current GPS fix.
/// Uses the in-memory zone cache so drivers outside every zone skip Postgres completely.
pub(crate) async fn sync_driver(st: &AppState, driver: Uuid, lat: f64, lng: f64, eligible: bool) {
    if !eligible {
        leave_all(st, driver).await;
        return;
    }
    let zones = cached_zones(st).await;
    let inside = matching_zone_ids(&zones, lat, lng);
    if inside.is_empty() {
        if queued_drivers().remove(&driver).is_some() {
            let _ = sqlx::query("DELETE FROM queue_entries WHERE driver_id = $1")
                .bind(driver)
                .execute(&st.pool)
                .await;
        }
        return;
    }
    let res = sqlx::query(
        "WITH removed AS (
             DELETE FROM queue_entries
             WHERE driver_id = $1 AND NOT (zone_id = ANY($2))
         )
         INSERT INTO queue_entries (zone_id, driver_id, joined_at, last_seen)
         SELECT z, $1, now(), now() FROM unnest($2::uuid[]) AS z
         ON CONFLICT (zone_id, driver_id) DO UPDATE SET last_seen = now()",
    )
    .bind(driver)
    .bind(&inside)
    .execute(&st.pool)
    .await;
    match res {
        Ok(_) => {
            queued_drivers().insert(driver);
        }
        Err(err) => {
            tracing::warn!(error = ?err, %driver, "queue sync failed");
        }
    }
}

/// Returns FIFO-ordered driver IDs waiting in any active queue zone that covers `(pickup_lat, pickup_lng)`.
/// Zero DB queries when the pickup is outside all cached queue zones.
pub(crate) async fn fifo_candidates(st: &AppState, pickup_lat: f64, pickup_lng: f64) -> Vec<Uuid> {
    let zones = cached_zones(st).await;
    let matching = matching_zone_ids(&zones, pickup_lat, pickup_lng);
    if matching.is_empty() {
        return Vec::new();
    }
    sqlx::query_scalar::<_, Uuid>(
        "SELECT driver_id
         FROM queue_entries
         WHERE zone_id = ANY($1)
           AND last_seen >= now() - interval '2 minutes'
         ORDER BY joined_at ASC
         LIMIT 50",
    )
    .bind(&matching)
    .fetch_all(&st.pool)
    .await
    .unwrap_or_default()
}

/// Removes a driver from all queues (when going offline or accepting a ride).
pub(crate) async fn leave_all(st: &AppState, driver: Uuid) {
    queued_drivers().remove(&driver);
    let _ = sqlx::query("DELETE FROM queue_entries WHERE driver_id = $1")
        .bind(driver)
        .execute(&st.pool)
        .await;
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn matching_zone_ids_checks_geofence_radius() {
        let airport = Uuid::now_v7();
        let station = Uuid::now_v7();
        let zones = vec![
            CachedZone {
                id: airport,
                lat: -37.0082,
                lng: 174.7850,
                radius_m: 500,
            },
            CachedZone {
                id: station,
                lat: -36.8442,
                lng: 174.7685,
                radius_m: 200,
            },
        ];
        let hit = matching_zone_ids(&zones, -37.0085, 174.7852);
        assert_eq!(hit, vec![airport]);
        let miss = matching_zone_ids(&zones, -37.0182, 174.7850);
        assert!(miss.is_empty());
        let hit_station = matching_zone_ids(&zones, -36.8443, 174.7686);
        assert_eq!(hit_station, vec![station]);
    }
}
