-- Ending a trip away from the destination needs the driver's reason, so support can check it
-- when the rider disputes the fare. Additive only.
ALTER TABLE rides ADD COLUMN early_end_reason TEXT
    CHECK (early_end_reason IN ('rider_requested', 'rider_left', 'safety', 'vehicle_issue', 'road_closed'));

-- SOS pressed in either app: kept for the safety team, with where it happened.
CREATE TABLE safety_incidents (
    id          UUID PRIMARY KEY,
    user_id     UUID NOT NULL REFERENCES users (id) ON DELETE RESTRICT,
    role        TEXT NOT NULL CHECK (role IN ('rider', 'driver')),
    ride_id     UUID REFERENCES rides (id) ON DELETE SET NULL,
    location    geography(Point, 4326),
    -- 'open' until the person taps "I'm safe" or the safety team closes it.
    status      TEXT NOT NULL DEFAULT 'open' CHECK (status IN ('open', 'safe', 'closed')),
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    resolved_at TIMESTAMPTZ
);
CREATE INDEX safety_incidents_open ON safety_incidents (created_at DESC) WHERE status = 'open';

-- Riders outside every service area who asked to hear when Nova launches there.
CREATE TABLE launch_waitlist (
    user_id     UUID PRIMARY KEY REFERENCES users (id) ON DELETE CASCADE,
    location    geography(Point, 4326) NOT NULL,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    notified_at TIMESTAMPTZ
);
CREATE INDEX launch_waitlist_location ON launch_waitlist USING GIST (location) WHERE notified_at IS NULL;
