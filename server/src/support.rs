//! Rider & driver support tickets, lost-item reports, promo codes, and referrals.

use axum::{
    extract::{Path, State},
    http::HeaderMap,
    routing::{get, post},
    Json, Router,
};
use serde::{Deserialize, Serialize};
use sqlx::FromRow;
use uuid::Uuid;

use crate::{auth::require_user_id, error::ApiError, geo::rate_limit, AppState};

pub fn router() -> Router<AppState> {
    Router::new()
        .route("/v1/support/tickets", get(list_tickets).post(create_ticket))
        .route("/v1/support/tickets/{id}/messages", get(list_messages).post(send_message))
        .route("/v1/rides/{id}/lost-item", post(report_lost_item))
        .route("/v1/promos/redeem", post(redeem_promo))
        .route("/v1/promos/mine", get(list_my_promos))
        .route("/v1/me/referral", get(get_my_referral).post(apply_referral))
}

#[derive(Serialize, FromRow)]
pub struct SupportTicket {
    id: Uuid,
    ride_id: Option<Uuid>,
    category: String,
    subject: String,
    status: String,
    updated_at: String,
}

#[derive(Serialize, FromRow)]
pub struct SupportMessageRes {
    id: Uuid,
    sender_role: String,
    body: String,
    media_id: Option<Uuid>,
    created_at: String,
}

#[derive(Deserialize)]
pub struct CreateTicketReq {
    ride_id: Option<Uuid>,
    category: Option<String>,
    subject: Option<String>,
    message: Option<String>,
    media_id: Option<Uuid>,
}

#[derive(Deserialize)]
pub struct SendMessageReq {
    body: String,
    media_id: Option<Uuid>,
}

async fn list_tickets(State(st): State<AppState>, headers: HeaderMap) -> Result<Json<Vec<SupportTicket>>, ApiError> {
    let user = require_user_id(&st, &headers)?;
    let rows = sqlx::query_as::<_, SupportTicket>(
        "SELECT id, ride_id, category, subject, status, updated_at::text
         FROM support_tickets WHERE user_id = $1 ORDER BY updated_at DESC LIMIT 20",
    )
    .bind(user)
    .fetch_all(&st.pool)
    .await?;
    Ok(Json(rows))
}

async fn create_ticket(
    State(st): State<AppState>,
    headers: HeaderMap,
    Json(req): Json<CreateTicketReq>,
) -> Result<Json<SupportTicket>, ApiError> {
    let user = require_user_id(&st, &headers)?;
    rate_limit(&st, "support_ticket", user, 10, 60).await?;
    let category = req.category.as_deref().unwrap_or("general").trim().chars().take(40).collect::<String>();
    let subject = req.subject.as_deref().unwrap_or("").trim().chars().take(120).collect::<String>();
    let mut tx = st.pool.begin().await?;
    let ticket = sqlx::query_as::<_, SupportTicket>(
        "INSERT INTO support_tickets (user_id, ride_id, category, subject)
         VALUES ($1, $2, $3, $4)
         RETURNING id, ride_id, category, subject, status, updated_at::text",
    )
    .bind(user)
    .bind(req.ride_id)
    .bind(if category.is_empty() { "general" } else { &category })
    .bind(&subject)
    .fetch_one(&mut *tx)
    .await?;
    if let Some(msg) = req.message.as_deref().map(str::trim).filter(|m| !m.is_empty()) {
        let body: String = msg.chars().take(1000).collect();
        sqlx::query("INSERT INTO support_messages (ticket_id, sender_role, body, media_id) VALUES ($1, 'user', $2, $3)")
            .bind(ticket.id)
            .bind(body)
            .bind(req.media_id)
            .execute(&mut *tx)
            .await?;
    }
    tx.commit().await?;
    st.hub.broadcast_admins(serde_json::json!({
        "type": "support_ticket",
        "ticket_id": ticket.id,
        "user_id": user,
        "category": ticket.category,
        "subject": ticket.subject,
        "body": req.message.as_deref().unwrap_or(""),
    }));
    crate::push::notify_admins(
        &st, crate::push::DESK, "New support request".into(),
        if subject.is_empty() { "A rider or driver needs help.".into() } else { subject.clone() },
        vec![("event".into(), "support_ticket".into()), ("ticket_id".into(), ticket.id.to_string())],
    );
    Ok(Json(ticket))
}

