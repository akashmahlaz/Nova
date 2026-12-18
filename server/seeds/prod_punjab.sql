-- Production: Punjab (India) service area with starter INR price cards.
-- NOT a migration — prices are business data. deploy.sh applies prod_*.sql automatically only
-- when service_areas is empty (first deploy), so admin edits are never overwritten. Run by hand:
--   psql "$DATABASE_URL" -f server/seeds/prod_punjab.sql
--
-- Covers Punjab and Chandigarh (pickup must be inside; drop-offs may leave the area). The box is
-- a starter boundary: replace it with a real state/city polygon (GeoJSON -> ST_GeomFromGeoJSON)
-- and tune prices in Admin -> Pricing.
--
-- Prices are INR paise: base + per_km * km + per_min * min, floored at minimum, plus booking fee.

INSERT INTO service_areas (id, name, region_code, currency, timezone, boundary)
VALUES (
    '01937a00-0000-7000-8000-000000000002',
    'Punjab',
    'IN',
    'INR',
    'Asia/Kolkata',
    ST_Multi(ST_MakeEnvelope(73.85, 29.50, 76.95, 32.55, 4326))::geography
)
ON CONFLICT (id) DO NOTHING;

INSERT INTO fare_rates (service_area_id, product_id, base_cents, per_km_cents, per_min_cents, minimum_cents, booking_fee_cents)
VALUES
    ('01937a00-0000-7000-8000-000000000002', 'ev',      3000, 1100, 150, 6000, 1000),
    ('01937a00-0000-7000-8000-000000000002', 'go',      3000, 1200, 150, 6000, 1000),
    ('01937a00-0000-7000-8000-000000000002', 'comfort', 4000, 1600, 200, 8000, 1000),
    ('01937a00-0000-7000-8000-000000000002', 'xl',      5000, 2000, 250, 10000, 1000)
ON CONFLICT (service_area_id, product_id) DO NOTHING;

-- Rounding per market (migration 0011): whole rupees.
UPDATE service_areas SET fare_rounding_minor = 100 WHERE id = '01937a00-0000-7000-8000-000000000002';
