-- Nova Desk (the admin Android app): the phone desk's own records. Additive only.

-- Every phone call the desk handled, logged by the app when the call ends: who rang, what came
-- of it and which trip it booked. The call itself stays on the desk phone; nothing is recorded.
CREATE TABLE desk_calls (
    id               UUID PRIMARY KEY,
    admin_id         UUID NOT NULL REFERENCES users (id) ON DELETE RESTRICT,
    phone_e164       TEXT NOT NULL,
    caller_name      TEXT,
    direction        TEXT NOT NULL CHECK (direction IN ('in', 'out')),
    outcome          TEXT NOT NULL CHECK (outcome IN ('booked', 'info', 'missed', 'dropped', 'other')),
    ride_id          UUID REFERENCES rides (id) ON DELETE SET NULL,
    note             TEXT,
    duration_seconds INT CHECK (duration_seconds IS NULL OR duration_seconds >= 0),
    started_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    created_at       TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX desk_calls_recent ON desk_calls (started_at DESC);
CREATE INDEX desk_calls_phone ON desk_calls (phone_e164, started_at DESC);

-- Messages the desk sent to drivers ("Tell drivers"), kept so the team sees what went out.
CREATE TABLE desk_broadcasts (
    id         UUID PRIMARY KEY,
    admin_id   UUID NOT NULL REFERENCES users (id) ON DELETE RESTRICT,
    audience   TEXT NOT NULL CHECK (audience IN ('online', 'approved')),
    title      TEXT NOT NULL,
    body       TEXT NOT NULL,
    recipients INT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX desk_broadcasts_recent ON desk_broadcasts (created_at DESC);

-- The safety team closing an SOS: who closed it and what they found.
ALTER TABLE safety_incidents ADD COLUMN resolved_by UUID REFERENCES users (id) ON DELETE SET NULL;
ALTER TABLE safety_incidents ADD COLUMN resolution_note TEXT;

-- Looking a caller up by number on the Incoming screen.
CREATE INDEX IF NOT EXISTS rides_passenger_phone ON rides (passenger_phone, created_at DESC) WHERE passenger_phone IS NOT NULL;
