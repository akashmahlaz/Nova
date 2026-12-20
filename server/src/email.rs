//! Branded transactional emails delivered through Resend.
//!
//! Every email ships both an inline-styled responsive HTML version matching Nova's visual
//! identity (Cobalt `#3549D6`, Volt `#CFF24A`, crisp cards) and a clean plain-text fallback.
//!
//! OTP emails return errors synchronously so the auth flow knows whether delivery succeeded.
//! Lifecycle emails (driver application received, approved welcome, changes needed, suspended)
//! run best-effort in a background task and never fail the calling HTTP request.

use serde_json::json;

use crate::{error::ApiError, AppState};

/// Escapes user-supplied text before interpolating into HTML email templates.
fn escape_html(input: &str) -> String {
    let mut out = String::with_capacity(input.len());
    for ch in input.chars() {
        match ch {
            '&' => out.push_str("&amp;"),
            '<' => out.push_str("&lt;"),
            '>' => out.push_str("&gt;"),
            '"' => out.push_str("&quot;"),
            '\'' => out.push_str("&#39;"),
            _ => out.push(ch),
        }
    }
    out
}

/// Core Resend delivery helper. Returns `Err` on missing config or HTTP failure.
async fn send_resend(
    st: &AppState,
    to: &str,
    subject: &str,
    html: &str,
    text: &str,
) -> Result<(), ApiError> {
    let resend = st
        .cfg
        .resend
        .as_ref()
        .ok_or(ApiError::Unavailable("email_not_configured"))?;

    let mut payload = json!({
        "from": resend.from,
        "to": [to],
        "subject": subject,
        "html": html,
        "text": text,
    });
    if !st.cfg.support_email.is_empty() {
        payload["reply_to"] = json!(st.cfg.support_email);
    }

    let resp = st
        .http
        .post("https://api.resend.com/emails")
        .bearer_auth(&resend.api_key)
        .json(&payload)
        .send()
        .await
        .map_err(|err| {
            tracing::error!(error = ?err, to, subject, "resend request failed");
            ApiError::Unavailable("email_failed")
        })?;

    if !resp.status().is_success() {
        let status = resp.status();
        let body = resp.text().await.unwrap_or_default();
        tracing::error!(%status, to, subject, body = %body, "resend rejected email");
        return Err(ApiError::Unavailable("email_failed"));
    }
    Ok(())
}

