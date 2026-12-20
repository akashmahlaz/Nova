//! Public, unauthenticated app configuration.
//!
//! Both apps need a few values that are not per-user and must be changeable without shipping a
//! release: the support phone number, the support email, and the legal pages' URLs. They used to
//! be hardcoded (a made-up `0800` number) or missing (Terms and Privacy were plain text), which is
//! both a Play Store problem and impossible to correct once the app is live. Reading them here
//! means an ops change to `.env` fixes every installed app on its next launch.
//!
//! `GET /v1/config` is deliberately cacheable and tiny: apps call it once per launch.

use axum::{extract::State, response::IntoResponse, routing::get, Json, Router};
use serde::Serialize;

use crate::AppState;

pub fn router() -> Router<AppState> {
    Router::new().route("/v1/config", get(app_config))
}

#[derive(Serialize)]
pub struct AppConfig {
    /// E.164 or local support number, empty when the operator hasn't set one (the app hides the
    /// "call support" action rather than dialling a placeholder).
    support_phone: String,
    support_email: String,
    /// Legal pages. Always absolute URLs, so the app can hand them to a browser.
    privacy_url: String,
    terms_url: String,
    /// Which build is newest, for a future "update available" prompt. Not enforced yet.
    min_rider_version: &'static str,
    min_driver_version: &'static str,
    /// Which outside services this server has keys for, so an operator can check a deploy
    /// without reading logs. Booleans and the Stripe mode only, never a key.
    services: Services,
}

#[derive(Serialize)]
pub struct Services {
    /// Card payments: Stripe secret and publishable keys are both set.
    payments: bool,
    /// "test", "live", or "mismatch" when the two keys are from different modes; null when off.
    payments_mode: Option<&'static str>,
    /// Stripe webhook secret set (card results and driver payout status arrive by webhook).
    payments_webhook: bool,
    /// Accepted card currencies (`["*"]` means all active service-area currencies).
    payments_currencies: Vec<String>,
    /// Push notifications: an FCM service account is set.
    push: bool,
}

/// Test or live, from the key prefixes; "mismatch" when they disagree (cards then fail in the sheet).
pub(crate) fn stripe_mode(st: &AppState) -> Option<&'static str> {
    let c = st.cfg.stripe.as_ref()?;
    let secret_live = c.secret_key.starts_with("sk_live_") || c.secret_key.starts_with("rk_live_");
    let publishable_live = c.publishable_key.starts_with("pk_live_");
    Some(match (secret_live, publishable_live) {
        (true, true) => "live",
        (false, false) => "test",
        _ => "mismatch",
    })
}

pub(crate) fn services(st: &AppState) -> Services {
    Services {
        payments: st.cfg.stripe.is_some(),
        payments_mode: stripe_mode(st),
        payments_webhook: st.cfg.stripe.as_ref().is_some_and(|c| c.webhook_secret.is_some()),
        payments_currencies: st.cfg.stripe.as_ref().map(|c| c.currencies.clone()).unwrap_or_default(),
        push: crate::push::is_configured(st),
    }
}

async fn app_config(State(st): State<AppState>) -> impl IntoResponse {
    let body = AppConfig {
        support_phone: st.cfg.support_phone.clone(),
        support_email: st.cfg.support_email.clone(),
        privacy_url: st.cfg.privacy_url.clone(),
        terms_url: st.cfg.terms_url.clone(),
        min_rider_version: "1.0",
        min_driver_version: "1.0",
        services: services(&st),
    };
    // Public and rarely changing: let phones and any CDN keep it for five minutes.
    ([(axum::http::header::CACHE_CONTROL, "public, max-age=300")], Json(body))
}
