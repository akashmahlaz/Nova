//! Dispatch: find a driver for every requested ride.
//!
//! One lightweight task per requested ride (spawned when it's booked, when a scheduled ride comes
//! due, when a driver drops it, and for every open request on server start):
//!
//!   1. Search online drivers in Redis GEO around the pickup, nearest first, in widening rings
//!      (3 km, then 6 km after 30 s, then 10 km after 60 s).
//!   2. Keep those with a live heartbeat, then ask Postgres which are eligible: approved, with an
//!      active car, taking this ride type, wheelchair-accessible when the rider needs it, not on a
//!      ride, not deciding another offer, and not already asked about this ride.
//!   3. Offer the ride to the nearest one for [OFFER_TTL_SECS] (pushed over the live socket and
//!      visible in `GET /v1/driver/state`). One driver at a time, so a rider never gets two cars.
//!   4. Accept is a single `UPDATE rides ... WHERE status = 'requested'` (see drivers::accept);
//!      decline/expiry moves on to the next driver.
//!   5. Nobody within [DISPATCH_TIMEOUT_SECS] -> `no_drivers`, and the rider is told.
//!
//! Every step re-reads the ride, so a cancel, an accept, or a restart is always respected. The
//! task holds no state that matters: the `ride_offers` table is the memory.

use std::{collections::HashSet, sync::Arc, time::Duration};

use chrono::{DateTime, Utc};
use dashmap::{mapref::entry::Entry, DashMap};
use serde_json::json;
use sqlx::FromRow;
use tokio::sync::Notify;
use uuid::Uuid;

use crate::{
    account::notify,
    drivers::{self, ONLINE_KEY},
    error::{is_unique_violation, ApiError},
    AppState,
};

/// Time a driver has to answer an offer (enough time to tap a background push and open the app).
pub const OFFER_TTL_SECS: i64 = 25;
/// Time a driver has to answer an admin-dispatched open/fallback offer.
pub const DISPATCH_OFFER_TTL_SECS: i64 = 35;
/// Time the driver an admin picked has to answer a dispatched job. Longer than a normal offer:
/// the admin may have just phoned them about it.
pub const ASSIGNED_OFFER_TTL_SECS: i64 = 60;
/// A request that nobody accepts in this time ends as `no_drivers`.
pub const DISPATCH_TIMEOUT_SECS: i64 = 120;
/// Search radius by seconds waited: (from, km).
const RINGS: [(i64, f64); 3] = [(0, 3.0), (30, 6.0), (60, 10.0)];
const MAX_CANDIDATES: usize = 50;
/// When nobody is free, look again this often (or sooner, when woken).
const IDLE_RETRY: Duration = Duration::from_secs(3);
/// Scheduled rides start looking for a driver this long before pickup time.
const SCHEDULED_LEAD_MINUTES: i64 = 10;

/// Running dispatch tasks, by ride. Waking one makes it re-check now instead of at its next tick.
#[derive(Clone, Default)]
pub struct Dispatch(Arc<DashMap<Uuid, Arc<Notify>>>);

impl Dispatch {
    pub fn wake(&self, ride: Uuid) {
        if let Some(n) = self.0.get(&ride) {
            n.notify_one();
        }
    }
}

/// Wakes every waiting ride (a driver just came online).
pub fn wake_all(st: &AppState) {
    for entry in st.dispatch.0.iter() {
        entry.value().notify_one();
    }
}

/// Starts dispatching a ride, unless a task already runs for it.
pub fn spawn(st: &AppState, ride: Uuid) {
    let notify = match st.dispatch.0.entry(ride) {
        Entry::Occupied(running) => {
            running.get().notify_one();
            return;
        }
        Entry::Vacant(slot) => slot.insert(Arc::new(Notify::new())).clone(),
    };
    let st = st.clone();
    tokio::spawn(async move {
        if let Err(err) = run(&st, ride, &notify).await {
            tracing::error!(error = ?err, %ride, "dispatch failed");
        }
        st.dispatch.0.remove(&ride);
    });
}

/// On start: pick up open requests (the server may have restarted mid-dispatch), and every 30 s
/// move scheduled rides that are coming due into dispatch.
pub fn spawn_background(st: AppState) {
    tokio::spawn(async move {
        match sqlx::query_scalar::<_, Uuid>("SELECT id FROM rides WHERE status = 'requested'")
            .fetch_all(&st.pool)
            .await
        {
            Ok(open) => {
                if !open.is_empty() {
                    tracing::info!(count = open.len(), "resuming dispatch for open requests");
                }
                for ride in open {
                    spawn(&st, ride);
                }
            }
            Err(err) => tracing::error!(error = ?err, "could not resume dispatch"),
        }
        let mut tick = tokio::time::interval(Duration::from_secs(30));
        loop {
            tick.tick().await;
            promote_scheduled(&st).await;
            resume_dispatched(&st).await;
        }
    });
}

