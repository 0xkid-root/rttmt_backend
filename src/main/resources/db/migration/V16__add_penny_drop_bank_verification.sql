-- CrimeScan Penny Drop bank verification. ADDITIVE ONLY. No change to applied V1-V15. No new table; no rename/drop.
-- Step-7 `bank_*` retained. Original verification fields reused (`bank_verification_status`,`bank_verification_provider`,
-- `bank_verification_reference`,`bank_verified_at`, `bank_branch_name`, `bank_name`...). Failed re-verification clears stale
-- reference; `bank_verified_at` not advanced on failure. `bank_account_number` NOT encrypted (pre-existing documented
-- dev-only restriction; production `BankAccountStorageGuard` blocks plaintext; this migration does not claim encryption).
ALTER TABLE merchant_onboarding_details
    -- provider data.full_name; NOT overwriting `bank_account_holder_legal_name`
    ADD COLUMN bank_provider_beneficiary_name VARCHAR(255) NULL,
    -- strict normalized merchant vs provider name match; null if cannot compare; NOT converted to false
    ADD COLUMN bank_name_match BOOLEAN NULL,
    -- provider data.account_exists; null if missing; NOT converted to false
    ADD COLUMN bank_account_exists BOOLEAN NULL,
    -- provider transaction_id
    ADD COLUMN bank_transaction_id VARCHAR(100) NULL,
    -- provider response timestamp; null if missing/invalid
    ADD COLUMN bank_provider_timestamp DATETIME(6) NULL,
    -- safe provider failure reason; no secrets; no raw provider body
    ADD COLUMN bank_verification_failure_reason VARCHAR(500) NULL,
    -- provider _response_data.status raw safe; separate from verification outcome
    ADD COLUMN bank_provider_status VARCHAR(50) NULL,
    -- RTTMT last attempt timestamp (success + failure); not conflated with bank_verified_at
    ADD COLUMN bank_verification_attempted_at DATETIME(6) NULL;
