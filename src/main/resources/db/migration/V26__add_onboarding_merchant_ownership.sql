-- Phase 2: explicit merchant ownership for onboarding applications.
--
-- Additive only. Existing rows (legacy) remain NULL until ownership can be
-- proven unambiguously; NULL-owner applications are treated as inaccessible
-- by the merchant APIs (the application layer returns 404).
--
-- Reliable backfill criterion:
--   the onboarding record's verified email AND verified mobile exactly match
--   one merchant_account row. merchant_account.email and .mobile are each
--   UNIQUE and an account is only created after both contacts were verified,
--   so an exact (email, mobile) pair identifies at most one trusted owner.
--   No email-only, mobile-only, or heuristic matching is performed.
ALTER TABLE merchant_onboarding
    ADD COLUMN merchant_id BIGINT NULL AFTER id,
    ADD CONSTRAINT fk_merchant_onboarding_merchant_account
        FOREIGN KEY (merchant_id) REFERENCES merchant_account (id),
    ADD INDEX idx_merchant_onboarding_merchant_id (merchant_id);

UPDATE merchant_onboarding mo
JOIN merchant_account ma
    ON ma.email = mo.email
   AND ma.mobile = mo.mobile
SET mo.merchant_id = ma.id
WHERE mo.merchant_id IS NULL;