/// Phone bookings have no rider app polling them, so nothing else would end one whose dispatch
/// task stopped. Restart dispatch for any that are waiting with no task; it ends them on timeout.
async fn resume_dispatched(st: &AppState) {
    let open: Vec<Uuid> = match sqlx::query_scalar(
        "SELECT id FROM rides WHERE status = 'requested' AND dispatched_by IS NOT NULL",
    )
    .fetch_all(&st.pool)
    .await
    {
        Ok(open) => open,
        Err(err) => {
            tracing::error!(error = ?err, "dispatched ride check failed");
            return;
        }
    };
    for ride in open {
        if !st.dispatch.0.contains_key(&ride) {
            tracing::warn!(%ride, "phone booking had no dispatch task; resuming");
            spawn(st, ride);
        }
    }
}

async fn promote_scheduled(st: &AppState) {
    let due: Vec<Uuid> = match sqlx::query_scalar(
        "SELECT id FROM rides WHERE status = 'scheduled' AND scheduled_at <= now() + make_interval(mins => $1)",
    )
    .bind(SCHEDULED_LEAD_MINUTES as i32)
    .fetch_all(&st.pool)
    .await
    {
        Ok(due) => due,
        Err(err) => {
            tracing::error!(error = ?err, "scheduled ride check failed");
            return;
        }
    };
    for ride in due {
        // Hold the fare first: no driver is sent for a card that can't pay.
        if let Err(err) = crate::payments::hold_scheduled(st, ride).await {
            if matches!(err, ApiError::Unavailable(_)) {
                // Stripe unreachable: try again next tick rather than cancel.
                tracing::warn!(%ride, "scheduled ride waiting: payment hold unavailable");
                continue;
            }
            let cancelled = sqlx::query(
                "UPDATE rides SET status = 'cancelled', cancel_reason = 'payment_failed', ended_at = now(), updated_at = now()
                 WHERE id = $1 AND status = 'scheduled'",
            )
            .bind(ride)
            .execute(&st.pool)
            .await;
            if matches!(cancelled, Ok(ref d) if d.rows_affected() == 1) {
                tracing::warn!(%ride, error = ?err, "scheduled ride cancelled: card hold failed");
                tell_riders(st, ride, "cancelled", Some(("payment_failed", "Your scheduled ride was cancelled".into(),
                    "We couldn't hold the fare on your card. Update your card in Wallet and book again.".into()))).await;
            }
            continue;
        }
        let moved = sqlx::query(
            "UPDATE rides SET status = 'requested', requested_at = now(), updated_at = now()
             WHERE id = $1 AND status = 'scheduled'",
        )
        .bind(ride)
        .execute(&st.pool)
        .await;
        match moved {
            Ok(done) if done.rows_affected() == 1 => {
                tracing::info!(%ride, "scheduled ride due; dispatching");
                tell_riders(st, ride, "requested", None).await;
                spawn(st, ride);
            }
            Ok(_) => {}
            // The rider is on another ride right now; try again next tick.
            Err(err) if is_unique_violation(&err) => tracing::warn!(%ride, "scheduled ride waiting: rider busy"),
            Err(err) => tracing::error!(error = ?err, %ride, "could not promote scheduled ride"),
        }
    }
}

#[derive(FromRow)]
struct Job {
    rider_id: Uuid,
    product_id: String,
    product_name: String,
    dropoff_name: String,
    pickup_lat: f64,
    pickup_lng: f64,
    requested_at: DateTime<Utc>,
    wheelchair: bool,
    dispatched_by: Option<Uuid>,
    /// Admin dispatch: the driver the admin chose, offered the ride before anyone else.
    assigned_driver_id: Option<Uuid>,
    dispatch_fallback: bool,
    /// Set once the chosen driver passed and the ride moved to the usual search.
    dispatch_fallback_at: Option<DateTime<Utc>>,
}

async fn load_job(st: &AppState, ride: Uuid) -> Result<Option<Job>, ApiError> {
    Ok(sqlx::query_as::<_, Job>(
        "SELECT r.rider_id, r.product_id, p.name AS product_name, r.dropoff_name, r.pickup_lat, r.pickup_lng,
                r.requested_at, r.needs_wheelchair AS wheelchair, r.dispatched_by,
                r.assigned_driver_id, r.dispatch_fallback, r.dispatch_fallback_at
         FROM rides r
         JOIN ride_products p ON p.id = r.product_id
         WHERE r.id = $1 AND r.status = 'requested' AND r.requested_at IS NOT NULL",
    )
    .bind(ride)
    .fetch_optional(&st.pool)
    .await?)
}

fn radius_km(waited_secs: i64) -> f64 {
    RINGS.iter().rev().find(|(from, _)| waited_secs >= *from).map(|(_, km)| *km).unwrap_or(RINGS[0].1)
}

