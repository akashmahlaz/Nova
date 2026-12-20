//! Ratings and tips after a trip, both ways, like Uber.
//!
//! `POST /v1/rides/{id}/rating` with `{"stars":1-5,"tags":[..],"comment":"..","tip_cents":0}`.
//! The server works out from the ride whether the caller is its rider (rating the driver) or its
//! driver (rating the rider). Each side rates once; a tip can only come from the rider and goes to
//! the driver in full (no service fee), added to the trip's driver earnings.
//! `GET /v1/rides/{id}/rating` returns what the caller already sent, so the app doesn't ask twice.
//! `GET /v1/me/rating` is the caller's own average over the last 500 ratings received.

use axum::{
    extract::{Path, State},
    http::HeaderMap,
    routing::get,
    Json, Router,
};
use serde::{Deserialize, Serialize};
use serde_json::json;
use uuid::Uuid;

use crate::{auth::require_user_id, error::ApiError, geo::rate_limit, AppState};

/// Ratings can be sent this long after the trip ends.
const RATE_WITHIN_DAYS: i32 = 7;
/// Tips can be added this long after the trip ends (Uber: 72 hours).
const TIP_WITHIN_HOURS: i32 = 72;
/// A tip may not exceed the fare (guards against a typo like 5000 for 50.00).
const TIP_MAX_SHARE_OF_FARE: i64 = 1;
/// Ratings counted in an average.
const AVERAGE_OVER: i64 = 500;

pub fn router() -> Router<AppState> {
    Router::new()
        .route("/v1/rides/{id}/rating", get(mine).post(rate))
        .route("/v1/me/rating", get(my_average))
}

#[derive(Deserialize)]
pub struct RateReq {
    stars: i16,
    #[serde(default)]
    tags: Vec<String>,
    comment: Option<String>,
    #[serde(default)]
    tip_cents: i64,
}

#[derive(Serialize)]
pub struct RatingRes {
    stars: i16,
    tags: Vec<String>,
    comment: Option<String>,
    tip_cents: i64,
    currency: String,
}

struct Trip {
    role: &'static str,
    /// Who booked and pays.
    payer: Uuid,
    ratee: Uuid,
    driver: Uuid,
    currency: String,
    fare_cents: i64,
    tip_cents: i64,
    can_rate: bool,
    can_tip: bool,
}

async fn trip(st: &AppState, user: Uuid, ride: Uuid) -> Result<Trip, ApiError> {
    let row: Option<(Uuid, Option<Uuid>, Option<Uuid>, String, String, i64, i32, bool, bool)> = sqlx::query_as(&format!(
        "SELECT rider_id, passenger_user_id, driver_id, status, currency, fare_cents, tip_cents,
                completed_at > now() - make_interval(days => {RATE_WITHIN_DAYS}) AS can_rate,
                completed_at > now() - make_interval(hours => {TIP_WITHIN_HOURS}) AS can_tip
         FROM rides WHERE id = $1"
    ))
    .bind(ride)
    .fetch_optional(&st.pool)
    .await?;
    let Some((rider, passenger, driver, status, currency, fare_cents, tip, can_rate, can_tip)) = row else {
        return Err(ApiError::NotFound("ride_not_found"));
    };
    let Some(driver) = driver else { return Err(ApiError::NotFound("ride_not_found")) };
    let role = if user == driver {
        "driver"
    } else if user == rider || passenger == Some(user) {
        "rider"
    } else {
        return Err(ApiError::NotFound("ride_not_found"));
    };
    if status != "completed" {
        return Err(ApiError::Conflict("ride_not_completed"));
    }
    // The rider rates the driver; the driver rates whoever booked (the account that pays).
    let ratee = if role == "rider" { driver } else { rider };
    Ok(Trip { role, payer: rider, ratee, driver, currency, fare_cents, tip_cents: tip as i64, can_rate, can_tip })
}