/// Wraps an email body in Nova's responsive branded HTML shell.
fn wrap_shell(
    st: &AppState,
    preheader: &str,
    badge_label: &str,
    badge_bg: &str,
    badge_fg: &str,
    headline: &str,
    body_html: &str,
) -> String {
    let pre = escape_html(preheader);
    let badge = escape_html(badge_label);
    let title = escape_html(headline);
    let privacy = escape_html(&st.cfg.privacy_url);
    let terms = escape_html(&st.cfg.terms_url);

    let support_line = match (st.cfg.support_email.is_empty(), st.cfg.support_phone.is_empty()) {
        (false, false) => format!(
            "Need help? Email <a href=\"mailto:{0}\" style=\"color:#3549D6;text-decoration:none;font-weight:600;\">{0}</a> or call <span style=\"color:#1B1D26;font-weight:600;\">{1}</span>.",
            escape_html(&st.cfg.support_email),
            escape_html(&st.cfg.support_phone),
        ),
        (false, true) => format!(
            "Need help? Reply to this email or write to <a href=\"mailto:{0}\" style=\"color:#3549D6;text-decoration:none;font-weight:600;\">{0}</a>.",
            escape_html(&st.cfg.support_email),
        ),
        (true, false) => format!(
            "Need help? Call Nova Support on <span style=\"color:#1B1D26;font-weight:600;\">{}</span>.",
            escape_html(&st.cfg.support_phone),
        ),
        (true, true) => "Need help? Open Support anytime inside the Nova app.".to_string(),
    };

    format!(
        r#"<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<meta name="color-scheme" content="light">
<meta name="supported-color-schemes" content="light">
<title>{title}</title>
</head>
<body style="margin:0;padding:0;background-color:#F3F5FA;font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,Helvetica,Arial,sans-serif;color:#14161F;-webkit-font-smoothing:antialiased;">
<div style="display:none;max-height:0;overflow:hidden;opacity:0;mso-hide:all;">{pre}</div>
<table role="presentation" width="100%" cellspacing="0" cellpadding="0" border="0" style="background-color:#F3F5FA;padding:32px 16px;">
  <tr>
    <td align="center">
      <table role="presentation" width="100%" cellspacing="0" cellpadding="0" border="0" style="max-width:560px;background-color:#FFFFFF;border-radius:20px;border:1px solid #E4E8F2;overflow:hidden;box-shadow:0 6px 24px rgba(20,22,31,0.06);">
        <!-- Brand Header -->
        <tr>
          <td style="background-color:#3549D6;padding:24px 32px;">
            <table role="presentation" width="100%" cellspacing="0" cellpadding="0" border="0">
              <tr>
                <td style="vertical-align:middle;">
                  <span style="display:inline-block;font-size:22px;font-weight:800;letter-spacing:1.6px;color:#FFFFFF;">NOVA</span>
                  <span style="display:inline-block;width:8px;height:8px;border-radius:999px;background-color:#CFF24A;margin-left:6px;vertical-align:super;"></span>
                </td>
                <td align="right" style="vertical-align:middle;">
                  <span style="display:inline-block;padding:5px 12px;border-radius:999px;background-color:{badge_bg};color:{badge_fg};font-size:11px;font-weight:700;letter-spacing:0.8px;text-transform:uppercase;">{badge}</span>
                </td>
              </tr>
            </table>
          </td>
        </tr>
        <!-- Main Content -->
        <tr>
          <td style="padding:32px 32px 28px 32px;">
            <h1 style="margin:0 0 14px 0;font-size:24px;line-height:1.28;font-weight:750;color:#11131C;letter-spacing:-0.3px;">{title}</h1>
            {body_html}
          </td>
        </tr>
        <!-- Footer -->
        <tr>
          <td style="background-color:#F8F9FD;border-top:1px solid #EAEEF6;padding:20px 32px;">
            <p style="margin:0 0 10px 0;font-size:13px;line-height:1.55;color:#5A6075;">{support_line}</p>
            <p style="margin:0;font-size:12px;line-height:1.5;color:#8A90A6;">
              Nova Taxis &middot;
              <a href="{privacy}" style="color:#6E758C;text-decoration:underline;">Privacy</a> &middot;
              <a href="{terms}" style="color:#6E758C;text-decoration:underline;">Terms</a>
            </p>
          </td>
        </tr>
      </table>
    </td>
  </tr>
</table>
</body>
</html>"#
    )
}

/// Synchronous OTP verification email (used by `auth::notify::send_email_otp`).
pub async fn send_otp(st: &AppState, to: &str, code: &str) -> Result<(), ApiError> {
    if st.cfg.otp_dev_log {
        tracing::warn!(to, code, "DEV OTP (email not sent, OTP_DEV_LOG=true)");
        return Ok(());
    }
    let code_html = escape_html(code);
    let body_html = format!(
        r#"<p style="margin:0 0 22px 0;font-size:15px;line-height:1.6;color:#3D4254;">Enter this one-time verification code to sign in to your Nova account.</p>
        <table role="presentation" width="100%" cellspacing="0" cellpadding="0" border="0" style="margin:0 0 22px 0;">
          <tr>
            <td align="center" style="background-color:#F4F6FD;border:1.5px solid #D9E0FA;border-radius:14px;padding:22px 16px;">
              <div style="font-family:'SFMono-Regular',Consolas,'Liberation Mono',Menlo,monospace;font-size:34px;font-weight:800;letter-spacing:8px;color:#3549D6;line-height:1.1;">{code_html}</div>
              <div style="margin-top:8px;font-size:12px;font-weight:600;color:#66708F;">Expires in 5 minutes</div>
            </td>
          </tr>
        </table>
        <p style="margin:0;font-size:13px;line-height:1.55;color:#6B7185;">If you didn't request this code, you can safely ignore this email. Never share your verification code with anyone, including Nova staff.</p>"#
    );
    let html = wrap_shell(
        st,
        &format!("Your Nova verification code is {code}. It expires in 5 minutes."),
        "Verification",
        "#CFF24A",
        "#121A04",
        "Your Nova verification code",
        &body_html,
    );
    let text = format!(
        "Your Nova verification code is {code}.\n\nIt expires in 5 minutes. If you did not request it, you can safely ignore this email."
    );
    send_resend(st, to, &format!("Your Nova verification code: {code}"), &html, &text).await
}