async fn run(st: &AppState, ride: Uuid, notify: &Notify) -> Result<(), ApiError> {
    // Drivers skipped this round only (lock held elsewhere); real "asked" memory is ride_offers.
    let mut skip: HashSet<Uuid> = HashSet::new();
    loop {
        let Some(job) = load_job(st, ride).await? else {
            return Ok(()); // accepted, cancelled or expired
        };
        let waited = (Utc::now() - job.requested_at).num_seconds();
        if waited >= DISPATCH_TIMEOUT_SECS {
            // The chosen driver may have passed just before a restart, with the move to the usual
            // search not yet made: that move restarts the window, so make it before giving up.
            let pending = job.assigned_driver_id.filter(|_| job.dispatch_fallback && job.dispatch_fallback_at.is_none());
            if let Some(driver) = pending {
                if chosen_passed(st, ride, driver).await? {
                    after_pass(st, ride, &job, driver).await?;
                    continue;
                }
            }
            no_drivers(st, ride, &job).await?;
            return Ok(());
        }

        // Admin dispatch to a chosen driver: ask them first, once.
        if let Some(driver) = job.assigned_driver_id {
            match assigned_step(st, ride, &job, driver, notify).await? {
                Assigned::Done => continue,
                Assigned::Wait => {
                    tokio::select! {
                        _ = notify.notified() => {}
                        _ = tokio::time::sleep(IDLE_RETRY) => {}
                    }
                    continue;
                }
                Assigned::Search => {}
            }
        }

        let Some((driver, distance_m, eta_secs)) = next_driver(st, ride, &job, radius_km(waited), &skip).await? else {
            skip.clear();
            tokio::select! {
                _ = notify.notified() => {}
                _ = tokio::time::sleep(IDLE_RETRY) => {}
            }
            continue;
        };
        let ttl = if job.dispatched_by.is_some() { DISPATCH_OFFER_TTL_SECS } else { OFFER_TTL_SECS };
        if !lock_driver(st, driver, ride, ttl).await? {
            skip.insert(driver);
            continue;
        }
        let offered = offer(st, ride, driver, distance_m, eta_secs, ttl, notify).await;
        unlock_driver(st, driver).await;
        offered?;
    }
}

/// What dispatch does next for a ride an admin sent to a chosen driver.
enum Assigned {
    /// The chosen driver was just asked (or the request ended): re-read the ride and go on.
    Done,
    /// The chosen driver can't be asked right now and the admin wants only them: look again soon.
    Wait,
    /// Search for the nearest driver as usual.
    Search,
}

async fn assigned_step(st: &AppState, ride: Uuid, job: &Job, driver: Uuid, notify: &Notify) -> Result<Assigned, ApiError> {
    let answer: Option<(Option<String>, bool)> =
        sqlx::query_as("SELECT response, expires_at <= now() FROM ride_offers WHERE ride_id = $1 AND driver_id = $2")
            .bind(ride)
            .bind(driver)
            .fetch_optional(&st.pool)
            .await?;
    match answer {
        // Not asked yet.
        None => {}
        // Offered before a restart and the time ran out unanswered: the task that would have
        // closed it is gone, so close it here and treat it as a pass.
        Some((None, true)) => {
            sqlx::query(
                "UPDATE ride_offers SET response = 'expired', responded_at = now()
                 WHERE ride_id = $1 AND driver_id = $2 AND response IS NULL",
            )
            .bind(ride)
            .bind(driver)
            .execute(&st.pool)
            .await?;
            after_pass(st, ride, job, driver).await?;
            return Ok(Assigned::Done);
        }
        // Still deciding (a restart mid-offer): let the offer run out before anything else.
        Some((None, false)) => return Ok(Assigned::Wait),
        // They said no or didn't answer. after_pass restarts the search window only once, so a
        // restart between their answer and the move to search still gets the full window.
        Some((Some(_), _)) => {
            after_pass(st, ride, job, driver).await?;
            return Ok(if job.dispatch_fallback { Assigned::Search } else { Assigned::Done });
        }
    }
    let Some(distance_m) = assigned_available(st, ride, job, driver).await? else {
        return Ok(if job.dispatch_fallback { Assigned::Search } else { Assigned::Wait });
    };
    if !lock_driver(st, driver, ride, ASSIGNED_OFFER_TTL_SECS).await? {
        return Ok(if job.dispatch_fallback { Assigned::Search } else { Assigned::Wait });
    }
    let offered = offer(st, ride, driver, distance_m, None, ASSIGNED_OFFER_TTL_SECS, notify).await;
    unlock_driver(st, driver).await;
    offered?;

    let response: Option<String> = sqlx::query_scalar(
        "SELECT response FROM ride_offers WHERE ride_id = $1 AND driver_id = $2",
    )
    .bind(ride)
    .bind(driver)
    .fetch_optional(&st.pool)
    .await?
    .flatten();
    if matches!(response.as_deref(), Some("declined") | Some("expired")) {
        after_pass(st, ride, job, driver).await?;
    }
    Ok(Assigned::Done)
}

