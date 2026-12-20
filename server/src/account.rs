//! Account endpoints: rider preferences, the in-app notification inbox, data export and
//! account deletion (riders and drivers).
//!
//! Deletion follows the Google Play account-deletion policy and the NZ Privacy Act 2020: the rider
//! can delete in the app; we revoke every session immediately, cancel scheduled rides, and remove
//! the account after a 30-day grace period (signing in again cancels it, see `auth::issue_session`).
//! [spawn_deletion_purge] anonymises the account hourly once the grace period ends: personal data
//! is erased, while completed trips, payments and payouts stay as de-identified financial records.

use std::time::Duration as StdDuration;

use axum::{
    extract::{Query, State},
    http::{HeaderMap, StatusCode},
    routing::{get, post},
    Json, Router,
};
use chrono::{DateTime, Duration, Utc};
use serde::{Deserialize, Serialize};
use sqlx::FromRow;
use uuid::Uuid;

use crate::{auth::require_user_id, error::ApiError, geo::rate_limit, AppState};

const DELETION_GRACE_DAYS: i64 = 30;

pub fn router() -> Router<AppState> {
    Router::new()
        .route("/v1/me/settings", get(get_settings).put(put_settings))
        .route("/v1/me/export", get(export))
        .route("/v1/me/delete", post(request_deletion))
        .route("/v1/notifications", get(list_notifications))
        .route("/v1/notifications/read-all", post(read_all))
}

// ---------- settings ----------

#[derive(Debug, Serialize, Deserialize, FromRow)]
pub struct RiderSettings {
    wheelchair_access: bool,
    quiet_ride: bool,
    trip_location_only: bool,
}

impl Default for RiderSettings {
    fn default() -> Self {
        // Must match the column defaults in migration 0010.
        RiderSettings { wheelchair_access: false, quiet_ride: false, trip_location_only: true }
    }
}

async fn get_settings(State(st): State<AppState>, headers: HeaderMap) -> Result<Json<RiderSettings>, ApiError> {
    let user = require_user_id(&st, &headers)?;
    let row = sqlx::query_as::<_, RiderSettings>(
        "SELECT wheelchair_access, quiet_ride, trip_location_only FROM rider_settings WHERE user_id = $1",
    )
    .bind(user)
    .fetch_optional(&st.pool)
    .await?;
    Ok(Json(row.unwrap_or_default()))
}

/// Saves the whole settings object (the app always sends every field), creating the row on first save.
async fn put_settings(
    State(st): State<AppState>,
    headers: HeaderMap,
    Json(req): Json<RiderSettings>,
) -> Result<Json<RiderSettings>, ApiError> {
    let user = require_user_id(&st, &headers)?;
    rate_limit(&st, "settings", user, 60, 60).await?;
    let row = sqlx::query_as::<_, RiderSettings>(
        "INSERT INTO rider_settings (user_id, wheelchair_access, quiet_ride, trip_location_only)
         VALUES ($1, $2, $3, $4)
         ON CONFLICT (user_id) DO UPDATE SET
            wheelchair_access = EXCLUDED.wheelchair_access,
            quiet_ride = EXCLUDED.quiet_ride,
            trip_location_only = EXCLUDED.trip_location_only,
            updated_at = now()
         RETURNING wheelchair_access, quiet_ride, trip_location_only",
    )
    .bind(user)
    .bind(req.wheelchair_access)
    .bind(req.quiet_ride)
    .bind(req.trip_location_only)
    .fetch_one(&st.pool)
    .await?;
    Ok(Json(row))
}

// ---------- notifications ----------

#[derive(Serialize, FromRow)]
pub struct Notification {
    id: Uuid,
    kind: String,
    event: String,
    title: String,
    body: String,
    ride_id: Option<Uuid>,
    /// For a ride booked for this rider by someone else: its tracking token (opens TrackRide).
    share_token: Option<String>,
    read_at: Option<DateTime<Utc>>,
    created_at: DateTime<Utc>,
}

