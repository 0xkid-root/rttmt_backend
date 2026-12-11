-- Server-issued onboarding verification sessions (Phase 1 finalization).
--
-- A session groups the email and mobile verifications performed by one client
-- applicant-registration flow. Both single-use verification grants reference the
-- session they were issued in, so grants obtained in different sessions cannot be
-- combined to obtain one onboarding access token.
--
-- The session token is opaque, returned to the client once, and stored only as a
-- SHA-256 hash. This is authentication proof only; it is NOT merchant approval,
-- company/KYB verification or an onboarding application.
--
-- MySQL 8 / InnoDB.
CREATE TABLE onboarding_verification_session (
    id            BIGINT       NOT NULL AUTO_INCREMENT,

    -- SHA-256 hex digest of the opaque session token. The raw token is never stored.
    session_hash  CHAR(64)     NOT NULL,

    -- Session expiry. Grants issued in the session never outlive it.
    expires_at    DATETIME(6)  NOT NULL,

    -- Audit + optimistic concurrency (shared AuditableEntity conventions).
    created_at    DATETIME(6)  NOT NULL,
    updated_at    DATETIME(6)  NOT NULL,
    created_by    VARCHAR(100) NOT NULL,
    updated_by    VARCHAR(100) NOT NULL,
    version       BIGINT       NOT NULL DEFAULT 0,

    PRIMARY KEY (id),

    CONSTRAINT uk_onboarding_verification_session_hash UNIQUE (session_hash),

    -- Support opportunistic expiry cleanup on session creation.
    KEY idx_onboarding_verification_session_expiry (expires_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

-- Bind each grant to the server-side session it was issued in. The column is
-- nullable only so the additive migration succeeds on existing rows; the grant
-- service always sets it, and token issuance rejects grants without a matching
-- session. No FK is declared because expired sessions are pruned opportunistically.
ALTER TABLE onboarding_verification_grant
    ADD COLUMN verification_session_id BIGINT NULL AFTER contact,
    ADD KEY idx_onboarding_verification_grant_session (verification_session_id);
