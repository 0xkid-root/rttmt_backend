-- CIN verification attempt tracking (additive). Used to make latest attempt authoritative
-- and prevent stale provider responses from overwriting newer verification state.
ALTER TABLE merchant_onboarding_details
    ADD COLUMN cin_verification_attempt_id VARCHAR(36) NULL;
