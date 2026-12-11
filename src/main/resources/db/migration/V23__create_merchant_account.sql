-- Merchant identity for onboarding authentication (Phase 1).
-- Created only after BOTH email and mobile OTP verification (enforced in the
-- application layer using the existing independent OTP modules).
-- This is an authentication identity, NOT company verification or merchant approval.
-- MySQL 8 / InnoDB. Email and mobile are unique verified contact identifiers.
CREATE TABLE merchant_account (
    id                      BIGINT       NOT NULL AUTO_INCREMENT,

    -- Verified, normalized (trimmed, lower-cased) email address.
    email                   VARCHAR(254) NOT NULL,

    -- When the email verification succeeded (existing email_otp module).
    email_verified_at       DATETIME(6)  NOT NULL,

    -- Verified, normalized 91XXXXXXXXXX mobile number.
    mobile                  VARCHAR(15)  NOT NULL,

    -- When the mobile verification succeeded (existing mobile_otp module).
    mobile_verified_at      DATETIME(6)  NOT NULL,

    -- Authentication account status. Independent of onboarding/approval status.
    -- ACTIVE | DISABLED
    status                  VARCHAR(32)  NOT NULL DEFAULT 'ACTIVE',

    -- Revocation counter embedded in onboarding JWTs. Incrementing invalidates
    -- every previously issued token for this merchant without server-side sessions.
    token_version           BIGINT       NOT NULL DEFAULT 0,

    -- Audit + optimistic concurrency (shared AuditableEntity conventions).
    created_at              DATETIME(6)  NOT NULL,
    updated_at              DATETIME(6)  NOT NULL,
    created_by              VARCHAR(100) NOT NULL,
    updated_by              VARCHAR(100) NOT NULL,
    version                 BIGINT       NOT NULL DEFAULT 0,

    PRIMARY KEY (id),

    -- One stable merchant identity per verified contact method.
    CONSTRAINT uk_merchant_account_email UNIQUE (email),
    CONSTRAINT uk_merchant_account_mobile UNIQUE (mobile),

    CONSTRAINT chk_merchant_account_status
        CHECK (status IN ('ACTIVE', 'DISABLED')),
    CONSTRAINT chk_merchant_account_token_version CHECK (token_version >= 0),

    -- Account-status filtering support.
    KEY idx_merchant_account_status (status)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