/// Adds a notification to a rider's inbox. Failures are logged, never returned: a missing inbox
/// entry must not fail the booking or cancellation that triggered it.
/// Writes the inbox row and, best-effort, fans the same message out as a push to the app the
/// recipient is using (`audience`: "rider" or "driver"). Push failures never affect the write.
pub async fn notify(
    st: &AppState,
    user: Uuid,
    audience: &str,
    kind: &str,
    event: &str,
    title: &str,
    body: &str,
    ride_id: Option<Uuid>,
) {
    let res = sqlx::query(
        "INSERT INTO notifications (id, user_id, kind, event, title, body, ride_id) VALUES ($1, $2, $3, $4, $5, $6, $7)",
    )
    .bind(Uuid::now_v7())
    .bind(user)
    .bind(kind)
    .bind(event)
    .bind(title)
    .bind(body)
    .bind(ride_id)
    .execute(&st.pool)
    .await;
    if let Err(err) = res {
        tracing::warn!(error = ?err, %user, event, "could not write notification");
    }

    let mut data = vec![
        ("event".to_string(), event.to_string()),
        ("kind".to_string(), kind.to_string()),
    ];
    if let Some(ride) = ride_id {
        data.push(("ride_id".to_string(), ride.to_string()));
    }
    let (st, title, body, audience) = (st.clone(), title.to_string(), body.to_string(), audience.to_string());
    tokio::spawn(async move {
        crate::push::deliver(&st, user, &audience, &title, &body, data).await;
    });
}

#[derive(Deserialize)]
pub struct ListQuery {
    limit: Option<i64>,
    before: Option<DateTime<Utc>>,
}

#[derive(Serialize)]
pub struct ListRes {
    notifications: Vec<Notification>,
    unread: i64,
}

async fn list_notifications(
    State(st): State<AppState>,
    headers: HeaderMap,
    Query(q): Query<ListQuery>,
) -> Result<Json<ListRes>, ApiError> {
    let user = require_user_id(&st, &headers)?;
    let limit = q.limit.unwrap_or(30).clamp(1, 50);
    let notifications = sqlx::query_as::<_, Notification>(
        "SELECT n.id, n.kind, n.event, n.title, n.body, n.ride_id, r.share_token, n.read_at, n.created_at
         FROM notifications n
         LEFT JOIN rides r ON r.id = n.ride_id AND r.passenger_user_id = n.user_id
         WHERE n.user_id = $1 AND ($2::timestamptz IS NULL OR n.created_at < $2)
         ORDER BY n.created_at DESC LIMIT $3",
    )
    .bind(user)
    .bind(q.before)
    .bind(limit)
    .fetch_all(&st.pool)
    .await?;
    let unread: i64 = sqlx::query_scalar("SELECT count(*) FROM notifications WHERE user_id = $1 AND read_at IS NULL")
        .bind(user)
        .fetch_one(&st.pool)
        .await?;
    Ok(Json(ListRes { notifications, unread }))
}

async fn read_all(State(st): State<AppState>, headers: HeaderMap) -> Result<StatusCode, ApiError> {
    let user = require_user_id(&st, &headers)?;
    sqlx::query("UPDATE notifications SET read_at = now() WHERE user_id = $1 AND read_at IS NULL")
        .bind(user)
        .execute(&st.pool)
        .await?;
    Ok(StatusCode::NO_CONTENT)
}

// ---------- data export ----------

