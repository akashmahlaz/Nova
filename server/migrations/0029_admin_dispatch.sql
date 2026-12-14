-- Manual dispatch: an admin books a ride for someone who phoned in, and can send it to a chosen
-- driver.
--
-- The caller usually has no Nova account, so the ride uses the "booked for someone else" shape
-- that already exists: rider_id is the admin who dispatched it, passenger_name/passenger_phone are
-- the caller, and passenger_user_id is linked when the caller's verified number has an account.
-- Paid in cash to the driver, so no card is held. Additive only.

ALTER TABLE rides
    -- The admin who created this ride from the dashboard. NULL for every ride booked in the app.
    ADD COLUMN dispatched_by      UUID REFERENCES users (id),
    -- The driver the admin chose. Dispatch offers it to them first.
    ADD COLUMN assigned_driver_id UUID REFERENCES drivers (user_id) ON DELETE SET NULL,
    -- When the chosen driver says no or doesn't answer: true = find the nearest driver as usual,
    -- false = end the request so the admin can call back or pick someone else.
    ADD COLUMN dispatch_fallback  BOOLEAN NOT NULL DEFAULT true,
    -- When the chosen driver passed and the ride moved to the usual search. Set once, so the
    -- search window restarts exactly once even if the server restarts in between.
    ADD COLUMN dispatch_fallback_at TIMESTAMPTZ,
    -- Note from the admin to the driver (gate code, "ring on arrival", ...).
    ADD COLUMN dispatch_note      TEXT CHECK (char_length(dispatch_note) <= 500),
    -- The caller needs a wheelchair-accessible car. App bookings read this from rider_settings.
    ADD COLUMN needs_wheelchair   BOOLEAN NOT NULL DEFAULT false;

CREATE INDEX rides_dispatched_recent ON rides (created_at DESC) WHERE dispatched_by IS NOT NULL;

-- One active ride per rider still holds for app bookings. An admin dispatching phone bookings is
-- the rider of record on many rides at once, so those don't count.
DROP INDEX rides_one_active_per_rider;
CREATE UNIQUE INDEX rides_one_active_per_rider ON rides (rider_id)
    WHERE status IN ('requested', 'accepted', 'arriving', 'in_progress') AND dispatched_by IS NULL;
