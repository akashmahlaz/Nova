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
}

async fn app_config(State(st): State<AppState>) -> impl IntoResponse {
    let body = AppConfig {
        support_phone: st.cfg.support_phone.clone(),
        support_email: st.cfg.support_email.clone(),
        privacy_url: st.cfg.privacy_url.clone(),
        terms_url: st.cfg.terms_url.clone(),
        min_rider_version: "1.0",
        min_driver_version: "1.0",
    };
    // Public and rarely changing: let phones and any CDN keep it for an hour.
    ([(axum::http::header::CACHE_CONTROL, "public, max-age=3600")], Json(body))
}
