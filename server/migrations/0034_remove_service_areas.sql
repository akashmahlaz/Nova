-- Remove the legacy service-area system. Coverage and fares now come solely from
-- `geo_pricing_rules` (Country -> State -> City -> H3 zone) set in Admin -> Set prices.
--
-- Market fields that used to live on `service_areas` move onto each pricing rule, so a rule
-- carries the full market policy for the place it prices. Existing rules (if any) get defaults.

ALTER TABLE geo_pricing_rules
    ADD COLUMN reprice_over_pct        INT NOT NULL DEFAULT 25 CHECK (reprice_over_pct > 0),
    ADD COLUMN dropoff_radius_m        INT NOT NULL DEFAULT 500 CHECK (dropoff_radius_m > 0),
    ADD COLUMN arrive_radius_m         INT NOT NULL DEFAULT 320 CHECK (arrive_radius_m > 0),
    ADD COLUMN destination_uses_per_day INT NOT NULL DEFAULT 2 CHECK (destination_uses_per_day >= 0),
    ADD COLUMN timezone                TEXT NOT NULL DEFAULT 'UTC';

-- Rides are now priced by `geo_rule_id` / `ride_rate_cards`, not a service area.
ALTER TABLE rides DROP COLUMN service_area_id;

-- Legacy polygon geofences and per-area rate cards.
DROP TRIGGER IF EXISTS service_areas_subdivide ON service_areas;
DROP FUNCTION IF EXISTS service_areas_subdivide();
DROP TABLE IF EXISTS service_area_parts;
DROP TABLE IF EXISTS fare_rates;
DROP TABLE IF EXISTS service_areas;
