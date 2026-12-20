//! Real money through Stripe: saved cards for riders, holds and captures per ride, tips, and the
//! driver's share paid to their Stripe Connect account. Like Uber:
//!
//! * The rider saves a card once (PaymentSheet: `POST /v1/payments/setup`).
//! * Booking with a card holds the upfront fare on it (manual capture), so a ride is never
//!   dispatched on a card that can't pay. Scheduled rides are charged at the end instead, because
//!   a card hold only lasts about a week.
//! * When the ride ends [settle] captures the final fare: less releases the rest, more is charged
//!   as an extra payment; a free cancellation releases the hold, a fee captures only the fee.
//! * Tips are their own payment and go to the driver in full.
//! * The driver's earnings are transferred to their connected account once they've finished
//!   Stripe's onboarding (`POST /v1/driver/payouts/onboard`). Anything owed before that is sent
//!   by the retry job as soon as payouts are enabled.
//! * Cash rides move no money through Nova.
//! * When a card fails after the trip (declined, expired), the rider owes the rest: the app shows
//!   it (`GET /v1/payments/due`), new bookings wait until it's paid, and the rider pays it on
//!   session through PaymentSheet with any card, 3-D Secure included (`.../due/{ride}/intent`).
//!
//! Every call is idempotent per ride (Stripe `Idempotency-Key`), and a job retries anything left
//! half-done (network errors, server restarts), so running [settle] twice is safe.

use std::time::Duration;

use axum::{
    body::Bytes,
    extract::{Path, State},
    http::HeaderMap,
    routing::{delete, get, post},
    Json, Router,
};
use chrono::Utc;
use hmac::{Hmac, KeyInit, Mac};
use serde::{Deserialize, Serialize};
use serde_json::{json, Value};
use sha2::Sha256;
use uuid::Uuid;

use crate::{auth::require_user_id, config::StripeConfig, error::ApiError, AppState};

const API: &str = "https://api.stripe.com/v1";
/// How often the retry job looks for unsettled rides and unpaid transfers.
const RETRY_EVERY: Duration = Duration::from_secs(300);
/// Webhook timestamps older than this are rejected (replay protection, Stripe's default).
const WEBHOOK_TOLERANCE_SECS: i64 = 300;

pub fn router() -> Router<AppState> {
    Router::new()
        .route("/v1/payments/config", get(config))
        .route("/v1/payments/setup", post(setup))
        .route("/v1/payments/methods", get(methods))
        .route("/v1/payments/methods/{id}", delete(remove_method))
        .route("/v1/payments/webhook", post(webhook))
        .route("/v1/payments/due", get(due))
        .route("/v1/payments/due/{ride}/intent", post(due_intent))
        .route("/v1/payments/due/{ride}/check", post(due_check))
        .route("/v1/driver/payouts/onboard", post(onboard))
        .route("/v1/driver/payouts/status", get(payout_status))
        .route("/v1/driver/cash", get(driver_cash))
}

// ---------- Stripe client ----------

fn stripe(st: &AppState) -> Result<&StripeConfig, ApiError> {
    st.cfg.stripe.as_ref().ok_or(ApiError::Unavailable("payments_unavailable"))
}

/// A failed Stripe call: the HTTP-level error or Stripe's error object.
#[derive(Debug)]
struct StripeError {
    code: Option<String>,
    decline_code: Option<String>,
    message: Option<String>,
    /// The PaymentIntent Stripe created before failing (declines still create one).
    intent_id: Option<String>,
}

impl From<StripeError> for ApiError {
    fn from(e: StripeError) -> Self {
        let msg = e.message.as_deref().unwrap_or_default().to_ascii_lowercase();
        if msg.contains("signed up for connect") || (msg.contains("connect") && msg.contains("not enabled")) {
            return ApiError::Unavailable("connect_not_enabled");
        }
        if msg.contains("return_url") || msg.contains("refresh_url") || msg.contains("valid url") {
            return ApiError::BadRequest("payout_return_url_invalid");
        }
        if msg.contains("country")
            && (msg.contains("not supported") || msg.contains("unsupported") || msg.contains("cross-border") || msg.contains("recipient"))
        {
            return ApiError::BadRequest("payout_country_unsupported");
        }
        match e.code.as_deref() {
            Some(
                "card_declined"
                | "expired_card"
                | "incorrect_cvc"
                | "processing_error"
                | "insufficient_funds"
                | "payment_method_unactivated"
                | "payment_method_provider_decline",
            ) => ApiError::Conflict("card_declined"),
            Some("authentication_required") => ApiError::Conflict("card_needs_authentication"),
            Some("amount_too_small") => ApiError::BadRequest("fare_below_card_minimum"),
            Some("currency_not_supported") => ApiError::BadRequest("card_unavailable_here"),
            Some("resource_missing") => ApiError::NotFound("payment_method_not_found"),
            Some("country_unsupported") => ApiError::BadRequest("payout_country_unsupported"),
            _ => ApiError::Unavailable("payments_failed"),
        }
    }
}

async fn call(
    st: &AppState,
    method: reqwest::Method,
    path: &str,
    params: &[(String, String)],
    idempotency_key: Option<&str>,
) -> Result<Value, StripeError> {
    let cfg = stripe(st).map_err(|_| StripeError { code: Some("not_configured".into()), decline_code: None, message: None, intent_id: None })?;
    let mut req = st
        .http
        .request(method.clone(), format!("{API}{path}"))
        .bearer_auth(&cfg.secret_key)
        .timeout(Duration::from_secs(20));
    req = if method == reqwest::Method::GET { req.query(params) } else { req.form(params) };
    if let Some(key) = idempotency_key {
        req = req.header("Idempotency-Key", key);
    }
    let res = req.send().await.map_err(|e| {
        tracing::warn!(error = %e, path, "stripe unreachable");
        StripeError { code: None, decline_code: None, message: None, intent_id: None }
    })?;
    let status = res.status();
    let ok = status.is_success();
    let body: Value = res.json().await.unwrap_or(Value::Null);
    if ok {
        return Ok(body);
    }
    let err = &body["error"];
    tracing::warn!(path, status = %status, code = ?err["code"], decline = ?err["decline_code"], message = ?err["message"], "stripe error");
    Err(StripeError {
        code: err["code"].as_str().map(String::from),
        decline_code: err["decline_code"].as_str().map(String::from),
        message: err["message"].as_str().map(String::from),
        intent_id: err["payment_intent"]["id"].as_str().map(String::from),
    })
}

fn p(k: &str, v: impl ToString) -> (String, String) {
    (k.to_string(), v.to_string())
}

/// Pure check for whether `allowed` permits `currency` (`"*"` permits any valid ISO-4217 code).
fn currency_allowed(allowed: &[String], currency: &str) -> bool {
    let cur = currency.trim();
    if cur.len() != 3 || !cur.bytes().all(|b| b.is_ascii_alphabetic()) {
        return false;
    }
    allowed.iter().any(|x| x == "*" || x.eq_ignore_ascii_case(cur))
}

/// Whether cards are taken in this currency.
pub(crate) fn takes_cards(st: &AppState, currency: &str) -> bool {
    st.cfg.stripe.as_ref().is_some_and(|c| currency_allowed(&c.currencies, currency))
}

// ---------- riders: saved cards ----------

#[derive(Serialize)]
struct PaymentsConfig {
    enabled: bool,
    publishable_key: Option<String>,
    /// True when cards are accepted in every active service-area currency (`STRIPE_CURRENCIES=*`).
    all_currencies: bool,
    /// Lowercase ISO currencies cards work in, or `["*"]` when all active currencies are enabled.
    currencies: Vec<String>,
}

async fn config(State(st): State<AppState>) -> Json<PaymentsConfig> {
    Json(match &st.cfg.stripe {
        Some(c) => PaymentsConfig {
            enabled: true,
            publishable_key: Some(c.publishable_key.clone()),
            all_currencies: c.currencies.iter().any(|x| x == "*"),
            currencies: c.currencies.clone(),
        },
        None => PaymentsConfig { enabled: false, publishable_key: None, all_currencies: false, currencies: Vec::new() },
    })
}

/// The rider's Stripe customer, created on first use.
async fn customer(st: &AppState, user: Uuid) -> Result<String, ApiError> {
    let row: Option<(Option<String>, Option<String>, Option<String>, Option<String>)> = sqlx::query_as(
        "SELECT stripe_customer_id, email, phone_e164, trim(concat_ws(' ', first_name, last_name)) FROM users WHERE id = $1",
    )
    .bind(user)
    .fetch_optional(&st.pool)
    .await?;
    let Some((existing, email, phone, name)) = row else { return Err(ApiError::Unauthorized) };
    if let Some(id) = existing {
        return Ok(id);
    }
    let mut params = vec![p("metadata[user_id]", user)];
    if let Some(e) = email { params.push(p("email", e)); }
    if let Some(ph) = phone { params.push(p("phone", ph)); }
    if let Some(n) = name.filter(|n| !n.is_empty()) { params.push(p("name", n)); }
    let created = call(st, reqwest::Method::POST, "/customers", &params, Some(&format!("customer-{user}"))).await?;
    let id = created["id"].as_str().ok_or(ApiError::Unavailable("payments_failed"))?.to_string();
    // A concurrent request may have won; keep whichever was stored first.
    let stored: String = sqlx::query_scalar(
        "UPDATE users SET stripe_customer_id = COALESCE(stripe_customer_id, $2) WHERE id = $1 RETURNING stripe_customer_id",
    )
    .bind(user)
    .bind(&id)
    .fetch_one(&st.pool)
    .await?;
    Ok(stored)
}

