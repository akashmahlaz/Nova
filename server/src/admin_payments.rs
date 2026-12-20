//! Admin: where the money is. `GET /v1/admin/payments` answers, for the last 30 days:
//!
//! * what riders were charged (captured on Stripe), tips, and Nova's service fees,
//! * what riders still owe after a declined card,
//! * what drivers were sent, and what they're still owed and why (no payout setup yet, or the
//!   rider hasn't paid),
//! * the Stripe balance (available and on its way),
//!
//! plus the latest card trips, one row each, and every driver with money waiting.
//! `POST /v1/admin/payments/{ride}/retry` settles a trip again (capture, extra charge, transfer)
//! and is audited.

use axum::{
    extract::{Path, Query, State},
    http::HeaderMap,
    routing::{get, post},
    Json, Router,
};
use chrono::{DateTime, Utc};
use serde::{Deserialize, Serialize};
use sqlx::FromRow;
use uuid::Uuid;

use crate::{
    admin::{audit, require_admin},
    error::ApiError,
    AppState,
};

pub fn router() -> Router<AppState> {
    Router::new()
        .route("/v1/admin/payments", get(summary))
        .route("/v1/admin/payments/payouts/run", post(run_payouts))
        .route("/v1/admin/payments/{ride}/retry", post(retry))
        .route("/v1/admin/payments/{ride}/refund", post(refund))
        .route("/v1/admin/rides/{ride}/fare", post(correct_fare))
        .route("/v1/admin/cash", get(cash))
        .route("/v1/admin/cash/{driver}/settle", post(settle_cash))
}

#[derive(Serialize, FromRow)]
pub struct Totals {
    currency: String,
    charged_cents: i64,
    tips_cents: i64,
    refunded_cents: i64,
    service_fee_cents: i64,
    owed_by_riders_cents: i64,
    sent_to_drivers_cents: i64,
    waiting_setup_cents: i64,
    waiting_payment_cents: i64,
    trips: i64,
}

#[derive(Serialize, FromRow)]
pub struct TripMoney {
    ride_id: Uuid,
    ended_at: Option<DateTime<Utc>>,
    status: String,
    currency: String,
    rider_name: String,
    driver_name: Option<String>,
    dropoff_name: String,
    fare_cents: i64,
    charged_cents: i64,
    refunded_cents: i64,
    tip_cents: i64,
    driver_share_cents: i64,
    sent_cents: i64,
    /// paid | held | owed | failed | released | none
    rider_state: String,
    /// sent | waiting_setup | waiting_payment | nothing_due
    driver_state: String,
    failure_code: Option<String>,
}

#[derive(Serialize, FromRow)]
pub struct DriverOwed {
    driver_id: Uuid,
    name: String,
    payouts_enabled: bool,
    setup_started: bool,
    currency: String,
    waiting_cents: i64,
    sent_cents: i64,
}

#[derive(Serialize)]
pub struct Balance {
    currency: String,
    available_cents: i64,
    pending_cents: i64,
}

#[derive(Serialize)]
pub struct Summary {
    stripe_enabled: bool,
    totals: Vec<Totals>,
    balance: Vec<Balance>,
    trips: Vec<TripMoney>,
    drivers: Vec<DriverOwed>,
}

