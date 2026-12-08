-- CrimeScan GSTIN Verification (Step 3). ADDITIVE ONLY. No change to applied V1-V13. No V1-V12 modification.
-- No new tables; no duplicate columns; no NOT NULL; no defaults; backward-compatible.
-- GST verification stored SEPARATELY from CIN verification; NOT overwriting `gstin`, `cin_number`,
-- CIN-verified `legal_entity_name`, `company_pan_encrypted`, `entity_type`, Step-4 address (`reg_*`,`opr_*`),
-- CIN `registry_*`. Reuse `gstin` (merchant-submitted) + `gstin_verification_status` uses existing RegistryVerificationStatus.
-- No separate table for HSN/SAC; no invented fields.

ALTER TABLE merchant_onboarding_details
    -- verification outcome (existing RegistryVerificationStatus); SEPARATE from GST status; NOT gst_status
    ADD COLUMN gstin_verification_status VARCHAR(30) NULL,
    -- provider-returned verified GSTIN; NOT overwriting merchant `gstin`
    ADD COLUMN gstin_verified_gstin VARCHAR(15) NULL,
    -- CrimeScan verify_id; not a credential; not provider name
    ADD COLUMN gstin_verification_reference VARCHAR(100) NULL,
    -- timestamp of last SUCCESSFUL verification; not advanced on failure
    ADD COLUMN gstin_verified_at DATETIME(6) NULL,
    -- provider GST status raw (Active/Cancelled/...); NOT converted; SEPARATE from verification outcome
    ADD COLUMN gstin_status VARCHAR(50) NULL,
    -- provider legal_name; NOT overwriting CIN-verified `legal_entity_name`
    ADD COLUMN gstin_legal_name VARCHAR(255) NULL,
    -- provider trade_name; NOT overwriting `legal_entity_name`
    ADD COLUMN gstin_trade_name VARCHAR(255) NULL,
    -- provider registration_date dd/MM/yyyy -> DATE; null if missing/invalid
    ADD COLUMN gstin_registration_date DATE NULL,
    -- provider constitution_of_business
    ADD COLUMN gstin_constitution_of_business VARCHAR(150) NULL,
    -- provider nature_of_business_constitution
    ADD COLUMN gstin_nature_of_business_constitution VARCHAR(50) NULL,
    -- provider taxpayer_type
    ADD COLUMN gstin_taxpayer_type VARCHAR(50) NULL,
    -- provider cancellation_date dd/MM/yyyy -> DATE; null if missing/blank/invalid
    ADD COLUMN gstin_cancellation_date DATE NULL,
    -- provider nature_of_business_activities comma-joined; empty -> null; NOT invented
    ADD COLUMN gstin_business_activities TEXT NULL,
    -- provider state_jurisdiction
    ADD COLUMN gstin_state_jurisdiction VARCHAR(255) NULL,
    -- provider central_jurisdiction
    ADD COLUMN gstin_central_jurisdiction VARCHAR(255) NULL,
    -- provider aadhaar_verification_flag raw; null if missing
    ADD COLUMN gstin_aadhaar_verification_flag VARCHAR(50) NULL,
    -- provider aadhaar_verification_date dd/MM/yyyy -> DATE; null
    ADD COLUMN gstin_aadhaar_verification_date DATE NULL,
    -- provider ekyc_verification_flag raw; null if missing
    ADD COLUMN gstin_ekyc_verification_flag VARCHAR(50) NULL,
    -- provider field_visit_conducted raw; null if missing
    ADD COLUMN gstin_field_visit_conducted VARCHAR(50) NULL,
    -- provider e_invoice_status raw; null if missing
    ADD COLUMN gstin_e_invoice_status VARCHAR(50) NULL,
    -- provider composition_registration raw; null if missing
    ADD COLUMN gstin_composition_registration VARCHAR(50) NULL,
    -- hsn_details.goods_details + service_details as JSON {goods_details:[],service_details:[]}; one column; no new table; empty arrays; NOT invented
    ADD COLUMN gstin_hsn_sac_details TEXT NULL;
