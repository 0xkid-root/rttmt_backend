-- Mobile OTP verification (MSG91 Widget) for Merchant Onboarding.
-- Independent of email_otp. No plaintext OTP stored. No MSG91 JWT persisted.
-- Server-side reqId stored, never accepted from / returned to client.
-- MySQL 8 / InnoDB. Single active record per normalized mobile; mobile is NOT the PK.
CREATE TABLE mobile_otp (
    id                      BIGINT       NOT NULL AUTO_INCREMENT,

    -- Normalized Indian mobile 91XXXXXXXXXX. Unique; not the primary key.
    mobile                  VARCHAR(15)  NOT NULL,

    -- Server-side MSG91 reqId. Sensitive; never exposed. Cleared after verification.
    req_id                  VARCHAR(255) NULL,

    -- PENDING | VERIFIED | INVALIDATED | EXPIRED
    otp_status              VARCHAR(32)  NOT NULL,

    -- Failed verification attempts for current request.
    attempts                INT          NOT NULL DEFAULT 0,

    -- Request expiry.
    expires_at              DATETIME(6)  NULL,

    -- When mobile verification succeeded.
    verified_at             DATETIME(6)  NULL,

    -- When current request last sent; resend cooldown.
    last_sent_at            DATETIME(6)  NULL,

    -- Sends in current rate-limit window.
    send_count              INT          NOT NULL DEFAULT 0,

    -- Start of current send rate-limit window.
    send_window_started_at  DATETIME(6)  NULL,

    -- Audit + optimistic concurrency (shared AuditableEntity conventions).
    created_at              DATETIME(6)  NOT NULL,
    updated_at              DATETIME(6)  NOT NULL,
    created_by              VARCHAR(100) NOT NULL,
    updated_by              VARCHAR(100) NOT NULL,
    version                 BIGINT       NOT NULL DEFAULT 0,

    PRIMARY KEY (id),

    CONSTRAINT uk_mobile_otp_mobile UNIQUE (mobile),

    CONSTRAINT chk_mobile_otp_status
        CHECK (otp_status IN ('PENDING', 'VERIFIED', 'INVALIDATED', 'EXPIRED')),
    CONSTRAINT chk_mobile_otp_attempts CHECK (attempts >= 0),
    CONSTRAINT chk_mobile_otp_send_count CHECK (send_count >= 0),

    KEY idx_mobile_otp_status_expires (otp_status, expires_at),
    KEY idx_mobile_otp_last_sent_at (last_sent_at),
    KEY idx_mobile_otp_req_id (req_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