#[derive(Serialize)]
struct SetupRes {
    publishable_key: String,
    customer_id: String,
    customer_session_client_secret: String,
    setup_intent_client_secret: String,
}

/// Everything PaymentSheet needs to add (or remove) a card for later rides.
async fn setup(State(st): State<AppState>, headers: HeaderMap) -> Result<Json<SetupRes>, ApiError> {
    let user = require_user_id(&st, &headers)?;
    crate::geo::rate_limit(&st, "payment_setup", user, 10, 60).await?;
    let cfg = stripe(&st)?.clone();
    let customer_id = customer(&st, user).await?;
    let intent = call(
        &st,
        reqwest::Method::POST,
        "/setup_intents",
        &[p("customer", &customer_id), p("usage", "off_session"), p("automatic_payment_methods[enabled]", "true")],
        None,
    )
    .await?;
    let session = call(
        &st,
        reqwest::Method::POST,
        "/customer_sessions",
        &[
            p("customer", &customer_id),
            p("components[mobile_payment_element][enabled]", "true"),
            p("components[mobile_payment_element][features][payment_method_save]", "enabled"),
            p("components[mobile_payment_element][features][payment_method_redisplay]", "enabled"),
            p("components[mobile_payment_element][features][payment_method_remove]", "enabled"),
        ],
        None,
    )
    .await?;
    Ok(Json(SetupRes {
        publishable_key: cfg.publishable_key,
        customer_id,
        customer_session_client_secret: session["client_secret"].as_str().unwrap_or_default().into(),
        setup_intent_client_secret: intent["client_secret"].as_str().unwrap_or_default().into(),
    }))
}

#[derive(Serialize)]
pub(crate) struct Card {
    id: String,
    brand: String,
    last4: String,
    exp_month: i64,
    exp_year: i64,
}

async fn cards(st: &AppState, customer_id: &str) -> Result<Vec<Card>, ApiError> {
    let list = call(
        st,
        reqwest::Method::GET,
        &format!("/customers/{customer_id}/payment_methods"),
        &[p("type", "card"), p("limit", 20)],
        None,
    )
    .await?;
    Ok(list["data"]
        .as_array()
        .map(|a| {
            a.iter()
                .map(|pm| Card {
                    id: pm["id"].as_str().unwrap_or_default().into(),
                    brand: pm["card"]["brand"].as_str().unwrap_or_default().into(),
                    last4: pm["card"]["last4"].as_str().unwrap_or_default().into(),
                    exp_month: pm["card"]["exp_month"].as_i64().unwrap_or(0),
                    exp_year: pm["card"]["exp_year"].as_i64().unwrap_or(0),
                })
                .collect()
        })
        .unwrap_or_default())
}

async fn methods(State(st): State<AppState>, headers: HeaderMap) -> Result<Json<Vec<Card>>, ApiError> {
    let user = require_user_id(&st, &headers)?;
    stripe(&st)?;
    let existing: Option<String> = sqlx::query_scalar("SELECT stripe_customer_id FROM users WHERE id = $1")
        .bind(user)
        .fetch_one(&st.pool)
        .await?;
    match existing {
        Some(c) => Ok(Json(cards(&st, &c).await?)),
        None => Ok(Json(Vec::new())),
    }
}

async fn remove_method(State(st): State<AppState>, headers: HeaderMap, Path(id): Path<String>) -> Result<Json<Vec<Card>>, ApiError> {
    let user = require_user_id(&st, &headers)?;
    let customer_id = customer(&st, user).await?;
    // Only the rider's own cards can be removed.
    if !cards(&st, &customer_id).await?.iter().any(|c| c.id == id) {
        return Err(ApiError::NotFound("payment_method_not_found"));
    }
    call(&st, reqwest::Method::POST, &format!("/payment_methods/{id}/detach"), &[], None).await?;
    Ok(Json(cards(&st, &customer_id).await?))
}

/// The card a ride is charged to: the newest saved card.
async fn default_card(st: &AppState, user: Uuid) -> Result<(String, String), ApiError> {
    let customer_id = customer(st, user).await?;
    let card = cards(st, &customer_id).await?.into_iter().next().ok_or(ApiError::BadRequest("no_saved_card"))?;
    Ok((customer_id, card.id))
}

/// A rider must have a saved card to book (scheduled rides are held later, see dispatch.rs).
pub(crate) async fn require_card(st: &AppState, rider: Uuid) -> Result<(), ApiError> {
    stripe(st)?;
    default_card(st, rider).await.map(|_| ())
}

/// Holds a scheduled ride's upfront fare when it comes due. Already held: nothing to do.
pub(crate) async fn hold_scheduled(st: &AppState, ride: Uuid) -> Result<(), ApiError> {
    let (rider, amount, currency, method, held): (Uuid, i64, String, String, bool) = sqlx::query_as(
        "SELECT rider_id, COALESCE(upfront_fare_cents, fare_cents)::bigint, currency, payment_method,
                EXISTS (SELECT 1 FROM ride_payments p WHERE p.ride_id = r.id AND p.kind = 'fare')
         FROM rides r WHERE id = $1",
    )
    .bind(ride)
    .fetch_one(&st.pool)
    .await?;
    if method != "card" || held {
        return Ok(());
    }
    let h = hold(st, rider, ride, amount, &currency).await?;
    if let Err(e) = record_hold(&st.pool, ride, &h, amount, &currency).await {
        release(st, h).await;
        return Err(e);
    }
    Ok(())
}

/// Stripe balance per currency: (currency, available, pending). None when unreachable.
pub(crate) async fn balance(st: &AppState) -> Option<Vec<(String, i64, i64)>> {
    let b = call(st, reqwest::Method::GET, "/balance", &[], None).await.ok()?;
    let mut out: Vec<(String, i64, i64)> = Vec::new();
    for (key, idx) in [("available", 1), ("pending", 2)] {
        for e in b[key].as_array().into_iter().flatten() {
            let cur = e["currency"].as_str().unwrap_or_default().to_ascii_uppercase();
            let amt = e["amount"].as_i64().unwrap_or(0);
            let row_idx = match out.iter().position(|r| r.0 == cur) {
                Some(i) => i,
                None => {
                    out.push((cur, 0, 0));
                    out.len() - 1
                }
            };
            if idx == 1 { out[row_idx].1 += amt } else { out[row_idx].2 += amt }
        }
    }
    Some(out)
}

// ---------- per-ride money ----------

/// A hold placed for a booking, recorded once the ride row exists.
pub(crate) struct Hold {
    intent_id: String,
}

/// Holds the upfront fare on the rider's saved card before a ride is dispatched.
pub(crate) async fn hold(st: &AppState, rider: Uuid, ride: Uuid, amount_cents: i64, currency: &str) -> Result<Hold, ApiError> {
    if !takes_cards(st, currency) {
        return Err(ApiError::BadRequest("card_unavailable_here"));
    }
    let (customer_id, pm) = default_card(st, rider).await?;
    let params = [
        p("amount", amount_cents),
        p("currency", currency.to_ascii_lowercase()),
        p("customer", &customer_id),
        p("payment_method", &pm),
        p("capture_method", "manual"),
        p("off_session", "true"),
        p("payment_method_types[]", "card"),
        p("confirm", "true"),
        p("description", "Nova ride"),
        p("metadata[ride_id]", ride),
        p("metadata[kind]", "fare"),
    ];
    match call(st, reqwest::Method::POST, "/payment_intents", &params, Some(&format!("hold-{ride}"))).await {
        Ok(pi) if pi["status"] == "requires_capture" => Ok(Hold { intent_id: pi["id"].as_str().unwrap_or_default().into() }),
        Ok(pi) => {
            // Anything else (e.g. requires_action for 3-D Secure) can't be used off-session.
            if let Some(id) = pi["id"].as_str() {
                let _ = call(st, reqwest::Method::POST, &format!("/payment_intents/{id}/cancel"), &[], None).await;
            }
            Err(ApiError::Conflict("card_needs_authentication"))
        }
        Err(e) => {
            if let Some(id) = &e.intent_id {
                let _ = call(st, reqwest::Method::POST, &format!("/payment_intents/{id}/cancel"), &[], None).await;
            }
            Err(e.into())
        }
    }
}

/// Records a hold against the ride (in the booking transaction).
pub(crate) async fn record_hold<'e>(db: impl sqlx::PgExecutor<'e>, ride: Uuid, h: &Hold, amount_cents: i64, currency: &str) -> Result<(), ApiError> {
    sqlx::query(
        "INSERT INTO ride_payments (id, ride_id, kind, intent_id, currency, amount_cents, status)
         VALUES ($1, $2, 'fare', $3, $4, $5, 'held')",
    )
    .bind(Uuid::now_v7())
    .bind(ride)
    .bind(&h.intent_id)
    .bind(currency)
    .bind(amount_cents)
    .execute(db)
    .await?;
    Ok(())
}

/// Lets go of a hold when the booking itself failed after it was placed.
pub(crate) async fn release(st: &AppState, h: Hold) {
    let _ = call(st, reqwest::Method::POST, &format!("/payment_intents/{}/cancel", h.intent_id), &[], None).await;
}

/// Settles a finished card ride in the background (see the module docs).
pub(crate) fn spawn_settle(st: &AppState, ride: Uuid) {
    let st = st.clone();
    tokio::spawn(async move {
        if let Err(e) = settle(&st, ride).await {
            tracing::warn!(%ride, error = ?e, "ride settlement failed; the retry job will try again");
            tell_rider_if_owed(&st, ride).await;
        }
    });
}

