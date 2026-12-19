//! Worldwide fare pricing by place: Country -> State -> City -> H3 zone, like Uber's city and
//! zone pricing. The most specific rule wins, per product: a zone rule beats its city, a city
//! beats its state, a state beats its country. A level with no rule of its own inherits.
//!
//! Admin API (all under `/v1/admin/pricing`):
//! - `GET countries`, `GET countries/{iso}/states`, `GET states/{id}/cities`: place lists
//!   (GeoNames, loaded by `scripts/load_geonames.sh`), with how many rules sit under each.
//! - `GET place?level=&id=`: the place's Google boundary id and bounds, looked up once and kept,
//!   so the dashboard can highlight it with Google's boundary layers.
//! - `GET cities/{id}/zones`: the H3 cells (resolution 7, about 5 km²) covering the city.
//! - `GET rule?country=&state=&city=&zone=`: the price in force at the deepest level given, and
//!   where it comes from. `PUT rule` saves one (or many zones at once), `POST rule/reset` makes a
//!   level inherit again. Both need a reason and land in the audit log. Nothing is deleted.
//!
//! Quotes call [`rates_at`] to find the rule for a pickup.

use axum::{
    extract::{Path, Query, State},
    http::HeaderMap,
    routing::{get, post},
    Json, Router,
};
use h3o::{CellIndex, LatLng as H3LatLng, Resolution};
use redis::AsyncCommands;
use serde::{Deserialize, Serialize};
use sqlx::FromRow;
use uuid::Uuid;

use crate::{
    admin::{audit, require_admin},
    error::ApiError,
    geo::google::{self, GeoBounds, LatLng},
    AppState,
};

/// Zone size for pricing. Surge uses smaller cells (resolution 8); a pricing zone is the size of
/// a neighbourhood so a city has hundreds, not thousands.
pub const ZONE_RESOLUTION: Resolution = Resolution::Seven;
/// Most zones returned for one city.
const MAX_ZONES: usize = 4000;

pub fn router() -> Router<AppState> {
    Router::new()
        .route("/v1/admin/maps-config", get(maps_config))
        .route("/v1/admin/pricing/countries", get(countries))
        .route("/v1/admin/pricing/countries/{iso}/states", get(states))
        .route("/v1/admin/pricing/states/{id}/cities", get(cities))
        .route("/v1/admin/pricing/cities/{id}/zones", get(zones))
        .route("/v1/admin/pricing/place", get(place))
        .route("/v1/admin/pricing/rule", get(get_rule).put(put_rule))
        .route("/v1/admin/pricing/rule/reset", post(reset_rule))
}

fn maps_key(st: &AppState) -> Result<&str, ApiError> {
    st.cfg.google_maps_api_key.as_deref().ok_or(ApiError::Unavailable("maps_unavailable"))
}

#[derive(Serialize)]
struct MapsConfig {
    api_key: String,
}

async fn maps_config(State(st): State<AppState>, headers: HeaderMap) -> Result<Json<MapsConfig>, ApiError> {
    require_admin(&st, &headers).await?;
    Ok(Json(MapsConfig { api_key: maps_key(&st)?.to_string() }))
}

// ---------- place lists ----------

#[derive(Deserialize)]
struct Search {
    q: Option<String>,
}

fn pattern(q: &Option<String>) -> Option<String> {
    q.as_deref()
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .map(|s| format!("%{}%", s.replace('\\', "").replace('%', "").replace('_', "")))
}

#[derive(Serialize, FromRow)]
struct CountryItem {
    iso: String,
    name: String,
    currency: Option<String>,
    population: i64,
    /// This country has a rule of its own.
    has_rule: bool,
    /// Rules on its states, cities and zones.
    rules_below: i64,
}

async fn countries(State(st): State<AppState>, headers: HeaderMap, Query(s): Query<Search>) -> Result<Json<Vec<CountryItem>>, ApiError> {
    require_admin(&st, &headers).await?;
    let rows = sqlx::query_as::<_, CountryItem>(
        "SELECT c.iso, c.name, c.currency, c.population,
                EXISTS (SELECT 1 FROM geo_pricing_rules g WHERE g.active AND g.scope_level = 'country' AND g.country_iso = c.iso) AS has_rule,
                (SELECT count(*) FROM geo_pricing_rules g WHERE g.active AND g.scope_level <> 'country' AND g.country_iso = c.iso) AS rules_below
         FROM geo_countries c
         WHERE $1::text IS NULL OR c.name ILIKE $1 OR c.iso = upper(trim('%' FROM $1))
         ORDER BY c.name",
    )
    .bind(pattern(&s.q))
    .fetch_all(&st.pool)
    .await?;
    Ok(Json(rows))
}

#[derive(Serialize, FromRow)]
struct StateItem {
    id: String,
    name: String,
    population: i64,
    city_count: i64,
    has_rule: bool,
    rules_below: i64,
}

async fn states(
    State(st): State<AppState>,
    headers: HeaderMap,
    Path(iso): Path<String>,
    Query(s): Query<Search>,
) -> Result<Json<Vec<StateItem>>, ApiError> {
    require_admin(&st, &headers).await?;
    let rows = sqlx::query_as::<_, StateItem>(
        "SELECT s.id, s.name, s.population,
                (SELECT count(*) FROM geo_cities c WHERE c.state_id = s.id) AS city_count,
                EXISTS (SELECT 1 FROM geo_pricing_rules g WHERE g.active AND g.scope_level = 'state' AND g.state_id = s.id) AS has_rule,
                (SELECT count(*) FROM geo_pricing_rules g WHERE g.active AND g.scope_level IN ('city', 'zone') AND g.state_id = s.id) AS rules_below
         FROM geo_states s
         WHERE s.country_iso = upper($1) AND ($2::text IS NULL OR s.name ILIKE $2)
         ORDER BY s.name",
    )
    .bind(iso.trim())
    .bind(pattern(&s.q))
    .fetch_all(&st.pool)
    .await?;
    Ok(Json(rows))
}

