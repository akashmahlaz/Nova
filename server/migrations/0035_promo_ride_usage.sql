-- Track when a redeemed promo code is consumed on a ride, store applied promo metadata on rides,
-- and allow 'promo_code' entries in admin_audit_log.

ALTER TABLE promo_redemptions
    ADD COLUMN IF NOT EXISTS used_ride_id UUID REFERENCES rides(id) ON DELETE SET NULL,
    ADD COLUMN IF NOT EXISTS used_at TIMESTAMPTZ;

CREATE INDEX IF NOT EXISTS promo_redemptions_unused_idx
    ON promo_redemptions (user_id, redeemed_at DESC)
    WHERE used_ride_id IS NULL;

ALTER TABLE rides
    ADD COLUMN IF NOT EXISTS promo_code TEXT,
    ADD COLUMN IF NOT EXISTS discount_cents BIGINT NOT NULL DEFAULT 0;

ALTER TABLE admin_audit_log DROP CONSTRAINT IF EXISTS admin_audit_log_target_type_check;

ALTER TABLE admin_audit_log
    ADD CONSTRAINT admin_audit_log_target_type_check
    CHECK (target_type IN (
        'user', 'driver', 'media', 'service_area', 'ride',
        'safety_incident', 'support_ticket', 'geo_pricing_rule', 'broadcast', 'lost_item', 'promo_code'
    ));
