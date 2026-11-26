-- 4-level worldwide pricing hierarchy (Country -> State -> City -> H3 Zone)
-- paired with live Google Maps boundaries (no static polygon seeding, zero JSONB).

CREATE TABLE geo_pricing_rules (
    id                    UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    scope_level           TEXT NOT NULL CHECK (scope_level IN ('country', 'state', 'city', 'zone')),
    country_iso           TEXT NOT NULL CHECK (country_iso ~ '^[A-Z]{2}$'),
    state_name            TEXT NOT NULL DEFAULT '',
    city_name             TEXT NOT NULL DEFAULT '',
    h3_index              TEXT NOT NULL DEFAULT '',
    place_id              TEXT,
    active                BOOLEAN NOT NULL DEFAULT true,
    currency              TEXT NOT NULL CHECK (currency ~ '^[A-Z]{3}$'),
    max_surge             DOUBLE PRECISION NOT NULL DEFAULT 2.5,
    service_fee_bps       INTEGER NOT NULL DEFAULT 2000,
    min_driver_payout_bps INTEGER NOT NULL DEFAULT 8000,
    fare_rounding_minor   INTEGER NOT NULL DEFAULT 10,
    updated_at            TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE UNIQUE INDEX geo_pricing_scope_uidx
    ON geo_pricing_rules (scope_level, country_iso, state_name, city_name, h3_index);

CREATE TABLE geo_fare_rates (
    rule_id           UUID NOT NULL REFERENCES geo_pricing_rules(id) ON DELETE CASCADE,
    product_id        TEXT NOT NULL REFERENCES ride_products(id) ON DELETE CASCADE,
    base_cents        INTEGER NOT NULL CHECK (base_cents >= 0),
    per_km_cents      INTEGER NOT NULL CHECK (per_km_cents >= 0),
    per_min_cents     INTEGER NOT NULL CHECK (per_min_cents >= 0),
    minimum_cents     INTEGER NOT NULL CHECK (minimum_cents >= 0),
    booking_fee_cents INTEGER NOT NULL CHECK (booking_fee_cents >= 0),
    surge_bonus_cents INTEGER NOT NULL DEFAULT 0 CHECK (surge_bonus_cents >= 0),
    active            BOOLEAN NOT NULL DEFAULT true,
    PRIMARY KEY (rule_id, product_id)
);