#[derive(Serialize, FromRow)]
struct CityItem {
    id: i64,
    name: String,
    population: i64,
    lat: f64,
    lng: f64,
    has_rule: bool,
    rules_below: i64,
}

async fn cities(
    State(st): State<AppState>,
    headers: HeaderMap,
    Path(state): Path<String>,
    Query(s): Query<Search>,
) -> Result<Json<Vec<CityItem>>, ApiError> {
    require_admin(&st, &headers).await?;
    // Biggest first: the cities an operator prices first are at the top.
    let rows = sqlx::query_as::<_, CityItem>(
        "SELECT c.geoname_id AS id, c.name, c.population, c.lat, c.lng,
                EXISTS (SELECT 1 FROM geo_pricing_rules g WHERE g.active AND g.scope_level = 'city' AND g.city_geoname_id = c.geoname_id) AS has_rule,
                (SELECT count(*) FROM geo_pricing_rules g WHERE g.active AND g.scope_level = 'zone' AND g.city_geoname_id = c.geoname_id) AS rules_below
         FROM geo_cities c
         WHERE c.state_id = $1 AND ($2::text IS NULL OR c.name ILIKE $2 OR c.ascii_name ILIKE $2)
         ORDER BY c.population DESC, c.name
         LIMIT 1000",
    )
    .bind(state.trim())
    .bind(pattern(&s.q))
    .fetch_all(&st.pool)
    .await?;
    Ok(Json(rows))
}

// ---------- boundaries ----------

#[derive(Serialize, Clone)]
pub struct Place {
    level: String,
    id: String,
    name: String,
    /// Google's id for the boundary: style it on the matching boundary layer to highlight it.
    google_place_id: Option<String>,
    center_lat: f64,
    center_lng: f64,
    bounds: Option<GeoBounds>,
}

#[derive(Deserialize)]
struct PlaceQuery {
    level: String,
    id: String,
}

#[derive(FromRow)]
struct PlaceRow {
    name: String,
    google_place_id: Option<String>,
    center_lat: Option<f64>,
    center_lng: Option<f64>,
    west: Option<f64>,
    south: Option<f64>,
    east: Option<f64>,
    north: Option<f64>,
    resolved_at: Option<chrono::DateTime<chrono::Utc>>,
    /// A point inside the place to reverse geocode from: its biggest city.
    probe_lat: Option<f64>,
    probe_lng: Option<f64>,
}

impl PlaceRow {
    fn bounds(&self) -> Option<GeoBounds> {
        Some(GeoBounds { west: self.west?, south: self.south?, east: self.east?, north: self.north? })
    }
}

async fn place(State(st): State<AppState>, headers: HeaderMap, Query(q): Query<PlaceQuery>) -> Result<Json<Place>, ApiError> {
    require_admin(&st, &headers).await?;
    Ok(Json(resolve(&st, &q.level, q.id.trim()).await?))
}

/// The place with its Google boundary id and bounds, looking them up the first time.
pub async fn resolve(st: &AppState, level: &str, id: &str) -> Result<Place, ApiError> {
    let (sql, result_type) = match level {
        "country" => (
            "SELECT p.name, p.google_place_id, p.center_lat, p.center_lng, p.west, p.south, p.east, p.north, p.resolved_at,
                    c.lat AS probe_lat, c.lng AS probe_lng
             FROM geo_countries p
             LEFT JOIN LATERAL (SELECT lat, lng FROM geo_cities WHERE country_iso = p.iso ORDER BY population DESC LIMIT 1) c ON true
             WHERE p.iso = upper($1)",
            "country",
        ),
        "state" => (
            "SELECT p.name, p.google_place_id, p.center_lat, p.center_lng, p.west, p.south, p.east, p.north, p.resolved_at,
                    c.lat AS probe_lat, c.lng AS probe_lng
             FROM geo_states p
             LEFT JOIN LATERAL (SELECT lat, lng FROM geo_cities WHERE state_id = p.id ORDER BY population DESC LIMIT 1) c ON true
             WHERE p.id = $1",
            "administrative_area_level_1",
        ),
        "city" => (
            "SELECT p.name, p.google_place_id, p.lat AS center_lat, p.lng AS center_lng, p.west, p.south, p.east, p.north, p.resolved_at,
                    p.lat AS probe_lat, p.lng AS probe_lng
             FROM geo_cities p WHERE p.geoname_id = $1::bigint",
            "locality|administrative_area_level_3|administrative_area_level_2",
        ),
        _ => return Err(ApiError::BadRequest("invalid_level")),
    };
    if level == "city" && id.parse::<i64>().is_err() {
        return Err(ApiError::NotFound("place_not_found"));
    }
    let row = sqlx::query_as::<_, PlaceRow>(sql)
        .bind(id)
        .fetch_optional(&st.pool)
        .await?
        .ok_or(ApiError::NotFound("place_not_found"))?;

    let mut out = Place {
        level: level.into(),
        id: id.into(),
        name: row.name.clone(),
        google_place_id: row.google_place_id.clone(),
        center_lat: row.center_lat.or(row.probe_lat).unwrap_or(0.0),
        center_lng: row.center_lng.or(row.probe_lng).unwrap_or(0.0),
        bounds: row.bounds(),
    };
    if row.resolved_at.is_some() && row.google_place_id.is_some() {
        return Ok(out);
    }
    let (Some(lat), Some(lng)) = (row.probe_lat, row.probe_lng) else {
        return Ok(out);
    };
    let key = maps_key(st)?;
    let areas = google::areas_at(&st.http, key, LatLng { lat, lng }, result_type).await?;
    // For cities prefer the locality, then the smallest admin area Google has for it.
    let order = result_type.split('|').collect::<Vec<_>>();
    let best = order.iter().find_map(|t| areas.iter().find(|a| a.kind == *t));
    if let Some(a) = best {
        out.google_place_id = Some(a.place_id.clone());
        out.bounds = a.bounds.clone().or(out.bounds);
        if level != "city" {
            out.center_lat = a.center.lat;
            out.center_lng = a.center.lng;
        }
    }
    let b = out.bounds.clone();
    let update = match level {
        "country" => "UPDATE geo_countries SET google_place_id = $2, center_lat = $3, center_lng = $4, west = $5, south = $6, east = $7, north = $8, resolved_at = now() WHERE iso = upper($1)",
        "state" => "UPDATE geo_states SET google_place_id = $2, center_lat = $3, center_lng = $4, west = $5, south = $6, east = $7, north = $8, resolved_at = now() WHERE id = $1",
        // A city keeps its GeoNames centre; $3/$4 are only referenced so the binds line up.
        _ => "UPDATE geo_cities SET google_place_id = $2, west = $5, south = $6, east = $7, north = $8, resolved_at = now()
              WHERE geoname_id = $1::bigint AND ($3::float8 IS NULL OR $4::float8 IS NULL OR true)",
    };
    sqlx::query(update)
        .bind(id)
        .bind(&out.google_place_id)
        .bind(out.center_lat)
        .bind(out.center_lng)
        .bind(b.as_ref().map(|b| b.west))
        .bind(b.as_ref().map(|b| b.south))
        .bind(b.as_ref().map(|b| b.east))
        .bind(b.as_ref().map(|b| b.north))
        .execute(&st.pool)
        .await?;
    Ok(out)
}