/// Per card ride: captured, owed, driver share and transfers (one CTE shared by every query).
const RIDE_MONEY: &str = "
    WITH m AS (
        SELECT r.id, r.status, r.currency, r.rider_id, r.driver_id, r.dropoff_name, r.ended_at,
               r.tip_cents::bigint AS tip,
               COALESCE(r.service_fee_cents, 0)::bigint AS fee,
               (CASE WHEN r.status = 'completed' THEN r.fare_cents ELSE COALESCE(r.cancel_fee_cents, 0) END)::bigint AS due,
               COALESCE((SELECT sum(p.captured_cents) FROM ride_payments p WHERE p.ride_id = r.id AND p.kind IN ('fare', 'extra') AND p.status = 'succeeded'), 0)::bigint AS charged,
               EXISTS (SELECT 1 FROM ride_payments p WHERE p.ride_id = r.id AND p.kind = 'fare' AND p.status = 'held') AS held,
               EXISTS (SELECT 1 FROM ride_payments p WHERE p.ride_id = r.id AND p.status = 'failed') AS failed,
               (SELECT p.failure_code FROM ride_payments p WHERE p.ride_id = r.id AND p.status = 'failed' ORDER BY p.created_at DESC LIMIT 1) AS failure_code,
               COALESCE((SELECT sum(f.amount_cents) FROM ride_refunds f WHERE f.ride_id = r.id AND f.status IN ('pending', 'succeeded', 'requires_action')), 0)::bigint AS refunded,
               (COALESCE(r.driver_earnings_cents, 0) - r.tip_cents)::bigint AS share,
               COALESCE((SELECT sum(t.amount_cents) FROM driver_transfers t WHERE t.ride_id = r.id), 0)::bigint AS sent_amount,
               EXISTS (SELECT 1 FROM driver_transfers t WHERE t.ride_id = r.id AND t.kind = 'earnings') AS earnings_sent,
               COALESCE(d.payouts_enabled, false) AS payouts_enabled
        FROM rides r LEFT JOIN drivers d ON d.user_id = r.driver_id
        WHERE r.payment_method = 'card' AND r.status IN ('completed', 'cancelled', 'no_drivers')
          AND r.ended_at > now() - interval '30 days'
    )";

#[derive(Deserialize)]
pub struct PaymentsQuery {
    limit: Option<i64>,
    offset: Option<i64>,
}

async fn summary(
    State(st): State<AppState>,
    headers: HeaderMap,
    Query(q): Query<PaymentsQuery>,
) -> Result<Json<Summary>, ApiError> {
    require_admin(&st, &headers).await?;
    let limit = q.limit.unwrap_or(100).clamp(1, 500);
    let offset = q.offset.unwrap_or(0).max(0);
    let totals = sqlx::query_as::<_, Totals>(&format!(
        "{RIDE_MONEY}
         SELECT currency,
                sum(charged)::bigint AS charged_cents,
                COALESCE((SELECT sum(p.captured_cents) FROM ride_payments p JOIN m m2 ON m2.id = p.ride_id
                          WHERE p.kind = 'tip' AND p.status = 'succeeded' AND m2.currency = m.currency), 0)::bigint AS tips_cents,
                sum(refunded)::bigint AS refunded_cents,
                sum(CASE WHEN status = 'completed' THEN fee ELSE 0 END)::bigint AS service_fee_cents,
                sum(CASE WHEN failed AND due > charged THEN due - charged ELSE 0 END)::bigint AS owed_by_riders_cents,
                sum(sent_amount)::bigint AS sent_to_drivers_cents,
                sum(CASE WHEN NOT earnings_sent AND share > 0 AND NOT payouts_enabled THEN share ELSE 0 END)::bigint AS waiting_setup_cents,
                sum(CASE WHEN NOT earnings_sent AND share > 0 AND payouts_enabled THEN share ELSE 0 END)::bigint AS waiting_payment_cents,
                count(*) FILTER (WHERE status = 'completed') AS trips
         FROM m GROUP BY currency ORDER BY currency"
    ))
    .fetch_all(&st.pool)
    .await?;

    let trips = sqlx::query_as::<_, TripMoney>(&format!(
        "{RIDE_MONEY}
         SELECT m.id AS ride_id, m.ended_at, m.status, m.currency,
                concat_ws(' ', ru.first_name, ru.last_name) AS rider_name,
                NULLIF(concat_ws(' ', du.first_name, du.last_name), '') AS driver_name,
                m.dropoff_name, m.due AS fare_cents, m.charged AS charged_cents, m.refunded AS refunded_cents, m.tip AS tip_cents,
                GREATEST(m.share, 0) AS driver_share_cents, m.sent_amount AS sent_cents,
                CASE WHEN m.due = 0 AND NOT m.held THEN 'none'
                     WHEN m.held THEN 'held'
                     WHEN m.charged >= m.due THEN 'paid'
                     WHEN m.failed THEN 'owed'
                     ELSE 'failed' END AS rider_state,
                CASE WHEN m.share <= 0 THEN 'nothing_due'
                     WHEN m.earnings_sent THEN 'sent'
                     WHEN NOT m.payouts_enabled THEN 'waiting_setup'
                     ELSE 'waiting_payment' END AS driver_state,
                m.failure_code
         FROM m
         JOIN users ru ON ru.id = m.rider_id
         LEFT JOIN users du ON du.id = m.driver_id
         ORDER BY m.ended_at DESC NULLS LAST
         LIMIT $1 OFFSET $2"
    ))
    .bind(limit)
    .bind(offset)
    .fetch_all(&st.pool)
    .await?;

    let drivers = sqlx::query_as::<_, DriverOwed>(&format!(
        "{RIDE_MONEY}
         SELECT d.user_id AS driver_id, concat_ws(' ', u.first_name, u.last_name) AS name,
                d.payouts_enabled, d.stripe_account_id IS NOT NULL AS setup_started, m.currency,
                sum(CASE WHEN NOT m.earnings_sent AND m.share > 0 THEN m.share ELSE 0 END)::bigint AS waiting_cents,
                sum(m.sent_amount)::bigint AS sent_cents
         FROM m JOIN drivers d ON d.user_id = m.driver_id JOIN users u ON u.id = d.user_id
         GROUP BY d.user_id, u.first_name, u.last_name, d.payouts_enabled, d.stripe_account_id, m.currency
         ORDER BY waiting_cents DESC"
    ))
    .fetch_all(&st.pool)
    .await?;

    let balance = match crate::payments::balance(&st).await {
        Some(b) => b.into_iter().map(|(currency, available_cents, pending_cents)| Balance { currency, available_cents, pending_cents }).collect(),
        None => Vec::new(),
    };
    Ok(Json(Summary { stripe_enabled: st.cfg.stripe.is_some(), totals, balance, trips, drivers }))
}

