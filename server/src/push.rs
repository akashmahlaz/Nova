//! Push notifications through Firebase Cloud Messaging (FCM).
//!
//! The realtime path (WebSocket) is great while an app is alive and a ride is live, but the
//! product needs pushes for the moments the socket can't be there: a driver with the app in
//! the background receiving a new offer, a rider with the app closed hearing that their driver
//! arrived. FCM is Google's push service for Android, so that's the channel this uses; the send
//! is a plain HTTPS call to FCM HTTP v1 from the server's HTTP client — no extra infrastructure,
//! tokens stored per user in Redis.
//!
//! Auth is a Google service account (`FCM_SERVICE_ACCOUNT_JSON`, raw JSON or base64). The server
//! signs a one-hour JWT assertion, exchanges it for an OAuth2 access token, and caches the token
//! in Redis until shortly before it expires.
//!
//! Endpoints:
//!   * `POST /v1/push/token` – rider, driver or admin (Nova Desk) registers an FCM token.

use axum::{extract::State, http::HeaderMap, Json, Router};
use base64::Engine;
use jsonwebtoken::{Algorithm, EncodingKey, Header};
use serde::Deserialize;

use crate::{auth::require_user_id, error::ApiError, AppState};

const FCM_SCOPE: &str = "https://www.googleapis.com/auth/firebase.messaging";
const TOKEN_KEY: &str = "nova:fcm:access_token";
const TOKEN_TTL_SECS: i64 = 60 * 60 * 24 * 30; // tokens live a month without a refresh

pub fn router() -> Router<AppState> {
    Router::new().route(
        "/v1/push/token",
        axum::routing::post(register_token).delete(unregister_token),
    )
}

#[derive(Deserialize)]
pub struct PushTokenReq {
    pub token: String,
    /// "rider" | "driver" | "admin" – selects the per-user token bucket.
    pub kind: String,
}

#[derive(serde::Serialize)]
pub struct PushTokenRes {
    pub ok: bool,
}

fn bucket(kind: &str, user: &str) -> String {
    match kind {
        "driver" => format!("nova:push:driver:{user}"),
        "admin" => format!("nova:push:admin:{user}"),
        _ => format!("nova:push:user:{user}"),
    }
}

async fn register_token(
    State(st): State<AppState>,
    headers: HeaderMap,
    Json(req): Json<PushTokenReq>,
) -> Result<Json<PushTokenRes>, ApiError> {
    let user = require_user_id(&st, &headers)?;
    let token = req.token.trim();
    if token.is_empty() || token.len() > 4096 {
        return Err(ApiError::BadRequest("invalid_push_token"));
    }
    let kind = match req.kind.as_str() {
        "driver" => "driver",
        "admin" => {
            // Only admins get the desk's alerts (SOS, unmatched trips, new tickets).
            let is_admin: bool = sqlx::query_scalar("SELECT role = 'admin' AND deactivated_at IS NULL FROM users WHERE id = $1")
                .bind(user)
                .fetch_optional(&st.pool)
                .await?
                .unwrap_or(false);
            if !is_admin {
                return Err(ApiError::Unauthorized);
            }
            "admin"
        }
        _ => "rider",
    };
    let mut redis = st.redis.clone();
    let _: () = redis::cmd("HSET")
        .arg(bucket(kind, &user.to_string()))
        .arg(token)
        .arg("fcm")
        .query_async(&mut redis)
        .await?;
    let _: () = redis::cmd("EXPIRE")
        .arg(bucket(kind, &user.to_string()))
        .arg(TOKEN_TTL_SECS)
        .query_async(&mut redis)
        .await?;
    tracing::info!(user = %user, kind, "push token registered");
    Ok(Json(PushTokenRes { ok: true }))
}

async fn unregister_token(
    State(st): State<AppState>,
    headers: HeaderMap,
    Json(req): Json<PushTokenReq>,
) -> Result<Json<PushTokenRes>, ApiError> {
    let user = require_user_id(&st, &headers)?;
    let token = req.token.trim();
    if token.is_empty() || token.len() > 4096 {
        return Err(ApiError::BadRequest("invalid_push_token"));
    }
    let kind = match req.kind.as_str() {
        "driver" => "driver",
        "admin" => "admin",
        _ => "rider",
    };
    let mut redis = st.redis.clone();
    let _: () = redis::cmd("HDEL")
        .arg(bucket(kind, &user.to_string()))
        .arg(token)
        .query_async(&mut redis)
        .await?;
    tracing::info!(user = %user, kind, "push token unregistered");
    Ok(Json(PushTokenRes { ok: true }))
}