/// Everything we hold about the user (rider or driver), as one JSON document (NZ Privacy Act 2020,
/// principle 6: the right to access personal information). Built in SQL so it is one round trip.
async fn export(State(st): State<AppState>, headers: HeaderMap) -> Result<Json<serde_json::Value>, ApiError> {
    let user = require_user_id(&st, &headers)?;
    rate_limit(&st, "export", user, 5, 3600).await?;
    let doc: serde_json::Value = sqlx::query_scalar(
        "SELECT json_build_object(
            'exported_at', now(),
            'controller', json_build_object(
                'legal_name', 'NOVA TAXIS LIMITED',
                'trading_as', 'Nova Taxis',
                'nzbn', '9429053389596',
                'company_number', '9399303',
                'address', '209A Pomona Street, Strathern, Invercargill 9812, New Zealand',
                'email', 'info@novataxis.co.nz',
                'phone', '0800 11 9090',
                'legal_basis', 'New Zealand Privacy Act 2020 — Information Privacy Principle 6 (Access to personal information)'
            ),
            'account', (SELECT row_to_json(u) FROM (
                SELECT id, role, first_name, last_name, phone_e164, email, phone_verified_at, email_verified_at, created_at
                FROM users WHERE id = $1) u),
            'settings', (SELECT row_to_json(s) FROM (
                SELECT wheelchair_access, quiet_ride, trip_location_only, updated_at
                FROM rider_settings WHERE user_id = $1) s),
            'saved_places', COALESCE((SELECT json_agg(p ORDER BY p.created_at) FROM (
                SELECT kind, label, address, lat, lng, created_at FROM saved_places WHERE user_id = $1) p), '[]'),
            'emergency_contacts', COALESCE((SELECT json_agg(c ORDER BY c.created_at) FROM (
                SELECT name, phone_e164, relationship, created_at FROM emergency_contacts WHERE user_id = $1) c), '[]'),
            'rides', COALESCE((SELECT json_agg(r ORDER BY r.created_at) FROM (
                SELECT r.id, r.status, r.product_id, r.pickup_name, r.pickup_address, r.pickup_lat, r.pickup_lng,
                       r.dropoff_name, r.dropoff_address, r.dropoff_lat, r.dropoff_lng,
                       COALESCE((SELECT json_agg(rs ORDER BY rs.stop_order) FROM (
                           SELECT stop_order, name, lat, lng FROM ride_stops WHERE ride_id = r.id
                       ) rs), '[]') AS stops,
                       r.currency, r.fare_cents, r.needs_wheelchair, r.quiet_ride,
                       r.distance_meters, r.duration_seconds, r.payment_method, r.passenger_name, r.passenger_phone,
                       r.scheduled_at, r.requested_at, r.ended_at, r.cancel_reason, r.created_at
                FROM rides r WHERE r.rider_id = $1) r), '[]'),
            'driver_profile', (SELECT row_to_json(d) FROM (
                SELECT status, licence_number, licence_expiry, city, country_code,
                       has_passenger_licence, approved_at, payouts_enabled, created_at
                FROM drivers WHERE user_id = $1) d),
            'vehicles', COALESCE((SELECT json_agg(v ORDER BY v.created_at) FROM (
                SELECT id, make, model, color, plate, year, seats, is_electric, wheelchair_accessible, active, created_at, retired_at
                FROM vehicles WHERE driver_id = $1) v), '[]'),
            'documents', COALESCE((SELECT json_agg(m ORDER BY m.created_at) FROM (
                SELECT id, category, status, rejection_reason, created_at, reviewed_at
                FROM media_objects WHERE owner_user_id = $1 AND status <> 'pending') m), '[]'),
            'driver_rides', COALESCE((SELECT json_agg(dr ORDER BY dr.created_at) FROM (
                SELECT id, status, product_id, pickup_name, dropoff_name, currency, fare_cents,
                       driver_earnings_cents, tip_cents, distance_meters, duration_seconds,
                       needs_wheelchair, quiet_ride, accepted_at, started_at, completed_at, ended_at, created_at
                FROM rides WHERE driver_id = $1) dr), '[]'),
            'driver_transfers', COALESCE((SELECT json_agg(dt ORDER BY dt.created_at) FROM (
                SELECT id, ride_id, kind, currency, amount_cents, created_at
                FROM driver_transfers WHERE driver_id = $1) dt), '[]'),
            'safety_incidents', COALESCE((SELECT json_agg(si ORDER BY si.created_at) FROM (
                SELECT id, role, ride_id, status, created_at, resolved_at
                FROM safety_incidents WHERE user_id = $1) si), '[]'),
            'notifications', COALESCE((SELECT json_agg(n ORDER BY n.created_at) FROM (
                SELECT kind, event, title, body, read_at, created_at FROM notifications WHERE user_id = $1) n), '[]'),
            'support_tickets', COALESCE((SELECT json_agg(t ORDER BY t.created_at) FROM (
                SELECT t.id, t.category, t.subject, t.status, t.created_at,
                       COALESCE((SELECT json_agg(m ORDER BY m.created_at) FROM (
                           SELECT sender_role, body, created_at FROM support_messages WHERE ticket_id = t.id
                       ) m), '[]') AS messages
                FROM support_tickets t WHERE t.user_id = $1) t), '[]'),
            'promo_redemptions', COALESCE((SELECT json_agg(pr ORDER BY pr.redeemed_at) FROM (
                SELECT p.code, p.title, p.discount_cents, p.currency, r.redeemed_at
                FROM promo_redemptions r JOIN promo_codes p ON p.id = r.promo_id WHERE r.user_id = $1) pr), '[]'),
            'referrals', COALESCE((SELECT json_agg(ref ORDER BY ref.created_at) FROM (
                SELECT code, created_at FROM referrals WHERE referred_id = $1) ref), '[]')
        )",
    )
    .bind(user)
    .fetch_one(&st.pool)
    .await?;
    Ok(Json(doc))
}