// ---------- zones ----------

#[derive(Serialize)]
struct Zone {
    h3_index: String,
    center_lat: f64,
    center_lng: f64,
    /// [lat, lng] corners.
    boundary: Vec<[f64; 2]>,
    has_rule: bool,
}

/// Every resolution-7 cell whose centre is inside the bounds, nearest the centre first.
pub fn cells_in(center: LatLng, b: &GeoBounds) -> Vec<CellIndex> {
    let Ok(c) = H3LatLng::new(center.lat, center.lng) else { return Vec::new() };
    let origin = c.to_cell(ZONE_RESOLUTION);
    // Cell centres are about 2.1 km apart at resolution 7; ring count to reach the far corner.
    let km_lat = (b.north - b.south).abs() * 111.0;
    let km_lng = (b.east - b.west).abs() * 111.0 * center.lat.to_radians().cos().abs();
    let k = ((km_lat.max(km_lng) / 2.0) / 2.1).ceil() as u32 + 1;
    let disk: Vec<CellIndex> = origin.grid_disk(k.min(70));
    disk.into_iter()
        .filter(|cell| {
            let ll = H3LatLng::from(*cell);
            ll.lat() >= b.south && ll.lat() <= b.north && ll.lng() >= b.west && ll.lng() <= b.east
        })
        .take(MAX_ZONES)
        .collect()
}

async fn zones(State(st): State<AppState>, headers: HeaderMap, Path(city): Path<i64>) -> Result<Json<Vec<Zone>>, ApiError> {
    require_admin(&st, &headers).await?;
    let p = resolve(&st, "city", &city.to_string()).await?;
    let center = LatLng { lat: p.center_lat, lng: p.center_lng };
    // No bounds from Google: a 10 km square around the centre.
    let b = p.bounds.clone().unwrap_or(GeoBounds {
        west: center.lng - 0.06,
        south: center.lat - 0.05,
        east: center.lng + 0.06,
        north: center.lat + 0.05,
    });
    // City limits are often tighter than where riders are picked up, so cover the outskirts too:
    // a third more on every side, and at least 3 km.
    let pad_lat = ((b.north - b.south) / 3.0).max(0.027);
    let pad_lng = ((b.east - b.west) / 3.0).max(0.027 / center.lat.to_radians().cos().abs().max(0.1));
    let b = GeoBounds { west: b.west - pad_lng, south: b.south - pad_lat, east: b.east + pad_lng, north: b.north + pad_lat };
    let cells = cells_in(center, &b);
    let priced: Vec<String> = sqlx::query_scalar(
        "SELECT h3_index FROM geo_pricing_rules WHERE active AND scope_level = 'zone' AND h3_index = ANY($1)",
    )
    .bind(cells.iter().map(|c| c.to_string()).collect::<Vec<_>>())
    .fetch_all(&st.pool)
    .await?;
    Ok(Json(
        cells
            .into_iter()
            .map(|cell| {
                let ll = H3LatLng::from(cell);
                let hex = cell.to_string();
                Zone {
                    has_rule: priced.contains(&hex),
                    center_lat: ll.lat(),
                    center_lng: ll.lng(),
                    boundary: cell.boundary().iter().map(|v| [v.lat(), v.lng()]).collect(),
                    h3_index: hex,
                }
            })
            .collect(),
    ))
}

// ---------- rules ----------

/// Where a price applies: the path down the hierarchy. The deepest given level is the target.
#[derive(Deserialize, Clone)]
struct Scope {
    country: String,
    state: Option<String>,
    city: Option<i64>,
    zone: Option<String>,
}

struct Target {
    level: &'static str,
    country: String,
    state: Option<String>,
    city: Option<i64>,
    zone: Option<String>,
}

impl Scope {
    fn target(&self) -> Result<Target, ApiError> {
        let country = self.country.trim().to_ascii_uppercase();
        let state = self.state.as_deref().map(str::trim).filter(|s| !s.is_empty()).map(String::from);
        let zone = self.zone.as_deref().map(str::trim).filter(|s| !s.is_empty()).map(String::from);
        if let Some(z) = &zone {
            let cell: CellIndex = z.parse().map_err(|_| ApiError::BadRequest("invalid_zone"))?;
            if cell.resolution() != ZONE_RESOLUTION {
                return Err(ApiError::BadRequest("invalid_zone"));
            }
        }
        let level = match (&state, self.city, &zone) {
            (Some(_), Some(_), Some(_)) => "zone",
            (Some(_), Some(_), None) => "city",
            (Some(_), None, None) => "state",
            (None, None, None) => "country",
            _ => return Err(ApiError::BadRequest("invalid_scope")),
        };
        Ok(Target { level, country, state, city: self.city, zone })
    }
}