async fn list_messages(
    State(st): State<AppState>,
    headers: HeaderMap,
    Path(id): Path<Uuid>,
) -> Result<Json<Vec<SupportMessageRes>>, ApiError> {
    let user = require_user_id(&st, &headers)?;
    let owns: bool = sqlx::query_scalar("SELECT EXISTS (SELECT 1 FROM support_tickets WHERE id = $1 AND user_id = $2)")
        .bind(id)
        .bind(user)
        .fetch_one(&st.pool)
        .await?;
    if !owns {
        return Err(ApiError::NotFound("ticket_not_found"));
    }
    let rows = sqlx::query_as::<_, SupportMessageRes>(
        "SELECT id, sender_role, body, media_id, created_at::text
         FROM support_messages WHERE ticket_id = $1 ORDER BY created_at ASC",
    )
    .bind(id)
    .fetch_all(&st.pool)
    .await?;
    Ok(Json(rows))
}

async fn send_message(
    State(st): State<AppState>,
    headers: HeaderMap,
    Path(id): Path<Uuid>,
    Json(req): Json<SendMessageReq>,
) -> Result<Json<SupportMessageRes>, ApiError> {
    let user = require_user_id(&st, &headers)?;
    rate_limit(&st, "support_msg", user, 30, 60).await?;
    let body = req.body.trim().chars().take(1000).collect::<String>();
    if body.is_empty() && req.media_id.is_none() {
        return Err(ApiError::BadRequest("empty_message"));
    }
    let owns: bool = sqlx::query_scalar("SELECT EXISTS (SELECT 1 FROM support_tickets WHERE id = $1 AND user_id = $2)")
        .bind(id)
        .bind(user)
        .fetch_one(&st.pool)
        .await?;
    if !owns {
        return Err(ApiError::NotFound("ticket_not_found"));
    }
    let msg = sqlx::query_as::<_, SupportMessageRes>(
        "INSERT INTO support_messages (ticket_id, sender_role, body, media_id)
         VALUES ($1, 'user', $2, $3)
         RETURNING id, sender_role, body, media_id, created_at::text",
    )
    .bind(id)
    .bind(&body)
    .bind(req.media_id)
    .fetch_one(&st.pool)
    .await?;
    sqlx::query("UPDATE support_tickets SET updated_at = now(), status = CASE WHEN status = 'resolved' THEN 'open' ELSE status END WHERE id = $1")
        .bind(id)
        .execute(&st.pool)
        .await?;
    st.hub.broadcast_admins(serde_json::json!({
        "type": "support_message",
        "ticket_id": id,
        "id": msg.id,
        "sender_role": "user",
        "body": msg.body,
        "created_at": msg.created_at,
    }));
    crate::push::notify_admins(
        &st,
        crate::push::DESK,
        "New support message".into(),
        if body.is_empty() { "New attachment from rider".into() } else { body.clone() },
        vec![("event".into(), "support_message".into()), ("ticket_id".into(), id.to_string())],
    );
    Ok(Json(msg))
}

#[derive(Deserialize)]
pub struct LostItemReq {
    item_kind: String,
    description: String,
}

#[derive(Serialize)]
pub struct LostItemRes {
    id: Uuid,
    ticket_id: Uuid,
}

