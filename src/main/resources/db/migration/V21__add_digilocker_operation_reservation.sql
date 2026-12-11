-- Additive atomic DigiLocker operation reservation for duplicate-click/concurrent request + crash recovery.
-- V1-V20 unchanged. No provider result renaming + no secret/raw provider data + no verification status change.
ALTER TABLE merchant_onboarding_signatories
    ADD COLUMN aadhaar_operation_state VARCHAR(30) NOT NULL DEFAULT 'IDLE',
    ADD COLUMN aadhaar_operation_id VARCHAR(64) NULL,
    ADD COLUMN aadhaar_operation_started_at DATETIME(6) NULL;
