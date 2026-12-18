-- Production: Southland / Invercargill service area with starter NZD price cards.
-- NOT a migration — prices are business data. deploy.sh applies prod_*.sql automatically only
-- when service_areas is empty (first deploy), so admin edits are never overwritten. Run by hand:
--   psql "$DATABASE_URL" -f server/seeds/prod_southland.sql
--
-- Covers Invercargill, Bluff, Riverton, Otautau, Tuatapere, Winton, Lumsden, Gore, Mataura,
-- Wyndham, Te Anau / Manapouri (pickup must be inside; drop-offs may leave the area).
-- Tune boundaries and prices in Admin -> Pricing, or replace the box with a real Southland
-- boundary polygon (GeoJSON -> ST_GeomFromGeoJSON).
--
-- Prices are NZD cents: base + per_km * km + per_min * min, floored at minimum, plus booking fee.

INSERT INTO service_areas (id, name, region_code, currency, timezone, boundary)
VALUES (
    '019a0000-0000-7000-8000-000000000001',
    'Southland',
    'NZ',
    'NZD',
    'Pacific/Auckland',
    ST_Multi(ST_MakeEnvelope(166.40, -46.80, 169.30, -45.20, 4326))::geography
)
ON CONFLICT (id) DO NOTHING;

INSERT INTO fare_rates (service_area_id, product_id, base_cents, per_km_cents, per_min_cents, minimum_cents, booking_fee_cents)
VALUES
    ('019a0000-0000-7000-8000-000000000001', 'ev',      250, 170, 40,  900, 150),
    ('019a0000-0000-7000-8000-000000000001', 'go',      270, 180, 42,  950, 150),
    ('019a0000-0000-7000-8000-000000000001', 'comfort', 350, 220, 50, 1200, 150),
    ('019a0000-0000-7000-8000-000000000001', 'xl',      450, 280, 60, 1500, 150)
ON CONFLICT (service_area_id, product_id) DO NOTHING;