/// After a failed charge: if the rider now owes money for the ride, say so in the inbox and on
/// their open app, which shows Payment failed.
async fn tell_rider_if_owed(st: &AppState, ride: Uuid) {
    let Ok(Some(rider)) = sqlx::query_scalar::<_, Uuid>("SELECT rider_id FROM rides WHERE id = $1").bind(ride).fetch_optional(&st.pool).await else {
        return;
    };
    let Ok(owed) = owed(st, rider).await else { return };
    let Some(d) = owed.into_iter().find(|d| d.ride_id == ride) else { return };
    crate::account::notify(st, rider, "rider", "trip", "payment_failed", "Your card was declined",
        &format!("The trip to {} still needs paying. Pay it with another card in the app.", d.dropoff_name), Some(ride)).await;
    st.hub.send(rider, json!({ "type": "payment_due", "ride_id": ride }));
}

#[derive(sqlx::FromRow)]
struct Finished {
    status: String,
    payment_method: String,
    currency: String,
    rider_id: Uuid,
    fare_cents: i64,
    cancel_fee_cents: Option<i64>,
}

pub(crate) async fn settle(st: &AppState, ride: Uuid) -> Result<(), ApiError> {
    if st.cfg.stripe.is_none() {
        return Ok(());
    }
    let Some(r) = sqlx::query_as::<_, Finished>(
        "SELECT status, payment_method, currency, rider_id, fare_cents, cancel_fee_cents::bigint FROM rides WHERE id = $1",
    )
    .bind(ride)
    .fetch_optional(&st.pool)
    .await?
    else {
        return Ok(());
    };
    if r.payment_method != "card" || !matches!(r.status.as_str(), "completed" | "cancelled" | "no_drivers") {
        return Ok(());
    }
    let target = match r.status.as_str() {
        "completed" => r.fare_cents,
        "cancelled" => r.cancel_fee_cents.unwrap_or(0),
        _ => 0,
    };
    let held: Option<(Uuid, String, i64, String)> = sqlx::query_as(
        "SELECT id, intent_id, amount_cents, status FROM ride_payments WHERE ride_id = $1 AND kind = 'fare'",
    )
    .bind(ride)
    .fetch_optional(&st.pool)
    .await?;

    let mut covered = 0i64;
    match held {
        Some((row, intent, amount, status)) if status == "held" => {
            if target == 0 {
                call(st, reqwest::Method::POST, &format!("/payment_intents/{intent}/cancel"), &[], Some(&format!("release-{ride}"))).await?;
                mark(st, row, "released", 0).await?;
            } else {
                let take = target.min(amount);
                call(
                    st,
                    reqwest::Method::POST,
                    &format!("/payment_intents/{intent}/capture"),
                    &[p("amount_to_capture", take)],
                    Some(&format!("capture-{ride}")),
                )
                .await?;
                mark(st, row, "succeeded", take).await?;
                covered = take;
            }
        }
        Some((_, _, _, status)) if status == "succeeded" => {
            covered = sqlx::query_scalar("SELECT COALESCE(sum(captured_cents), 0)::bigint FROM ride_payments WHERE ride_id = $1 AND kind IN ('fare', 'extra') AND status = 'succeeded'")
                .bind(ride)
                .fetch_one(&st.pool)
                .await?;
        }
        _ => {}
    }
    // Above the hold (longer trip, wait fee), or no hold at all (scheduled ride): charge the rest.
    let rest = target - covered;
    if rest > 0 {
        let already: bool = sqlx::query_scalar("SELECT EXISTS (SELECT 1 FROM ride_payments WHERE ride_id = $1 AND kind = 'extra' AND status = 'succeeded')")
            .bind(ride)
            .fetch_one(&st.pool)
            .await?;
        if !already {
            charge(st, r.rider_id, ride, "extra", rest, &r.currency).await?;
        }
    }
    transfer_due(st, ride).await
}

async fn mark(st: &AppState, row: Uuid, status: &str, captured: i64) -> Result<(), ApiError> {
    sqlx::query("UPDATE ride_payments SET status = $2, captured_cents = $3, updated_at = now() WHERE id = $1")
        .bind(row)
        .bind(status)
        .bind(captured)
        .execute(&st.pool)
        .await?;
    Ok(())
}

/// A one-off charge on the rider's saved card (extra fare or a tip), captured at once.
async fn charge(st: &AppState, rider: Uuid, ride: Uuid, kind: &str, amount: i64, currency: &str) -> Result<(), ApiError> {
    let (customer_id, pm) = default_card(st, rider).await?;
    let row = Uuid::now_v7();
    let result = call(
        st,
        reqwest::Method::POST,
        "/payment_intents",
        &[
            p("amount", amount),
            p("currency", currency.to_ascii_lowercase()),
            p("customer", &customer_id),
            p("payment_method", &pm),
            p("off_session", "true"),
            p("payment_method_types[]", "card"),
            p("confirm", "true"),
            p("description", if kind == "tip" { "Nova tip" } else { "Nova ride" }),
            p("metadata[ride_id]", ride),
            p("metadata[kind]", kind),
        ],
        // Per-attempt key so retrying a failed tip or extra charge with a different card/amount works.
        Some(&format!("{kind}-{ride}-{row}")),
    )
    .await;
    let (status, intent, failure) = match &result {
        Ok(pi) if pi["status"] == "succeeded" => ("succeeded", pi["id"].as_str().map(String::from), None),
        Ok(pi) => {
            // Anything else (e.g. requires_action for 3-D Secure) can't finish off-session: cancel it
            // so we don't leave orphaned incomplete PaymentIntents in Stripe.
            if let Some(id) = pi["id"].as_str() {
                let _ = call(st, reqwest::Method::POST, &format!("/payment_intents/{id}/cancel"), &[], None).await;
            }
            ("failed", pi["id"].as_str().map(String::from), Some("not_succeeded".to_string()))
        }
        Err(e) => ("failed", e.intent_id.clone(), e.decline_code.clone().or(e.code.clone())),
    };
    sqlx::query(
        "INSERT INTO ride_payments (id, ride_id, kind, intent_id, currency, amount_cents, captured_cents, status, failure_code)
         VALUES ($1, $2, $3, $4, $5, $6, CASE WHEN $7 = 'succeeded' THEN $6 ELSE 0 END, $7, $8)
         ON CONFLICT (intent_id) DO NOTHING",
    )
    .bind(row)
    .bind(ride)
    .bind(kind)
    .bind(&intent)
    .bind(currency)
    .bind(amount)
    .bind(status)
    .bind(&failure)
    .execute(&st.pool)
    .await?;
    match result {
        Ok(_) if status == "succeeded" => Ok(()),
        Ok(_) => Err(ApiError::Conflict("card_needs_authentication")),
        Err(e) => Err(e.into()),
    }
}

/// Charges a tip on a card ride (called before the tip is recorded).
pub(crate) async fn charge_tip(st: &AppState, rider: Uuid, ride: Uuid, amount: i64, currency: &str) -> Result<(), ApiError> {
    stripe(st)?;
    let already: bool = sqlx::query_scalar(
        "SELECT EXISTS (SELECT 1 FROM ride_payments WHERE ride_id = $1 AND kind = 'tip' AND status = 'succeeded')",
    )
    .bind(ride)
    .fetch_one(&st.pool)
    .await?;
    if already {
        return Ok(());
    }
    charge(st, rider, ride, "tip", amount, currency).await
}

// ---------- refunds (admin) ----------

/// What a refund did, for the admin who gave it.
#[derive(Serialize)]
pub(crate) struct RefundOutcome {
    pub currency: String,
    pub refunded_cents: i64,
    /// Refunds Stripe still has to finish (some cards take a while).
    pub pending_cents: i64,
    pub failed_cents: i64,
    /// Taken back from the driver, in the trip's currency.
    pub driver_cents: i64,
}

#[derive(sqlx::FromRow)]
struct Refundable {
    id: Uuid,
    intent_id: String,
    captured: i64,
    left: i64,
}

/// What can still be refunded on a card trip's fare (fare and extra charges, not tips).
async fn refundable<'e>(db: impl sqlx::PgExecutor<'e>, ride: Uuid) -> Result<Vec<Refundable>, ApiError> {
    Ok(sqlx::query_as::<_, Refundable>(
        "SELECT p.id, p.intent_id, p.captured_cents::bigint AS captured,
                (p.captured_cents - COALESCE((SELECT sum(f.amount_cents) FROM ride_refunds f
                                              WHERE f.payment_id = p.id AND f.status IN ('pending', 'succeeded', 'requires_action')), 0))::bigint AS left
         FROM ride_payments p
         WHERE p.ride_id = $1 AND p.kind IN ('fare', 'extra') AND p.status = 'succeeded' AND p.intent_id IS NOT NULL
         ORDER BY p.created_at DESC",
    )
    .bind(ride)
    .fetch_all(db)
    .await?)
}