async fn report_lost_item(
    State(st): State<AppState>,
    headers: HeaderMap,
    Path(ride_id): Path<Uuid>,
    Json(req): Json<LostItemReq>,
) -> Result<Json<LostItemRes>, ApiError> {
    let user = require_user_id(&st, &headers)?;
    rate_limit(&st, "lost_item", user, 10, 60).await?;
    let desc = req.description.trim().chars().take(1000).collect::<String>();
    if desc.is_empty() {
        return Err(ApiError::BadRequest("empty_description"));
    }
    let kind = req.item_kind.trim().chars().take(40).collect::<String>();
    let row: Option<(Uuid, Option<Uuid>)> =
        sqlx::query_as("SELECT rider_id, driver_id FROM rides WHERE id = $1 AND (rider_id = $2 OR passenger_user_id = $2)")
            .bind(ride_id)
            .bind(user)
            .fetch_optional(&st.pool)
            .await?;
    let Some((_, driver_id)) = row else {
        return Err(ApiError::NotFound("ride_not_found"));
    };
    let mut tx = st.pool.begin().await?;
    let id: Uuid = sqlx::query_scalar(
        "INSERT INTO lost_item_reports (ride_id, reporter_id, driver_id, item_kind, description)
         VALUES ($1, $2, $3, $4, $5) RETURNING id",
    )
    .bind(ride_id)
    .bind(user)
    .bind(driver_id)
    .bind(&kind)
    .bind(&desc)
    .fetch_one(&mut *tx)
    .await?;
    let subject = if kind.is_empty() { "Lost item report".to_string() } else { format!("Lost item: {kind}") };
    let ticket_id: Uuid = sqlx::query_scalar(
        "INSERT INTO support_tickets (user_id, ride_id, category, subject) VALUES ($1, $2, 'lost_item', $3) RETURNING id",
    )
    .bind(user)
    .bind(ride_id)
    .bind(&subject)
    .fetch_one(&mut *tx)
    .await?;
    sqlx::query("INSERT INTO support_messages (ticket_id, sender_role, body) VALUES ($1, 'user', $2)")
        .bind(ticket_id)
        .bind(&desc)
        .execute(&mut *tx)
        .await?;
    tx.commit().await?;
    if let Some(driver) = driver_id {
        crate::account::notify(&st, driver, "driver", "trip", "lost_item", "Rider reported a lost item", &desc, Some(ride_id)).await;
    }
    crate::push::notify_admins(
        &st,
        crate::push::DESK,
        subject,
        desc,
        vec![
            ("event".into(), "lost_item".into()),
            ("lost_item_id".into(), id.to_string()),
            ("ride_id".into(), ride_id.to_string()),
            ("ticket_id".into(), ticket_id.to_string()),
        ],
    );
    Ok(Json(LostItemRes { id, ticket_id }))
}

#[derive(Deserialize)]
pub struct RedeemPromoReq {
    code: String,
}

#[derive(Serialize)]
pub struct RedeemPromoRes {
    code: String,
    title: String,
    discount_cents: i32,
    currency: String,
}

async fn redeem_promo(
    State(st): State<AppState>,
    headers: HeaderMap,
    Json(req): Json<RedeemPromoReq>,
) -> Result<Json<RedeemPromoRes>, ApiError> {
    let user = require_user_id(&st, &headers)?;
    rate_limit(&st, "redeem_promo", user, 10, 60).await?;
    let code = req.code.trim().to_ascii_uppercase();
    if code.is_empty() || code.len() > 32 {
        return Err(ApiError::BadRequest("invalid_promo_code"));
    }
    let mut tx = st.pool.begin().await?;
    let row: Option<(Uuid, String, String, i32, String, Option<i32>, i32, bool, bool)> = sqlx::query_as(
        "SELECT id, code, title, discount_cents, currency, max_uses, uses_count, active,
                (expires_at IS NOT NULL AND expires_at < now()) AS expired
         FROM promo_codes WHERE upper(code) = $1 FOR UPDATE",
    )
    .bind(&code)
    .fetch_optional(&mut *tx)
    .await?;
    let Some((id, canonical, title, discount_cents, currency, max_uses, uses_count, active, expired)) = row else {
        return Err(ApiError::NotFound("promo_not_found"));
    };
    if !active || expired || max_uses.is_some_and(|m| uses_count >= m) {
        return Err(ApiError::Conflict("promo_expired"));
    }
    let inserted = sqlx::query("INSERT INTO promo_redemptions (promo_id, user_id) VALUES ($1, $2) ON CONFLICT DO NOTHING")
        .bind(id)
        .bind(user)
        .execute(&mut *tx)
        .await?;
    if inserted.rows_affected() == 0 {
        return Err(ApiError::Conflict("promo_already_redeemed"));
    }
    sqlx::query("UPDATE promo_codes SET uses_count = uses_count + 1 WHERE id = $1")
        .bind(id)
        .execute(&mut *tx)
        .await?;
    tx.commit().await?;
    crate::account::notify(&st, user, "rider", "offer", "promo_redeemed", &title, &format!("Code {canonical} applied to your account."), None).await;
    Ok(Json(RedeemPromoRes { code: canonical, title, discount_cents, currency }))
}

