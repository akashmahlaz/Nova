//! In-app voice calls between a ride's rider and driver, so neither sees the other's number.
//!
//! The audio is WebRTC, peer to peer (through a TURN relay when the networks need one). The server
//! only passes the setup messages between the two phones over the live socket (hub.rs) and keeps
//! a log in `ride_calls`. Calls are open while a driver is assigned and the trip isn't over, the
//! same window as chat.
//!
//! `GET /v1/calls/ice-servers` gives the app the STUN/TURN servers to use.
//!
//! Over the socket, either app sends and receives
//! `{"type":"call","ride_id","call_id","action",..}` where `action` is:
//! * `offer` with `sdp`: starts a call (the other phone rings). `call_id` is a new UUID.
//! * `answer` with `sdp`: the callee picked up.
//! * `ice` with `candidate`, `sdp_mid`, `sdp_mline_index`: network paths, both ways.
//! * `end` with `reason` (`hangup`, `declined`, `missed`, `failed`, `busy`): either side hangs up.
//!
//! The server adds `from` ("rider" or "driver") to what it relays. When the other side has no
//! app open, the caller gets back `{"type":"call","action":"end","reason":"unavailable"}`.

use axum::{extract::State, http::HeaderMap, routing::get, Json, Router};
use serde::Serialize;
use serde_json::{json, Value};
use uuid::Uuid;

use crate::{auth::require_user_id, chat, error::ApiError, geo::rate_limit, AppState};

/// An SDP is a few KB; anything far larger is not a real offer.
const MAX_SDP: usize = 20_000;
const MAX_CANDIDATE: usize = 2_000;

pub fn router() -> Router<AppState> {
    Router::new().route("/v1/calls/ice-servers", get(ice_servers))
}

#[derive(Serialize)]
struct IceServer {
    urls: Vec<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    username: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    credential: Option<String>,
}

#[derive(Serialize)]
struct IceRes {
    ice_servers: Vec<IceServer>,
}

async fn ice_servers(State(st): State<AppState>, headers: HeaderMap) -> Result<Json<IceRes>, ApiError> {
    require_user_id(&st, &headers)?;
    let ice = &st.cfg.ice;
    let mut servers = Vec::new();
    if !ice.stun_urls.is_empty() {
        servers.push(IceServer { urls: ice.stun_urls.clone(), username: None, credential: None });
    }
    if !ice.turn_urls.is_empty() {
        servers.push(IceServer {
            urls: ice.turn_urls.clone(),
            username: ice.turn_username.clone(),
            credential: ice.turn_password.clone(),
        });
    }
    Ok(Json(IceRes { ice_servers: servers }))
}

fn error(code: &str) -> Option<Value> {
    Some(json!({ "type": "error", "code": code }))
}

/// Passes one call message to the other side of the ride. Returns a reply for the sender only
/// when something is wrong.
pub(crate) async fn relay(st: &AppState, user: Uuid, msg: &Value) -> Option<Value> {
    let (Some(ride), Some(call)) = (
        msg["ride_id"].as_str().and_then(|s| Uuid::parse_str(s).ok()),
        msg["call_id"].as_str().and_then(|s| Uuid::parse_str(s).ok()),
    ) else {
        return error("invalid_call");
    };
    let action = msg["action"].as_str().unwrap_or_default();
    let me = match chat::party(st, user, ride).await {
        Ok(p) => p,
        Err(e) => return error(e.code()),
    };
    if action != "end" && !matches!(me.status.as_str(), "accepted" | "arriving" | "in_progress") {
        return error("call_closed");
    }

    let mut out = json!({ "type": "call", "ride_id": ride, "call_id": call, "action": action, "from": me.role });
    match action {
        "offer" | "answer" => {
            let sdp = msg["sdp"].as_str().unwrap_or_default();
            if sdp.is_empty() || sdp.len() > MAX_SDP {
                return error("invalid_call");
            }
            out["sdp"] = json!(sdp);
            if action == "offer" {
                if let Err(e) = rate_limit(st, "call_offer", user, 10, 60).await {
                    return error(e.code());
                }
                let _ = sqlx::query(
                    "INSERT INTO ride_calls (id, ride_id, caller_role) VALUES ($1, $2, $3) ON CONFLICT DO NOTHING",
                )
                .bind(call)
                .bind(ride)
                .bind(me.role)
                .execute(&st.pool)
                .await;
            } else {
                let _ = sqlx::query("UPDATE ride_calls SET answered_at = COALESCE(answered_at, now()) WHERE id = $1 AND ride_id = $2")
                    .bind(call)
                    .bind(ride)
                    .execute(&st.pool)
                    .await;
            }
        }
        "ice" => {
            let candidate = msg["candidate"].as_str().unwrap_or_default();
            if candidate.is_empty() || candidate.len() > MAX_CANDIDATE {
                return error("invalid_call");
            }
            out["candidate"] = json!(candidate);
            out["sdp_mid"] = msg["sdp_mid"].as_str().map(|s| json!(s.chars().take(64).collect::<String>())).unwrap_or(Value::Null);
            out["sdp_mline_index"] = json!(msg["sdp_mline_index"].as_i64().unwrap_or(0).clamp(0, 16));
        }
        "end" => {
            let reason = match msg["reason"].as_str() {
                Some(r @ ("hangup" | "declined" | "missed" | "failed" | "busy")) => r,
                _ => "hangup",
            };
            out["reason"] = json!(reason);
            end(st, ride, call, reason).await;
        }
        _ => return error("invalid_call"),
    }

    let recipients = me.others();
    let mut delivered = false;
    for &other in &recipients {
        delivered |= st.hub.send(other, out.clone());
    }
    if action == "offer" && !recipients.is_empty() {
        let (audience, channel, caller_label) = if me.role == "driver" {
            ("rider", crate::push::RIDER_CALLS, "Your driver")
        } else {
            ("driver", crate::push::DRIVER_CALLS, "Your rider")
        };
        let (push_event, title, body) = if delivered {
            ("incoming_call", "Incoming call", format!("{caller_label} is calling about your trip."))
        } else {
            ("missed_call", "Missed call", format!("{caller_label} tried to call you. Open Nova to call back or message."))
        };
        let st_bg = st.clone();
        let bg_recipients = recipients.clone();
        tokio::spawn(async move {
            let data = vec![
                ("event".into(), push_event.into()),
                ("kind".into(), "trip".into()),
                ("ride_id".into(), ride.to_string()),
                ("call_id".into(), call.to_string()),
            ];
            for other in bg_recipients {
                crate::push::deliver_on(&st_bg, other, audience, channel, title, &body, data.clone()).await;
            }
        });
    }
    if !delivered && action == "offer" {
        end(st, ride, call, "missed").await;
        return Some(json!({ "type": "call", "ride_id": ride, "call_id": call, "action": "end", "reason": "unavailable" }));
    }
    None
}

async fn end(st: &AppState, ride: Uuid, call: Uuid, reason: &str) {
    let _ = sqlx::query("UPDATE ride_calls SET ended_at = now(), end_reason = $3 WHERE id = $1 AND ride_id = $2 AND ended_at IS NULL")
        .bind(call)
        .bind(ride)
        .bind(reason)
        .execute(&st.pool)
        .await;
}