/// Refunds `amount` of a card trip's fare to the rider's card (everything still refundable when
/// `None`), newest charge first. With `from_driver`, the driver gives back the same share of the
/// refund as their share of the fare: reversed from the transfer already sent, or cut from
/// earnings not sent yet. One refund at a time per trip (the trip row is locked while the rows are
/// written), and each Stripe call is idempotent on its own row.
pub(crate) async fn refund(st: &AppState, ride: Uuid, admin: Uuid, amount: Option<i64>, note: &str, from_driver: bool) -> Result<RefundOutcome, ApiError> {
    stripe(st)?;
    let mut tx = st.pool.begin().await?;
    let trip: Option<(String, String, Uuid, String, i64, String)> = sqlx::query_as(
        "SELECT payment_method, status, rider_id, currency, (COALESCE(driver_earnings_cents, 0) - tip_cents)::bigint, dropoff_name
         FROM rides WHERE id = $1 FOR UPDATE",
    )
    .bind(ride)
    .fetch_optional(&mut *tx)
    .await?;
    let Some((method, status, rider, currency, share, dropoff)) = trip else { return Err(ApiError::NotFound("ride_not_found")) };
    if method != "card" {
        return Err(ApiError::Conflict("cash_trip"));
    }
    if !matches!(status.as_str(), "completed" | "cancelled") {
        return Err(ApiError::Conflict("trip_not_finished"));
    }
    let charges = refundable(&mut *tx, ride).await?;
    let captured: i64 = charges.iter().map(|c| c.captured).sum();
    let left: i64 = charges.iter().map(|c| c.left.max(0)).sum();
    let want = amount.unwrap_or(left);
    if left <= 0 {
        return Err(ApiError::Conflict("nothing_to_refund"));
    }
    if want <= 0 || want > left {
        return Err(ApiError::BadRequest("refund_too_large"));
    }
    let mut rows: Vec<(Uuid, String, i64)> = Vec::new();
    let mut rest = want;
    for c in charges.iter().filter(|c| c.left > 0) {
        if rest == 0 {
            break;
        }
        let take = rest.min(c.left);
        let row = Uuid::now_v7();
        sqlx::query(
            "INSERT INTO ride_refunds (id, ride_id, payment_id, currency, amount_cents, status, note, admin_id)
             VALUES ($1, $2, $3, $4, $5, 'pending', $6, $7)",
        )
        .bind(row)
        .bind(ride)
        .bind(c.id)
        .bind(&currency)
        .bind(take)
        .bind(note)
        .bind(admin)
        .execute(&mut *tx)
        .await?;
        rows.push((row, c.intent_id.clone(), take));
        rest -= take;
    }
    tx.commit().await?;

    let (mut refunded, mut pending, mut failed) = (0i64, 0i64, 0i64);
    for (row, intent, take) in &rows {
        let res = call(
            st,
            reqwest::Method::POST,
            "/refunds",
            &[
                p("payment_intent", intent),
                p("amount", take),
                p("reason", "requested_by_customer"),
                p("metadata[ride_id]", ride),
                p("metadata[refund_row]", row),
            ],
            Some(&format!("refund-{row}")),
        )
        .await;
        let (state, id) = match &res {
            Ok(r) => (r["status"].as_str().unwrap_or("pending").to_string(), r["id"].as_str().map(String::from)),
            Err(_) => ("failed".to_string(), None),
        };
        let state = match state.as_str() {
            "succeeded" | "pending" | "failed" | "requires_action" | "canceled" => state,
            _ => "pending".to_string(),
        };
        match state.as_str() {
            "succeeded" => refunded += take,
            "pending" | "requires_action" => pending += take,
            _ => failed += take,
        }
        sqlx::query("UPDATE ride_refunds SET status = $2, refund_id = $3, updated_at = now() WHERE id = $1")
            .bind(row)
            .bind(&state)
            .bind(&id)
            .execute(&st.pool)
            .await?;
    }

    // The driver's part, in proportion to what actually went back to the rider.
    let mut driver_cents = 0i64;
    let given = refunded + pending;
    if from_driver && given > 0 && share > 0 && captured > 0 {
        let taken_before: i64 = sqlx::query_scalar("SELECT COALESCE(sum(driver_reversed_cents), 0)::bigint FROM ride_refunds WHERE ride_id = $1")
            .bind(ride)
            .fetch_one(&st.pool)
            .await?;
        let cut = (((share as f64) * (given as f64) / (captured as f64)).round() as i64).min(share - taken_before).max(0);
        if cut > 0 {
            let sent: Option<(Option<String>, i64)> = sqlx::query_as(
                "SELECT transfer_id, amount_cents::bigint FROM driver_transfers WHERE ride_id = $1 AND kind = 'earnings'",
            )
            .bind(ride)
            .fetch_optional(&st.pool)
            .await?;
            // The part of the earnings that settled cash the driver owed instead of being sent.
            let offset: i64 = sqlx::query_scalar("SELECT COALESCE(sum(amount_cents), 0)::bigint FROM driver_cash_settlements WHERE ride_id = $1 AND kind = 'payout'")
                .bind(ride)
                .fetch_one(&st.pool)
                .await?;
            let ok = match sent {
                // Sent already: reverse the same fraction of the transfer (in the currency it went in),
                // and the same fraction of any cash it settled is owed again.
                Some((transfer, out)) => {
                    let back = (((out as f64) * (cut as f64) / (share as f64)).round() as i64).min(out);
                    let again = (((offset as f64) * (cut as f64) / (share as f64)).round() as i64).min(offset);
                    let reversed = back == 0
                        || match &transfer {
                            Some(transfer) => call(
                                st,
                                reqwest::Method::POST,
                                &format!("/transfers/{transfer}/reversals"),
                                &[p("amount", back), p("description", "Nova refund"), p("metadata[ride_id]", ride)],
                                Some(&format!("reversal-{}", rows[0].0)),
                            )
                            .await
                            .is_ok(),
                            None => false,
                        };
                    if reversed && again > 0 {
                        sqlx::query(
                            "INSERT INTO driver_cash_settlements (id, driver_id, kind, currency, amount_cents, ride_id, note, admin_id)
                             SELECT $1, driver_id, 'clawback', currency, $3, id, $4, $5 FROM rides WHERE id = $2 AND driver_id IS NOT NULL",
                        )
                        .bind(Uuid::now_v7())
                        .bind(ride)
                        .bind(again)
                        .bind(note)
                        .bind(admin)
                        .execute(&st.pool)
                        .await?;
                    }
                    reversed && (back > 0 || again > 0)
                }
                // Not sent yet: pay the driver less when it goes.
                None => sqlx::query("UPDATE rides SET driver_earnings_cents = driver_earnings_cents - $2 WHERE id = $1 AND driver_earnings_cents >= $2")
                    .bind(ride)
                    .bind(cut)
                    .execute(&st.pool)
                    .await?
                    .rows_affected()
                    == 1,
            };
            if ok {
                driver_cents = cut;
                sqlx::query("UPDATE ride_refunds SET driver_reversed_cents = $2 WHERE id = $1")
                    .bind(rows[0].0)
                    .bind(cut)
                    .execute(&st.pool)
                    .await?;
            } else {
                tracing::warn!(%ride, cut, "refund given but the driver's part couldn't be taken back");
            }
        }
    }

    if given > 0 {
        crate::account::notify(
            st, rider, "rider", "trip", "refund", "Refund on its way",
            &format!("{} is going back to your card for the trip to {dropoff}. Banks can take 5 to 10 days to show it.", crate::payments::money(given, &currency)),
            Some(ride),
        )
        .await;
    }
    tracing::info!(%ride, %admin, refunded, pending, failed, driver_cents, "refund given");
    Ok(RefundOutcome { currency, refunded_cents: refunded, pending_cents: pending, failed_cents: failed, driver_cents })
}

/// Lowers a finished card trip's fare and refunds what the rider paid above the new fare (the
/// driver gives back their share of it). A fare never goes up here.
pub(crate) async fn correct_fare(st: &AppState, ride: Uuid, admin: Uuid, new_fare: i64, note: &str) -> Result<RefundOutcome, ApiError> {
    stripe(st)?;
    let trip: Option<(String, String, i64, String)> =
        sqlx::query_as("SELECT payment_method, status, fare_cents, currency FROM rides WHERE id = $1").bind(ride).fetch_optional(&st.pool).await?;
    let Some((method, status, fare, currency)) = trip else { return Err(ApiError::NotFound("ride_not_found")) };
    if method != "card" {
        return Err(ApiError::Conflict("cash_trip"));
    }
    if status != "completed" {
        return Err(ApiError::Conflict("trip_not_finished"));
    }
    if new_fare < 0 || new_fare >= fare {
        return Err(ApiError::BadRequest("fare_can_only_go_down"));
    }
    let paid: i64 = refundable(&st.pool, ride).await?.iter().map(|c| c.left.max(0)).sum();
    let back = paid - new_fare;
    let outcome = if back > 0 {
        refund(st, ride, admin, Some(back), note, true).await?
    } else {
        RefundOutcome { currency, refunded_cents: 0, pending_cents: 0, failed_cents: 0, driver_cents: 0 }
    };
    if outcome.failed_cents > 0 {
        return Err(ApiError::Unavailable("payments_failed"));
    }
    // A rider who still owes part of the fare (declined card) now owes against the new fare.
    sqlx::query(
        "UPDATE rides SET fare_before_correction_cents = COALESCE(fare_before_correction_cents, fare_cents),
                fare_cents = $2, fare_change_reason = 'admin_correction', fare_correction_note = $3, updated_at = now()
         WHERE id = $1",
    )
    .bind(ride)
    .bind(new_fare)
    .bind(note)
    .execute(&st.pool)
    .await?;
    Ok(outcome)
}

/// Human-readable fare/refund amount for notifications (handles common symbols and zero-decimal currencies).
pub(crate) fn money(cents: i64, currency: &str) -> String {
    let code = currency.trim().to_ascii_uppercase();
    match code.as_str() {
        "JPY" => return format!("¥{cents}"),
        "KRW" => return format!("₩{cents}"),
        _ => {}
    }
    let v = format!("{}.{:02}", cents / 100, (cents % 100).abs());
    match code.as_str() {
        "NZD" | "AUD" | "USD" | "CAD" => format!("${v}"),
        "INR" => format!("₹{v}"),
        "GBP" => format!("£{v}"),
        "EUR" => format!("€{v}"),
        other => format!("{v} {other}"),
    }
}