// ---------- send ----------

#[derive(Deserialize, Clone)]
struct ServiceAccount {
    #[serde(default)]
    client_email: String,
    #[serde(default)]
    private_key: String,
    #[serde(default)]
    project_id: String,
}

fn parse_service_account(raw: &str) -> Option<ServiceAccount> {
    let raw = raw.trim();
    let text = if raw.starts_with('{') {
        raw.to_owned()
    } else {
        let bytes = base64::engine::general_purpose::STANDARD.decode(raw).ok()?;
        String::from_utf8(bytes).ok()?
    };
    let account: ServiceAccount = serde_json::from_str(&text).ok()?;
    if account.client_email.is_empty() || account.private_key.is_empty() {
        return None;
    }
    Some(account)
}

/// Whether a usable FCM service account is set (pushes are skipped silently otherwise).
pub fn is_configured(st: &AppState) -> bool {
    configured_account(st).is_some()
}

fn configured_account(st: &AppState) -> Option<ServiceAccount> {
    parse_service_account(st.cfg.fcm_service_account_json.as_deref()?)
}

fn now_secs() -> u64 {
    std::time::SystemTime::now()
        .duration_since(std::time::UNIX_EPOCH)
        .map(|d| d.as_secs())
        .unwrap_or(0)
}

/// Cached OAuth2 access token, minted by exchanging a signed JWT assertion.
async fn access_token(st: &AppState) -> Option<String> {
    let mut redis = st.redis.clone();
    if let Ok(Some(token)) = redis::cmd("GET")
        .arg(TOKEN_KEY)
        .query_async::<Option<String>>(&mut redis)
        .await
    {
        if !token.is_empty() {
            return Some(token);
        }
    }

    let account = configured_account(st)?;
    let iat = now_secs();
    let claims = serde_json::json!({
        "iss": account.client_email,
        "scope": FCM_SCOPE,
        "aud": "https://oauth2.googleapis.com/token",
        "iat": iat,
        "exp": iat + 3600,
    });
    let key = match EncodingKey::from_rsa_pem(account.private_key.as_bytes()) {
        Ok(k) => k,
        Err(e) => {
            tracing::warn!(error = %e, "FCM service account private_key PEM parse failed");
            return None;
        }
    };
    let assertion = match jsonwebtoken::encode(&Header::new(Algorithm::RS256), &claims, &key) {
        Ok(a) => a,
        Err(e) => {
            tracing::warn!(error = %e, "FCM JWT assertion signing failed");
            return None;
        }
    };

    let resp = match st
        .http
        .post("https://oauth2.googleapis.com/token")
        .form(&[
            ("grant_type", "urn:ietf:params:oauth:grant-type:jwt-bearer"),
            ("assertion", assertion.as_str()),
        ])
        .send()
        .await
    {
        Ok(r) => r,
        Err(e) => {
            tracing::warn!(error = %e, "FCM OAuth2 token request network error");
            return None;
        }
    };
    if !resp.status().is_success() {
        let status = resp.status();
        let body = resp.text().await.unwrap_or_default();
        tracing::warn!(%status, body = %body, "FCM token exchange failed");
        return None;
    }
    let body: serde_json::Value = resp.json().await.ok()?;
    let token = body.get("access_token")?.as_str()?.to_owned();
    let ttl = body
        .get("expires_in")
        .and_then(|v| v.as_i64())
        .unwrap_or(3600);
    let _: Result<(), _> = redis::cmd("SET")
        .arg(TOKEN_KEY)
        .arg(&token)
        .arg("EX")
        .arg((ttl - 60).max(60))
        .query_async(&mut redis)
        .await;
    Some(token)
}

/// What happened to one token, so the caller can prune dead ones.
enum SendOutcome {
    Sent,
    Stale,
    Failed,
}