/// Best-effort background sender for lifecycle emails (never fails the caller).
fn spawn_best_effort(st: &AppState, to: Option<String>, subject: String, html: String, text: String, kind: &'static str) {
    let Some(to) = to.map(|s| s.trim().to_string()).filter(|s| !s.is_empty()) else {
        return;
    };
    if st.cfg.otp_dev_log || st.cfg.resend.is_none() {
        tracing::info!(to = %to, kind, subject = %subject, "lifecycle email skipped (dev log or Resend unconfigured)");
        return;
    }
    let st = st.clone();
    tokio::spawn(async move {
        if let Err(err) = send_resend(&st, &to, &subject, &html, &text).await {
            tracing::warn!(to = %to, kind, error = ?err, "lifecycle email delivery failed");
        } else {
            tracing::info!(to = %to, kind, "lifecycle email sent");
        }
    });
}

/// Sent when a driver submits their completed application for review (`POST /v1/driver/submit`).
pub fn spawn_driver_application_received(
    st: &AppState,
    to: Option<String>,
    first_name: &str,
    vehicle_summary: Option<&str>,
    doc_count: usize,
) {
    let greeting_name = if first_name.trim().is_empty() { "there" } else { first_name.trim() };
    let name_html = escape_html(greeting_name);
    let vehicle_row = vehicle_summary
        .map(str::trim)
        .filter(|v| !v.is_empty())
        .map(|v| {
            format!(
                r#"<tr>
                  <td style="padding:8px 0;font-size:13px;color:#687089;width:130px;">Vehicle</td>
                  <td style="padding:8px 0;font-size:14px;font-weight:600;color:#14161F;">{}</td>
                </tr>"#,
                escape_html(v)
            )
        })
        .unwrap_or_default();

    let body_html = format!(
        r#"<p style="margin:0 0 16px 0;font-size:15px;line-height:1.6;color:#3D4254;">Hi {name_html},</p>
        <p style="margin:0 0 20px 0;font-size:15px;line-height:1.6;color:#3D4254;">Thanks for submitting your Nova Driver application! We've received your details and our onboarding team is reviewing your documents now.</p>
        <table role="presentation" width="100%" cellspacing="0" cellpadding="0" border="0" style="background-color:#F7F8FC;border:1px solid #E5E9F4;border-radius:14px;padding:16px 20px;margin:0 0 22px 0;">
          <tr>
            <td style="padding:8px 0;font-size:13px;color:#687089;width:130px;">Status</td>
            <td style="padding:8px 0;font-size:14px;font-weight:700;color:#3549D6;">Under review</td>
          </tr>
          {vehicle_row}
          <tr>
            <td style="padding:8px 0;font-size:13px;color:#687089;width:130px;">Documents</td>
            <td style="padding:8px 0;font-size:14px;font-weight:600;color:#14161F;">{doc_count} uploaded</td>
          </tr>
          <tr>
            <td style="padding:8px 0;font-size:13px;color:#687089;width:130px;">Typical review</td>
            <td style="padding:8px 0;font-size:14px;font-weight:600;color:#14161F;">Within 24 hours</td>
          </tr>
        </table>
        <p style="margin:0 0 10px 0;font-size:14px;font-weight:700;color:#14161F;">What happens next</p>
        <table role="presentation" width="100%" cellspacing="0" cellpadding="0" border="0" style="margin:0 0 6px 0;">
          <tr><td style="padding:5px 0;font-size:14px;line-height:1.55;color:#3D4254;"><strong style="color:#3549D6;">1.</strong> We verify your licence, vehicle details, and uploaded documents.</td></tr>
          <tr><td style="padding:5px 0;font-size:14px;line-height:1.55;color:#3D4254;"><strong style="color:#3549D6;">2.</strong> You'll get an instant push notification and a welcome email as soon as you're approved.</td></tr>
          <tr><td style="padding:5px 0;font-size:14px;line-height:1.55;color:#3D4254;"><strong style="color:#3549D6;">3.</strong> Open the Nova Driver app and tap <strong>Go Online</strong> to start taking trips.</td></tr>
        </table>"#
    );

    let html = wrap_shell(
        st,
        &format!("Hi {greeting_name}, we've received your Nova Driver application and are reviewing it now."),
        "Under Review",
        "#E8ECFF",
        "#2536B3",
        &format!("We've got your application, {greeting_name}"),
        &body_html,
    );

    let vehicle_txt = vehicle_summary
        .map(str::trim)
        .filter(|v| !v.is_empty())
        .map(|v| format!("- Vehicle: {v}\n"))
        .unwrap_or_default();
    let text = format!(
        "Hi {greeting_name},\n\nThanks for submitting your Nova Driver application! We've received your details and our team is reviewing your documents now.\n\nSummary:\n- Status: Under review\n{vehicle_txt}- Documents uploaded: {doc_count}\n- Typical review time: Within 24 hours\n\nWe'll send you a push notification and a welcome email as soon as you're approved.\n\n— The Nova Team"
    );

    spawn_best_effort(
        st,
        to,
        "We've received your Nova Driver application".into(),
        html,
        text,
        "driver_application_received",
    );
}

