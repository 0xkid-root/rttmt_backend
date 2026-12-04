-- Parent merchant onboarding application. Independent from approved merchant + OTP tables.
-- No OTP / MSG91 secrets. Unique non-sequential public reference. MySQL 8 / InnoDB utf8mb4.
CREATE TABLE merchant_onboarding (
    id                      BIGINT       NOT NULL AUTO_INCREMENT,

    onboarding_reference    VARCHAR(40)  NOT NULL,

    email                   VARCHAR(254) NOT NULL,
    mobile                  VARCHAR(15)  NOT NULL,             -- normalized 91XXXXXXXXXX

    email_verified_at       DATETIME(6)  NOT NULL,             -- from existing Email OTP module
    mobile_verified_at      DATETIME(6)  NOT NULL,             -- from existing Mobile OTP module

    status                  VARCHAR(30)  NOT NULL,             -- DRAFT/SUBMITTED/UNDER_REVIEW/NEEDS_CORRECTION/APPROVED/REJECTED

    current_stage           INT          NOT NULL DEFAULT 1,   -- UI stage 1-6
    current_step            INT          NOT NULL DEFAULT 1,   -- individual step 1-9

    submitted_at            DATETIME(6)  NULL,

    -- optional duplicate-request protection (unique, nullable); not ownership
    idempotency_key         VARCHAR(255) NULL,

    created_at              DATETIME(6)  NOT NULL,
    updated_at              DATETIME(6)  NOT NULL,
    created_by              VARCHAR(100) NOT NULL,
    updated_by              VARCHAR(100) NOT NULL,
    version                 BIGINT       NOT NULL DEFAULT 0,

    PRIMARY KEY (id),

    CONSTRAINT uk_merchant_onboarding_reference UNIQUE (onboarding_reference),
    CONSTRAINT uk_merchant_onboarding_idempotency_key UNIQUE (idempotency_key),

    CONSTRAINT chk_merchant_onboarding_stage CHECK (current_stage BETWEEN 1 AND 6),
    CONSTRAINT chk_merchant_onboarding_step CHECK (current_step BETWEEN 1 AND 9),

    KEY idx_merchant_onboarding_status (status),
    KEY idx_merchant_onboarding_email (email),
    KEY idx_merchant_onboarding_mobile (mobile)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