/// Per-event/entity Android notification tag so distinct alerts (e.g. two different driver
/// applications or a support ticket + driver submission) do not overwrite each other in the shade,
/// while repeat updates for the same ride or driver still coalesce cleanly.
fn notification_tag(project: &str, channel: &str, data: &[(String, String)]) -> String {
    let find = |key: &str| {
        data.iter()
            .find(|(k, _)| k == key)
            .map(|(_, v)| v.as_str())
            .filter(|v| !v.is_empty())
    };
    let event = find("event");
    let entity = find("driver_id")
        .or_else(|| find("ride_id"))
        .or_else(|| find("ticket_id"))
        .or_else(|| find("incident_id"))
        .or_else(|| find("lost_item_id"));
    match (event, entity) {
        (Some(ev), Some(id)) => format!("{project}:{channel}:{ev}:{id}"),
        (None, Some(id)) => format!("{project}:{channel}:{id}"),
        (Some(ev), None) => format!("{project}:{channel}:{ev}"),
        (None, None) => format!("{project}:{channel}"),
    }
}

fn message_body(project: &str, token: &str, channel: &str, title: &str, body: &str, data: &[(String, String)]) -> serde_json::Value {
    let tag = notification_tag(project, channel, data);
    let data: serde_json::Map<String, serde_json::Value> = data
        .iter()
        .map(|(k, v)| (k.clone(), serde_json::Value::String(v.clone())))
        .collect();
    serde_json::json!({
        "message": {
            "token": token,
            "notification": { "title": title, "body": body },
            "data": data,
            "android": {
                "priority": "HIGH",
                "notification": {
                    "channel_id": channel,
                    "tag": tag,
                },
            },
        }
    })
}

async fn send_one(st: &AppState, project: &str, token: &str, channel: &str, title: &str, body: &str, data: &[(String, String)]) -> SendOutcome {
    let Some(access) = access_token(st).await else {
        tracing::warn!(channel, "FCM send aborted: could not obtain OAuth2 access token");
        return SendOutcome::Failed;
    };
    let url = format!("https://fcm.googleapis.com/v1/projects/{project}/messages:send");
    let resp = match st
        .http
        .post(&url)
        .bearer_auth(&access)
        .json(&message_body(project, token, channel, title, body, data))
        .send()
        .await
    {
        Ok(r) => r,
        Err(e) => {
            tracing::warn!(channel, error = %e, "FCM HTTP send network error");
            return SendOutcome::Failed;
        }
    };
    match resp.status().as_u16() {
        200..=299 => {
            tracing::info!(channel, title, "FCM push delivered");
            SendOutcome::Sent
        }
        401 => {
            let text = resp.text().await.unwrap_or_default();
            tracing::warn!(channel, error = %text, "FCM 401 unauthorized; clearing cached access token");
            // Access token was revoked/expired early: drop the cache so the next send mints one.
            let mut redis = st.redis.clone();
            let _: Result<(), _> = redis::cmd("DEL").arg(TOKEN_KEY).query_async(&mut redis).await;
            SendOutcome::Failed
        }
        404 => {
            tracing::warn!(channel, "FCM 404 token unregistered; pruning");
            SendOutcome::Stale
        }
        status @ (400 | 403) => {
            let text = resp.text().await.unwrap_or_default();
            tracing::warn!(status, error = %text, "FCM rejected token; pruning");
            if text.contains("UNREGISTERED") || text.contains("INVALID_ARGUMENT") || text.contains("SENDER_ID_MISMATCH") {
                SendOutcome::Stale
            } else {
                SendOutcome::Failed
            }
        }
        status => {
            let text = resp.text().await.unwrap_or_default();
            tracing::warn!(status, error = %text, "FCM send failed");
            SendOutcome::Failed
        }
    }
}

/// Sends a push to every device the user has registered for [audience] ("rider" or "driver").
/// Best-effort: a missing service account, dead token or FCM outage never fails the caller.
pub async fn deliver(st: &AppState, user: uuid::Uuid, audience: &str, title: &str, body: &str, data: Vec<(String, String)>) {
    let channel = match audience {
        "driver" => "nova_driver_updates",
        "admin" => "desk",
        _ => "nova_rider_updates",
    };
    deliver_on(st, user, audience, channel, title, body, data).await
}

