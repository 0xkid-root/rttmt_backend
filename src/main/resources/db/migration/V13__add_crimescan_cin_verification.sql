-- CrimeScan CIN Verification integration. ADDITIVE ONLY. No change to applied V1-V12.
-- No new tables; no duplicate columns; no NOT NULL; no defaults; backward-compatible.
-- Map provider-returned data where existing schema lacked a home; merchant-submitted data untouched.
-- (Existing already stores: cin_number, legal_entity_name, incorporation_date, company_status,
--  registry_verification_status, registry_provider, registry_verified_at, reg_* registered address,
--  merchant entity_type; director din_number/full_name/designation/appointment_date/director_status/source.)

ALTER TABLE merchant_onboarding_details
    -- CrimeScan verify_id: provider verification reference (not provider name; not timestamp)
    ADD COLUMN registry_verification_reference VARCHAR(100) NULL,
    -- provider registration_number; distinct from CIN
    ADD COLUMN company_registration_number    VARCHAR(50)  NULL,
    -- provider company_category
    ADD COLUMN company_category               VARCHAR(100) NULL,
    -- provider class_of_company
    ADD COLUMN class_of_company               VARCHAR(50)  NULL,
    -- provider company_sub_category
    ADD COLUMN company_sub_category           VARCHAR(100) NULL,
    -- provider email_id; NOT merchant grievance_email; NOT contact-verified
    ADD COLUMN company_email                  VARCHAR(254) NULL,
    -- provider last_bs_date (dd-MM-yyyy parsed; null if missing/invalid)
    ADD COLUMN last_balance_sheet_date        DATE         NULL,
    -- provider last_agm_date (dd-MM-yyyy parsed; null if missing/invalid)
    ADD COLUMN last_agm_date                  DATE         NULL,
    -- provider authorised_capital raw string (may include symbol/commas; no numeric conversion)
    ADD COLUMN authorised_capital             VARCHAR(50)  NULL,
    -- provider paid_up_capital raw string
    ADD COLUMN paid_up_capital                VARCHAR(50)  NULL,
    -- provider industry
    ADD COLUMN industry                       VARCHAR(255) NULL,
    -- provider entity_type (e.g. COMPANY); distinct from merchant-submitted entity_type
    ADD COLUMN provider_entity_type           VARCHAR(50)  NULL;

ALTER TABLE merchant_onboarding_directors
    -- provider disqualified_164_2 raw; null if missing; NOT converted to false/"No"
    ADD COLUMN disqualified_164_2 VARCHAR(50) NULL,
    -- provider din_deactivated raw; null if missing; NOT converted to false/"No"
    ADD COLUMN din_deactivated    VARCHAR(50) NULL;
