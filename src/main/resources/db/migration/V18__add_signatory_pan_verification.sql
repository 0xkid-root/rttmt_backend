-- Step 5 authorized-signatory personal PAN verification (Bharat Information PAN Details v1).
-- ADDITIVE ONLY; historical V1-V17 unchanged. No raw PAN, OTP, secret, raw provider response,
-- DOB, Aadhaar, address, mobile/email-from-provider, or extra personal data added.
ALTER TABLE merchant_onboarding_signatories
    ADD COLUMN pan_provider_request_id VARCHAR(64) NULL,
    ADD COLUMN pan_provider_response_id VARCHAR(64) NULL,
    ADD COLUMN pan_verified_at DATETIME(6) NULL,
    ADD COLUMN pan_provider_type VARCHAR(50) NULL;
