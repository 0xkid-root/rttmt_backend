-- Additive short-lived encrypted DigiLocker authorization-URL recovery for response loss.
-- V1-V19 unchanged. No plaintext URL; no permanent/reusable URL; no result_id or credentials exposed in this migration.
-- Local recovery expiry does not establish provider token expiry; provider token expiry may be shorter.
ALTER TABLE merchant_onboarding_signatories
    ADD COLUMN aadhaar_digilocker_url_encrypted VARBINARY(2048) NULL,
    ADD COLUMN aadhaar_digilocker_url_expires_at DATETIME(6) NULL;
