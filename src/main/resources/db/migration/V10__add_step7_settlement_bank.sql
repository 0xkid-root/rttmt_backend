-- Step 7 Settlement Bank Account. No change to applied V1-V9. No separate table; reuse merchant_onboarding_details.
-- TEMPORARY development-only exception: bank_account_number stored PLAINTEXT; ONLY in local dev/testing profile;
-- production must not use plaintext (enforced by BankAccountStorageGuard); NOT encrypted in this task; never logged; masked in API.
-- confirmation account number is NOT stored. No PAN/Aadhaar here.

ALTER TABLE merchant_onboarding_details
    ADD COLUMN bank_account_holder_legal_name VARCHAR(255) NULL,
    ADD COLUMN bank_account_number            VARCHAR(32)  NULL,   -- TEMPORARY dev-only plaintext; production forbidden; never logged; masked
    ADD COLUMN bank_ifsc                      VARCHAR(11)  NULL,
    ADD COLUMN bank_name                      VARCHAR(255) NULL,
    ADD COLUMN bank_branch_name               VARCHAR(255) NULL,
    ADD COLUMN bank_account_type              VARCHAR(20)  NULL,   -- CURRENT | SAVINGS
    ADD COLUMN bank_verification_status       VARCHAR(30)  NULL,   -- SIMULATED / UNAVAILABLE / FAILED / VERIFIED; not genuine
    ADD COLUMN bank_verification_provider     VARCHAR(50)  NULL,   -- SIMULATED
    ADD COLUMN bank_verification_reference    VARCHAR(255) NULL,   -- unique reference
    ADD COLUMN bank_verified_at               DATETIME(6)  NULL;
