-- Step 6 UBO duplicate protection.
-- Additive only: V1-V21 are applied migrations and are not modified.
-- The fingerprint is a keyed HMAC-SHA-256 of the normalized PAN, not the
-- randomized AES-GCM ciphertext (identical PANs must compare equal). Existing
-- rows keep NULL until they are touched/backfilled by the service; MySQL unique
-- indexes allow multiple NULL values, so historical rows remain valid.
ALTER TABLE merchant_onboarding_ubo
    ADD COLUMN pan_fingerprint VARCHAR(64) NULL AFTER pan_number_encrypted;

CREATE UNIQUE INDEX uk_ubo_onboarding_pan_fingerprint
    ON merchant_onboarding_ubo (onboarding_id, pan_fingerprint);