// ---------- deletion ----------

#[derive(Serialize)]
pub struct DeletionRes {
    /// When the account and its data will be removed unless the rider signs in again.
    delete_after: DateTime<Utc>,
}

async fn request_deletion(State(st): State<AppState>, headers: HeaderMap) -> Result<Json<DeletionRes>, ApiError> {
    let user = require_user_id(&st, &headers)?;
    let mut tx = st.pool.begin().await?;

    // A ride under way can't be abandoned by deleting the account, by its rider or its driver.
    let active: bool = sqlx::query_scalar(
        "SELECT EXISTS (SELECT 1 FROM rides WHERE (rider_id = $1 OR driver_id = $1) AND status IN ('accepted', 'arriving', 'in_progress'))",
    )
    .bind(user)
    .fetch_one(&mut *tx)
    .await?;
    if active {
        return Err(ApiError::Conflict("ride_in_progress"));
    }

    // Stop all push notifications immediately when deletion is requested.
    sqlx::query("DELETE FROM push_tokens WHERE user_id = $1")
        .bind(user)
        .execute(&mut *tx)
        .await?;
    sqlx::query(
        "UPDATE ride_offers SET response = 'declined', responded_at = now()
         WHERE driver_id = $1 AND response IS NULL",
    )
    .bind(user)
    .execute(&mut *tx)
    .await?;
    sqlx::query(
        "UPDATE driver_shifts SET ended_at = COALESCE(ended_at, last_seen_at)
         WHERE driver_id = $1 AND ended_at IS NULL",
    )
    .bind(user)
    .execute(&mut *tx)
    .await?;

    let requested_at: DateTime<Utc> = sqlx::query_scalar(
        "UPDATE users SET deletion_requested_at = COALESCE(deletion_requested_at, now()), updated_at = now()
         WHERE id = $1 RETURNING deletion_requested_at",
    )
    .bind(user)
    .fetch_one(&mut *tx)
    .await?;
    sqlx::query(
        "UPDATE rides SET status = 'cancelled', cancel_reason = 'account_deleted', ended_at = now(), updated_at = now()
         WHERE rider_id = $1 AND status IN ('scheduled', 'requested')",
    )
    .bind(user)
    .execute(&mut *tx)
    .await?;
    // Sign out everywhere. Access tokens are short-lived and expire on their own.
    sqlx::query("UPDATE refresh_tokens SET revoked_at = now() WHERE user_id = $1 AND revoked_at IS NULL")
        .bind(user)
        .execute(&mut *tx)
        .await?;
    // A driver leaves dispatch at once, and offers they can no longer answer go back to dispatch.
    let declined: Vec<Uuid> = sqlx::query_scalar(
        "UPDATE ride_offers SET response = 'declined', responded_at = now()
         WHERE driver_id = $1 AND response IS NULL RETURNING ride_id",
    )
    .bind(user)
    .fetch_all(&mut *tx)
    .await?;
    tx.commit().await?;
    crate::drivers::drop_presence(&st, user).await;
    for ride in declined {
        st.dispatch.wake(ride);
    }

    tracing::info!(%user, "account deletion requested");
    Ok(Json(DeletionRes { delete_after: requested_at + Duration::days(DELETION_GRACE_DAYS) }))
}

/// Hourly: anonymise accounts whose grace period is over.
///
/// The `users` row is kept because completed trips own `ride_payments` and `driver_transfers` with
/// `ON DELETE RESTRICT`, and safety reports outlive the account. Purging in place keeps those
/// financial records intact while removing everything that names the person. Each account is
/// handled on its own so one bad row cannot stall the queue.
pub fn spawn_deletion_purge(pool: sqlx::PgPool) {
    tokio::spawn(async move {
        let mut tick = tokio::time::interval(StdDuration::from_secs(3600));
        loop {
            tick.tick().await;
            let due = sqlx::query_scalar::<_, Uuid>(
                "SELECT id FROM users
                 WHERE deletion_requested_at < now() - make_interval(days => $1) AND purged_at IS NULL",
            )
            .bind(DELETION_GRACE_DAYS as i32)
            .fetch_all(&pool)
            .await;
            let due = match due {
                Ok(due) => due,
                Err(err) => {
                    tracing::error!(error = ?err, "account deletion purge query failed");
                    continue;
                }
            };
            let mut purged = 0usize;
            for user in due {
                match purge_account(&pool, user).await {
                    Ok(()) => purged += 1,
                    Err(err) => tracing::error!(%user, error = ?err, "account deletion purge failed"),
                }
            }
            if purged > 0 {
                tracing::info!(count = purged, "purged accounts past their grace period");
            }
        }
    });
}