#[derive(Serialize, Deserialize, FromRow, Clone)]
pub struct Card {
    product_id: String,
    #[serde(default)]
    product_name: String,
    base_cents: i32,
    per_km_cents: i32,
    per_min_cents: i32,
    minimum_cents: i32,
    booking_fee_cents: i32,
    wait_per_min_cents: i32,
    wait_grace_secs: i32,
    cancel_fee_cents: i32,
    cancel_grace_secs: i32,
    no_show_wait_secs: i32,
    long_pickup_after_secs: i32,
    active: bool,
}

#[derive(Serialize, Clone)]
pub struct Rules {
    max_surge: f64,
    service_fee_bps: i32,
    cancel_fee_max_bps: i32,
    fare_rounding_minor: i32,
    timezone: String,
    reprice_over_pct: i32,
    dropoff_radius_m: i32,
    arrive_radius_m: i32,
    destination_uses_per_day: i32,
}

/// Market fields are optional in requests so older admin clients keep working; omitted fields
/// preserve the existing rule's value on update and fall back to the defaults on insert.
#[derive(Deserialize)]
struct RulesInput {
    max_surge: f64,
    service_fee_bps: i32,
    cancel_fee_max_bps: i32,
    fare_rounding_minor: i32,
    #[serde(default)]
    timezone: Option<String>,
    #[serde(default)]
    reprice_over_pct: Option<i32>,
    #[serde(default)]
    dropoff_radius_m: Option<i32>,
    #[serde(default)]
    arrive_radius_m: Option<i32>,
    #[serde(default)]
    destination_uses_per_day: Option<i32>,
}

#[derive(Serialize)]
struct Source {
    /// "country" | "state" | "city" | "zone" | "none".
    level: String,
    name: String,
}

#[derive(Serialize)]
struct RuleRes {
    level: &'static str,
    currency: String,
    /// The target level has a rule of its own.
    own: bool,
    /// Where the prices shown come from (the target itself when `own`).
    source: Source,
    rules: Rules,
    rates: Vec<Card>,
    updated_at: Option<chrono::DateTime<chrono::Utc>>,
}

#[derive(FromRow)]
struct RuleRow {
    id: Uuid,
    scope_level: String,
    max_surge: f64,
    service_fee_bps: i32,
    cancel_fee_max_bps: i32,
    fare_rounding_minor: i32,
    timezone: String,
    reprice_over_pct: i32,
    dropoff_radius_m: i32,
    arrive_radius_m: i32,
    destination_uses_per_day: i32,
    updated_at: chrono::DateTime<chrono::Utc>,
}

const CARD_COLS: &str = "p.id AS product_id, p.name AS product_name,
    COALESCE(f.base_cents, 0) AS base_cents, COALESCE(f.per_km_cents, 0) AS per_km_cents,
    COALESCE(f.per_min_cents, 0) AS per_min_cents, COALESCE(f.minimum_cents, 0) AS minimum_cents,
    COALESCE(f.booking_fee_cents, 0) AS booking_fee_cents, COALESCE(f.wait_per_min_cents, 0) AS wait_per_min_cents,
    COALESCE(f.wait_grace_secs, 120) AS wait_grace_secs, COALESCE(f.cancel_fee_cents, 0) AS cancel_fee_cents,
    COALESCE(f.cancel_grace_secs, 180) AS cancel_grace_secs, COALESCE(f.no_show_wait_secs, 300) AS no_show_wait_secs,
    COALESCE(f.long_pickup_after_secs, 600) AS long_pickup_after_secs, COALESCE(f.active, false) AS active";

/// Rules along the path, most specific first.
async fn chain(st: &AppState, t: &Target) -> Result<Vec<RuleRow>, ApiError> {
    Ok(sqlx::query_as::<_, RuleRow>(
        "SELECT id, scope_level, max_surge, service_fee_bps, cancel_fee_max_bps, fare_rounding_minor,
                timezone, reprice_over_pct, dropoff_radius_m, arrive_radius_m, destination_uses_per_day, updated_at
         FROM geo_pricing_rules
         WHERE active AND (
              (scope_level = 'zone' AND h3_index = $4)
           OR (scope_level = 'city' AND city_geoname_id = $3)
           OR (scope_level = 'state' AND state_id = $2)
           OR (scope_level = 'country' AND country_iso = $1))
         ORDER BY CASE scope_level WHEN 'zone' THEN 0 WHEN 'city' THEN 1 WHEN 'state' THEN 2 ELSE 3 END",
    )
    .bind(&t.country)
    .bind(&t.state)
    .bind(t.city)
    .bind(&t.zone)
    .fetch_all(&st.pool)
    .await?)
}

async fn level_name(st: &AppState, t: &Target, level: &str) -> Result<String, ApiError> {
    let name: Option<String> = match level {
        "country" => sqlx::query_scalar("SELECT name FROM geo_countries WHERE iso = $1").bind(&t.country).fetch_optional(&st.pool).await?,
        "state" => sqlx::query_scalar("SELECT name FROM geo_states WHERE id = $1").bind(&t.state).fetch_optional(&st.pool).await?,
        "city" => sqlx::query_scalar("SELECT name FROM geo_cities WHERE geoname_id = $1").bind(t.city).fetch_optional(&st.pool).await?,
        _ => t.zone.clone().map(|z| format!("Zone {z}")),
    };
    Ok(name.unwrap_or_default())
}

async fn currency_of(st: &AppState, iso: &str) -> Result<String, ApiError> {
    let c: Option<Option<String>> = sqlx::query_scalar("SELECT currency FROM geo_countries WHERE iso = $1").bind(iso).fetch_optional(&st.pool).await?;
    c.flatten().filter(|c| c.len() == 3).ok_or(ApiError::NotFound("place_not_found"))
}

async fn get_rule(State(st): State<AppState>, headers: HeaderMap, Query(scope): Query<Scope>) -> Result<Json<RuleRes>, ApiError> {
    require_admin(&st, &headers).await?;
    Ok(Json(rule_at(&st, &scope.target()?).await?))
}