/// `POST /v1/admin/payments/payouts/run`: immediately settles held rides and sends all pending driver transfers.
async fn run_payouts(State(st): State<AppState>, headers: HeaderMap) -> Result<Json<serde_json::Value>, ApiError> {
    let admin = require_admin(&st, &headers).await?;
    if st.cfg.stripe.is_none() {
        return Err(ApiError::Unavailable("payments_unavailable"));
    }
    let (attempted, succeeded) = crate::payments::run_pending_payouts(&st).await;
    audit(
        &st,
        admin.id,
        "payouts.run",
        "user",
        admin.id,
        &format!("Ran pending payouts: {succeeded}/{attempted} settled"),
        None,
    )
    .await;
    Ok(Json(serde_json::json!({ "attempted": attempted, "succeeded": succeeded })))
}

async fn retry(State(st): State<AppState>, headers: HeaderMap, Path(ride): Path<Uuid>) -> Result<Json<serde_json::Value>, ApiError> {
    let admin = require_admin(&st, &headers).await?;
    let result = crate::payments::settle(&st, ride).await;
    let ok = result.is_ok();
    audit(&st, admin.id, "payment.retried", "ride", ride, if ok { "Settled the trip's payment again" } else { "Tried to settle the trip's payment again" }, None).await;
    result?;
    Ok(Json(serde_json::json!({ "ok": true })))
}

#[derive(Deserialize)]
pub struct RefundReq {
    /// Cents to refund; everything still refundable when left out.
    amount_cents: Option<i64>,
    /// Why, in the admin's words (kept on the refund and in the audit log).
    note: String,
    /// Take the driver's share of it back too (a trip that went wrong on their side).
    #[serde(default)]
    from_driver: bool,
}

/// `POST /v1/admin/payments/{ride}/refund`: money back to the rider's card. Audited.
async fn refund(State(st): State<AppState>, headers: HeaderMap, Path(ride): Path<Uuid>, Json(req): Json<RefundReq>) -> Result<Json<crate::payments::RefundOutcome>, ApiError> {
    let admin = require_admin(&st, &headers).await?;
    let note = req.note.trim();
    if note.is_empty() || note.len() > 500 {
        return Err(ApiError::BadRequest("note_required"));
    }
    let out = crate::payments::refund(&st, ride, admin.id, req.amount_cents, note, req.from_driver).await?;
    audit(
        &st, admin.id, "payment.refunded", "ride", ride,
        &format!("Refunded {} to the rider{}", crate::payments::money(out.refunded_cents + out.pending_cents, &out.currency),
            if out.driver_cents > 0 { format!(", {} from the driver", crate::payments::money(out.driver_cents, &out.currency)) } else { String::new() }),
        Some(note),
    )
    .await;
    Ok(Json(out))
}

