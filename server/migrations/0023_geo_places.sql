-- Place lists for the admin pricing explorer (Country -> State -> City -> H3 zone).
--
-- Google Places search can't list every state or city of a country, so the lists come from
-- GeoNames (CC BY 4.0, https://www.geonames.org), loaded by `scripts/load_geonames.sh`.
-- Each place's Google boundary id (used to highlight it on the map and to match a pickup to
-- its city and state at quote time) is looked up once, the first time an admin opens it.
-- Additive only, apart from swapping the empty name-keyed unique index on geo_pricing_rules.

CREATE TABLE geo_countries (
    iso             TEXT PRIMARY KEY CHECK (iso ~ '^[A-Z]{2}$'),
    name            TEXT NOT NULL,
    currency        TEXT,
    population      BIGINT NOT NULL DEFAULT 0,
    capital         TEXT,
    google_place_id TEXT,
    center_lat      DOUBLE PRECISION,
    center_lng      DOUBLE PRECISION,
    west DOUBLE PRECISION, south DOUBLE PRECISION, east DOUBLE PRECISION, north DOUBLE PRECISION,
    resolved_at     TIMESTAMPTZ
);

-- First-level divisions: states, provinces, regions. id is GeoNames' "US.CA".
CREATE TABLE geo_states (
    id              TEXT PRIMARY KEY,
    country_iso     TEXT NOT NULL REFERENCES geo_countries (iso),
    code            TEXT NOT NULL,
    name            TEXT NOT NULL,
    geoname_id      BIGINT,
    population      BIGINT NOT NULL DEFAULT 0,
    google_place_id TEXT,
    center_lat      DOUBLE PRECISION,
    center_lng      DOUBLE PRECISION,
    west DOUBLE PRECISION, south DOUBLE PRECISION, east DOUBLE PRECISION, north DOUBLE PRECISION,
    resolved_at     TIMESTAMPTZ
);
CREATE INDEX geo_states_country ON geo_states (country_iso, name);

-- Cities and towns over 15,000 people.
CREATE TABLE geo_cities (
    geoname_id      BIGINT PRIMARY KEY,
    country_iso     TEXT NOT NULL REFERENCES geo_countries (iso),
    state_id        TEXT REFERENCES geo_states (id),
    name            TEXT NOT NULL,
    ascii_name      TEXT NOT NULL,
    population      BIGINT NOT NULL DEFAULT 0,
    lat             DOUBLE PRECISION NOT NULL,
    lng             DOUBLE PRECISION NOT NULL,
    google_place_id TEXT,
    west DOUBLE PRECISION, south DOUBLE PRECISION, east DOUBLE PRECISION, north DOUBLE PRECISION,
    resolved_at     TIMESTAMPTZ
);
CREATE INDEX geo_cities_state ON geo_cities (state_id, population DESC);
CREATE INDEX geo_cities_country ON geo_cities (country_iso, population DESC);

-- Rules are now keyed by Google place id (states, cities) or H3 cell (zones), not by name, so
-- "Punjab" and "Panjab" are the same place and two Springfields in one state are not.
-- The table is empty (created in 0022 and never written), so the old index can go.
ALTER TABLE geo_pricing_rules
    ADD COLUMN state_id        TEXT REFERENCES geo_states (id),
    ADD COLUMN city_geoname_id BIGINT REFERENCES geo_cities (geoname_id),
    ADD COLUMN cancel_fee_max_bps INT NOT NULL DEFAULT 10000 CHECK (cancel_fee_max_bps BETWEEN 0 AND 10000),
    ADD COLUMN updated_by      UUID REFERENCES users (id);
DROP INDEX IF EXISTS geo_pricing_scope_uidx;
CREATE UNIQUE INDEX geo_pricing_rules_country ON geo_pricing_rules (country_iso) WHERE scope_level = 'country';
CREATE UNIQUE INDEX geo_pricing_rules_state   ON geo_pricing_rules (state_id)    WHERE scope_level = 'state';
CREATE UNIQUE INDEX geo_pricing_rules_city    ON geo_pricing_rules (city_geoname_id) WHERE scope_level = 'city';
CREATE UNIQUE INDEX geo_pricing_rules_zone    ON geo_pricing_rules (h3_index)    WHERE scope_level = 'zone';
CREATE INDEX geo_pricing_rules_place ON geo_pricing_rules (place_id) WHERE place_id IS NOT NULL;

-- The rest of an Uber rate card, as in fare_rates (0019).
ALTER TABLE geo_fare_rates
    ADD COLUMN wait_per_min_cents     INT NOT NULL DEFAULT 0   CHECK (wait_per_min_cents >= 0),
    ADD COLUMN wait_grace_secs        INT NOT NULL DEFAULT 120 CHECK (wait_grace_secs >= 0),
    ADD COLUMN cancel_fee_cents       INT NOT NULL DEFAULT 0   CHECK (cancel_fee_cents >= 0),
    ADD COLUMN cancel_grace_secs      INT NOT NULL DEFAULT 180 CHECK (cancel_grace_secs >= 0),
    ADD COLUMN no_show_wait_secs      INT NOT NULL DEFAULT 300 CHECK (no_show_wait_secs >= 0),
    ADD COLUMN long_pickup_after_secs INT NOT NULL DEFAULT 600 CHECK (long_pickup_after_secs >= 0),
    ADD COLUMN updated_at             TIMESTAMPTZ NOT NULL DEFAULT now();

-- Which rule a ride was priced on, for support and reporting.
ALTER TABLE rides ADD COLUMN geo_rule_id UUID REFERENCES geo_pricing_rules (id);