/// Whether the chosen driver has answered no or let their offer run out. An offer that ran out
/// while the server was down is closed here as expired.
async fn chosen_passed(st: &AppState, ride: Uuid, driver: Uuid) -> Result<bool, ApiError> {
    sqlx::query(
        "UPDATE ride_offers SET response = 'expired', responded_at = now()
         WHERE ride_id = $1 AND driver_id = $2 AND response IS NULL AND expires_at <= now()",
    )
    .bind(ride)
    .bind(driver)
    .execute(&st.pool)
    .await?;
    let response: Option<String> =
        sqlx::query_scalar("SELECT response FROM ride_offers WHERE ride_id = $1 AND driver_id = $2")
            .bind(ride)
            .bind(driver)
            .fetch_optional(&st.pool)
            .await?
            .flatten();
    Ok(matches!(response.as_deref(), Some("declined") | Some("expired")))
}

/// The chosen driver declined or let the offer run out: hand the ride to the usual search with
/// its full window, or end it when the admin turned fallback off.
async fn after_pass(st: &AppState, ride: Uuid, job: &Job, driver: Uuid) -> Result<(), ApiError> {
    if job.dispatch_fallback {
        let moved = sqlx::query(
            "UPDATE rides SET requested_at = now(), dispatch_fallback_at = now(), updated_at = now()
             WHERE id = $1 AND status = 'requested' AND dispatch_fallback_at IS NULL",
        )
        .bind(ride)
        .execute(&st.pool)
        .await?;
        if moved.rows_affected() > 0 {
            tracing::info!(%ride, %driver, "chosen driver passed; searching nearby");
        }
    } else {
        tracing::info!(%ride, %driver, "chosen driver passed; ending dispatched request");
        no_drivers(st, ride, job).await?;
    }
    Ok(())
}

/// The chosen driver's distance to the pickup when they can take the job now: online, approved,
/// with a car for this ride type, and not on a ride or deciding another offer. Distance isn't
/// limited: the admin chose them.
async fn assigned_available(st: &AppState, ride: Uuid, job: &Job, driver: Uuid) -> Result<Option<i32>, ApiError> {
    let mut redis = st.redis.clone();
    let (alive, raw): (bool, Option<String>) = redis::pipe()
        .cmd("EXISTS").arg(drivers::seen_key(driver))
        .cmd("GET").arg(drivers::loc_key(driver))
        .query_async(&mut redis)
        .await?;
    // If Android Doze paused background GPS past the 45 s Redis heartbeat TTL, still allow an
    // admin-chosen driver whose shift is open and recently active to receive the push & offer.
    let online_enough: bool = if alive {
        true
    } else {
        sqlx::query_scalar(
            "SELECT EXISTS (SELECT 1 FROM driver_shifts WHERE driver_id = $1 AND ended_at IS NULL AND last_seen_at > now() - interval '10 minutes')",
        )
        .bind(driver)
        .fetch_one(&st.pool)
        .await?
    };
    if !online_enough {
        return Ok(None);
    }
    let eligible: bool = sqlx::query_scalar(&format!(
        "SELECT EXISTS ({ELIGIBLE} WHERE d.user_id = $1 AND (NOT $3 OR v.wheelchair_accessible) AND d.user_id <> $5 {FREE})"
    ))
    .bind(driver)
    .bind(&job.product_id)
    .bind(job.wheelchair)
    .bind(ride)
    .bind(job.rider_id)
    .fetch_one(&st.pool)
    .await?;
    if !eligible {
        return Ok(None);
    }
    let dist_m = raw
        .as_deref()
        .and_then(drivers::lat_lng_of)
        .map(|(lat, lng)| drivers::haversine_m((job.pickup_lat, job.pickup_lng), (lat, lng)).round() as i32)
        .unwrap_or(0);
    Ok(Some(dist_m))
}

/// Approved drivers with an account in good standing and an active car taking ride type $2.
const ELIGIBLE: &str = "SELECT d.user_id
         FROM drivers d
         JOIN users u ON u.id = d.user_id AND u.deletion_requested_at IS NULL
         JOIN vehicles v ON v.driver_id = d.user_id AND v.active
         JOIN driver_products dp ON dp.driver_id = d.user_id AND dp.product_id = $2 AND dp.enabled";
/// Not on a ride, not already asked about ride $4, not deciding another offer.
const FREE: &str = "AND d.status = 'approved'
           AND NOT EXISTS (SELECT 1 FROM rides r WHERE r.driver_id = d.user_id AND r.status IN ('accepted', 'arriving', 'in_progress'))
           AND NOT EXISTS (SELECT 1 FROM ride_offers o WHERE o.ride_id = $4 AND o.driver_id = d.user_id)
           AND NOT EXISTS (SELECT 1 FROM ride_offers o WHERE o.driver_id = d.user_id AND o.response IS NULL AND o.expires_at > now())";