// ---------- riders: money owed after a failed charge ----------

#[derive(Serialize, sqlx::FromRow)]
pub(crate) struct Due {
    ride_id: Uuid,
    amount_cents: i64,
    currency: String,
    /// Stripe's reason, e.g. `card_declined`, `expired_card`, `insufficient_funds`.
    failure_code: Option<String>,
    dropoff_name: String,
    ended_at: Option<chrono::DateTime<Utc>>,
}

/// Card rides of this rider whose charge failed and is still unpaid, with what's left to pay.
pub(crate) async fn owed(st: &AppState, rider: Uuid) -> Result<Vec<Due>, ApiError> {
    let rows = sqlx::query_as::<_, Due>(
        "SELECT r.id AS ride_id, r.currency, r.dropoff_name, r.ended_at,
                (CASE WHEN r.status = 'completed' THEN r.fare_cents ELSE COALESCE(r.cancel_fee_cents, 0) END)::bigint
                  - COALESCE((SELECT sum(p.captured_cents) FROM ride_payments p
                              WHERE p.ride_id = r.id AND p.kind IN ('fare', 'extra') AND p.status = 'succeeded'), 0)::bigint AS amount_cents,
                (SELECT p.failure_code FROM ride_payments p WHERE p.ride_id = r.id AND p.kind = 'extra' AND p.status = 'failed'
                 ORDER BY p.created_at DESC LIMIT 1) AS failure_code
         FROM rides r
         WHERE r.rider_id = $1 AND r.payment_method = 'card' AND r.status IN ('completed', 'cancelled')
           AND EXISTS (SELECT 1 FROM ride_payments p WHERE p.ride_id = r.id AND p.kind = 'extra' AND p.status = 'failed')
           AND NOT EXISTS (SELECT 1 FROM ride_payments p WHERE p.ride_id = r.id AND p.kind = 'extra' AND p.status = 'succeeded')
         ORDER BY r.ended_at DESC NULLS LAST",
    )
    .bind(rider)
    .fetch_all(&st.pool)
    .await?;
    Ok(rows.into_iter().filter(|d| d.amount_cents > 0).collect())
}

#[derive(Serialize)]
struct DueRes {
    due: Vec<Due>,
}

async fn due(State(st): State<AppState>, headers: HeaderMap) -> Result<Json<DueRes>, ApiError> {
    let rider = require_user_id(&st, &headers)?;
    if st.cfg.stripe.is_none() {
        return Ok(Json(DueRes { due: Vec::new() }));
    }
    Ok(Json(DueRes { due: owed(&st, rider).await? }))
}

#[derive(Serialize)]
struct DueIntentRes {
    publishable_key: String,
    customer_id: String,
    customer_session_client_secret: String,
    payment_intent_client_secret: String,
    amount_cents: i64,
    currency: String,
}

/// A PaymentIntent for what a ride still owes, confirmed by the rider in PaymentSheet (so a new
/// card or a 3-D Secure check works). An unfinished one is reused, so tapping Pay twice can't
/// charge twice.
async fn due_intent(State(st): State<AppState>, headers: HeaderMap, Path(ride): Path<Uuid>) -> Result<Json<DueIntentRes>, ApiError> {
    let rider = require_user_id(&st, &headers)?;
    crate::geo::rate_limit(&st, "payment_due", rider, 10, 60).await?;
    let cfg = stripe(&st)?.clone();
    let d = owed(&st, rider).await?.into_iter().find(|d| d.ride_id == ride).ok_or(ApiError::NotFound("nothing_due"))?;
    let customer_id = customer(&st, rider).await?;

    let pending: Option<String> = sqlx::query_scalar(
        "SELECT intent_id FROM ride_payments WHERE ride_id = $1 AND kind = 'extra' AND status = 'pending' AND amount_cents = $2
         ORDER BY created_at DESC LIMIT 1",
    )
    .bind(ride)
    .bind(d.amount_cents)
    .fetch_optional(&st.pool)
    .await?
    .flatten();
    let mut secret = None;
    if let Some(id) = &pending {
        if let Ok(pi) = call(&st, reqwest::Method::GET, &format!("/payment_intents/{id}"), &[], None).await {
            if matches!(pi["status"].as_str(), Some("requires_payment_method" | "requires_confirmation" | "requires_action")) {
                secret = pi["client_secret"].as_str().map(String::from);
            }
        }
    }
    let secret = match secret {
        Some(s) => s,
        None => {
            let pi = call(
                &st,
                reqwest::Method::POST,
                "/payment_intents",
                &[
                    p("amount", d.amount_cents),
                    p("currency", d.currency.to_ascii_lowercase()),
                    p("customer", &customer_id),
                    p("payment_method_types[]", "card"),
                    p("setup_future_usage", "off_session"),
                    p("description", "Nova ride (balance)"),
                    p("metadata[ride_id]", ride),
                    p("metadata[kind]", "extra"),
                ],
                None,
            )
            .await?;
            sqlx::query(
                "INSERT INTO ride_payments (id, ride_id, kind, intent_id, currency, amount_cents, status)
                 VALUES ($1, $2, 'extra', $3, $4, $5, 'pending')",
            )
            .bind(Uuid::now_v7())
            .bind(ride)
            .bind(pi["id"].as_str())
            .bind(&d.currency)
            .bind(d.amount_cents)
            .execute(&st.pool)
            .await?;
            pi["client_secret"].as_str().unwrap_or_default().to_string()
        }
    };
    let session = call(
        &st,
        reqwest::Method::POST,
        "/customer_sessions",
        &[
            p("customer", &customer_id),
            p("components[mobile_payment_element][enabled]", "true"),
            p("components[mobile_payment_element][features][payment_method_save]", "enabled"),
            p("components[mobile_payment_element][features][payment_method_redisplay]", "enabled"),
        ],
        None,
    )
    .await?;
    Ok(Json(DueIntentRes {
        publishable_key: cfg.publishable_key,
        customer_id,
        customer_session_client_secret: session["client_secret"].as_str().unwrap_or_default().into(),
        payment_intent_client_secret: secret,
        amount_cents: d.amount_cents,
        currency: d.currency,
    }))
}

/// After PaymentSheet: reads the payment from Stripe (never trusting the app) and settles it.
async fn due_check(State(st): State<AppState>, headers: HeaderMap, Path(ride): Path<Uuid>) -> Result<Json<DueRes>, ApiError> {
    let rider = require_user_id(&st, &headers)?;
    stripe(&st)?;
    let mine: bool = sqlx::query_scalar("SELECT EXISTS (SELECT 1 FROM rides WHERE id = $1 AND rider_id = $2)")
        .bind(ride)
        .bind(rider)
        .fetch_one(&st.pool)
        .await?;
    if !mine {
        return Err(ApiError::NotFound("ride_not_found"));
    }
    let pending: Vec<(Uuid, String)> = sqlx::query_as(
        "SELECT id, intent_id FROM ride_payments WHERE ride_id = $1 AND kind = 'extra' AND status = 'pending' AND intent_id IS NOT NULL",
    )
    .bind(ride)
    .fetch_all(&st.pool)
    .await?;
    for (row, intent) in pending {
        let pi = call(&st, reqwest::Method::GET, &format!("/payment_intents/{intent}"), &[], None).await?;
        if pi["status"] == "succeeded" {
            mark(&st, row, "succeeded", pi["amount_received"].as_i64().unwrap_or(0)).await?;
            let st2 = st.clone();
            tokio::spawn(async move {
                if let Err(e) = transfer_due(&st2, ride).await {
                    tracing::warn!(%ride, error = ?e, "transfer after balance payment failed; retry job will send it");
                }
            });
        }
    }
    Ok(Json(DueRes { due: owed(&st, rider).await? }))
}

// ---------- drivers: payouts ----------