async fn rule_at(st: &AppState, t: &Target) -> Result<RuleRes, ApiError> {
    let currency = currency_of(st, &t.country).await?;
    let rules = chain(st, t).await?;
    if let Some(r) = rules.first() {
        let rates = sqlx::query_as::<_, Card>(&format!(
            "SELECT {CARD_COLS} FROM ride_products p LEFT JOIN geo_fare_rates f ON f.product_id = p.id AND f.rule_id = $1 ORDER BY p.sort_order"
        ))
        .bind(r.id)
        .fetch_all(&st.pool)
        .await?;
        return Ok(RuleRes {
            level: t.level,
            currency,
            own: r.scope_level == t.level,
            source: Source { level: r.scope_level.clone(), name: level_name(st, t, &r.scope_level).await? },
            rules: Rules {
                max_surge: r.max_surge,
                service_fee_bps: r.service_fee_bps,
                cancel_fee_max_bps: r.cancel_fee_max_bps,
                fare_rounding_minor: r.fare_rounding_minor,
                timezone: r.timezone.clone(),
                reprice_over_pct: r.reprice_over_pct,
                dropoff_radius_m: r.dropoff_radius_m,
                arrive_radius_m: r.arrive_radius_m,
                destination_uses_per_day: r.destination_uses_per_day,
            },
            rates,
            updated_at: Some(r.updated_at),
        });
    }
    // Nothing set on this path yet: show an empty card with sensible market defaults.
    let rates = sqlx::query_as::<_, Card>(&format!(
        "SELECT {CARD_COLS} FROM ride_products p LEFT JOIN geo_fare_rates f ON false ORDER BY p.sort_order"
    ))
    .fetch_all(&st.pool)
    .await?;
    let rules = Rules {
        max_surge: 2.0,
        service_fee_bps: 2000,
        cancel_fee_max_bps: 10000,
        fare_rounding_minor: 1,
        timezone: "UTC".into(),
        reprice_over_pct: 25,
        dropoff_radius_m: 500,
        arrive_radius_m: 320,
        destination_uses_per_day: 2,
    };
    Ok(RuleRes {
        level: t.level,
        currency,
        own: false,
        source: Source { level: "none".into(), name: String::new() },
        rules,
        rates,
        updated_at: None,
    })
}

#[derive(Deserialize)]
struct PutRule {
    #[serde(flatten)]
    scope: Scope,
    /// Zone level only: apply the same prices to all these zones of the city at once.
    #[serde(default)]
    zones: Vec<String>,
    rules: RulesInput,
    rates: Vec<Card>,
    reason: String,
}

fn check(rules: &RulesInput, rates: &[Card]) -> Result<(), ApiError> {
    let ok_rules = (1.0..=5.0).contains(&rules.max_surge)
        && (0..=5000).contains(&rules.service_fee_bps)
        && (0..=10000).contains(&rules.cancel_fee_max_bps)
        && (1..=100_000).contains(&rules.fare_rounding_minor);
    let ok_market = rules.timezone.as_deref().is_none_or(|tz| {
        let tz = tz.trim();
        !tz.is_empty() && tz.parse::<chrono_tz::Tz>().is_ok()
    }) && rules.reprice_over_pct.is_none_or(|v| (5..=200).contains(&v))
        && rules.dropoff_radius_m.is_none_or(|v| (50..=5_000).contains(&v))
        && rules.arrive_radius_m.is_none_or(|v| (50..=2_000).contains(&v))
        && rules.destination_uses_per_day.is_none_or(|v| (0..=100).contains(&v));
    if !ok_rules || !ok_market {
        return Err(ApiError::BadRequest("invalid_pricing_rules"));
    }
    let money_max = 100_000_000; // 1,000,000.00 in any currency's minor unit
    let secs_max = 3 * 3600;
    for c in rates {
        let money = [c.base_cents, c.per_km_cents, c.per_min_cents, c.minimum_cents, c.booking_fee_cents, c.wait_per_min_cents, c.cancel_fee_cents];
        let secs = [c.wait_grace_secs, c.cancel_grace_secs, c.no_show_wait_secs, c.long_pickup_after_secs];
        if money.iter().any(|v| !(0..=money_max).contains(v)) || secs.iter().any(|v| !(0..=secs_max).contains(v)) {
            return Err(ApiError::BadRequest("invalid_rate_card"));
        }
    }
    Ok(())
}