/// Celebratory welcome email sent when a driver is approved (by admin or auto-approve).
pub fn spawn_driver_approved_welcome(
    st: &AppState,
    to: Option<String>,
    first_name: &str,
    vehicle_summary: Option<&str>,
) {
    let greeting_name = if first_name.trim().is_empty() { "Partner" } else { first_name.trim() };
    let name_html = escape_html(greeting_name);
    let vehicle_block = vehicle_summary
        .map(str::trim)
        .filter(|v| !v.is_empty())
        .map(|v| {
            format!(
                r#"<table role="presentation" width="100%" cellspacing="0" cellpadding="0" border="0" style="background-color:#F4F6FD;border:1px solid #D9E0FA;border-radius:14px;padding:16px 20px;margin:0 0 22px 0;">
                  <tr>
                    <td style="font-size:12px;font-weight:700;letter-spacing:0.6px;text-transform:uppercase;color:#3549D6;padding-bottom:4px;">Approved Vehicle</td>
                  </tr>
                  <tr>
                    <td style="font-size:15px;font-weight:700;color:#14161F;">{}</td>
                  </tr>
                </table>"#,
                escape_html(v)
            )
        })
        .unwrap_or_default();

    let body_html = format!(
        r#"<p style="margin:0 0 16px 0;font-size:15px;line-height:1.6;color:#3D4254;">Hi {name_html},</p>
        <p style="margin:0 0 20px 0;font-size:15px;line-height:1.6;color:#3D4254;">Great news — your documents have been verified and you're officially approved to drive with <strong>Nova</strong>. We're thrilled to have you on the road with us.</p>
        {vehicle_block}
        <p style="margin:0 0 10px 0;font-size:14px;font-weight:700;color:#14161F;">Ready for your first trip</p>
        <table role="presentation" width="100%" cellspacing="0" cellpadding="0" border="0" style="margin:0 0 18px 0;">
          <tr><td style="padding:6px 0;font-size:14px;line-height:1.55;color:#3D4254;"><strong style="color:#3549D6;">1.</strong> Open the <strong>Nova Driver</strong> app on your phone.</td></tr>
          <tr><td style="padding:6px 0;font-size:14px;line-height:1.55;color:#3D4254;"><strong style="color:#3549D6;">2.</strong> Double-check your eligible ride types and payout schedule in Account.</td></tr>
          <tr><td style="padding:6px 0;font-size:14px;line-height:1.55;color:#3D4254;"><strong style="color:#3549D6;">3.</strong> Tap <strong>Go Online</strong> whenever you're ready to start accepting rides.</td></tr>
        </table>
        <p style="margin:0;font-size:14px;line-height:1.6;color:#5A6075;">Drive safe and welcome to the Nova community!</p>"#
    );

    let html = wrap_shell(
        st,
        &format!("Congratulations {greeting_name}! You're officially approved to drive with Nova."),
        "Approved to Drive",
        "#CFF24A",
        "#121A04",
        &format!("Welcome to Nova, {greeting_name}!"),
        &body_html,
    );

    let vehicle_txt = vehicle_summary
        .map(str::trim)
        .filter(|v| !v.is_empty())
        .map(|v| format!("\nApproved vehicle: {v}\n"))
        .unwrap_or_default();
    let text = format!(
        "Hi {greeting_name},\n\nGreat news — your documents have been verified and you're officially approved to drive with Nova!\n{vehicle_txt}\nReady for your first trip:\n1. Open the Nova Driver app on your phone.\n2. Check your ride types and payout schedule in Account.\n3. Tap Go Online whenever you're ready to start accepting rides.\n\nDrive safe and welcome to Nova!\n\n— The Nova Team"
    );

    spawn_best_effort(
        st,
        to,
        format!("Welcome to Nova, {greeting_name} — you're approved to drive!"),
        html,
        text,
        "driver_approved_welcome",
    );
}