#[derive(Deserialize)]
pub struct FareReq {
    fare_cents: i64,
    note: String,
}

/// `POST /v1/admin/rides/{ride}/fare`: lowers a finished card trip's fare and refunds the
/// difference (the driver's share of it comes back too). Audited.
async fn correct_fare(State(st): State<AppState>, headers: HeaderMap, Path(ride): Path<Uuid>, Json(req): Json<FareReq>) -> Result<Json<crate::payments::RefundOutcome>, ApiError> {
    let admin = require_admin(&st, &headers).await?;
    let note = req.note.trim();
    if note.is_empty() || note.len() > 500 {
        return Err(ApiError::BadRequest("note_required"));
    }
    let out = crate::payments::correct_fare(&st, ride, admin.id, req.fare_cents, note).await?;
    audit(
        &st, admin.id, "fare.corrected", "ride", ride,
        &format!("Fare lowered to {}; {} back to the rider", crate::payments::money(req.fare_cents, &out.currency),
            crate::payments::money(out.refunded_cents + out.pending_cents, &out.currency)),
        Some(note),
    )
    .await;
    Ok(Json(out))
}

// ---------- cash settling ----------

#[derive(Serialize, FromRow)]
pub struct CashDriver {
    driver_id: Uuid,
    name: String,
    phone: Option<String>,
    currency: String,
    /// Cash trips counted (since cash settling started for them).
    trips: i64,
    /// Nova's part of those trips.
    owed_cents: i64,
    /// Taken off card payouts, paid or waived, less refunds that made it owed again.
    settled_cents: i64,
    balance_cents: i64,
    last_settled_at: Option<DateTime<Utc>>,
    /// With payouts on, what's owed comes off their next card trip by itself.
    payouts_enabled: bool,
}

#[derive(Serialize, FromRow)]
pub struct CashSettlement {
    id: Uuid,
    driver_id: Uuid,
    driver_name: String,
    kind: String,
    currency: String,
    amount_cents: i64,
    ride_id: Option<Uuid>,
    note: Option<String>,
    admin_name: Option<String>,
    created_at: DateTime<Utc>,
}

#[derive(Serialize)]
pub struct CashRes {
    drivers: Vec<CashDriver>,
    recent: Vec<CashSettlement>,
}

/// `GET /v1/admin/cash`: what each driver owes Nova from cash trips, and the latest settlements.
async fn cash(State(st): State<AppState>, headers: HeaderMap) -> Result<Json<CashRes>, ApiError> {
    require_admin(&st, &headers).await?;
    let drivers: Vec<CashDriver> = sqlx::query_as(
        "WITH owed AS (
             SELECT r.driver_id, r.currency, count(*) AS trips,
                    sum(GREATEST(r.fare_cents - (COALESCE(r.driver_earnings_cents, r.fare_cents) - r.tip_cents), 0))::bigint AS cents
             FROM rides r JOIN drivers d ON d.user_id = r.driver_id
             WHERE r.payment_method = 'cash' AND r.status = 'completed' AND r.ended_at >= d.cash_owed_from
             GROUP BY r.driver_id, r.currency
         ), settled AS (
             SELECT driver_id, currency, max(created_at) AS last_at,
                    sum(CASE WHEN kind = 'clawback' THEN -amount_cents ELSE amount_cents END)::bigint AS cents
             FROM driver_cash_settlements GROUP BY driver_id, currency
         )
         SELECT d.user_id AS driver_id, concat_ws(' ', u.first_name, u.last_name) AS name, u.phone_e164 AS phone,
                COALESCE(o.currency, s.currency) AS currency, COALESCE(o.trips, 0)::bigint AS trips,
                COALESCE(o.cents, 0)::bigint AS owed_cents, COALESCE(s.cents, 0)::bigint AS settled_cents,
                (COALESCE(o.cents, 0) - COALESCE(s.cents, 0))::bigint AS balance_cents,
                s.last_at AS last_settled_at, d.payouts_enabled
         FROM owed o FULL JOIN settled s ON s.driver_id = o.driver_id AND s.currency = o.currency
         JOIN drivers d ON d.user_id = COALESCE(o.driver_id, s.driver_id)
         JOIN users u ON u.id = d.user_id
         ORDER BY balance_cents DESC, name",
    )
    .fetch_all(&st.pool)
    .await?;
    let recent: Vec<CashSettlement> = sqlx::query_as(
        "SELECT s.id, s.driver_id, concat_ws(' ', du.first_name, du.last_name) AS driver_name, s.kind, s.currency,
                s.amount_cents, s.ride_id, s.note, NULLIF(concat_ws(' ', au.first_name, au.last_name), '') AS admin_name, s.created_at
         FROM driver_cash_settlements s
         JOIN users du ON du.id = s.driver_id
         LEFT JOIN users au ON au.id = s.admin_id
         ORDER BY s.created_at DESC LIMIT 50",
    )
    .fetch_all(&st.pool)
    .await?;
    Ok(Json(CashRes { drivers, recent }))
}

