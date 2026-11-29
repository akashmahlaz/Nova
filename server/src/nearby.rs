//! Cars on the rider's map before booking, like Uber's home screen.
//!
//! `GET /v1/drivers/nearby?lat=..&lng=..` returns up to 15 free drivers within 5 km: a position,
//! a heading (so the car icon points the way it's driving) and the ride types each can take, plus
//! the nearest car's estimated minutes per ride type for "3 min" on Ride options.
//!
//! Only drivers who are online, still reporting and not on a trip are shown, so an offline
//! driver's last position (often home) is never exposed. Driver ids are not sent: each car gets a
//! daily token that's stable enough for the app to animate it between polls but can't be linked
//! to an account. Apps poll every few seconds while the map is visible.
//!
//! The candidate set comes from the H3 index (see `drivers::nearby_cell_keys`): a `grid_disk` of
//! res-8 cells around the rider and one `SUNION`, so the cost depends on the search area, not on
//! how many drivers are online. Exact distances and heartbeats are then checked on real data.

use std::collections::HashMap;

use axum::{
    extract::{Query, State},
    http::HeaderMap,
    routing::get,
    Json, Router,
};
use chrono::Utc;
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};
use uuid::Uuid;

use crate::{
    auth::require_user_id,
    drivers,
    error::ApiError,
    geo::rate_limit,
    AppState,
};

const RADIUS_KM: f64 = 5.0;
const MAX_CARS: usize = 15;
/// Road distance is longer than the straight line; city average for ETA estimates.
const ROAD_FACTOR: f64 = 1.35;
/// Average city driving speed for the estimate, in metres per second (~23 km/h).
const CITY_SPEED_MPS: f64 = 6.5;
/// Time for the driver to accept and set off.
const ACCEPT_SECS: f64 = 45.0;

pub fn router() -> Router<AppState> {
    Router::new().route("/v1/drivers/nearby", get(nearby))
}

#[derive(Deserialize)]
pub struct NearbyQuery {
    lat: f64,
    lng: f64,
}

#[derive(Serialize)]
pub struct Car {
    /// Stable for the day, not the driver's id.
    id: String,
    lat: f64,
    lng: f64,
    /// Degrees clockwise from north, when the driver's phone reported one.
    heading: Option<f64>,
    products: Vec<String>,
}

#[derive(Serialize)]
pub struct NearbyRes {
    cars: Vec<Car>,
    /// Ride type -> estimated seconds for the nearest free car of that type to reach the rider.
    /// Missing when no car of that type is nearby.
    eta_seconds: HashMap<String, i64>,
}

/// A driver found by the H3 query, before product/eligibility filtering.
struct NearbyCandidate {
    driver: Uuid,
    /// Straight-line metres from the rider (the ETA adds the road factor).
    metres: f64,
    lat: f64,
    lng: f64,
    heading: Option<f64>,
}

