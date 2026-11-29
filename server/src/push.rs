//! Push notifications through Firebase Cloud Messaging (FCM).
//!
//! The realtime path (WebSocket) is great while an app is alive and a ride is live, but the
//! product needs pushes for the moments the socket can't be there: a driver with the app in the
//! background receiving a new offer, a rider with the app closed hearing that their driver
//! arrived. FCM is Google's push service for Android, so that's the channel this uses; the send
//! is a plain HTTPS call to FCM from the server's HTTP client — no extra infrastructure, tokens
//! stored per user in Redis.
//!
//! Endpoints:
//!   * `POST /v1/push/token`          – rider/driver registers an FCM token for themselves.
//!   * `POST /v1/push/send`           – internal fan-out helper used by dispatch and live events.

use axum::{extract::State, http::HeaderMap, Json, Router};
use serde::Deserialize;

use crate::{auth::require_user_id, error::ApiError, AppState};

pub fn router() -> Router<AppState> {
    Router::new().route("/v1/push/token", axum::routing::post(register_token))
}

#[derive(Deserialize)]
pub struct PushTokenReq {
    pub token: String,
    /// "rider" | "driver" – selects the per-user token bucket.
    pub kind: String,
}

#[derive(serde::Serialize)]
pub struct PushTokenRes {
    pub ok: bool,
}

async fn register_token(
    State(st): State<AppState>,
    headers: HeaderMap,
    Json(req): Json<PushTokenReq>,
) -> Result<Json<PushTokenRes>, ApiError> {
    let user = crate::auth::require_user_id(&st, &headers).await?;
    let bucket = if req.kind == "driver" { format!("nova:push:driver:{user}") } else { format!("nova:push:user:{user}") };
    let mut redis = st.redis.clone();
    let _: () = redis::cmd("HSET").arg(&bucket).arg(&req.token).arg("fcm").query_async(&mut redis).await?;
    let _: () = redis::cmd("EXPIRE").arg(&bucket).arg(60 * 60 * 24 * 30).query_async(&mut redis).await?; // 30 days
    tracing::info!(user = %user, kind = %req.kind, "push token registered");
    Ok(Json(PushTokenRes { ok: true }))
}

/// Sends one FCM push to a stored token. Returns true when FCM accepted the message.
pub async fn send(st: &AppState, user_id: &str, kind: &str, token: &str, payload: serde_json::Value) -> bool {
    let bucket = if kind == "driver" { format!("nova:push:driver:{user_id}") } else { format!("nova:push:user:{user_id}") };
    let mut redis = st.redis.clone();
    let stored: Option<String> = redis::cmd("HGET").arg(&bucket).arg(token).query_async(&mut redis).await.ok().flatten();
    let Some(token) = stored else { return false };
    let server_key = st.cfg.fcm_server_key.clone().unwrap_or_default();
    if server_key.is_empty() {
        return false;
    }
    let url = format!("https://fcm.googleapis.com/fcm/send?key={server_key}");
    let resp = st.http.post(&url).json(&serde_json::json!({ "registration_ids": [token], "data": payload, "priority": "high" })).send().await;
    let Ok(resp) = resp else { return false };
    let Ok(status) = resp.status().try_into() else { return false };
    if status.is_client_error() || status.is_server_error() { return false; }
    let body = resp.text().await.unwrap_or_default();
    let ok = serde_json::from_str::<serde_json::Value>(&body).map(|v| v.get("success").and_then(|s| s.as_i64()).unwrap_or(0) > 0).unwrap_or(false);
    ok
}