/// Sent when an admin requests changes to an application or rejects a specific document.
pub fn spawn_driver_changes_needed(
    st: &AppState,
    to: Option<String>,
    first_name: &str,
    note: &str,
    document_name: Option<&str>,
) {
    let greeting_name = if first_name.trim().is_empty() { "there" } else { first_name.trim() };
    let name_html = escape_html(greeting_name);
    let note_html = escape_html(note);

    let (headline, subject, intro, detail_label) = match document_name {
        Some(doc) => (
            format!("{doc} needs a new upload"),
            format!("Action needed: please re-upload your {doc}"),
            format!("We reviewed your <strong>{}</strong>, and we need an updated photo before we can approve your driver account.", escape_html(doc)),
            "Reviewer note",
        ),
        None => (
            "A quick update is needed on your application".to_string(),
            "Action needed on your Nova Driver application".to_string(),
            "Our onboarding team reviewed your driver application and needs a quick update before we can approve your account.".to_string(),
            "What needs updating",
        ),
    };

    let body_html = format!(
        r#"<p style="margin:0 0 16px 0;font-size:15px;line-height:1.6;color:#3D4254;">Hi {name_html},</p>
        <p style="margin:0 0 20px 0;font-size:15px;line-height:1.6;color:#3D4254;">{intro}</p>
        <table role="presentation" width="100%" cellspacing="0" cellpadding="0" border="0" style="background-color:#FFF7F4;border:1px solid #F7D3C6;border-radius:14px;padding:16px 20px;margin:0 0 22px 0;">
          <tr>
            <td style="font-size:12px;font-weight:700;letter-spacing:0.6px;text-transform:uppercase;color:#A33B12;padding-bottom:6px;">{detail_label}</td>
          </tr>
          <tr>
            <td style="font-size:14px;line-height:1.55;color:#2E1912;">{note_html}</td>
          </tr>
        </table>
        <p style="margin:0;font-size:14px;line-height:1.6;color:#3D4254;">Open the <strong>Nova Driver</strong> app, upload a clear well-lit photo with all four corners visible, and resubmit. We'll prioritize your re-review right away.</p>"#
    );

    let html = wrap_shell(
        st,
        &format!("Hi {greeting_name}, a quick update is needed on your Nova Driver application."),
        "Action Needed",
        "#FDECE6",
        "#A33B12",
        &headline,
        &body_html,
    );

    let text = format!(
        "Hi {greeting_name},\n\nWe need a quick update before we can approve your Nova Driver account.\n\n{detail_label}: {note}\n\nOpen the Nova Driver app to update and resubmit. We'll prioritize your re-review right away.\n\n— The Nova Team"
    );

    spawn_best_effort(st, to, subject, html, text, "driver_changes_needed");
}