/// Sends the driver whatever a ride owes them (earnings, then the tip) once payouts are enabled.
pub(crate) async fn transfer_due(st: &AppState, ride: Uuid) -> Result<(), ApiError> {
    if st.cfg.stripe.is_none() {
        return Ok(());
    }
    let row: Option<(Uuid, Option<String>, bool, String, i64, i64, String, String)> = sqlx::query_as(
        "SELECT r.driver_id, d.stripe_account_id, d.payouts_enabled, r.currency,
                (COALESCE(r.driver_earnings_cents, 0) - r.tip_cents)::bigint, r.tip_cents::bigint, r.status, r.payment_method
         FROM rides r JOIN drivers d ON d.user_id = r.driver_id WHERE r.id = $1",
    )
    .bind(ride)
    .fetch_optional(&st.pool)
    .await?;
    let Some((driver, Some(account), true, currency, earnings, tip, status, method)) = row else { return Ok(()) };
    if !matches!(status.as_str(), "completed" | "cancelled") {
        return Ok(());
    }
    // A cash ride's fare was paid to the driver in person; only an in-app tip is sent.
    let earnings = if method == "card" { earnings } else { 0 };
    // Only pay out what the rider has actually paid.
    let paid: i64 = sqlx::query_scalar("SELECT COALESCE(sum(captured_cents), 0)::bigint FROM ride_payments WHERE ride_id = $1 AND status = 'succeeded' AND kind IN ('fare', 'extra')")
        .bind(ride)
        .fetch_one(&st.pool)
        .await?;
    let tip_paid: bool = sqlx::query_scalar("SELECT EXISTS (SELECT 1 FROM ride_payments WHERE ride_id = $1 AND kind = 'tip' AND status = 'succeeded')")
        .bind(ride)
        .fetch_one(&st.pool)
        .await?;
    for (kind, amount, ready) in [("earnings", earnings, paid > 0), ("tip", tip, tip_paid)] {
        if amount <= 0 || !ready {
            continue;
        }
        let done: bool = sqlx::query_scalar("SELECT EXISTS (SELECT 1 FROM driver_transfers WHERE ride_id = $1 AND kind = $2)")
            .bind(ride)
            .bind(kind)
            .fetch_one(&st.pool)
            .await?;
        if done {
            continue;
        }
        // Cash the driver owes Nova comes off card earnings before they're sent.
        let amount = if kind == "earnings" { amount - cash_offset(st, driver, ride, &currency, amount).await? } else { amount };
        if amount <= 0 {
            // All of it settled cash they owed: nothing to send, but nothing left owed for this trip.
            sqlx::query(
                "INSERT INTO driver_transfers (id, ride_id, driver_id, kind, transfer_id, currency, amount_cents)
                 VALUES ($1, $2, $3, $4, NULL, $5, 0) ON CONFLICT DO NOTHING",
            )
            .bind(Uuid::now_v7())
            .bind(ride)
            .bind(driver)
            .bind(kind)
            .bind(currency.to_ascii_uppercase())
            .execute(&st.pool)
            .await?;
            tracing::info!(%ride, %driver, kind, "driver earnings all went to cash owed");
            continue;
        }
        // Paid out of the ride's own charge (`source_transaction`): works while the charge's funds
        // are still pending, and in the currency they settled in. A platform account in another
        // country (the US sandbox) settles NZD fares in USD, so the amount is converted at the
        // charge's own rate; Stripe converts it back when paying the driver's bank.
        let kinds: &[&str] = if kind == "tip" { &["tip"] } else { &["fare", "extra"] };
        let Some(src) = source_charge(st, ride, kinds).await? else { continue };
        let out = if src.currency.eq_ignore_ascii_case(&currency) {
            amount
        } else {
            ((amount as f64) * src.rate).round() as i64
        }
        .min(src.amount);
        if out < amount && src.currency.eq_ignore_ascii_case(&currency) {
            tracing::warn!(%ride, kind, amount, out, "driver share above the charge it's paid from; capped");
        }
        if out <= 0 {
            continue;
        }
        let t = call(
            st,
            reqwest::Method::POST,
            "/transfers",
            &[
                p("amount", out),
                p("currency", &src.currency),
                p("destination", &account),
                p("source_transaction", &src.charge),
                p("transfer_group", ride),
                p("metadata[ride_id]", ride),
                p("metadata[kind]", kind),
                p("metadata[ride_currency]", &currency),
                p("metadata[ride_amount]", amount),
            ],
            Some(&format!("transfer-{kind}-{ride}")),
        )
        .await?;
        tracing::info!(%ride, %driver, kind, amount = out, currency = %src.currency, "driver transfer sent");
        sqlx::query(
            "INSERT INTO driver_transfers (id, ride_id, driver_id, kind, transfer_id, currency, amount_cents)
             VALUES ($1, $2, $3, $4, $5, $6, $7) ON CONFLICT DO NOTHING",
        )
        .bind(Uuid::now_v7())
        .bind(ride)
        .bind(driver)
        .bind(kind)
        .bind(t["id"].as_str())
        .bind(src.currency.to_ascii_uppercase())
        .bind(out)
        .execute(&st.pool)
        .await?;
    }
    Ok(())
}

/// Nova's part of a cash trip's fare (booking and service fees): the driver kept the whole fare.
const CASH_TRIP_OWED: &str = "GREATEST(r.fare_cents - (COALESCE(r.driver_earnings_cents, r.fare_cents) - r.tip_cents), 0)";

/// What a driver owes Nova from cash trips, per currency, less what already settled it.
/// Only currencies with something owed.
pub(crate) async fn cash_owed<'e>(db: impl sqlx::PgExecutor<'e>, driver: Uuid) -> Result<Vec<(String, i64)>, ApiError> {
    let rows: Vec<(String, i64)> = sqlx::query_as(&format!(
        "WITH owed AS (
             SELECT r.currency, sum({CASH_TRIP_OWED})::bigint AS cents
             FROM rides r JOIN drivers d ON d.user_id = r.driver_id
             WHERE r.driver_id = $1 AND r.payment_method = 'cash' AND r.status = 'completed' AND r.ended_at >= d.cash_owed_from
             GROUP BY r.currency
         ), settled AS (
             SELECT currency, sum(CASE WHEN kind = 'clawback' THEN -amount_cents ELSE amount_cents END)::bigint AS cents
             FROM driver_cash_settlements WHERE driver_id = $1 GROUP BY currency
         )
         SELECT COALESCE(o.currency, s.currency), (COALESCE(o.cents, 0) - COALESCE(s.cents, 0))::bigint
         FROM owed o FULL JOIN settled s ON s.currency = o.currency"
    ))
    .bind(driver)
    .fetch_all(db)
    .await?;
    Ok(rows.into_iter().filter(|(_, c)| *c > 0).collect())
}

/// How much of a card trip's earnings settles cash the driver owes instead of being sent.
/// Worked out once per trip and kept, so a retried transfer asks Stripe for the same amount.
async fn cash_offset(st: &AppState, driver: Uuid, ride: Uuid, currency: &str, earnings: i64) -> Result<i64, ApiError> {
    if earnings <= 0 {
        return Ok(0);
    }
    let mut tx = st.pool.begin().await?;
    // One payout at a time per driver, so two can't both take the same cash.
    sqlx::query("SELECT 1 FROM drivers WHERE user_id = $1 FOR UPDATE").bind(driver).execute(&mut *tx).await?;
    let kept: Option<i64> = sqlx::query_scalar("SELECT amount_cents FROM driver_cash_settlements WHERE ride_id = $1 AND kind = 'payout'")
        .bind(ride)
        .fetch_optional(&mut *tx)
        .await?;
    if let Some(kept) = kept {
        tx.commit().await?;
        return Ok(kept.min(earnings));
    }
    let owed = cash_owed(&mut *tx, driver).await?.into_iter().find(|(c, _)| c.eq_ignore_ascii_case(currency)).map(|(_, c)| c).unwrap_or(0);
    let take = owed.min(earnings);
    if take > 0 {
        sqlx::query(
            "INSERT INTO driver_cash_settlements (id, driver_id, kind, currency, amount_cents, ride_id)
             VALUES ($1, $2, 'payout', $3, $4, $5)",
        )
        .bind(Uuid::now_v7())
        .bind(driver)
        .bind(currency)
        .bind(take)
        .bind(ride)
        .execute(&mut *tx)
        .await?;
    }
    tx.commit().await?;
    if take > 0 {
        tracing::info!(%ride, %driver, take, "cash owed taken off card earnings");
    }
    Ok(take)
}

/// The charge a transfer is paid from, as it landed in the platform balance.
struct SourceCharge {
    charge: String,
    /// Settlement currency (lowercase) and amount in it.
    currency: String,
    amount: i64,
    /// Ride currency -> settlement currency; 1.0 when they're the same.
    rate: f64,
}

/// The largest succeeded charge of these kinds for a ride, read from Stripe.
async fn source_charge(st: &AppState, ride: Uuid, kinds: &[&str]) -> Result<Option<SourceCharge>, ApiError> {
    let kinds: Vec<String> = kinds.iter().map(|k| k.to_string()).collect();
    let intent: Option<String> = sqlx::query_scalar(
        "SELECT intent_id FROM ride_payments WHERE ride_id = $1 AND kind = ANY($2) AND status = 'succeeded' AND intent_id IS NOT NULL
         ORDER BY captured_cents DESC LIMIT 1",
    )
    .bind(ride)
    .bind(&kinds)
    .fetch_optional(&st.pool)
    .await?;
    let Some(intent) = intent else { return Ok(None) };
    let pi = call(st, reqwest::Method::GET, &format!("/payment_intents/{intent}"), &[p("expand[]", "latest_charge.balance_transaction")], None).await?;
    let charge = &pi["latest_charge"];
    let bt = &charge["balance_transaction"];
    let (Some(id), Some(currency), Some(amount)) = (charge["id"].as_str(), bt["currency"].as_str(), bt["amount"].as_i64()) else {
        return Ok(None);
    };
    Ok(Some(SourceCharge { charge: id.into(), currency: currency.into(), amount, rate: bt["exchange_rate"].as_f64().unwrap_or(1.0) }))
}

#[derive(Serialize)]
struct OnboardRes {
    /// Open in a browser tab; Stripe collects identity and bank details, then returns to the app.
    url: String,
}

async fn require_driver(st: &AppState, headers: &HeaderMap) -> Result<Uuid, ApiError> {
    let user = require_user_id(st, headers)?;
    let is_driver: bool = sqlx::query_scalar("SELECT EXISTS (SELECT 1 FROM drivers WHERE user_id = $1)")
        .bind(user)
        .fetch_one(&st.pool)
        .await?;
    if !is_driver {
        return Err(ApiError::Forbidden("not_driver_account"));
    }
    Ok(user)
}

#[derive(Deserialize, Default)]
struct OnboardReq {
    /// Optional 2-letter ISO country code for the driver's Stripe Connect account.
    country: Option<String>,
}

fn country_from_phone(phone: &str) -> Option<String> {
    let number = phonenumber::parse(None, phone.trim()).ok()?;
    let id = number.country().id()?;
    Some(id.as_ref().to_ascii_uppercase())
}