/// Fastest-to-pickup eligible online driver within `km`: H3 + Redis filter -> Postgres top-5 ->
/// parallel road-ETA ranking (falling back to straight-line distance when Routes is unavailable).
/// Returns `(driver_id, straight_line_meters, optional_road_eta_seconds)`.
async fn next_driver(
    st: &AppState,
    ride: Uuid,
    job: &Job,
    km: f64,
    skip: &HashSet<Uuid>,
) -> Result<Option<(Uuid, i32, Option<i32>)>, ApiError> {
    let mut redis = st.redis.clone();

    // 1. Airport & taxi-rank FIFO queue priority: if the pickup lies inside an active queue zone,
    // offer to the longest-waiting eligible driver in that queue first.
    let queued: Vec<Uuid> = crate::queues::fifo_candidates(st, job.pickup_lat, job.pickup_lng)
        .await
        .into_iter()
        .filter(|id| !skip.contains(id))
        .collect();
    if !queued.is_empty() {
        let mut qcheck = redis::pipe();
        for id in &queued {
            qcheck.cmd("EXISTS").arg(drivers::seen_key(*id));
            qcheck.cmd("GET").arg(drivers::loc_key(*id));
        }
        if let Ok(qreplies) = qcheck.query_async::<Vec<redis::Value>>(&mut redis).await {
            let mut live_queued: Vec<(Uuid, i32)> = Vec::new();
            for (i, id) in queued.iter().enumerate() {
                let alive: bool = redis::from_redis_value(qreplies[i * 2].clone()).unwrap_or(false);
                if !alive {
                    continue;
                }
                let raw: Option<String> = redis::from_redis_value(qreplies[i * 2 + 1].clone()).unwrap_or(None);
                let dist_m = raw
                    .as_deref()
                    .and_then(drivers::lat_lng_of)
                    .map(|(lat, lng)| drivers::haversine_m((job.pickup_lat, job.pickup_lng), (lat, lng)).round() as i32)
                    .unwrap_or(0);
                live_queued.push((*id, dist_m));
            }
            if !live_queued.is_empty() {
                let qids: Vec<Uuid> = live_queued.iter().map(|(id, _)| *id).collect();
                let winner: Option<Uuid> = sqlx::query_scalar(
                    "SELECT d.user_id
                     FROM unnest($1::uuid[]) WITH ORDINALITY AS c(id, ord)
                     JOIN drivers d ON d.user_id = c.id AND d.status = 'approved'
                     JOIN users u ON u.id = d.user_id AND u.deletion_requested_at IS NULL
                     JOIN vehicles v ON v.driver_id = d.user_id AND v.active
                     JOIN driver_products dp ON dp.driver_id = d.user_id AND dp.product_id = $2 AND dp.enabled
                     WHERE (NOT $3 OR v.wheelchair_accessible)
                       AND d.user_id <> $5
                       AND NOT EXISTS (SELECT 1 FROM rides r WHERE r.driver_id = d.user_id AND r.status IN ('accepted', 'arriving', 'in_progress'))
                       AND NOT EXISTS (SELECT 1 FROM ride_offers o WHERE o.ride_id = $4 AND o.driver_id = d.user_id)
                       AND NOT EXISTS (SELECT 1 FROM ride_offers o WHERE o.driver_id = d.user_id AND o.response IS NULL AND o.expires_at > now())
                       AND (d.destination IS NULL OR EXISTS (
                            SELECT 1 FROM rides t WHERE t.id = $4
                              AND ST_Distance(ST_SetSRID(ST_MakePoint(t.dropoff_lng, t.dropoff_lat), 4326)::geography, d.destination)
                                  < ST_Distance(t.pickup, d.destination)))
                     ORDER BY c.ord LIMIT 1",
                )
                .bind(&qids)
                .bind(&job.product_id)
                .bind(job.wheelchair)
                .bind(ride)
                .bind(job.rider_id)
                .fetch_optional(&st.pool)
                .await?;
                if let Some(driver_id) = winner {
                    let dist_m = live_queued.iter().find(|(id, _)| *id == driver_id).map(|(_, m)| *m).unwrap_or(0);
                    return Ok(Some((driver_id, dist_m, None)));
                }
            }
        }
    }

    // 2. H3 grid_disk around the pickup, then one SUNION: the candidate set costs a fixed number of
    // cell lookups instead of a geohash range scan over every online driver in the city.
    let keys = drivers::nearby_cell_keys(job.pickup_lat, job.pickup_lng, km)
        .ok_or(ApiError::BadRequest("invalid_location"))?;
    let mut members: Vec<String> = redis::cmd("SUNION").arg(&keys).query_async(&mut redis).await?;
    // Safety net: a cold index (fresh deploy, flushed Redis) must never strand a ride, so fall back
    // to the geohash index when no cell holds anyone.
    if members.is_empty() {
        members = redis::cmd("GEOSEARCH")
            .arg(ONLINE_KEY)
            .arg("FROMLONLAT").arg(job.pickup_lng).arg(job.pickup_lat)
            .arg("BYRADIUS").arg(km).arg("km")
            .arg("ASC").arg("COUNT").arg(MAX_CANDIDATES * 4)
            .query_async(&mut redis)
            .await?;
    }
    let candidates: Vec<Uuid> = members
        .iter()
        .filter_map(|id| Uuid::parse_str(id).ok())
        .filter(|id| !skip.contains(id))
        .collect();
    if candidates.is_empty() {
        return Ok(None);
    }

    // Drop drivers whose app stopped reporting (crash, no signal) from the search set, and keep
    // only those really inside `km` — cells are blocks, so the ring edge overshoots.
    let mut check = redis::pipe();
    for id in &candidates {
        check.cmd("EXISTS").arg(drivers::seen_key(*id));
        check.cmd("GET").arg(drivers::loc_key(*id));
    }
    let replies: Vec<redis::Value> = check.query_async(&mut redis).await?;
    let mut nearby: Vec<(Uuid, f64, f64, f64)> = Vec::new();
    let mut stale = Vec::new();
    for (i, id) in candidates.iter().enumerate() {
        let alive: bool = redis::from_redis_value(replies[i * 2].clone()).unwrap_or(false);
        if !alive {
            stale.push(id.to_string());
            continue;
        }
        let raw: Option<String> = redis::from_redis_value(replies[i * 2 + 1].clone()).unwrap_or(None);
        let Some((lat, lng)) = raw.as_deref().and_then(drivers::lat_lng_of) else { continue };
        let metres = drivers::haversine_m((job.pickup_lat, job.pickup_lng), (lat, lng));
        if metres <= km * 1000.0 {
            nearby.push((*id, metres, lat, lng));
        }
    }
    if !stale.is_empty() {
        let _: () = redis::cmd("ZREM").arg(ONLINE_KEY).arg(&stale).query_async(&mut redis).await?;
    }
    if nearby.is_empty() {
        return Ok(None);
    }
    // Nearest first, and only the closest few are worth a database eligibility check.
    nearby.sort_by(|a, b| a.1.total_cmp(&b.1));
    nearby.truncate(MAX_CANDIDATES);
    let ids: Vec<Uuid> = nearby.iter().map(|(id, _, _, _)| *id).collect();

    // Eligibility: pull top 5 nearest candidates so we can rank by real road ETA in parallel.
    let eligible: Vec<Uuid> = sqlx::query_scalar(
        "SELECT d.user_id
         FROM unnest($1::uuid[]) WITH ORDINALITY AS c(id, ord)
         JOIN drivers d ON d.user_id = c.id AND d.status = 'approved'
         JOIN users u ON u.id = d.user_id AND u.deletion_requested_at IS NULL
         JOIN vehicles v ON v.driver_id = d.user_id AND v.active
         JOIN driver_products dp ON dp.driver_id = d.user_id AND dp.product_id = $2 AND dp.enabled
         WHERE (NOT $3 OR v.wheelchair_accessible)
           AND d.user_id <> $5
           AND NOT EXISTS (SELECT 1 FROM rides r WHERE r.driver_id = d.user_id AND r.status IN ('accepted', 'arriving', 'in_progress'))
           AND NOT EXISTS (SELECT 1 FROM ride_offers o WHERE o.ride_id = $4 AND o.driver_id = d.user_id)
           AND NOT EXISTS (SELECT 1 FROM ride_offers o WHERE o.driver_id = d.user_id AND o.response IS NULL AND o.expires_at > now())
           -- Destination filter: a driver heading home only gets trips that end closer to home.
           AND (d.destination IS NULL OR EXISTS (
                SELECT 1 FROM rides t WHERE t.id = $4
                  AND ST_Distance(ST_SetSRID(ST_MakePoint(t.dropoff_lng, t.dropoff_lat), 4326)::geography, d.destination)
                      < ST_Distance(t.pickup, d.destination)))
         ORDER BY c.ord LIMIT 5"
    )
    .bind(&ids)
    .bind(&job.product_id)
    .bind(job.wheelchair)
    .bind(ride)
    .bind(job.rider_id)
    .fetch_all(&st.pool)
    .await?;
    if eligible.is_empty() {
        return Ok(None);
    }

    let shortlist: Vec<(Uuid, i32, f64, f64)> = eligible
        .into_iter()
        .filter_map(|id| nearby.iter().find(|(n, _, _, _)| *n == id).map(|(_, m, lat, lng)| (id, m.round() as i32, *lat, *lng)))
        .collect();
    let Some(first) = shortlist.first().copied() else {
        return Ok(None);
    };
    let Some(maps_key) = st.cfg.google_maps_api_key.as_deref() else {
        return Ok(Some((first.0, first.1, None)));
    };

    // Compute real road ETAs for up to 5 candidates concurrently, capped at 1.8 s so dispatch stays snappy.
    let mut set = tokio::task::JoinSet::new();
    for (idx, (driver_id, dist_m, lat, lng)) in shortlist.iter().copied().enumerate() {
        let http = st.http.clone();
        let key = maps_key.to_string();
        let origin = crate::geo::google::LatLng { lat, lng };
        let dest = crate::geo::google::LatLng { lat: job.pickup_lat, lng: job.pickup_lng };
        set.spawn(async move {
            let route = crate::geo::google::compute_route(&http, &key, origin, &[], dest);
            let eta = match tokio::time::timeout(Duration::from_millis(1800), route).await {
                Ok(Ok(r)) => i32::try_from(r.duration_seconds).ok(),
                _ => None,
            };
            (idx, driver_id, dist_m, eta)
        });
    }
    let mut ranked: Vec<(usize, Uuid, i32, Option<i32>)> = Vec::with_capacity(shortlist.len());
    while let Some(res) = set.join_next().await {
        if let Ok(item) = res {
            ranked.push(item);
        }
    }
    ranked.sort_by_key(|(idx, _, _, eta)| (eta.unwrap_or(i32::MAX), *idx));
    if let Some((_, driver_id, dist_m, eta)) = ranked.into_iter().next() {
        Ok(Some((driver_id, dist_m, eta)))
    } else {
        Ok(Some((first.0, first.1, None)))
    }
}

