use std::env;

/// Runtime configuration, read from environment variables (or `server/.env` in development).
#[derive(Clone)]
pub struct Config {
    pub database_url: String,
    pub redis_url: String,
    pub bind_addr: String,
    /// Signs access and OTP-proof JWTs (HS256). At least 32 bytes.
    pub jwt_secret: String,
    /// Keys the HMAC that hashes OTP codes at rest. At least 32 bytes.
    pub otp_secret: String,
    pub twilio: Option<TwilioConfig>,
    pub resend: Option<ResendConfig>,
    /// Development only: skip Twilio/Resend and log the OTP instead. Never enable in production.
    pub otp_dev_log: bool,
    /// WebAuthn RP ID — the domain the passkey is bound to (e.g. `nova.punjab.fireclaw.in`).
    pub passkey_rp_id: String,
    /// WebAuthn RP origin — the full origin (e.g. `https://nova.punjab.fireclaw.in`).
    pub passkey_rp_origin: String,
    /// SHA-256 of the signing certificate, for `/.well-known/assetlinks.json`.
    pub passkey_assetlinks_fingerprint: String,
    /// Server-side Google Maps Platform key (Places API (New), Routes API, Geocoding API).
    /// Keep it separate from the Android key and restrict it to this server's IP + those 3 APIs.
    /// `None` makes the /v1/geo and /v1/rides/quote endpoints return 503 `maps_unavailable`.
    pub google_maps_api_key: Option<String>,
    /// Public web origin for shareable links (ride tracking: `{public_web_url}/track/<token>`).
    /// Must match the App Link host in the Android manifest so links open the app when installed.
    pub public_web_url: String,
    /// Human support line shown in both apps (empty = the call action is hidden, never a
    /// placeholder number). Set `SUPPORT_PHONE` in production.
    pub support_phone: String,
    /// Support email for people who can't call (empty = hidden).
    pub support_email: String,
    /// Firebase service-account JSON (raw or base64) used to mint FCM HTTP v1 access tokens.
    /// `None` leaves pushes disabled until the operator configures it.
    pub fcm_service_account_json: Option<String>,
    /// Firebase project id. Falls back to `project_id` inside the service account.
    pub fcm_project_id: Option<String>,
    /// Legal pages opened from sign-up and Settings. Default to the public site.
    pub privacy_url: String,
    pub terms_url: String,
    /// Google Play review access. When `REVIEW_LOGIN_CODE` is set and the phone matches one of
    /// these numbers, the OTP endpoints accept that code without sending an SMS. Reviewers get
    /// signed in; the accounts are provisioned on first use. Empty = disabled.
    pub review_rider_phone: Option<String>,
    pub review_driver_phone: Option<String>,
    pub review_admin_phone: Option<String>,
    pub review_login_code: Option<String>,
    /// Development only: new driver applications are approved at once instead of waiting for
    /// an admin (`PATCH /v1/admin/drivers/{id}`). Never enable in production.
    pub driver_auto_approve: bool,
    /// Private AWS S3 bucket for signed media uploads/downloads across Rider, Driver, and Admin.
    pub s3: Option<S3Config>,
    /// Card payments and driver payouts. `None` = cash only (card booking returns 503).
    pub stripe: Option<StripeConfig>,
    /// In-app voice calls: STUN/TURN servers handed to both apps for WebRTC.
    pub ice: IceConfig,
}

#[derive(Clone)]
pub struct StripeConfig {
    /// `sk_test_...` in development, `sk_live_...` in production. Server only.
    pub secret_key: String,
    /// `pk_test_...` / `pk_live_...`, sent to the apps for PaymentSheet.
    pub publishable_key: String,
    /// `whsec_...`, verifies `POST /v1/payments/webhook`.
    pub webhook_secret: Option<String>,
    /// Lowercase ISO-4217 currencies cards are taken in, or `["*"]` to accept cards in every
    /// active service-area currency (Stripe handles multi-currency presentment & settlement FX).
    pub currencies: Vec<String>,
    /// Optional override for Stripe Connect driver payout country (ISO-2). When unset, the
    /// server detects the driver's country from onboarding input, phone code, or Stripe platform.
    pub connect_country: Option<String>,
}

#[derive(Clone)]
pub struct IceConfig {
    /// STUN URLs, e.g. `stun:stun.l.google.com:19302`.
    pub stun_urls: Vec<String>,
    /// TURN relay (coturn) for networks that block direct calls. Without it calls still work on
    /// most Wi-Fi but often fail on mobile data behind carrier NAT.
    pub turn_urls: Vec<String>,
    pub turn_username: Option<String>,
    pub turn_password: Option<String>,
}

#[derive(Clone)]
pub struct S3Config {
    pub bucket: String,
    pub region: String,
    pub access_key_id: String,
    pub secret_access_key: String,
}

#[derive(Clone)]
pub struct TwilioConfig {
    pub account_sid: String,
    pub auth_token: String,
    pub service_sid: String,
}

#[derive(Clone)]
pub struct ResendConfig {
    pub api_key: String,
    pub from: String,
}

