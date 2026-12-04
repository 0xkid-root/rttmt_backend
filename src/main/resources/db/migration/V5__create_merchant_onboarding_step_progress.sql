-- Per-step progress. One row per (onboarding_id, step_number 1-9). Server-validated.
-- MySQL 8 / InnoDB utf8mb4.
CREATE TABLE merchant_onboarding_step_progress (
    id              BIGINT      NOT NULL AUTO_INCREMENT,

    onboarding_id   BIGINT      NOT NULL,   -- FK
    step_number     INT         NOT NULL,   -- 1-9
    step_status     VARCHAR(30) NOT NULL,   -- NOT_STARTED / IN_PROGRESS / COMPLETED
    completed_at    DATETIME(6) NULL,

    created_at      DATETIME(6) NOT NULL,
    updated_at      DATETIME(6) NOT NULL,
    created_by      VARCHAR(100) NOT NULL,
    updated_by      VARCHAR(100) NOT NULL,
    version         BIGINT      NOT NULL DEFAULT 0,

    PRIMARY KEY (id),

    CONSTRAINT uk_onboarding_step UNIQUE (onboarding_id, step_number),
    CONSTRAINT fk_onboarding_step_onboarding
        FOREIGN KEY (onboarding_id) REFERENCES merchant_onboarding (id) ON DELETE CASCADE,

    CONSTRAINT chk_onboarding_step_number CHECK (step_number BETWEEN 1 AND 9),

    KEY idx_onboarding_step_status (onboarding_id, step_status)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