async fn put_rule(State(st): State<AppState>, headers: HeaderMap, Json(req): Json<PutRule>) -> Result<Json<RuleRes>, ApiError> {
    let admin = require_admin(&st, &headers).await?;
    let reason = req.reason.trim();
    if reason.is_empty() {
        return Err(ApiError::BadRequest("reason_required"));
    }
    check(&req.rules, &req.rates)?;
    let target = req.scope.target()?;
    let currency = currency_of(&st, &target.country).await?;

    // Many zones at once: one rule per zone, same prices.
    let mut zones: Vec<Option<String>> = vec![target.zone.clone()];
    if target.level == "zone" {
        for z in &req.zones {
            let z = z.trim().to_string();
            let cell: CellIndex = z.parse().map_err(|_| ApiError::BadRequest("invalid_zone"))?;
            if cell.resolution() != ZONE_RESOLUTION {
                return Err(ApiError::BadRequest("invalid_zone"));
            }
            if !zones.contains(&Some(z.clone())) {
                zones.push(Some(z));
            }
        }
        if zones.len() > MAX_ZONES {
            return Err(ApiError::BadRequest("too_many_zones"));
        }
    }
    // The Google boundary id is what a pickup is matched on at quote time (countries also match
    // by ISO code from reverse geocoding, so territories without a probe city still work).
    let resolved_place = match target.level {
        "state" => Some(resolve(&st, "state", target.state.as_deref().unwrap_or_default()).await?),
        "city" => Some(resolve(&st, "city", &target.city.unwrap_or_default().to_string()).await?),
        "country" => Some(resolve(&st, "country", &target.country).await?),
        _ => None,
    };
    let place_id = resolved_place.as_ref().and_then(|p| p.google_place_id.clone());
    if matches!(target.level, "state" | "city") && place_id.is_none() {
        return Err(ApiError::Unavailable("boundary_not_found"));
    }
    let state_name = match &target.state {
        Some(s) => sqlx::query_scalar::<_, String>("SELECT name FROM geo_states WHERE id = $1 AND country_iso = $2")
            .bind(s)
            .bind(&target.country)
            .fetch_optional(&st.pool)
            .await?
            .ok_or(ApiError::NotFound("place_not_found"))?,
        None => String::new(),
    };
    let city_name = match target.city {
        Some(c) => sqlx::query_scalar::<_, String>("SELECT name FROM geo_cities WHERE geoname_id = $1 AND state_id = $2")
            .bind(c)
            .bind(&target.state)
            .fetch_optional(&st.pool)
            .await?
            .ok_or(ApiError::NotFound("place_not_found"))?,
        None => String::new(),
    };

    let conflict = match target.level {
        "country" => "(country_iso) WHERE scope_level = 'country'",
        "state" => "(state_id) WHERE scope_level = 'state'",
        "city" => "(city_geoname_id) WHERE scope_level = 'city'",
        _ => "(h3_index) WHERE scope_level = 'zone'",
    };
    let mut tx = st.pool.begin().await?;
    let mut first_id = None;
    for zone in &zones {
        let timezone = req.rules.timezone.as_deref().map(str::trim);
        let id: Uuid = sqlx::query_scalar(&format!(
            "INSERT INTO geo_pricing_rules (scope_level, country_iso, state_id, state_name, city_geoname_id, city_name, h3_index,
                 place_id, currency, max_surge, service_fee_bps, cancel_fee_max_bps, fare_rounding_minor,
                 timezone, reprice_over_pct, dropoff_radius_m, arrive_radius_m, destination_uses_per_day, active, updated_by)
             VALUES ($1, $2, $3, $4, $5, $6, COALESCE($7, ''), $8, $9, $10, $11, $12, $13,
                 COALESCE($15::text, 'UTC'), COALESCE($16::int, 25), COALESCE($17::int, 500),
                 COALESCE($18::int, 320), COALESCE($19::int, 2), true, $14)
             ON CONFLICT {conflict} DO UPDATE SET
                 active = true, place_id = COALESCE(EXCLUDED.place_id, geo_pricing_rules.place_id), currency = EXCLUDED.currency,
                 state_id = EXCLUDED.state_id, state_name = EXCLUDED.state_name,
                 city_geoname_id = EXCLUDED.city_geoname_id, city_name = EXCLUDED.city_name,
                 max_surge = EXCLUDED.max_surge, service_fee_bps = EXCLUDED.service_fee_bps,
                 cancel_fee_max_bps = EXCLUDED.cancel_fee_max_bps, fare_rounding_minor = EXCLUDED.fare_rounding_minor,
                 timezone = COALESCE($15::text, geo_pricing_rules.timezone),
                 reprice_over_pct = COALESCE($16::int, geo_pricing_rules.reprice_over_pct),
                 dropoff_radius_m = COALESCE($17::int, geo_pricing_rules.dropoff_radius_m),
                 arrive_radius_m = COALESCE($18::int, geo_pricing_rules.arrive_radius_m),
                 destination_uses_per_day = COALESCE($19::int, geo_pricing_rules.destination_uses_per_day),
                 updated_by = EXCLUDED.updated_by, updated_at = now()
             RETURNING id"
        ))
        .bind(target.level)
        .bind(&target.country)
        .bind(&target.state)
        .bind(&state_name)
        .bind(target.city)
        .bind(&city_name)
        .bind(zone)
        .bind(&place_id)
        .bind(&currency)
        .bind(req.rules.max_surge)
        .bind(req.rules.service_fee_bps)
        .bind(req.rules.cancel_fee_max_bps)
        .bind(req.rules.fare_rounding_minor)
        .bind(admin.id)
        .bind(timezone)
        .bind(req.rules.reprice_over_pct)
        .bind(req.rules.dropoff_radius_m)
        .bind(req.rules.arrive_radius_m)
        .bind(req.rules.destination_uses_per_day)
        .fetch_one(&mut *tx)
        .await?;
        first_id.get_or_insert(id);
        for c in &req.rates {
            sqlx::query(
                "INSERT INTO geo_fare_rates (rule_id, product_id, base_cents, per_km_cents, per_min_cents, minimum_cents,
                     booking_fee_cents, wait_per_min_cents, wait_grace_secs, cancel_fee_cents, cancel_grace_secs,
                     no_show_wait_secs, long_pickup_after_secs, active)
                 SELECT $1, id, $3, $4, $5, $6, $7, $8, $9, $10, $11, $12, $13, $14 FROM ride_products WHERE id = $2
                 ON CONFLICT (rule_id, product_id) DO UPDATE SET
                     base_cents = EXCLUDED.base_cents, per_km_cents = EXCLUDED.per_km_cents, per_min_cents = EXCLUDED.per_min_cents,
                     minimum_cents = EXCLUDED.minimum_cents, booking_fee_cents = EXCLUDED.booking_fee_cents,
                     wait_per_min_cents = EXCLUDED.wait_per_min_cents, wait_grace_secs = EXCLUDED.wait_grace_secs,
                     cancel_fee_cents = EXCLUDED.cancel_fee_cents, cancel_grace_secs = EXCLUDED.cancel_grace_secs,
                     no_show_wait_secs = EXCLUDED.no_show_wait_secs, long_pickup_after_secs = EXCLUDED.long_pickup_after_secs,
                     active = EXCLUDED.active, updated_at = now()",
            )
            .bind(id)
            .bind(&c.product_id)
            .bind(c.base_cents)
            .bind(c.per_km_cents)
            .bind(c.per_min_cents)
            .bind(c.minimum_cents)
            .bind(c.booking_fee_cents)
            .bind(c.wait_per_min_cents)
            .bind(c.wait_grace_secs)
            .bind(c.cancel_fee_cents)
            .bind(c.cancel_grace_secs)
            .bind(c.no_show_wait_secs)
            .bind(c.long_pickup_after_secs)
            .bind(c.active)
            .execute(&mut *tx)
            .await?;
        }
    }
    tx.commit().await?;

    let name = level_name(&st, &target, target.level).await?;
    let what = if zones.len() > 1 { format!("{} zones in {city_name}", zones.len()) } else { name.clone() };
    audit(&st, admin.id, "pricing.rule_saved", "geo_pricing_rule", first_id.unwrap_or_default(), &format!("Set prices for {what}"), Some(reason)).await;
    // Notify waitlisted riders when a place or H3 zones have at least one active product.
    if req.rates.iter().any(|c| c.active) {
        let launch_label = if target.level == "zone" && !city_name.is_empty() { city_name.clone() } else { name };
        let active_zones: Vec<String> = zones.into_iter().flatten().collect();
        let launch_bounds = resolved_place.and_then(|p| p.bounds);
        crate::safety::notify_launch_for_rule(st.clone(), launch_label, launch_bounds, active_zones);
    }
    Ok(Json(rule_at(&st, &target).await?))
}