impl Config {
    pub fn from_env() -> Result<Self, String> {
        let required = |key: &str| env::var(key).map_err(|_| format!("missing env var {key}"));
        let optional = |key: &str| env::var(key).ok().filter(|v| !v.trim().is_empty());

        let jwt_secret = required("JWT_SECRET")?;
        if jwt_secret.len() < 32 {
            return Err("JWT_SECRET must be at least 32 bytes".into());
        }
        let otp_secret = optional("OTP_HMAC_SECRET")
            .unwrap_or_else(|| format!("{jwt_secret}_nova_otp_hmac_default_salt"));
        if otp_secret.len() < 32 {
            return Err("OTP_HMAC_SECRET must be at least 32 bytes".into());
        }

        let twilio = match (
            optional("TWILIO_ACCOUNT_SID"),
            optional("TWILIO_AUTH_TOKEN"),
            optional("TWILIO_VERIFY_SERVICE_SID"),
        ) {
            (Some(account_sid), Some(auth_token), Some(service_sid)) => {
                Some(TwilioConfig { account_sid, auth_token, service_sid })
            }
            _ => None,
        };
        let resend = match (
            optional("RESEND_API_KEY"),
            optional("RESEND_FROM").or_else(|| Some("Nova <auth@novataxis.co.nz>".into())),
        ) {
            (Some(api_key), Some(from)) => Some(ResendConfig { api_key, from }),
            _ => None,
        };

        // One canonical origin for share links and the legal pages.
        let public_web_url = optional("PUBLIC_WEB_URL")
            .unwrap_or_else(|| "https://app.novataxis.co.nz".into())
            .trim_end_matches('/')
            .to_string();

        Ok(Self {
            database_url: required("DATABASE_URL")?,
            redis_url: optional("REDIS_URL").unwrap_or_else(|| "redis://127.0.0.1:6379".into()),
            // 0.0.0.0 so a physical phone on the same Wi-Fi can reach the dev server. Use 127.0.0.1 to keep it local.
            bind_addr: optional("BIND_ADDR").unwrap_or_else(|| "0.0.0.0:3000".into()),
            jwt_secret,
            otp_secret,
            twilio,
            resend,
            otp_dev_log: optional("OTP_DEV_LOG").is_some_and(|v| v == "true"),
            passkey_rp_id: optional("PASSKEY_RP_ID").unwrap_or_else(|| "localhost".into()),
            passkey_rp_origin: optional("PASSKEY_RP_ORIGIN")
                .unwrap_or_else(|| "http://localhost:3000".into()),
            passkey_assetlinks_fingerprint: optional("PASSKEY_ASSETLINKS_FINGERPRINT")
                .unwrap_or_default(),
            google_maps_api_key: optional("GOOGLE_MAPS_API_KEY"),
            public_web_url: public_web_url.clone(),
            support_phone: optional("SUPPORT_PHONE").unwrap_or_default(),
            support_email: optional("SUPPORT_EMAIL").unwrap_or_default(),
            fcm_service_account_json: optional("FCM_SERVICE_ACCOUNT_JSON"),
            fcm_project_id: optional("FCM_PROJECT_ID"),
            privacy_url: optional("PRIVACY_URL").unwrap_or_else(|| format!("{public_web_url}/privacy")),
            terms_url: optional("TERMS_URL").unwrap_or_else(|| format!("{public_web_url}/terms")),
            review_rider_phone: optional("REVIEW_RIDER_PHONE"),
            review_driver_phone: optional("REVIEW_DRIVER_PHONE"),
            review_admin_phone: optional("REVIEW_ADMIN_PHONE"),
            review_login_code: optional("REVIEW_LOGIN_CODE"),
            driver_auto_approve: optional("DRIVER_AUTO_APPROVE").is_some_and(|v| v == "true"),
            s3: match (
                optional("AWS_S3_BUCKET"),
                optional("AWS_REGION"),
                optional("AWS_ACCESS_KEY_ID"),
                optional("AWS_SECRET_ACCESS_KEY"),
            ) {
                (Some(bucket), Some(region), Some(access_key_id), Some(secret_access_key)) => {
                    Some(S3Config { bucket, region, access_key_id, secret_access_key })
                }
                _ => None,
            },
            stripe: match (optional("STRIPE_SECRET_KEY"), optional("STRIPE_PUBLISHABLE_KEY")) {
                (Some(secret_key), Some(publishable_key)) => Some(StripeConfig {
                    secret_key,
                    publishable_key,
                    webhook_secret: optional("STRIPE_WEBHOOK_SECRET"),
                    currencies: parse_stripe_currencies(optional("STRIPE_CURRENCIES")),
                    connect_country: optional("STRIPE_CONNECT_COUNTRY")
                        .map(|c| c.trim().to_ascii_uppercase())
                        .filter(|c| c.len() == 2 && c.bytes().all(|b| b.is_ascii_alphabetic())),
                }),
                _ => None,
            },
            ice: IceConfig {
                stun_urls: list(optional("STUN_URLS").unwrap_or_else(|| "stun:stun.l.google.com:19302".into())),
                turn_urls: list(optional("TURN_URLS").unwrap_or_default()),
                turn_username: optional("TURN_USERNAME"),
                turn_password: optional("TURN_PASSWORD"),
            },
        })
    }
}

fn parse_stripe_currencies(raw: Option<String>) -> Vec<String> {
    let Some(raw) = raw else {
        return vec!["*".into()];
    };
    let mut out = Vec::new();
    for part in raw.split(',') {
        let code = part.trim().to_ascii_lowercase();
        if code == "*" || code == "all" {
            return vec!["*".into()];
        }
        if code.len() == 3 && code.bytes().all(|b| b.is_ascii_alphabetic()) && !out.contains(&code) {
            out.push(code);
        }
    }
    if out.is_empty() {
        vec!["*".into()]
    } else {
        out
    }
}

fn list(raw: String) -> Vec<String> {
    raw.split(',').map(str::trim).filter(|s| !s.is_empty()).map(String::from).collect()
}