fn lock_key(driver: Uuid) -> String {
    format!("nova:driver:{driver}:offer")
}

/// One offer per driver at a time, even across several API instances.
async fn lock_driver(st: &AppState, driver: Uuid, ride: Uuid, ttl_secs: i64) -> Result<bool, ApiError> {
    let mut redis = st.redis.clone();
    let got: Option<String> = redis::cmd("SET")
        .arg(lock_key(driver)).arg(ride.to_string())
        .arg("NX").arg("EX").arg(ttl_secs + 5)
        .query_async(&mut redis)
        .await?;
    Ok(got.is_some())
}

async fn unlock_driver(st: &AppState, driver: Uuid) {
    let mut redis = st.redis.clone();
    let res: Result<(), _> = redis::cmd("DEL").arg(lock_key(driver)).query_async(&mut redis).await;
    if let Err(err) = res {
        tracing::warn!(error = ?err, %driver, "could not release offer lock");
    }
}

/// Road time from the driver's last position to the pickup, for the request card. Best effort:
/// a slow or failed lookup must not hold up the offer, so it's capped at 3 s and `None` on error.
async fn pickup_eta(st: &AppState, ride: Uuid, driver: Uuid) -> Option<i32> {
    let key = st.cfg.google_maps_api_key.as_deref()?;
    let (lat, lng, _) = drivers::last_fix(st, driver).await?;
    let (plat, plng): (f64, f64) = sqlx::query_as("SELECT pickup_lat, pickup_lng FROM rides WHERE id = $1")
        .bind(ride)
        .fetch_optional(&st.pool)
        .await
        .ok()??;
    let route = crate::geo::google::compute_route(
        &st.http,
        key,
        crate::geo::google::LatLng { lat, lng },
        &[],
        crate::geo::google::LatLng { lat: plat, lng: plng },
    );
    match tokio::time::timeout(std::time::Duration::from_secs(3), route).await {
        Ok(Ok(r)) => i32::try_from(r.duration_seconds).ok(),
        _ => None,
    }
}