async fn nearby(State(st): State<AppState>, headers: HeaderMap, Query(q): Query<NearbyQuery>) -> Result<Json<NearbyRes>, ApiError> {
    let user = require_user_id(&st, &headers)?;
    // ~ every 3 s while the map is open.
    rate_limit(&st, "nearby_cars", user, 40, 60).await?;
    if !(-90.0..=90.0).contains(&q.lat) || !(-180.0..=180.0).contains(&q.lng) {
        return Err(ApiError::BadRequest("invalid_location"));
    }

    let mut redis = st.redis.clone();
    // H3 grid_disk around the rider: one SUNION over the res-8 cells covering the radius, instead
    // of a geohash range scan over every online driver. Cell sets are square-ish, so the exact
    // radius is applied below on real coordinates.
    let keys = drivers::nearby_cell_keys(q.lat, q.lng, RADIUS_KM).ok_or(ApiError::BadRequest("invalid_location"))?;
    let mut members: Vec<String> = redis::cmd("SUNION").arg(&keys).query_async(&mut redis).await?;
    // Cold index (fresh deploy, flushed Redis): fall back to the geohash index so the home map is
    // never blank while drivers' first pings refill the cells.
    if members.is_empty() {
        members = redis::cmd("GEOSEARCH")
            .arg(drivers::ONLINE_KEY)
            .arg("FROMLONLAT").arg(q.lng).arg(q.lat)
            .arg("BYRADIUS").arg(RADIUS_KM).arg("km")
            .arg("ASC").arg("COUNT").arg(MAX_CARS * 3)
            .query_async(&mut redis)
            .await?;
    }
    let mut seen_ids = std::collections::HashSet::new();
    let candidates: Vec<Uuid> = members
        .iter()
        .filter_map(|id| Uuid::parse_str(id).ok())
        .filter(|id| seen_ids.insert(*id))
        .collect();
    if candidates.is_empty() {
        return Ok(Json(NearbyRes { cars: Vec::new(), eta_seconds: HashMap::new() }));
    }

    // Still reporting (heartbeat), the latest fix for position and heading.
    let mut pipe = redis::pipe();
    for id in &candidates {
        pipe.cmd("EXISTS").arg(drivers::seen_key(*id));
        pipe.cmd("GET").arg(drivers::loc_key(*id));
    }
    let replies: Vec<redis::Value> = pipe.query_async(&mut redis).await?;
    let mut found: Vec<NearbyCandidate> = Vec::new();
    for (i, id) in candidates.iter().enumerate() {
        let seen: bool = redis::from_redis_value(replies[i * 2].clone()).unwrap_or(false);
        if !seen {
            continue;
        }
        let raw: Option<String> = redis::from_redis_value(replies[i * 2 + 1].clone()).unwrap_or(None);
        let Some(raw) = raw.as_deref() else { continue };
        let Some((lat, lng)) = drivers::lat_lng_of(raw) else { continue };
        let metres = drivers::haversine_m((q.lat, q.lng), (lat, lng));
        if metres > RADIUS_KM * 1000.0 {
            continue;
        }
        found.push(NearbyCandidate { driver: *id, metres, lat, lng, heading: drivers::heading_of(raw) });
    }
    // Nearest first, and only the closest few matter for "3 min away".
    found.sort_by(|a, b| a.metres.total_cmp(&b.metres));
    found.truncate(MAX_CARS * 3);
    if found.is_empty() {
        return Ok(Json(NearbyRes { cars: Vec::new(), eta_seconds: HashMap::new() }));
    }
    let alive: Vec<Uuid> = found.iter().map(|c| c.driver).collect();

    // Not on a trip, and the ride types each has switched on.
    let rows: Vec<(Uuid, Vec<String>)> = sqlx::query_as(
        "SELECT dp.driver_id, array_agg(dp.product_id ORDER BY p.sort_order)
         FROM driver_products dp
         JOIN ride_products p ON p.id = dp.product_id
         WHERE dp.driver_id = ANY($1) AND dp.enabled
           AND NOT EXISTS (SELECT 1 FROM rides r WHERE r.driver_id = dp.driver_id
                           AND r.status IN ('accepted', 'arriving', 'in_progress'))
         GROUP BY dp.driver_id",
    )
    .bind(&alive)
    .fetch_all(&st.pool)
    .await?;
    let products: HashMap<Uuid, Vec<String>> = rows.into_iter().collect();

    let day = Utc::now().format("%Y-%m-%d").to_string();
    let mut cars = Vec::new();
    let mut eta_seconds: HashMap<String, i64> = HashMap::new();
    for car in found {
        let Some(types) = products.get(&car.driver) else { continue };
        let eta = (car.metres * ROAD_FACTOR / CITY_SPEED_MPS + ACCEPT_SECS).round() as i64;
        for t in types {
            eta_seconds.entry(t.clone()).and_modify(|e| *e = (*e).min(eta)).or_insert(eta);
        }
        if cars.len() < MAX_CARS {
            cars.push(Car { id: token(&st, car.driver, &day), lat: car.lat, lng: car.lng, heading: car.heading, products: types.clone() });
        }
    }
    Ok(Json(NearbyRes { cars, eta_seconds }))
}

/// A per-day token for a car, keyed with the server secret so it can't be reversed to an id.
fn token(st: &AppState, driver: Uuid, day: &str) -> String {
    let mut h = Sha256::new();
    h.update(st.cfg.jwt_secret.as_bytes());
    h.update(driver.as_bytes());
    h.update(day.as_bytes());
    hex::encode(&h.finalize()[..8])
}