async fn create_connect_account(
    st: &AppState,
    driver: Uuid,
    email: Option<&str>,
    country: &str,
    platform_country: &str,
) -> Result<Value, StripeError> {
    let mut params = vec![
        p("type", "express"),
        p("country", country),
        p("business_type", "individual"),
        p("capabilities[transfers][requested]", "true"),
        p("metadata[driver_id]", driver),
    ];
    if let Some(e) = email.filter(|e| !e.trim().is_empty()) {
        params.push(p("email", e));
    }
    // Drivers in another country than the platform can only receive transfers, under
    // Stripe's cross-border "recipient" agreement.
    if !platform_country.is_empty() && !platform_country.eq_ignore_ascii_case(country) {
        params.push(p("tos_acceptance[service_agreement]", "recipient"));
    }
    call(st, reqwest::Method::POST, "/accounts", &params, Some(&format!("account-{driver}-{country}"))).await
}

/// Starts (or resumes) Stripe Connect onboarding so the driver can be paid.
async fn onboard(
    State(st): State<AppState>,
    headers: HeaderMap,
    body: Option<Json<OnboardReq>>,
) -> Result<Json<OnboardRes>, ApiError> {
    let driver = require_driver(&st, &headers).await?;
    let cfg = stripe(&st)?.clone();
    let existing: Option<String> = sqlx::query_scalar("SELECT stripe_account_id FROM drivers WHERE user_id = $1")
        .bind(driver)
        .fetch_one(&st.pool)
        .await?;
    let account = match existing {
        Some(a) => a,
        None => {
            let (email, phone): (Option<String>, Option<String>) =
                sqlx::query_as("SELECT email, phone_e164 FROM users WHERE id = $1").bind(driver).fetch_one(&st.pool).await?;
            let platform = call(&st, reqwest::Method::GET, "/account", &[], None).await?;
            let platform_country = platform["country"].as_str().unwrap_or_default().trim().to_ascii_uppercase();
            let requested = body
                .and_then(|Json(b)| b.country)
                .map(|c| c.trim().to_ascii_uppercase())
                .filter(|c| c.len() == 2 && c.bytes().all(|b| b.is_ascii_alphabetic()));
            // Prefer explicit request -> configured STRIPE_CONNECT_COUNTRY -> phone country -> platform country.
            let primary = requested
                .or_else(|| cfg.connect_country.clone())
                .or_else(|| phone.as_deref().and_then(country_from_phone))
                .or_else(|| (!platform_country.is_empty()).then_some(platform_country.clone()))
                .ok_or(ApiError::BadRequest("payout_country_unknown"))?;
            let created = match create_connect_account(&st, driver, email.as_deref(), &primary, &platform_country).await {
                Ok(a) => a,
                Err(err) if !platform_country.is_empty() && !primary.eq_ignore_ascii_case(&platform_country) => {
                    tracing::warn!(%driver, country = %primary, fallback = %platform_country, error = ?err, "connect account creation failed for driver country; retrying with platform country");
                    create_connect_account(&st, driver, email.as_deref(), &platform_country, &platform_country).await?
                }
                Err(err) => return Err(err.into()),
            };
            let id = created["id"].as_str().ok_or(ApiError::Unavailable("payments_failed"))?.to_string();
            sqlx::query("UPDATE drivers SET stripe_account_id = COALESCE(stripe_account_id, $2) WHERE user_id = $1")
                .bind(driver)
                .bind(&id)
                .execute(&st.pool)
                .await?;
            id
        }
    };
    let back = format!("{}/payouts/return", st.cfg.public_web_url.trim_end_matches('/'));
    let link = call(
        &st,
        reqwest::Method::POST,
        "/account_links",
        &[p("account", &account), p("refresh_url", &back), p("return_url", &back), p("type", "account_onboarding")],
        None,
    )
    .await?;
    let url = link["url"].as_str().unwrap_or_default().trim().to_string();
    if !url.starts_with("http") {
        return Err(ApiError::Unavailable("payments_failed"));
    }
    Ok(Json(OnboardRes { url }))
}

#[derive(Serialize)]
struct PayoutStatus {
    /// Stripe has what it needs and money can be sent.
    payouts_enabled: bool,
    /// The driver started onboarding.
    started: bool,
    /// Sent to the driver's account so far, per currency.
    transferred: Vec<(String, i64)>,
    /// Earned on card trips (and tips) but not sent yet, per ride currency: waiting for payout
    /// setup, or for the rider's payment. The retry job sends it every few minutes.
    pending: Vec<(String, i64)>,
}

async fn payout_status(State(st): State<AppState>, headers: HeaderMap) -> Result<Json<PayoutStatus>, ApiError> {
    let driver = require_driver(&st, &headers).await?;
    stripe(&st)?;
    let (account, mut enabled): (Option<String>, bool) =
        sqlx::query_as("SELECT stripe_account_id, payouts_enabled FROM drivers WHERE user_id = $1")
            .bind(driver)
            .fetch_one(&st.pool)
            .await?;
    // Fresh from Stripe, so finishing onboarding shows at once even before the webhook lands.
    if let Some(a) = &account {
        if let Ok(acc) = call(&st, reqwest::Method::GET, &format!("/accounts/{a}"), &[], None).await {
            let now = acc["payouts_enabled"].as_bool().unwrap_or(false);
            if now != enabled {
                set_payouts(&st, a, now).await?;
                enabled = now;
            }
        }
    }
    let transferred: Vec<(String, i64)> = sqlx::query_as(
        "SELECT currency, sum(amount_cents)::bigint FROM driver_transfers WHERE driver_id = $1 GROUP BY currency",
    )
    .bind(driver)
    .fetch_all(&st.pool)
    .await?;
    let pending = owed_to_driver(&st, driver).await?;
    Ok(Json(PayoutStatus { payouts_enabled: enabled, started: account.is_some(), transferred, pending }))
}

#[derive(Serialize, sqlx::FromRow)]
struct CashLine {
    at: Option<chrono::DateTime<Utc>>,
    /// trip (cash trip, adds to what's owed), payout (taken off card earnings), paid, waived,
    /// clawback (a refund made it owed again).
    kind: String,
    currency: String,
    /// Positive adds to what's owed; negative settles it.
    amount_cents: i64,
    ride_id: Option<Uuid>,
    /// Where a cash trip went.
    label: Option<String>,
}

#[derive(Serialize)]
struct CashRes {
    /// What the driver owes Nova from cash trips, per currency.
    owed: Vec<(String, i64)>,
    /// Latest changes, newest first.
    lines: Vec<CashLine>,
}

/// `GET /v1/driver/cash`: the driver's cash balance with Nova and what made it.
async fn driver_cash(State(st): State<AppState>, headers: HeaderMap) -> Result<Json<CashRes>, ApiError> {
    let driver = require_driver(&st, &headers).await?;
    let owed = cash_owed(&st.pool, driver).await?;
    let lines: Vec<CashLine> = sqlx::query_as(&format!(
        "SELECT * FROM (
             SELECT r.ended_at AS at, 'trip' AS kind, r.currency, ({CASH_TRIP_OWED})::bigint AS amount_cents, r.id AS ride_id, r.dropoff_name AS label
             FROM rides r JOIN drivers d ON d.user_id = r.driver_id
             WHERE r.driver_id = $1 AND r.payment_method = 'cash' AND r.status = 'completed' AND r.ended_at >= d.cash_owed_from
             UNION ALL
             SELECT s.created_at, s.kind, s.currency,
                    (CASE WHEN s.kind = 'clawback' THEN s.amount_cents ELSE -s.amount_cents END)::bigint, s.ride_id, NULL
             FROM driver_cash_settlements s WHERE s.driver_id = $1
         ) x WHERE amount_cents <> 0 ORDER BY at DESC NULLS LAST LIMIT 30"
    ))
    .bind(driver)
    .fetch_all(&st.pool)
    .await?;
    Ok(Json(CashRes { owed, lines }))
}

/// What a driver has earned on card trips and tips that hasn't been transferred yet.
pub(crate) async fn owed_to_driver(st: &AppState, driver: Uuid) -> Result<Vec<(String, i64)>, ApiError> {
    Ok(sqlx::query_as(
        "SELECT r.currency, sum(
                  CASE WHEN r.payment_method = 'card' AND NOT EXISTS (SELECT 1 FROM driver_transfers t WHERE t.ride_id = r.id AND t.kind = 'earnings')
                       THEN COALESCE(r.driver_earnings_cents, 0) - r.tip_cents ELSE 0 END
                + CASE WHEN r.tip_cents > 0 AND NOT EXISTS (SELECT 1 FROM driver_transfers t WHERE t.ride_id = r.id AND t.kind = 'tip')
                       THEN r.tip_cents ELSE 0 END)::bigint
         FROM rides r
         WHERE r.driver_id = $1 AND r.status IN ('completed', 'cancelled') AND r.ended_at > now() - interval '90 days'
         GROUP BY r.currency
         HAVING sum(CASE WHEN r.payment_method = 'card' AND NOT EXISTS (SELECT 1 FROM driver_transfers t WHERE t.ride_id = r.id AND t.kind = 'earnings')
                         THEN COALESCE(r.driver_earnings_cents, 0) - r.tip_cents ELSE 0 END
                  + CASE WHEN r.tip_cents > 0 AND NOT EXISTS (SELECT 1 FROM driver_transfers t WHERE t.ride_id = r.id AND t.kind = 'tip')
                         THEN r.tip_cents ELSE 0 END) > 0",
    )
    .bind(driver)
    .fetch_all(&st.pool)
    .await?)
}

async fn set_payouts(st: &AppState, account: &str, enabled: bool) -> Result<(), ApiError> {
    sqlx::query("UPDATE drivers SET payouts_enabled = $2 WHERE stripe_account_id = $1")
        .bind(account)
        .bind(enabled)
        .execute(&st.pool)
        .await?;
    if enabled {
        // Pay out what was waiting for onboarding.
        let st = st.clone();
        tokio::spawn(async move { retry_pending(&st).await });
    }
    Ok(())
}