#[derive(Deserialize)]
pub struct SettleReq {
    /// "paid" (the driver paid Nova) or "waived".
    kind: String,
    amount_cents: i64,
    currency: String,
    /// Why, in the admin's words (kept on the settlement and in the audit log).
    note: String,
}

#[derive(Serialize)]
pub struct SettleRes {
    currency: String,
    balance_cents: i64,
}

/// `POST /v1/admin/cash/{driver}/settle`: records cash a driver paid Nova, or lets it go. Audited.
async fn settle_cash(State(st): State<AppState>, headers: HeaderMap, Path(driver): Path<Uuid>, Json(req): Json<SettleReq>) -> Result<Json<SettleRes>, ApiError> {
    let admin = require_admin(&st, &headers).await?;
    let note = req.note.trim();
    if note.is_empty() || note.len() > 500 {
        return Err(ApiError::BadRequest("note_required"));
    }
    if !matches!(req.kind.as_str(), "paid" | "waived") {
        return Err(ApiError::BadRequest("invalid_kind"));
    }
    if req.amount_cents <= 0 {
        return Err(ApiError::BadRequest("invalid_amount"));
    }
    let currency = req.currency.trim().to_ascii_uppercase();
    let mut tx = st.pool.begin().await?;
    // One change at a time per driver, alongside payouts taking cash off card earnings.
    let found: Option<i32> = sqlx::query_scalar("SELECT 1 FROM drivers WHERE user_id = $1 FOR UPDATE")
        .bind(driver)
        .fetch_optional(&mut *tx)
        .await?;
    if found.is_none() {
        return Err(ApiError::NotFound("driver_not_found"));
    }
    let owed = crate::payments::cash_owed(&mut *tx, driver)
        .await?
        .into_iter()
        .find(|(c, _)| c.eq_ignore_ascii_case(&currency))
        .map(|(_, c)| c)
        .unwrap_or(0);
    if req.amount_cents > owed {
        return Err(ApiError::Conflict("more_than_owed"));
    }
    sqlx::query(
        "INSERT INTO driver_cash_settlements (id, driver_id, kind, currency, amount_cents, note, admin_id)
         VALUES ($1, $2, $3, $4, $5, $6, $7)",
    )
    .bind(Uuid::now_v7())
    .bind(driver)
    .bind(&req.kind)
    .bind(&currency)
    .bind(req.amount_cents)
    .bind(note)
    .bind(admin.id)
    .execute(&mut *tx)
    .await?;
    tx.commit().await?;
    let amount = crate::payments::money(req.amount_cents, &currency);
    let said = if req.kind == "paid" { "marked as paid" } else { "waived" };
    audit(&st, admin.id, "cash.settled", "driver", driver, &format!("{amount} of cash owed {said}"), Some(note)).await;
    crate::account::notify(
        &st, driver, "driver", "payout", "cash_settled", "Cash balance updated",
        &format!("{amount} of the cash you owe Nova was {said}."),
        None,
    )
    .await;
    Ok(Json(SettleRes { balance_cents: owed - req.amount_cents, currency }))
}
