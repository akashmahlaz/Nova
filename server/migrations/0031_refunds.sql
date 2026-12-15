-- Refunds an admin gives on a card trip (whole or part), and fare corrections after a trip.
CREATE TABLE ride_refunds (
    id                    UUID PRIMARY KEY,
    ride_id               UUID NOT NULL REFERENCES rides (id) ON DELETE RESTRICT,
    payment_id            UUID NOT NULL REFERENCES ride_payments (id) ON DELETE RESTRICT,
    refund_id             TEXT UNIQUE,
    currency              TEXT NOT NULL,
    amount_cents          BIGINT NOT NULL CHECK (amount_cents > 0),
    -- Stripe's refund status; 'pending' until Stripe answers.
    status                TEXT NOT NULL CHECK (status IN ('pending', 'succeeded', 'failed', 'requires_action', 'canceled')),
    note                  TEXT NOT NULL,
    -- Taken back from the driver: reversed from a transfer already sent, or cut from earnings not sent yet.
    driver_reversed_cents BIGINT NOT NULL DEFAULT 0 CHECK (driver_reversed_cents >= 0),
    admin_id              UUID REFERENCES users (id) ON DELETE SET NULL,
    created_at            TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at            TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX ride_refunds_ride ON ride_refunds (ride_id);

-- Fare corrections by an admin after a trip (fare only goes down; the difference is refunded).
ALTER TABLE rides DROP CONSTRAINT IF EXISTS rides_fare_change_reason_check;
ALTER TABLE rides ADD CONSTRAINT rides_fare_change_reason_check
    CHECK (fare_change_reason IN ('longer_trip', 'ended_away', 'admin_correction'));
ALTER TABLE rides
    ADD COLUMN fare_before_correction_cents BIGINT,
    ADD COLUMN fare_correction_note         TEXT;