/// Remove the person, keep the ledger.
async fn purge_account(pool: &sqlx::PgPool, user: Uuid) -> Result<(), sqlx::Error> {
    let mut tx = pool.begin().await?;

    // Login and personal data go first. OTPs are keyed by destination, not user id.
    sqlx::query(
        "DELETE FROM otp_codes
         WHERE destination IN (SELECT phone_e164 FROM users WHERE id = $1)
            OR destination IN (SELECT email FROM users WHERE id = $1)",
    )
    .bind(user)
    .execute(&mut *tx)
    .await?;
    for sql in [
        "DELETE FROM refresh_tokens WHERE user_id = $1",
        "DELETE FROM push_tokens WHERE user_id = $1",
        "DELETE FROM passkey_credentials WHERE user_id = $1",
        "DELETE FROM saved_places WHERE user_id = $1",
        "DELETE FROM emergency_contacts WHERE user_id = $1",
        "DELETE FROM rider_settings WHERE user_id = $1",
        "DELETE FROM notifications WHERE user_id = $1",
        "DELETE FROM support_tickets WHERE user_id = $1",
        "DELETE FROM media_objects WHERE owner_user_id = $1",
        "DELETE FROM driver_payout_accounts WHERE user_id = $1",
        "DELETE FROM driver_destination_uses WHERE driver_id = $1",
        "DELETE FROM vehicles WHERE driver_id = $1",
        "DELETE FROM launch_waitlist WHERE user_id = $1",
        "DELETE FROM promo_redemptions WHERE user_id = $1",
        "DELETE FROM referrals WHERE referred_id = $1",
        "DELETE FROM ride_messages WHERE sender_id = $1",
        "DELETE FROM lost_item_reports WHERE reporter_id = $1",
        "DELETE FROM ride_ratings WHERE rater_id = $1 OR ratee_id = $1",
        "UPDATE geo_places SET updated_by = NULL WHERE updated_by = $1",
        "UPDATE rides SET passenger_name = NULL, passenger_phone = NULL WHERE passenger_user_id = $1",
        "UPDATE rides SET passenger_user_id = NULL WHERE passenger_user_id = $1",
        "UPDATE safety_incidents SET user_id = NULL WHERE user_id = $1",
        // Keep the fare and timing (tax), drop where the person went.
        "DELETE FROM ride_stops WHERE ride_id IN (SELECT id FROM rides WHERE rider_id = $1)",
        "UPDATE rides SET pickup_name = '', pickup_address = '', pickup_lat = 0, pickup_lng = 0,
             pickup = 'SRID=4326;POINT(0 0)'::geography,
             dropoff_name = '', dropoff_address = '', dropoff_lat = 0, dropoff_lng = 0,
             stops = '[]'::jsonb, polyline = '', early_end_reason = NULL
         WHERE rider_id = $1",
    ] {
        sqlx::query(sql).bind(user).execute(&mut *tx).await?;
    }

    // Driver profile rows stay for the rides and transfers they own, without the identity.
    sqlx::query(
        "UPDATE drivers SET status = 'suspended', licence_number = '', licence_expiry = NULL,
             approved_at = NULL, review_note = NULL, stripe_account_id = NULL, payouts_enabled = false,
             destination = NULL, destination_name = NULL, destination_set_at = NULL
         WHERE user_id = $1",
    )
    .bind(user)
    .execute(&mut *tx)
    .await?;

    // The tombstone email keeps the UNIQUE/CHECK constraints happy and cannot receive a code.
    sqlx::query(
        "UPDATE users SET
             phone_e164 = NULL,
             email = 'deleted-' || id || '@deleted.invalid',
             first_name = 'Deleted',
             last_name = '',
             phone_verified_at = NULL,
             email_verified_at = NULL,
             stripe_customer_id = NULL,
             deletion_requested_at = NULL,
             purged_at = now(),
             deactivated_at = COALESCE(deactivated_at, now()),
             deactivated_reason = 'account_deleted',
             updated_at = now()
         WHERE id = $1",
    )
    .bind(user)
    .execute(&mut *tx)
    .await?;

    tx.commit().await?;
    tracing::info!(%user, "account purged");
    Ok(())
}