// ---------- webhook and retries ----------

/// Checks Stripe's `Stripe-Signature: t=...,v1=...` (HMAC-SHA256 of "t.payload").
fn verify(secret: &str, header: &str, payload: &[u8], now: i64) -> bool {
    let mut t = None;
    let mut sigs = Vec::new();
    for part in header.split(',') {
        match part.split_once('=') {
            Some(("t", v)) => t = v.parse::<i64>().ok(),
            Some(("v1", v)) => sigs.push(v.to_string()),
            _ => {}
        }
    }
    let Some(t) = t else { return false };
    if (now - t).abs() > WEBHOOK_TOLERANCE_SECS {
        return false;
    }
    sigs.iter().any(|sig| {
        let Ok(expected) = hex::decode(sig) else { return false };
        let mut mac = Hmac::<Sha256>::new_from_slice(secret.as_bytes()).expect("hmac takes any key length");
        mac.update(t.to_string().as_bytes());
        mac.update(b".");
        mac.update(payload);
        mac.verify_slice(&expected).is_ok()
    })
}

async fn webhook(State(st): State<AppState>, headers: HeaderMap, body: Bytes) -> Result<Json<Value>, ApiError> {
    let cfg = stripe(&st)?;
    let secret = cfg.webhook_secret.as_deref().ok_or(ApiError::Unavailable("payments_unavailable"))?;
    let header = headers.get("stripe-signature").and_then(|v| v.to_str().ok()).unwrap_or_default();
    if !verify(secret, header, &body, Utc::now().timestamp()) {
        return Err(ApiError::BadRequest("invalid_signature"));
    }
    let event: Value = serde_json::from_slice(&body).map_err(|_| ApiError::BadRequest("invalid_event"))?;
    let id = event["id"].as_str().unwrap_or_default();
    let kind = event["type"].as_str().unwrap_or_default();
    let fresh = sqlx::query("INSERT INTO stripe_events (id, type) VALUES ($1, $2) ON CONFLICT DO NOTHING")
        .bind(id)
        .bind(kind)
        .execute(&st.pool)
        .await?
        .rows_affected()
        == 1;
    if !fresh {
        return Ok(Json(json!({ "received": true })));
    }
    let obj = &event["data"]["object"];
    match kind {
        "account.updated" => {
            if let Some(account) = obj["id"].as_str() {
                set_payouts(&st, account, obj["payouts_enabled"].as_bool().unwrap_or(false)).await?;
            }
        }
        "payment_intent.payment_failed" | "payment_intent.canceled" => {
            if let Some(intent) = obj["id"].as_str() {
                let status = if kind == "payment_intent.canceled" { "released" } else { "failed" };
                sqlx::query("UPDATE ride_payments SET status = $2, failure_code = COALESCE($3, failure_code), updated_at = now() WHERE intent_id = $1 AND status <> 'succeeded'")
                    .bind(intent)
                    .bind(status)
                    .bind(obj["last_payment_error"]["code"].as_str())
                    .execute(&st.pool)
                    .await?;
            }
        }
        "payment_intent.succeeded" => {
            // A balance payment the app didn't get to confirm (closed mid-way): settle it here.
            if let Some(intent) = obj["id"].as_str() {
                let ride: Option<Uuid> = sqlx::query_scalar(
                    "UPDATE ride_payments SET status = 'succeeded', captured_cents = $2, updated_at = now()
                     WHERE intent_id = $1 AND status = 'pending' RETURNING ride_id",
                )
                .bind(intent)
                .bind(obj["amount_received"].as_i64().unwrap_or(0))
                .fetch_optional(&st.pool)
                .await?;
                if let Some(ride) = ride {
                    let _ = transfer_due(&st, ride).await;
                }
            }
        }
        "refund.updated" | "refund.failed" => {
            if let (Some(refund), Some(status)) = (obj["id"].as_str(), obj["status"].as_str()) {
                if matches!(status, "succeeded" | "pending" | "failed" | "requires_action" | "canceled") {
                    sqlx::query("UPDATE ride_refunds SET status = $2, updated_at = now() WHERE refund_id = $1")
                        .bind(refund)
                        .bind(status)
                        .execute(&st.pool)
                        .await?;
                }
            }
        }
        "charge.dispute.created" => {
            let charge = obj["charge"].as_str().unwrap_or("unknown");
            let amount = obj["amount"].as_i64().unwrap_or(0);
            let currency = obj["currency"].as_str().unwrap_or("nzd").to_ascii_uppercase();
            let reason = obj["reason"].as_str().unwrap_or("general");
            let dispute_id = obj["id"].as_str().unwrap_or("");
            let formatted = money(amount, &currency);
            tracing::warn!(charge, amount, %currency, reason, dispute_id, "stripe dispute opened");
            st.hub.broadcast_admins(json!({
                "type": "payment_dispute",
                "dispute_id": dispute_id,
                "charge": charge,
                "amount_cents": amount,
                "currency": currency,
                "reason": reason,
            }));
            crate::push::notify_admins(
                &st,
                crate::push::DESK,
                format!("Card dispute opened ({formatted})"),
                format!("Stripe charge {charge} was disputed ({reason}). Review in Stripe Dashboard."),
                vec![
                    ("event".into(), "payment_dispute".into()),
                    ("charge".into(), charge.into()),
                ],
            );
        }
        _ => {}
    }
    Ok(Json(json!({ "received": true })))
}

/// Settles finished card rides still holding money and pays out earnings/tips that were waiting.
/// Returns `(attempted, succeeded)` for admin on-demand runs.
pub(crate) async fn run_pending_payouts(st: &AppState) -> (usize, usize) {
    let rides: Vec<Uuid> = sqlx::query_scalar(
        "SELECT r.id FROM rides r
         WHERE r.status IN ('completed', 'cancelled', 'no_drivers')
           AND r.ended_at > now() - interval '30 days'
           AND ((r.payment_method = 'card' AND EXISTS (SELECT 1 FROM ride_payments p WHERE p.ride_id = r.id AND p.kind = 'fare' AND p.status = 'held'))
             OR (r.payment_method = 'card' AND EXISTS (SELECT 1 FROM drivers d WHERE d.user_id = r.driver_id AND d.payouts_enabled
                        AND NOT EXISTS (SELECT 1 FROM driver_transfers t WHERE t.ride_id = r.id AND t.kind = 'earnings')
                        AND EXISTS (SELECT 1 FROM ride_payments p WHERE p.ride_id = r.id AND p.kind IN ('fare', 'extra') AND p.status = 'succeeded')))
             OR (r.tip_cents > 0 AND EXISTS (SELECT 1 FROM drivers d WHERE d.user_id = r.driver_id AND d.payouts_enabled
                        AND NOT EXISTS (SELECT 1 FROM driver_transfers t WHERE t.ride_id = r.id AND t.kind = 'tip')
                        AND EXISTS (SELECT 1 FROM ride_payments p WHERE p.ride_id = r.id AND p.kind = 'tip' AND p.status = 'succeeded'))))
         LIMIT 200",
    )
    .fetch_all(&st.pool)
    .await
    .unwrap_or_default();
    let attempted = rides.len();
    let mut succeeded = 0usize;
    for ride in rides {
        match settle(st, ride).await {
            Ok(()) => succeeded += 1,
            Err(e) => tracing::warn!(%ride, error = ?e, "settlement retry failed"),
        }
    }
    (attempted, succeeded)
}

async fn retry_pending(st: &AppState) {
    let _ = run_pending_payouts(st).await;
}

pub fn spawn_retry_job(st: AppState) {
    if st.cfg.stripe.is_none() {
        return;
    }
    tokio::spawn(async move {
        loop {
            tokio::time::sleep(RETRY_EVERY).await;
            retry_pending(&st).await;
        }
    });
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn money_reads_like_a_price() {
        assert_eq!(money(1250, "NZD"), "$12.50");
        assert_eq!(money(5, "nzd"), "$0.05");
        assert_eq!(money(900, "INR"), "₹9.00");
        assert_eq!(money(1500, "GBP"), "£15.00");
        assert_eq!(money(500, "JPY"), "¥500");
        assert_eq!(money(900, "CHF"), "9.00 CHF");
    }

    #[test]
    fn currency_allowed_supports_wildcard_and_allowlist() {
        let all = vec!["*".to_string()];
        assert!(currency_allowed(&all, "INR"));
        assert!(currency_allowed(&all, "nzd"));
        assert!(!currency_allowed(&all, ""));
        assert!(!currency_allowed(&all, "12"));
        let only = vec!["nzd".to_string(), "aud".to_string()];
        assert!(currency_allowed(&only, "NZD"));
        assert!(!currency_allowed(&only, "INR"));
    }

    #[test]
    fn webhook_signature_checks_secret_time_and_payload() {
        let secret = "whsec_test";
        let payload = br#"{"id":"evt_1"}"#;
        let t = 1_800_000_000i64;
        let mut mac = Hmac::<Sha256>::new_from_slice(secret.as_bytes()).unwrap();
        mac.update(format!("{t}.").as_bytes());
        mac.update(payload);
        let sig = hex::encode(mac.finalize().into_bytes());
        let header = format!("t={t},v1={sig}");
        assert!(verify(secret, &header, payload, t + 10));
        assert!(!verify("whsec_other", &header, payload, t + 10), "wrong secret");
        assert!(!verify(secret, &header, br#"{"id":"evt_2"}"#, t + 10), "tampered payload");
        assert!(!verify(secret, &header, payload, t + WEBHOOK_TOLERANCE_SECS + 1), "replayed late");
    }
}
