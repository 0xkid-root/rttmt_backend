-- Step 8 Compliance & Policies. Additive; no change to applied V1-V10. Reuse merchant_onboarding_details; no separate table; no duplicate UBO.
-- Affirmative declarations DEFAULT FALSE (not auto-accepted; missing != true). Not preselect. No fake verification.
-- Sensitive tax identifiers ENCRYPTED (AES-256-GCM, PanEncryptionService); never plaintext; not returned; not logged.
-- Existing records remain compatible (nullable + safe defaults).

ALTER TABLE merchant_onboarding_details
    -- A. Customer-Facing Policy URLs (merchant-specific; HTTPS; not platform-wide duplicated)
    ADD COLUMN refund_policy_url VARCHAR(500) NULL,
    ADD COLUMN terms_of_service_url VARCHAR(500) NULL,
    ADD COLUMN privacy_policy_url VARCHAR(500) NULL,
    -- B. Customer Support & Grievance Contact
    ADD COLUMN grievance_email VARCHAR(254) NULL,
    ADD COLUMN grievance_phone VARCHAR(20) NULL,
    -- C. Prohibited & Restricted Merchant Activity Declaration
    ADD COLUMN restricted_business_declaration BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN restricted_business_declaration_at DATETIME(6) NULL,
    ADD COLUMN restricted_business_policy_version VARCHAR(50) NULL,
    -- D. PEP applicant declaration (not screening; not duplicate UBO; not preselected): NO / YES / UNKNOWN
    ADD COLUMN pep_status VARCHAR(30) NULL,
    ADD COLUMN pep_details TEXT NULL,
    ADD COLUMN pep_declaration_at DATETIME(6) NULL,
    -- E. Entity Tax Residency (INDIA_ONLY / OTHER; not preselected; not externally verified)
    ADD COLUMN tax_residency VARCHAR(30) NULL,
    ADD COLUMN tax_residency_country VARCHAR(100) NULL,
    ADD COLUMN foreign_tax_id_number_encrypted VARBINARY(512) NULL,
    -- F. FATCA / CRS (NON_REPORTABLE / REPORTABLE_US / REPORTABLE_OTHER / EXEMPT; not preselected; self-cert; not externally verified)
    ADD COLUMN fatca_crs_classification VARCHAR(30) NULL,
    ADD COLUMN fatca_crs_giin_or_tin_encrypted VARBINARY(512) NULL,
    ADD COLUMN fatca_self_certification_confirmed BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN fatca_certification_at DATETIME(6) NULL,
    ADD COLUMN fatca_policy_version VARCHAR(50) NULL,
    -- G. RTTMT Monitoring Consent (explicit; not auto; not external credit check)
    ADD COLUMN transaction_monitoring_consent BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN transaction_monitoring_consent_at DATETIME(6) NULL,
    ADD COLUMN transaction_monitoring_policy_version VARCHAR(50) NULL,
    -- declaration/policy version + timestamp (auditable; server Clock)
    ADD COLUMN compliance_version VARCHAR(50) NULL,
    ADD COLUMN consent_timestamp DATETIME(6) NULL;

-- compliance queries on editable/completeness; @Version + AuditableEntity already on details
CREATE INDEX idx_onboarding_details_pep_status ON merchant_onboarding_details (pep_status);