async fn rate(
    State(st): State<AppState>,
    headers: HeaderMap,
    Path(id): Path<Uuid>,
    Json(req): Json<RateReq>,
) -> Result<Json<RatingRes>, ApiError> {
    let user = require_user_id(&st, &headers)?;
    rate_limit(&st, "rate_trip", user, 20, 60).await?;
    let t = trip(&st, user, id).await?;
    if !(1..=5).contains(&req.stars) {
        return Err(ApiError::BadRequest("invalid_rating"));
    }
    let mut tags: Vec<String> = req
        .tags
        .iter()
        .map(|t| t.trim().chars().take(40).collect::<String>())
        .filter(|t| !t.is_empty())
        .collect();
    tags.sort();
    tags.dedup();
    tags.truncate(10);
    let comment = req.comment.as_deref().map(str::trim).filter(|c| !c.is_empty()).map(|c| c.chars().take(500).collect::<String>());
    if req.tip_cents < 0 || (req.tip_cents > 0 && t.role != "rider") {
        return Err(ApiError::BadRequest("invalid_tip"));
    }
    if req.tip_cents > 0 && (!t.can_tip || t.tip_cents > 0) {
        return Err(ApiError::Conflict("tip_closed"));
    }
    if req.tip_cents > t.fare_cents * TIP_MAX_SHARE_OF_FARE {
        return Err(ApiError::BadRequest("tip_too_large"));
    }
    if !t.can_rate && !(req.tip_cents > 0 && t.can_tip) {
        return Err(ApiError::Conflict("rating_closed"));
    }
    let rated: bool = sqlx::query_scalar("SELECT EXISTS (SELECT 1 FROM ride_ratings WHERE ride_id = $1 AND rater_role = $2)")
        .bind(id)
        .bind(t.role)
        .fetch_one(&st.pool)
        .await?;
    let tip_only = rated && t.role == "rider" && req.tip_cents > 0 && t.tip_cents == 0 && t.can_tip;
    if rated && !tip_only {
        return Err(ApiError::Conflict("already_rated"));
    }
    // Real money: the tip is charged to the payer's saved card before it's recorded (cash rides
    // too, like Uber's in-app tips). `charge_tip` checks for an already-succeeded tip payment so
    // it can't double-charge.
    if req.tip_cents > 0 {
        if !crate::payments::takes_cards(&st, &t.currency) {
            return Err(ApiError::Unavailable("payments_unavailable"));
        }
        crate::payments::charge_tip(&st, t.payer, id, req.tip_cents, &t.currency).await?;
    }

    let mut tx = st.pool.begin().await?;
    if !tip_only {
        let inserted = sqlx::query(
            "INSERT INTO ride_ratings (ride_id, rater_role, rater_id, ratee_id, stars, comment)
             VALUES ($1, $2, $3, $4, $5, $6) ON CONFLICT DO NOTHING",
        )
        .bind(id)
        .bind(t.role)
        .bind(user)
        .bind(t.ratee)
        .bind(req.stars)
        .bind(&comment)
        .execute(&mut *tx)
        .await?;
        if inserted.rows_affected() == 0 {
            return Err(ApiError::Conflict("already_rated"));
        }
        for tag in &tags {
            sqlx::query("INSERT INTO ride_rating_tags (ride_id, rater_role, tag) VALUES ($1, $2, $3)")
                .bind(id)
                .bind(t.role)
                .bind(tag)
                .execute(&mut *tx)
                .await?;
        }
    }
    if req.tip_cents > 0 {
        sqlx::query(
            "UPDATE rides SET tip_cents = $2, tipped_at = now(),
                 driver_earnings_cents = COALESCE(driver_earnings_cents, fare_cents) + $2, updated_at = now()
             WHERE id = $1 AND tip_cents = 0",
        )
        .bind(id)
        .bind(req.tip_cents as i32)
        .execute(&mut *tx)
        .await?;
    }
    tx.commit().await?;

    if req.tip_cents > 0 {
        let st2 = st.clone();
        tokio::spawn(async move {
            if let Err(e) = crate::payments::transfer_due(&st2, id).await {
                tracing::warn!(ride = %id, error = ?e, "tip transfer failed; the retry job will try again");
            }
        });
        let tip_label = crate::payments::money(req.tip_cents, &t.currency);
        crate::account::notify(
            &st,
            t.driver,
            "driver",
            "trip",
            "tip_received",
            &format!("You received a {tip_label} tip"),
            "100% of your tip goes directly to your earnings.",
            Some(id),
        )
        .await;
        st.hub.send(t.driver, json!({ "type": "tip", "ride_id": id, "tip_cents": req.tip_cents, "currency": t.currency }));
    }
    Ok(Json(RatingRes { stars: req.stars, tags, comment, tip_cents: req.tip_cents, currency: t.currency }))
}

async fn mine(State(st): State<AppState>, headers: HeaderMap, Path(id): Path<Uuid>) -> Result<Json<Option<RatingRes>>, ApiError> {
    let user = require_user_id(&st, &headers)?;
    let t = trip(&st, user, id).await?;
    let row: Option<(i16, Option<String>)> =
        sqlx::query_as("SELECT stars, comment FROM ride_ratings WHERE ride_id = $1 AND rater_role = $2")
            .bind(id)
            .bind(t.role)
            .fetch_optional(&st.pool)
            .await?;
    let Some((stars, comment)) = row else { return Ok(Json(None)) };
    let tags: Vec<String> = sqlx::query_scalar("SELECT tag FROM ride_rating_tags WHERE ride_id = $1 AND rater_role = $2 ORDER BY tag")
        .bind(id)
        .bind(t.role)
        .fetch_all(&st.pool)
        .await?;
    let tip_cents = if t.role == "rider" { t.tip_cents } else { 0 };
    Ok(Json(Some(RatingRes { stars, tags, comment, tip_cents, currency: t.currency })))
}

#[derive(Serialize)]
pub struct Average {
    /// Average stars, two decimals; null until the first rating.
    average: Option<f64>,
    count: i64,
}

async fn my_average(State(st): State<AppState>, headers: HeaderMap) -> Result<Json<Average>, ApiError> {
    let user = require_user_id(&st, &headers)?;
    Ok(Json(average(&st, user).await?))
}

pub(crate) async fn average(st: &AppState, user: Uuid) -> Result<Average, ApiError> {
    let (avg, count): (Option<f64>, i64) = sqlx::query_as(
        "SELECT round(avg(stars)::numeric, 2)::float8, count(*) FROM (
             SELECT stars FROM ride_ratings WHERE ratee_id = $1 ORDER BY created_at DESC LIMIT $2
         ) r",
    )
    .bind(user)
    .bind(AVERAGE_OVER)
    .fetch_one(&st.pool)
    .await?;
    Ok(Average { average: avg, count })
}
