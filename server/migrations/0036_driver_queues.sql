-- Geofenced airport and taxi-rank FIFO driver queues.
-- Drivers automatically join when online and idle inside a zone's radius,
-- and leave when they exit, go offline, or accept a trip.

CREATE TABLE IF NOT EXISTS queue_zones (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    name        TEXT NOT NULL,
    kind        TEXT NOT NULL DEFAULT 'rank' CHECK (kind IN ('airport', 'rank', 'event', 'station')),
    lat         DOUBLE PRECISION NOT NULL,
    lng         DOUBLE PRECISION NOT NULL,
    radius_m    INTEGER NOT NULL DEFAULT 300 CHECK (radius_m BETWEEN 50 AND 5000),
    active      BOOLEAN NOT NULL DEFAULT TRUE,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS queue_entries (
    zone_id     UUID NOT NULL REFERENCES queue_zones(id) ON DELETE CASCADE,
    driver_id   UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    joined_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    last_seen   TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (zone_id, driver_id)
);

CREATE INDEX IF NOT EXISTS idx_queue_entries_fifo
    ON queue_entries (zone_id, joined_at ASC);

CREATE INDEX IF NOT EXISTS idx_queue_entries_driver
    ON queue_entries (driver_id);
