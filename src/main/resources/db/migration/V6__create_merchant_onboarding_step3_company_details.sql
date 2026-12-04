-- Step 3 Company Details + MCA directors. No change to applied V1-V5.
-- merchant_onboarding_directors per architecture; UNIQUE(onboarding_id,din_number). No duplicate columns. MySQL8/InnoDB utf8mb4.

-- Step 3 fields on existing 1:1 details table.
ALTER TABLE merchant_onboarding_details
    ADD COLUMN entity_type                 VARCHAR(50)   NULL,
    ADD COLUMN cin_number                  VARCHAR(21)   NULL,
    ADD COLUMN legal_entity_name           VARCHAR(255)  NULL,
    ADD COLUMN incorporation_date          DATE          NULL,
    ADD COLUMN company_pan_encrypted       VARBINARY(512) NULL,   -- AES-256-GCM; no plaintext PAN
    ADD COLUMN gstin                       VARCHAR(15)   NULL,
    ADD COLUMN registry_verification_status VARCHAR(30)  NULL,    -- NOT_STARTED/PENDING/VERIFIED/FAILED/SIMULATED/UNAVAILABLE
    ADD COLUMN company_status              VARCHAR(50)   NULL,    -- provider-returned e.g. ACTIVE
    ADD COLUMN registry_provider           VARCHAR(100)  NULL,    -- source/provider
    ADD COLUMN registry_verified_at        DATETIME(6)   NULL;

-- Multiple directors per application (1:N).
CREATE TABLE merchant_onboarding_directors (
    id              BIGINT      NOT NULL AUTO_INCREMENT,

    onboarding_id   BIGINT      NOT NULL,   -- FK merchant_onboarding.id

    din_number      VARCHAR(8)  NULL,       -- nullable; some providers omit
    full_name       VARCHAR(255) NOT NULL,
    designation     VARCHAR(150) NULL,
    appointment_date DATE       NULL,
    director_status VARCHAR(50) NULL,       -- retrieved status
    source          VARCHAR(50) NULL,       -- provider/source
    retrieved_at    DATETIME(6) NULL,

    created_at      DATETIME(6) NOT NULL,
    updated_at      DATETIME(6) NOT NULL,
    created_by      VARCHAR(100) NOT NULL,
    updated_by      VARCHAR(100) NOT NULL,
    version         BIGINT      NOT NULL DEFAULT 0,

    PRIMARY KEY (id),

    CONSTRAINT uk_onboarding_director_din UNIQUE (onboarding_id, din_number),
    CONSTRAINT fk_onboarding_director_onboarding
        FOREIGN KEY (onboarding_id) REFERENCES merchant_onboarding (id) ON DELETE CASCADE,

    KEY idx_onboarding_director_onboarding (onboarding_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
