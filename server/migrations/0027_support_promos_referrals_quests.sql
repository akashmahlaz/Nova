-- Support tickets/messages, lost item reports, promo codes, referrals, and driver quests.

CREATE TABLE IF NOT EXISTS referrals (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    referrer_id UUID REFERENCES users(id) ON DELETE SET NULL,
    referred_id UUID NOT NULL UNIQUE REFERENCES users(id) ON DELETE CASCADE,
    code        TEXT NOT NULL,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS promo_codes (
    id             UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    code           TEXT NOT NULL UNIQUE,
    title          TEXT NOT NULL,
    description    TEXT NOT NULL DEFAULT '',
    discount_cents INT  NOT NULL DEFAULT 0 CHECK (discount_cents >= 0),
    currency       TEXT NOT NULL CHECK (currency ~ '^[A-Z]{3}$'),
    max_uses       INT,
    uses_count     INT  NOT NULL DEFAULT 0 CHECK (uses_count >= 0),
    active         BOOLEAN NOT NULL DEFAULT true,
    expires_at     TIMESTAMPTZ,
    created_at     TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS promo_redemptions (
    promo_id    UUID NOT NULL REFERENCES promo_codes(id) ON DELETE CASCADE,
    user_id     UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    redeemed_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (promo_id, user_id)
);

CREATE TABLE IF NOT EXISTS support_tickets (
    id         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id    UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    ride_id    UUID REFERENCES rides(id) ON DELETE SET NULL,
    category   TEXT NOT NULL DEFAULT 'general',
    subject    TEXT NOT NULL DEFAULT '',
    status     TEXT NOT NULL DEFAULT 'open' CHECK (status IN ('open', 'resolved', 'closed')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS support_tickets_user_idx ON support_tickets (user_id, updated_at DESC);

CREATE TABLE IF NOT EXISTS support_messages (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    ticket_id   UUID NOT NULL REFERENCES support_tickets(id) ON DELETE CASCADE,
    sender_role TEXT NOT NULL CHECK (sender_role IN ('user', 'support')),
    body        TEXT NOT NULL DEFAULT '',
    media_id    UUID REFERENCES media_objects(id) ON DELETE SET NULL,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS support_messages_ticket_idx ON support_messages (ticket_id, created_at ASC);

CREATE TABLE IF NOT EXISTS lost_item_reports (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    ride_id     UUID NOT NULL REFERENCES rides(id) ON DELETE CASCADE,
    reporter_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    driver_id   UUID REFERENCES users(id) ON DELETE SET NULL,
    item_kind   TEXT NOT NULL DEFAULT '',
    description TEXT NOT NULL,
    status      TEXT NOT NULL DEFAULT 'reported' CHECK (status IN ('reported', 'contacted', 'returned', 'closed')),
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS quests (
    id           UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    title        TEXT NOT NULL,
    description  TEXT NOT NULL DEFAULT '',
    target_trips INT  NOT NULL CHECK (target_trips > 0),
    bonus_cents  INT  NOT NULL CHECK (bonus_cents > 0),
    currency     TEXT NOT NULL CHECK (currency ~ '^[A-Z]{3}$'),
    starts_at    TIMESTAMPTZ NOT NULL,
    ends_at      TIMESTAMPTZ NOT NULL,
    active       BOOLEAN NOT NULL DEFAULT true
);
