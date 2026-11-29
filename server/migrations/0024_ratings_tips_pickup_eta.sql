-- Ratings both ways (rider rates driver, driver rates rider), tips, and the driver's road ETA to
-- the pickup on each offer. Additive only.

-- One rating per side per trip, like Uber: 1-5 stars, optional comment.
CREATE TABLE ride_ratings (
    ride_id     UUID NOT NULL REFERENCES rides (id) ON DELETE CASCADE,
    rater_role  TEXT NOT NULL CHECK (rater_role IN ('rider', 'driver')),
    rater_id    UUID NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    -- Who was rated: the driver when the rider rates, the rider when the driver rates.
    ratee_id    UUID NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    stars       SMALLINT NOT NULL CHECK (stars BETWEEN 1 AND 5),
    comment     TEXT CHECK (char_length(comment) <= 500),
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (ride_id, rater_role)
);
-- A user's rating is the average of the last 500 ratings they received.
CREATE INDEX ride_ratings_ratee ON ride_ratings (ratee_id, created_at DESC);

-- Compliments or problems picked from a list ("Great conversation", "Clean car", "Late").
CREATE TABLE ride_rating_tags (
    ride_id    UUID NOT NULL,
    rater_role TEXT NOT NULL,
    tag        TEXT NOT NULL CHECK (char_length(tag) BETWEEN 1 AND 40),
    PRIMARY KEY (ride_id, rater_role, tag),
    FOREIGN KEY (ride_id, rater_role) REFERENCES ride_ratings (ride_id, rater_role) ON DELETE CASCADE
);

-- Tips go to the driver in full; no service fee is taken from them.
ALTER TABLE rides
    ADD COLUMN tip_cents INT NOT NULL DEFAULT 0 CHECK (tip_cents >= 0),
    ADD COLUMN tipped_at TIMESTAMPTZ;

-- Road time from the driver to the pickup when the offer was made (Google Routes), shown on
-- the request card. NULL when the route lookup failed; the card then shows the distance.
ALTER TABLE ride_offers ADD COLUMN pickup_eta_seconds INT CHECK (pickup_eta_seconds >= 0);
