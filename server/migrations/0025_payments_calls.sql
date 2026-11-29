-- Real money (Stripe) and in-app calls. Additive only.
--
-- Card rides: at booking the upfront fare is held on the rider's saved card (manual capture);
-- when the trip ends the final fare is captured (less releases the rest, more is charged as an
-- extra payment), a free cancellation releases the hold, a fee captures just the fee. Tips are
-- their own payment. The driver's share goes to their Stripe Connect account as a transfer.

ALTER TABLE users ADD COLUMN stripe_customer_id TEXT UNIQUE;

ALTER TABLE drivers
    ADD COLUMN stripe_account_id TEXT UNIQUE,
    ADD COLUMN payouts_enabled   BOOLEAN NOT NULL DEFAULT false;

CREATE TABLE ride_payments (
    id              UUID PRIMARY KEY,
    ride_id         UUID NOT NULL REFERENCES rides (id) ON DELETE RESTRICT,
    -- fare: the hold placed at booking, captured at the end. extra: fare above the hold.
    -- tip: added after the trip.
    kind            TEXT NOT NULL CHECK (kind IN ('fare', 'extra', 'tip')),
    provider        TEXT NOT NULL DEFAULT 'stripe',
    intent_id       TEXT UNIQUE,
    currency        TEXT NOT NULL,
    -- Held (fare) or charged (extra, tip).
    amount_cents    BIGINT NOT NULL CHECK (amount_cents >= 0),
    captured_cents  BIGINT NOT NULL DEFAULT 0 CHECK (captured_cents >= 0),
    status          TEXT NOT NULL CHECK (status IN ('pending', 'held', 'succeeded', 'released', 'failed')),
    failure_code    TEXT,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX ride_payments_ride ON ride_payments (ride_id);
CREATE UNIQUE INDEX ride_payments_one_fare ON ride_payments (ride_id) WHERE kind = 'fare';

-- What the driver has been sent for a ride (fare share, then each tip).
CREATE TABLE driver_transfers (
    id           UUID PRIMARY KEY,
    ride_id      UUID NOT NULL REFERENCES rides (id) ON DELETE RESTRICT,
    driver_id    UUID NOT NULL REFERENCES drivers (user_id) ON DELETE RESTRICT,
    kind         TEXT NOT NULL CHECK (kind IN ('earnings', 'tip')),
    transfer_id  TEXT UNIQUE,
    currency     TEXT NOT NULL,
    amount_cents BIGINT NOT NULL CHECK (amount_cents >= 0),
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (ride_id, kind)
);

-- Stripe webhook events already handled (Stripe retries; handle each once).
CREATE TABLE stripe_events (
    id          TEXT PRIMARY KEY,
    type        TEXT NOT NULL,
    received_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- In-app voice calls between a ride's rider and driver (WebRTC, signalled over the live socket).
CREATE TABLE ride_calls (
    id           UUID PRIMARY KEY,
    ride_id      UUID NOT NULL REFERENCES rides (id) ON DELETE CASCADE,
    caller_role  TEXT NOT NULL CHECK (caller_role IN ('rider', 'driver')),
    started_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    answered_at  TIMESTAMPTZ,
    ended_at     TIMESTAMPTZ,
    end_reason   TEXT CHECK (end_reason IN ('hangup', 'declined', 'missed', 'failed', 'busy'))
);
CREATE INDEX ride_calls_ride ON ride_calls (ride_id, started_at);

-- Cash is a real payment method (paid to the driver at drop-off). gpay/credit stay allowed for
-- rides already booked with them; new bookings only take cash or card.
ALTER TABLE rides DROP CONSTRAINT IF EXISTS rides_payment_method_check;
ALTER TABLE rides ADD CONSTRAINT rides_payment_method_check
    CHECK (payment_method IN ('gpay', 'card', 'credit', 'cash'));