/// Channel for a new trip request on the driver app (loud, its own sound settings).
pub const DRIVER_OFFERS: &str = "nova_driver_offers";
/// Channels for in-trip chat messages (separate from general trip updates so they don't overwrite each other).
pub const RIDER_MESSAGES: &str = "nova_rider_messages";
pub const DRIVER_MESSAGES: &str = "nova_driver_messages";
/// Channels for in-trip voice calls (incoming & missed).
pub const RIDER_CALLS: &str = "nova_rider_calls";
pub const DRIVER_CALLS: &str = "nova_driver_calls";
/// Nova Desk channels (see Admin/.../platform/Notifier.kt).
pub const DESK: &str = "desk";
pub const DESK_SOS: &str = "sos";

/// Push to every active admin's Nova Desk app, in the background. Never fails the caller.
pub fn notify_admins(st: &AppState, channel: &'static str, title: String, body: String, data: Vec<(String, String)>) {
    let st = st.clone();
    tokio::spawn(async move {
        if !is_configured(&st) {
            tracing::warn!(channel, "notify_admins skipped: FCM service account not configured");
            return;
        }
        let admins: Vec<uuid::Uuid> = sqlx::query_scalar("SELECT id FROM users WHERE role = 'admin' AND deactivated_at IS NULL")
            .fetch_all(&st.pool)
            .await
            .unwrap_or_default();
        if admins.is_empty() {
            tracing::warn!(channel, "notify_admins skipped: no active admin users found in DB");
            return;
        }
        for admin in admins {
            deliver_on(&st, admin, "admin", channel, &title, &body, data.clone()).await;
        }
    });
}

/// Same as [deliver] on a named Android notification channel.
pub async fn deliver_on(st: &AppState, user: uuid::Uuid, audience: &str, channel: &str, title: &str, body: &str, data: Vec<(String, String)>) {
    let Some(account) = configured_account(st) else { return };
    let project = st
        .cfg
        .fcm_project_id
        .clone()
        .filter(|p| !p.is_empty())
        .unwrap_or(account.project_id);
    if project.is_empty() {
        tracing::warn!(%user, audience, channel, "FCM push skipped: empty project_id");
        return;
    }
    let key = bucket(audience, &user.to_string());
    let mut redis = st.redis.clone();
    let tokens: Vec<String> = redis::cmd("HKEYS")
        .arg(&key)
        .query_async(&mut redis)
        .await
        .unwrap_or_default();
    if tokens.is_empty() {
        tracing::warn!(%user, audience, channel, title, "FCM push skipped: no registered device tokens in Redis");
        return;
    }
    for token in tokens {
        match send_one(st, &project, &token, channel, title, body, &data).await {
            SendOutcome::Sent => {}
            SendOutcome::Stale => {
                let _: Result<(), _> = redis::cmd("HDEL")
                    .arg(&key)
                    .arg(&token)
                    .query_async(&mut redis)
                    .await;
            }
            SendOutcome::Failed => {}
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn reads_raw_and_base64_service_accounts() {
        let json = r#"{"project_id":"nova-test","client_email":"svc@nova-test.iam.gserviceaccount.com","private_key":"-----BEGIN PRIVATE KEY-----\nabc\n-----END PRIVATE KEY-----\n"}"#;
        let raw = parse_service_account(json).expect("raw json");
        assert_eq!(raw.project_id, "nova-test");
        assert_eq!(raw.client_email, "svc@nova-test.iam.gserviceaccount.com");

        let b64 = base64::engine::general_purpose::STANDARD.encode(json);
        let decoded = parse_service_account(&b64).expect("base64 json");
        assert_eq!(decoded.project_id, "nova-test");
    }

    #[test]
    fn rejects_incomplete_service_accounts() {
        assert!(parse_service_account("{}").is_none());
        assert!(parse_service_account("not json").is_none());
    }

    #[test]
    fn message_carries_notification_channel_and_string_data() {
        let body = message_body(
            "nova",
            "device-token",
            "nova_rider_updates",
            "Driver arrived",
            "Alex is outside",
            &[("ride_id".into(), "abc".into())],
        );
        let msg = &body["message"];
        assert_eq!(msg["token"], "device-token");
        assert_eq!(msg["android"]["notification"]["channel_id"], "nova_rider_updates");
        assert_eq!(msg["data"]["ride_id"], "abc");
        assert!(body.to_string().contains("Driver arrived"));
    }
}