#[derive(Serialize, FromRow)]
pub struct MyPromo {
    code: String,
    title: String,
    description: String,
    discount_cents: i32,
    currency: String,
    redeemed_at: String,
    active: bool,
    expired: bool,
}

async fn list_my_promos(
    State(st): State<AppState>,
    headers: HeaderMap,
) -> Result<Json<Vec<MyPromo>>, ApiError> {
    let user = require_user_id(&st, &headers)?;
    let rows = sqlx::query_as::<_, MyPromo>(
        "SELECT p.code, p.title, p.description, p.discount_cents, p.currency,
                r.redeemed_at::text,
                p.active,
                (p.expires_at IS NOT NULL AND p.expires_at < now()) AS expired
         FROM promo_redemptions r
         JOIN promo_codes p ON p.id = r.promo_id
         WHERE r.user_id = $1
         ORDER BY r.redeemed_at DESC
         LIMIT 50",
    )
    .bind(user)
    .fetch_all(&st.pool)
    .await?;
    Ok(Json(rows))
}

#[derive(Deserialize)]
pub struct ReferralReq {
    code: String,
}

#[derive(Serialize)]
pub struct ReferralRes {
    code: String,
}

#[derive(Serialize)]
pub struct MyReferralRes {
    my_code: String,
    applied_code: Option<String>,
    referred_count: i64,
}

fn referral_code_for(user: Uuid) -> String {
    let hex = user.simple().to_string();
    format!("NOVA-{}", hex[hex.len().saturating_sub(6)..].to_ascii_uppercase())
}

async fn get_my_referral(
    State(st): State<AppState>,
    headers: HeaderMap,
) -> Result<Json<MyReferralRes>, ApiError> {
    let user = require_user_id(&st, &headers)?;
    let my_code = referral_code_for(user);
    let applied_code: Option<String> = sqlx::query_scalar("SELECT code FROM referrals WHERE referred_id = $1")
        .bind(user)
        .fetch_optional(&st.pool)
        .await?;
    let referred_count: i64 = sqlx::query_scalar("SELECT count(*) FROM referrals WHERE upper(code) = $1")
        .bind(&my_code)
        .fetch_one(&st.pool)
        .await?;
    Ok(Json(MyReferralRes { my_code, applied_code, referred_count }))
}

async fn apply_referral(
    State(st): State<AppState>,
    headers: HeaderMap,
    Json(req): Json<ReferralReq>,
) -> Result<Json<ReferralRes>, ApiError> {
    let user = require_user_id(&st, &headers)?;
    let code = req.code.trim().to_ascii_uppercase();
    if code.len() < 3 || code.len() > 24 || !code.chars().all(|c| c.is_ascii_alphanumeric() || c == '-') {
        return Err(ApiError::BadRequest("invalid_referral_code"));
    }
    if code == referral_code_for(user) {
        return Err(ApiError::BadRequest("cannot_refer_self"));
    }
    let inserted = sqlx::query("INSERT INTO referrals (referred_id, code) VALUES ($1, $2) ON CONFLICT (referred_id) DO NOTHING")
        .bind(user)
        .bind(&code)
        .execute(&st.pool)
        .await?;
    if inserted.rows_affected() == 0 {
        return Err(ApiError::Conflict("referral_already_applied"));
    }
    Ok(Json(ReferralRes { code }))
}
