-- Step 5 authorized-signatory Aadhaar verification via Bharat Information DigiLocker v1.
-- ADDITIVE ONLY; V1-V18 unchanged. Existing encrypted personal PAN + company PAN + aadhaar_masked + verification status retained.
-- No full Aadhaar, DOB, address, photograph, XML, X509, digital-signature content, raw provider response,
-- temporary DigiLocker authorization URL, credentials, uniqueId, or unnecessary identity data added.
ALTER TABLE merchant_onboarding_signatories
    ADD COLUMN aadhaar_result_id VARCHAR(255) NULL,             -- provider result_id; NOT uniqueId / meta.response_id
    ADD COLUMN aadhaar_provider_request_id VARCHAR(64) NULL,   -- meta.request_id
    ADD COLUMN aadhaar_provider_response_id VARCHAR(64) NULL,  -- meta.response_id; NOT result_id / uniqueId
    ADD COLUMN aadhaar_verified_at DATETIME(6) NULL;           -- verification check timestamp
