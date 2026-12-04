-- Step 9 Review & Submit. Additive; no change to applied V1-V11. No submission snapshot table; reuse merchant_onboarding + step progress.
-- `submitted_at` already exists on merchant_onboarding (reuse); `@Version` + audit retained.
-- Final declarations affirmative DEFAULT FALSE (not preselected/auto-accepted; missing != true). Server timestamps. NOT frontend-supplied.
-- `submitted_at` NOT set from client; `status` -> SUBMITTED only by backend after full validation. No Step1-8 logic change.

ALTER TABLE merchant_onboarding
    ADD COLUMN declaration_accepted BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN authorized_signatory_confirmation BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN declaration_accepted_at DATETIME(6) NULL,
    ADD COLUMN authorized_signatory_confirmed_at DATETIME(6) NULL,
    ADD COLUMN declaration_policy_version VARCHAR(50) NULL;

-- existing submitted_at reused; index for lifecycle queries
CREATE INDEX idx_onboarding_status ON merchant_onboarding (status);
CREATE INDEX idx_onboarding_submitted_at ON merchant_onboarding (submitted_at);