/// Offers the ride to one driver and waits for their answer or the deadline.
async fn offer(st: &AppState, ride: Uuid, driver: Uuid, distance_m: i32, precomputed_eta: Option<i32>, ttl_secs: i64, notify: &Notify) -> Result<(), ApiError> {
    let id = Uuid::now_v7();
    let eta = match precomputed_eta {
        Some(e) => Some(e),
        None => pickup_eta(st, ride, driver).await,
    };
    let created = sqlx::query(
        "INSERT INTO ride_offers (id, ride_id, driver_id, distance_meters, pickup_eta_seconds, expires_at)
         VALUES ($1, $2, $3, $4, $6, now() + make_interval(secs => $5))
         ON CONFLICT (ride_id, driver_id) DO NOTHING",
    )
    .bind(id)
    .bind(ride)
    .bind(driver)
    .bind(distance_m)
    .bind(ttl_secs as f64)
    .bind(eta)
    .execute(&st.pool)
    .await?;
    if created.rows_affected() == 0 {
        return Ok(());
    }
    tracing::info!(%ride, %driver, distance_m, "offer sent");
    if let Some(event) = drivers::offer_event(st, driver).await {
        st.hub.send(driver, event);
    }
    // Also a push: the socket can be alive with the app in the background (nothing on screen) or
    // dead after Android stopped it. The driver app skips the banner while it's on screen.
    {
        let (st, secs) = (st.clone(), ttl_secs);
        let body = match eta {
            Some(e) if e > 0 => format!("Pickup about {} min away. Answer within {secs} seconds.", (e + 59) / 60),
            _ => format!("Answer within {secs} seconds."),
        };
        tokio::spawn(async move {
            crate::push::deliver_on(
                &st, driver, "driver", crate::push::DRIVER_OFFERS, "New trip request", &body,
                vec![("event".into(), "offer".into()), ("kind".into(), "trip".into()), ("ride_id".into(), ride.to_string())],
            )
            .await;
        });
    }

    let deadline = tokio::time::Instant::now() + Duration::from_secs(ttl_secs as u64);
    loop {
        tokio::select! {
            _ = notify.notified() => {}
            _ = tokio::time::sleep_until(deadline) => {}
        }
        let response: Option<String> = sqlx::query_scalar("SELECT response FROM ride_offers WHERE id = $1")
            .bind(id)
            .fetch_one(&st.pool)
            .await?;
        if response.is_some() {
            return Ok(());
        }
        if tokio::time::Instant::now() >= deadline {
            let expired = sqlx::query(
                "UPDATE ride_offers SET response = 'expired', responded_at = now() WHERE id = $1 AND response IS NULL",
            )
            .bind(id)
            .execute(&st.pool)
            .await?;
            if expired.rows_affected() == 1 {
                st.hub.send(driver, json!({ "type": "offer_closed", "offer_id": id, "reason": "expired" }));
            }
            return Ok(());
        }
        // Woken for another reason (rider cancelled -> the ride re-check in run() ends us).
        if load_job(st, ride).await?.is_none() {
            return Ok(());
        }
    }
}

