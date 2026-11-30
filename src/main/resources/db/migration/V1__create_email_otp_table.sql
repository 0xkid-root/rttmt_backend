-- Email OTP for Merchant Onboarding account verification (Phase 1).
-- Stores only a secure hash of the OTP, never plaintext.
-- MySQL 8 / InnoDB. Single active record per normalized email.
CREATE TABLE email_otp (
    id                      BIGINT       NOT NULL AUTO_INCREMENT,

    -- Normalized (trimmed, lower-cased) email address.
    email                   VARCHAR(255) NOT NULL,

    -- Secure hash (e.g. BCrypt) of the OTP; plaintext OTP is never stored.
    otp_hash                VARCHAR(255) NOT NULL,

    -- PENDING | VERIFIED | INVALIDATED | EXPIRED
    otp_status              VARCHAR(32)  NOT NULL,

    -- Failed verification attempts for the current OTP.
    attempts                INT          NOT NULL DEFAULT 0,

    -- OTP expiry timestamp (5 minutes from issue).
    expires_at              DATETIME(6)  NOT NULL,

    -- When email verification succeeded.
    verified_at             DATETIME(6)  NULL,

    -- When the current OTP was last sent; resend cooldown (60s).
    last_sent_at            DATETIME(6)  NOT NULL,

    -- OTP sends in the current rate-limit window.
    send_count              INT          NOT NULL DEFAULT 1,

    -- Start of the current send rate-limit window.
    send_window_started_at  DATETIME(6)  NOT NULL,

    -- Audit + optimistic concurrency (shared AuditableEntity conventions).
    created_at              DATETIME(6)  NOT NULL,
    updated_at              DATETIME(6)  NOT NULL,
    created_by              VARCHAR(100) NOT NULL,
    updated_by              VARCHAR(100) NOT NULL,
    version                 BIGINT       NOT NULL DEFAULT 0,

    PRIMARY KEY (id),

    -- At most one record per email; supports concurrency-safe upsert.
    CONSTRAINT uk_email_otp_email UNIQUE (email),

    CONSTRAINT chk_email_otp_status
        CHECK (otp_status IN ('PENDING', 'VERIFIED', 'INVALIDATED', 'EXPIRED')),
    CONSTRAINT chk_email_otp_attempts CHECK (attempts >= 0),
    CONSTRAINT chk_email_otp_send_count CHECK (send_count >= 0),

    -- Cleanup/invalidation + query support.
    KEY idx_email_otp_status_expires (otp_status, expires_at),
    KEY idx_email_otp_last_sent_at (last_sent_at),
    KEY idx_email_otp_send_window (email, send_window_started_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
