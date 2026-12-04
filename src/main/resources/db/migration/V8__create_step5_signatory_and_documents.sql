-- Step 5 KYC/Authorized Signatory + reusable documents. No change to applied V1-V7.
-- No plaintext PAN; no full Aadhaar; no file bytes in MySQL; no duplicate tables; honest verification status.

CREATE TABLE merchant_onboarding_signatories (
    id                          BIGINT       NOT NULL AUTO_INCREMENT,
    onboarding_id               BIGINT       NOT NULL,          -- FK; one signatory per app
    director_id                 BIGINT       NULL,              -- optional FK merchant_onboarding_directors.id (same app; validated)

    full_name                   VARCHAR(255) NOT NULL,
    designation                 VARCHAR(150) NOT NULL,
    email                       VARCHAR(254) NOT NULL,
    mobile_number               VARCHAR(15)  NOT NULL,          -- normalized 91XXXXXXXXXX

    pan_number_encrypted        VARBINARY(512) NULL,            -- AES-256-GCM; no plaintext PAN
    pan_verification_status     VARCHAR(30)  NOT NULL,           -- NOT_STARTED/PENDING/VERIFIED/FAILED/SIMULATED/UNAVAILABLE
    pan_verified_name           VARCHAR(255) NULL,
    name_discrepancy            BOOLEAN      NOT NULL DEFAULT FALSE,

    aadhaar_reference           VARCHAR(255) NULL,              -- provider reference/masked; NOT full Aadhaar
    aadhaar_masked              VARCHAR(20)  NULL,              -- XXXX-XXXX-1234; NOT full Aadhaar
    aadhaar_verification_status VARCHAR(30)  NOT NULL,          -- honest; NOT fabricated UIDAI
    kyc_status                  VARCHAR(30)  NOT NULL,
    verified_at                 DATETIME(6)  NULL,

    created_at                  DATETIME(6)  NOT NULL,
    updated_at                  DATETIME(6)  NOT NULL,
    created_by                  VARCHAR(100) NOT NULL,
    updated_by                  VARCHAR(100) NOT NULL,
    version                     BIGINT       NOT NULL DEFAULT 0,

    PRIMARY KEY (id),
    CONSTRAINT uk_signatory_onboarding UNIQUE (onboarding_id),
    CONSTRAINT fk_signatory_onboarding FOREIGN KEY (onboarding_id) REFERENCES merchant_onboarding (id) ON DELETE CASCADE,
    CONSTRAINT fk_signatory_director FOREIGN KEY (director_id) REFERENCES merchant_onboarding_directors (id) ON DELETE SET NULL,
    KEY idx_signatory_director (director_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE merchant_onboarding_documents (
    id                  BIGINT       NOT NULL AUTO_INCREMENT,
    onboarding_id       BIGINT       NOT NULL,   -- FK; association validated
    signatory_id        BIGINT       NULL,       -- optional FK

    document_type       VARCHAR(100) NOT NULL,   -- SIGNATORY_AADHAAR_FRONT/BACK/PAN/ADDRESS_PROOF; reusable
    document_category   VARCHAR(50)  NULL,       -- KYC/KYB/ownership
    original_filename   VARCHAR(255) NULL,       -- metadata only; not a path
    storage_key         VARCHAR(500) NOT NULL,   -- generated; private; not exposed; no public URL; not a filesystem path
    mime_type           VARCHAR(100) NULL,
    file_size           BIGINT       NULL,       -- bytes; max 5MB validated
    upload_status       VARCHAR(30)  NOT NULL,   -- PENDING/UPLOADED/FAILED
    verification_status VARCHAR(30)  NOT NULL,   -- NOT_STARTED/PENDING/VERIFIED/FAILED/UNAVAILABLE
    uploaded_at         DATETIME(6)  NULL,

    created_at          DATETIME(6)  NOT NULL,
    updated_at          DATETIME(6)  NOT NULL,
    created_by          VARCHAR(100) NOT NULL,
    updated_by          VARCHAR(100) NOT NULL,
    version             BIGINT       NOT NULL DEFAULT 0,

    PRIMARY KEY (id),
    CONSTRAINT fk_document_onboarding FOREIGN KEY (onboarding_id) REFERENCES merchant_onboarding (id) ON DELETE CASCADE,
    CONSTRAINT fk_document_signatory FOREIGN KEY (signatory_id) REFERENCES merchant_onboarding_signatories (id) ON DELETE SET NULL,
    KEY idx_document_onboarding (onboarding_id),
    KEY idx_document_type (onboarding_id, document_type),
    KEY idx_document_signatory (signatory_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
