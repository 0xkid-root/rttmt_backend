-- Opaque, rotating refresh credentials for independent onboarding browser sessions.
CREATE TABLE onboarding_refresh_session (
    id                  BIGINT       NOT NULL AUTO_INCREMENT,
    merchant_account_id BIGINT       NOT NULL,
    token_version       BIGINT       NOT NULL,
    created_at          DATETIME(6)  NOT NULL,
    expires_at          DATETIME(6)  NOT NULL,
    last_rotated_at     DATETIME(6)  NULL,
    current_token_id    BIGINT       NULL,
    revoked_at          DATETIME(6)  NULL,
    revocation_reason   VARCHAR(32)  NULL,
    created_by          VARCHAR(100) NOT NULL,
    updated_at          DATETIME(6)  NOT NULL,
    updated_by          VARCHAR(100) NOT NULL,
    version             BIGINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    CONSTRAINT fk_onboarding_refresh_session_merchant
        FOREIGN KEY (merchant_account_id) REFERENCES merchant_account (id),
    CONSTRAINT chk_onboarding_refresh_session_token_version CHECK (token_version >= 0),
    KEY idx_onboarding_refresh_session_merchant (merchant_account_id, revoked_at, expires_at),
    KEY idx_onboarding_refresh_session_expiry (expires_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE onboarding_refresh_token (
    id                   BIGINT       NOT NULL AUTO_INCREMENT,
    refresh_session_id   BIGINT       NOT NULL,
    token_hash           CHAR(64)     NOT NULL,
    created_at           DATETIME(6)  NOT NULL,
    expires_at           DATETIME(6)  NOT NULL,
    used_at              DATETIME(6)  NULL,
    replaced_by_token_id BIGINT       NULL,
    created_by           VARCHAR(100) NOT NULL,
    updated_at           DATETIME(6)  NOT NULL,
    updated_by           VARCHAR(100) NOT NULL,
    version              BIGINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    CONSTRAINT uk_onboarding_refresh_token_hash UNIQUE (token_hash),
    CONSTRAINT fk_onboarding_refresh_token_session
        FOREIGN KEY (refresh_session_id) REFERENCES onboarding_refresh_session (id),
    CONSTRAINT fk_onboarding_refresh_token_replacement
        FOREIGN KEY (replaced_by_token_id) REFERENCES onboarding_refresh_token (id),
    KEY idx_onboarding_refresh_token_session (refresh_session_id, used_at),
    KEY idx_onboarding_refresh_token_expiry (expires_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

ALTER TABLE onboarding_refresh_session
    ADD CONSTRAINT fk_onboarding_refresh_session_current_token
        FOREIGN KEY (current_token_id) REFERENCES onboarding_refresh_token (id);

