-- Account deletion keeps the money, drops the person.
--
-- A completed trip owns payment and transfer rows with ON DELETE RESTRICT, and safety reports are
-- kept after the account closes, so deleting the `users` row either fails or destroys the financial
-- records the Tax Administration Act requires. Deletion therefore anonymises the account in place:
-- personal data goes, the user id stays so rides, payments and payouts keep their referential
-- integrity, and the account can never sign in again. Additive only.

ALTER TABLE users ADD COLUMN purged_at TIMESTAMPTZ;
CREATE INDEX users_purged ON users (purged_at) WHERE purged_at IS NOT NULL;

-- A safety report outlives the account that raised it, without naming them.
ALTER TABLE safety_incidents ALTER COLUMN user_id DROP NOT NULL;
ALTER TABLE safety_incidents DROP CONSTRAINT safety_incidents_user_id_fkey;
ALTER TABLE safety_incidents
    ADD CONSTRAINT safety_incidents_user_id_fkey
    FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE SET NULL;
