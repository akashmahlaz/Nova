-- Audit entries are written for more record types than the original check constraint allowed
-- (SOS closes, support ticket replies, pricing changes, broadcasts, lost items), so those
-- writes were being rejected. Widen the allowed target types to match what the server records.

ALTER TABLE admin_audit_log DROP CONSTRAINT admin_audit_log_target_type_check;

ALTER TABLE admin_audit_log
    ADD CONSTRAINT admin_audit_log_target_type_check
    CHECK (target_type IN (
        'user', 'driver', 'media', 'service_area', 'ride',
        'safety_incident', 'support_ticket', 'geo_pricing_rule', 'broadcast', 'lost_item'
    ));