/// Sent when a driver's account is paused/suspended by an admin.
pub fn spawn_driver_suspended(
    st: &AppState,
    to: Option<String>,
    first_name: &str,
    reason: &str,
) {
    let greeting_name = if first_name.trim().is_empty() { "there" } else { first_name.trim() };
    let name_html = escape_html(greeting_name);
    let reason_html = escape_html(reason);

    let body_html = format!(
        r#"<p style="margin:0 0 16px 0;font-size:15px;line-height:1.6;color:#3D4254;">Hi {name_html},</p>
        <p style="margin:0 0 20px 0;font-size:15px;line-height:1.6;color:#3D4254;">Your Nova Driver account has been paused and you won't be able to go online until this is resolved.</p>
        <table role="presentation" width="100%" cellspacing="0" cellpadding="0" border="0" style="background-color:#FFF7F4;border:1px solid #F7D3C6;border-radius:14px;padding:16px 20px;margin:0 0 22px 0;">
          <tr>
            <td style="font-size:12px;font-weight:700;letter-spacing:0.6px;text-transform:uppercase;color:#A33B12;padding-bottom:6px;">Reason</td>
          </tr>
          <tr>
            <td style="font-size:14px;line-height:1.55;color:#2E1912;">{reason_html}</td>
          </tr>
        </table>
        <p style="margin:0;font-size:14px;line-height:1.6;color:#3D4254;">If you have questions or would like to resolve this, please contact Nova Driver Support and our team will help you through the next steps.</p>"#
    );

    let html = wrap_shell(
        st,
        &format!("Hi {greeting_name}, your Nova Driver account has been paused."),
        "Account Paused",
        "#FDECE6",
        "#A33B12",
        "Your Nova Driver account is paused",
        &body_html,
    );

    let text = format!(
        "Hi {greeting_name},\n\nYour Nova Driver account has been paused.\n\nReason: {reason}\n\nPlease contact Nova Driver Support if you have questions or would like to resolve this.\n\n— The Nova Team"
    );

    spawn_best_effort(
        st,
        to,
        "Your Nova Driver account has been paused".into(),
        html,
        text,
        "driver_suspended",
    );
}

/// Best-effort branded email sent when an admin books a ride for a rider who has an email address.
pub fn spawn_ride_booked(
    st: &AppState,
    to: String,
    rider_name: String,
    product: String,
    pickup: String,
    dropoff: String,
    track_url: String,
) {
    let greeting_name = if rider_name.trim().is_empty() { "there" } else { rider_name.trim() };
    let name_html = escape_html(greeting_name);
    let product_html = escape_html(&product);
    let pickup_html = escape_html(&pickup);
    let dropoff_html = escape_html(&dropoff);
    let url_html = escape_html(&track_url);

    let body_html = format!(
        r#"<p style="margin:0 0 16px 0;font-size:15px;line-height:1.6;color:#3D4254;">Hi {name_html},</p>
        <p style="margin:0 0 20px 0;font-size:15px;line-height:1.6;color:#3D4254;">Your <strong>{product_html}</strong> ride has been booked by Nova Desk. You can follow your driver live in the Nova Rider app or using the tracking link below.</p>
        <table role="presentation" width="100%" cellspacing="0" cellpadding="0" border="0" style="background-color:#F7F8FC;border:1px solid #E5E9F4;border-radius:14px;padding:16px 20px;margin:0 0 22px 0;">
          <tr>
            <td style="padding:8px 0;font-size:13px;color:#687089;width:110px;vertical-align:top;">Pickup</td>
            <td style="padding:8px 0;font-size:14px;font-weight:700;color:#14161F;">{pickup_html}</td>
          </tr>
          <tr>
            <td style="padding:8px 0;font-size:13px;color:#687089;width:110px;vertical-align:top;">Drop-off</td>
            <td style="padding:8px 0;font-size:14px;font-weight:700;color:#14161F;">{dropoff_html}</td>
          </tr>
          <tr>
            <td style="padding:8px 0;font-size:13px;color:#687089;width:110px;vertical-align:top;">Ride type</td>
            <td style="padding:8px 0;font-size:14px;font-weight:600;color:#3549D6;">{product_html}</td>
          </tr>
        </table>
        <table role="presentation" cellspacing="0" cellpadding="0" border="0" style="margin:0 0 8px 0;">
          <tr>
            <td align="center" style="border-radius:12px;background-color:#3549D6;">
              <a href="{url_html}" style="display:inline-block;padding:13px 24px;font-size:15px;font-weight:700;color:#FFFFFF;text-decoration:none;border-radius:12px;">Track your ride live</a>
            </td>
          </tr>
        </table>"#
    );

    let html = wrap_shell(
        st,
        &format!("Your Nova {product} ride from {pickup} to {dropoff} is booked."),
        "Ride Booked",
        "#CFF24A",
        "#121A04",
        &format!("Your Nova {product} ride is booked"),
        &body_html,
    );
    let text = format!(
        "Hi {greeting_name},\n\nYour Nova {product} ride has been booked by Nova Desk.\n\nPickup: {pickup}\nDrop-off: {dropoff}\nTrack your ride live: {track_url}\n\n— The Nova Team"
    );
    spawn_best_effort(
        st,
        Some(to),
        format!("Your Nova {product} ride is booked"),
        html,
        text,
        "ride_booked",
    );
}