#[derive(Deserialize)]
struct ResetReq {
    #[serde(flatten)]
    scope: Scope,
    #[serde(default)]
    zones: Vec<String>,
    reason: String,
}

/// Stops a level's own prices so it inherits from the level above again. The rule is kept,
/// switched off, for the record.
async fn reset_rule(State(st): State<AppState>, headers: HeaderMap, Json(req): Json<ResetReq>) -> Result<Json<RuleRes>, ApiError> {
    let admin = require_admin(&st, &headers).await?;
    let reason = req.reason.trim();
    if reason.is_empty() {
        return Err(ApiError::BadRequest("reason_required"));
    }
    let t = req.scope.target()?;
    let mut zones: Vec<String> = req.zones.iter().map(|z| z.trim().to_string()).collect();
    zones.extend(t.zone.clone());
    let ids: Vec<Uuid> = sqlx::query_scalar(
        "UPDATE geo_pricing_rules SET active = false, updated_by = $6, updated_at = now()
         WHERE active AND scope_level = $1 AND CASE scope_level
             WHEN 'country' THEN country_iso = $2
             WHEN 'state' THEN state_id = $3
             WHEN 'city' THEN city_geoname_id = $4
             ELSE h3_index = ANY($5) END
         RETURNING id",
    )
    .bind(t.level)
    .bind(&t.country)
    .bind(&t.state)
    .bind(t.city)
    .bind(&zones)
    .bind(admin.id)
    .fetch_all(&st.pool)
    .await?;
    if let Some(first) = ids.first() {
        let name = if ids.len() > 1 { format!("{} zones", ids.len()) } else { level_name(&st, &t, t.level).await? };
        audit(&st, admin.id, "pricing.rule_reset", "geo_pricing_rule", *first, &format!("{name} inherits prices again"), Some(reason)).await;
    }
    Ok(Json(rule_at(&st, &t).await?))
}

// ---------- quotes ----------

/// One product's price at a pickup, from the most specific rule that sets it.
#[derive(Debug, Clone, FromRow)]
pub struct GeoRate {
    pub rule_id: Uuid,
    pub product_id: String,
    pub name: String,
    pub seats: i32,
    pub description: String,
    pub base_cents: i32,
    pub per_km_cents: i32,
    pub per_min_cents: i32,
    pub minimum_cents: i32,
    pub booking_fee_cents: i32,
    pub rounding_minor: i32,
}

/// Google boundary ids containing a point, cached per zone cell for 30 days (boundaries rarely
/// move, and this keeps it to one Geocoding call per ~5 km² a month).
#[derive(Default, Serialize, Deserialize)]
struct ResolvedPoint {
    country_iso: Option<String>,
    place_ids: Vec<String>,
}

/// Google boundary ids and ISO-2 country code containing a point, cached per zone cell for
/// 30 days (boundaries rarely move, and this keeps it to one Geocoding call per ~5 km² a month).
/// Empty results are never cached so transient ZERO_RESULTS responses cannot poison a cell.
async fn resolve_point_at(st: &AppState, at: LatLng) -> Result<ResolvedPoint, ApiError> {
    let Ok(ll) = H3LatLng::new(at.lat, at.lng) else { return Ok(ResolvedPoint::default()) };
    let cell = ll.to_cell(ZONE_RESOLUTION);
    // v3: JSON payload storing both country_iso and Google boundary place_ids.
    let key = format!("nova:geo:places:v3:{cell}");
    let mut redis = st.redis.clone();
    if let Some(hit) = redis.get::<_, Option<String>>(&key).await? {
        if let Ok(parsed) = serde_json::from_str::<ResolvedPoint>(&hit) {
            return Ok(parsed);
        }
    }
    let areas = google::areas_at(
        &st.http,
        maps_key(st)?,
        at,
        "country|administrative_area_level_1|administrative_area_level_2|administrative_area_level_3|locality",
    )
    .await?;
    let country_iso = areas.iter().find_map(|a| a.country_iso.clone());
    let place_ids: Vec<String> = areas.into_iter().map(|a| a.place_id).collect();
    let resolved = ResolvedPoint { country_iso, place_ids };
    if !resolved.place_ids.is_empty() || resolved.country_iso.is_some() {
        if let Ok(encoded) = serde_json::to_string(&resolved) {
            let _: () = redis.set_ex(&key, encoded, 30 * 24 * 3600).await?;
        }
    }
    Ok(resolved)
}

/// ISO-2 country code for a point (cached 30 days per H3 cell), used to bias place autocomplete.
pub async fn country_at(st: &AppState, at: LatLng) -> Result<Option<String>, ApiError> {
    Ok(resolve_point_at(st, at).await?.country_iso)
}

#[derive(FromRow)]
struct MatchedRule {
    id: Uuid,
    currency: String,
    max_surge: f64,
    destination_uses_per_day: i32,
    timezone: String,
}