async fn no_drivers(st: &AppState, ride: Uuid, job: &Job) -> Result<(), ApiError> {
    let ended = sqlx::query(
        "UPDATE rides SET status = 'no_drivers', ended_at = now(), updated_at = now()
         WHERE id = $1 AND status = 'requested'",
    )
    .bind(ride)
    .execute(&st.pool)
    .await?;
    if ended.rows_affected() == 1 {
        let _ = sqlx::query("UPDATE promo_redemptions SET used_ride_id = NULL, used_at = NULL WHERE used_ride_id = $1")
            .bind(ride)
            .execute(&st.pool)
            .await;
        tracing::info!(%ride, "no driver found");
        crate::push::notify_admins(
            st, crate::push::DESK, "No driver found".into(),
            format!("A {} trip to {} wasn't matched.", job.product_name, job.dropoff_name),
            vec![("event".into(), "no_drivers".into()), ("ride_id".into(), ride.to_string())],
        );
        crate::payments::spawn_settle(st, ride);
        tell_riders(st, ride, "no_drivers", Some(("no_drivers", format!("No {} driver found", job.product_name),
            format!("Your ride to {} wasn't matched. You haven't been charged.", job.dropoff_name)))).await;
    }
    Ok(())
}

/// Tells the rider (and the Nova user it was booked for) about a ride change: a live socket event
/// always, plus an inbox entry when `inbox` is given as (event, title, body).
pub(crate) async fn tell_riders(st: &AppState, ride: Uuid, status: &str, inbox: Option<(&str, String, String)>) {
    // A ride an admin dispatched has the admin as its rider of record; they follow it on the
    // dashboard, so only the passenger (when they have a Nova account) hears about it.
    let people: Option<(Option<Uuid>, Option<Uuid>)> = sqlx::query_as(
        "SELECT CASE WHEN dispatched_by IS NULL THEN rider_id END, passenger_user_id FROM rides WHERE id = $1",
    )
    .bind(ride)
    .fetch_optional(&st.pool)
    .await
    .unwrap_or(None);
    let Some((rider, passenger)) = people else { return };
    for user in rider.into_iter().chain(passenger) {
        st.hub.send(user, json!({ "type": "ride_update", "ride_id": ride, "status": status }));
        if let Some((event, title, body)) = &inbox {
            notify(st, user, "rider", "trip", event, title, body, Some(ride)).await;
        }
    }
}

/// Withdraws open offers for a ride the rider cancelled, and tells its driver if it had one.
pub(crate) async fn rider_cancelled(st: &AppState, ride: Uuid, driver: Option<Uuid>) {
    let withdrawn: Vec<(Uuid, Uuid)> = sqlx::query_as(
        "UPDATE ride_offers SET response = 'withdrawn', responded_at = now()
         WHERE ride_id = $1 AND response IS NULL RETURNING id, driver_id",
    )
    .bind(ride)
    .fetch_all(&st.pool)
    .await
    .unwrap_or_default();
    for (offer, to) in withdrawn {
        st.hub.send(to, json!({ "type": "offer_closed", "offer_id": offer, "reason": "withdrawn" }));
    }
    if let Some(driver) = driver {
        st.hub.send(driver, json!({ "type": "ride_update", "ride_id": ride, "status": "cancelled" }));
        notify(st, driver, "driver", "trip", "ride_cancelled", "Rider cancelled", "The trip was cancelled. You're free for new requests.", Some(ride)).await;
    }
    st.dispatch.wake(ride);
}
