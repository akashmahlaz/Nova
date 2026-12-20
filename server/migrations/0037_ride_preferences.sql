-- Persist per-ride rider accessibility and quiet-ride preferences so dispatch,
-- drivers, and admin/web views honour per-ride choices (seeded from rider_settings).
ALTER TABLE rides
    ADD COLUMN IF NOT EXISTS quiet_ride BOOLEAN NOT NULL DEFAULT false;
