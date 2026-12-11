-- Short-lived, single-use verification grants (Phase 1 finalization).
--
-- A grant is issued by the existing email/mobile OTP verify flow only after that
-- contact has been verified server-side. It is bound to the verified contact and
-- the verification timestamp, stored only as a SHA-256 hash, and consumed when it
-- is used to issue an onboarding access token. This proves to the token endpoint
-- that the caller completed BOTH contact verifications instead of merely knowing
-- two independently verified contacts.
--
-- This is authentication proof only; it is NOT merchant approval, company/KYB
-- verification or an onboarding application.
-- MySQL 8 / InnoDB.
CREATE TABLE onboarding_verification_grant (
    id              BIGINT       NOT NULL AUTO_INCREMENT,

    -- SHA-256 hex digest of the opaque single-use grant token. The raw token is
    -- returned to the client once and never stored.
    grant_hash      CHAR(64)     NOT NULL,

    -- EMAIL | MOBILE
    channel         VARCHAR(16)  NOT NULL,

    -- Normalized email or 91XXXXXXXXXX mobile the grant is bound to.
    contact         VARCHAR(255) NOT NULL,

    -- Timestamp of the underlying OTP verification.
    verified_at     DATETIME(6)  NOT NULL,

    -- Grant expiry (bounded by the verification freshness window).
    expires_at      DATETIME(6)  NOT NULL,

    -- When the grant was consumed by a successful token issuance. NULL = unused.
    consumed_at     DATETIME(6)  NULL,

    -- Audit + optimistic concurrency (shared AuditableEntity conventions).
    created_at      DATETIME(6)  NOT NULL,
    updated_at      DATETIME(6)  NOT NULL,
    created_by      VARCHAR(100) NOT NULL,
    updated_by      VARCHAR(100) NOT NULL,
    version         BIGINT       NOT NULL DEFAULT 0,

    PRIMARY KEY (id),

    -- One row per opaque grant token.
    CONSTRAINT uk_onboarding_verification_grant_hash UNIQUE (grant_hash),

    CONSTRAINT chk_onboarding_verification_grant_channel
        CHECK (channel IN ('EMAIL', 'MOBILE')),

    -- Lookup / invalidation by contact and consumption state.
    KEY idx_onboarding_verification_grant_contact (channel, contact, consumed_at),

    -- Support expiry cleanup.
    KEY idx_onboarding_verification_grant_expiry (expires_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