/// Active pricing rules matching a pickup, most specific first. A zone matches its H3 cell; a
/// city/state matches its Google place id; a country matches by Google place id or ISO-2 code.
async fn matched_rules(st: &AppState, at: LatLng) -> Result<Vec<MatchedRule>, ApiError> {
    let (any, has_place_rules): (bool, bool) = sqlx::query_as(
        "SELECT COALESCE(bool_or(true), false), COALESCE(bool_or(scope_level <> 'zone'), false)
         FROM geo_pricing_rules WHERE active",
    )
    .fetch_one(&st.pool)
    .await?;
    if !any {
        return Ok(Vec::new());
    }
    let zone = H3LatLng::new(at.lat, at.lng).ok().map(|ll| ll.to_cell(ZONE_RESOLUTION).to_string());
    // Zone rules need no geocode; only places (city/state/country) need reverse geocoding.
    let resolved = if has_place_rules { resolve_point_at(st, at).await? } else { ResolvedPoint::default() };
    Ok(sqlx::query_as::<_, MatchedRule>(
        "SELECT id, currency, max_surge, destination_uses_per_day, timezone
         FROM geo_pricing_rules
         WHERE active AND (
              (scope_level = 'zone' AND h3_index = $1)
           OR (scope_level <> 'zone' AND place_id = ANY($2))
           OR (scope_level = 'country' AND $3::text IS NOT NULL AND country_iso = $3))
         ORDER BY CASE scope_level WHEN 'zone' THEN 0 WHEN 'city' THEN 1 WHEN 'state' THEN 2 ELSE 3 END",
    )
    .bind(zone)
    .bind(&resolved.place_ids)
    .bind(&resolved.country_iso)
    .fetch_all(&st.pool)
    .await?)
}

/// The prices in force at a pickup, or `None` when no active rule covers it (outside service).
pub struct PickupPricing {
    pub currency: String,
    /// Lowest surge cap among all active rules covering the pickup.
    pub surge_cap: f64,
    pub rates: Vec<GeoRate>,
}

pub async fn rates_at(st: &AppState, at: LatLng) -> Result<Option<PickupPricing>, ApiError> {
    let matched = matched_rules(st, at).await?;
    let Some(top) = matched.first() else { return Ok(None) };
    let surge_cap = matched.iter().map(|r| r.max_surge).reduce(f64::min).unwrap_or(1.0).max(1.0);
    let ids: Vec<Uuid> = matched.iter().map(|r| r.id).collect();
    // Join all rate rows (including active = false) before DISTINCT ON so a more specific rule
    // turning a product off properly overrides an ancestor rule that offers it.
    let rates = sqlx::query_as::<_, GeoRate>(
        "SELECT * FROM (
             SELECT DISTINCT ON (p.id) g.id AS rule_id, p.id AS product_id, p.name, p.seats, p.description,
                    f.base_cents, f.per_km_cents, f.per_min_cents, f.minimum_cents, f.booking_fee_cents,
                    g.fare_rounding_minor AS rounding_minor, f.active, p.sort_order
             FROM geo_pricing_rules g
             JOIN geo_fare_rates f ON f.rule_id = g.id
             JOIN ride_products p ON p.id = f.product_id
             WHERE g.id = ANY($1) AND g.currency = $2
             ORDER BY p.id, CASE g.scope_level WHEN 'zone' THEN 0 WHEN 'city' THEN 1 WHEN 'state' THEN 2 ELSE 3 END
         ) r WHERE r.active ORDER BY r.sort_order",
    )
    .bind(&ids)
    .bind(&top.currency)
    .fetch_all(&st.pool)
    .await?;
    Ok(Some(PickupPricing { currency: top.currency.clone(), surge_cap, rates }))
}

/// Market policy from the most specific rule covering a point (e.g. driver destination limit).
pub struct MarketInfo {
    pub timezone: String,
    pub destination_uses_per_day: i32,
}

pub async fn market_at(st: &AppState, at: LatLng) -> Result<Option<MarketInfo>, ApiError> {
    let matched = matched_rules(st, at).await?;
    Ok(matched.first().map(|r| MarketInfo {
        timezone: r.timezone.clone(),
        destination_uses_per_day: r.destination_uses_per_day,
    }))
}

/// Lowest surge cap among the rules covering a point; `None` when no rule covers it.
pub async fn surge_cap_at(st: &AppState, at: LatLng) -> Result<Option<f64>, ApiError> {
    let matched = matched_rules(st, at).await?;
    Ok(matched.iter().map(|r| r.max_surge).reduce(f64::min))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn zones_cover_the_city_bounds() {
        // Amritsar, about 20 x 20 km.
        let b = GeoBounds { west: 74.78, south: 31.56, east: 74.98, north: 31.72 };
        let cells = cells_in(LatLng { lat: 31.634, lng: 74.872 }, &b);
        // ~350 km² / ~5.2 km² per cell.
        assert!(cells.len() > 50 && cells.len() < 120, "{}", cells.len());
        assert!(cells.iter().all(|c| c.resolution() == ZONE_RESOLUTION));
    }

    #[test]
    fn scope_picks_the_deepest_level() {
        let s = |state: Option<&str>, city: Option<i64>, zone: Option<&str>| Scope {
            country: "in".into(),
            state: state.map(String::from),
            city,
            zone: zone.map(String::from),
        };
        assert_eq!(s(None, None, None).target().unwrap().level, "country");
        assert_eq!(s(Some("IN.23"), None, None).target().unwrap().level, "state");
        assert_eq!(s(Some("IN.23"), Some(1278710), None).target().unwrap().level, "city");
        let zone = H3LatLng::new(31.63, 74.87).unwrap().to_cell(ZONE_RESOLUTION).to_string();
        assert_eq!(s(Some("IN.23"), Some(1278710), Some(&zone)).target().unwrap().level, "zone");
        assert!(s(None, Some(1), None).target().is_err());
        // Surge-size cells are not pricing zones.
        let small = H3LatLng::new(31.63, 74.87).unwrap().to_cell(Resolution::Eight).to_string();
        assert!(s(Some("IN.23"), Some(1278710), Some(&small)).target().is_err());
    }
}
