-- Cash settling: on a cash trip the driver keeps the whole fare, so Nova's part of it (booking
-- and service fees) is owed back. What a driver owes is worked out from their cash trips; this
-- table holds what settled it.
--
-- * payout:   taken off the driver's card earnings when they were sent (one per card trip)
-- * paid:     the driver paid Nova directly (recorded by an admin)
-- * waived:   an admin let it go
-- * clawback: a card trip that settled cash was refunded, so that part is owed again

-- Cash trips that ended before this feature were settled by hand; count from now on.
ALTER TABLE drivers ADD COLUMN cash_owed_from TIMESTAMPTZ NOT NULL DEFAULT now();

CREATE TABLE driver_cash_settlements (
    id           UUID PRIMARY KEY,
    driver_id    UUID NOT NULL REFERENCES drivers (user_id) ON DELETE RESTRICT,
    kind         TEXT NOT NULL CHECK (kind IN ('payout', 'paid', 'waived', 'clawback')),
    currency     TEXT NOT NULL,
    amount_cents BIGINT NOT NULL CHECK (amount_cents > 0),
    ride_id      UUID REFERENCES rides (id) ON DELETE RESTRICT,
    note         TEXT,
    admin_id     UUID REFERENCES users (id) ON DELETE SET NULL,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX driver_cash_settlements_driver_idx ON driver_cash_settlements (driver_id, created_at DESC);
-- One payout deduction per card trip, so a retried transfer reuses the same amount.
CREATE UNIQUE INDEX driver_cash_settlements_payout_ride_idx ON driver_cash_settlements (ride_id) WHERE kind = 'payout';
