-- Step 6 KYB & UBO. No change to applied V1-V8. KYB docs reuse merchant_onboarding_documents (no new doc table).
-- honest verification; PAN encrypted; not plaintext. Step6 (stage4) -> Step7.

ALTER TABLE merchant_onboarding_details
    ADD COLUMN no_single_individual_holds_threshold BOOLEAN NOT NULL DEFAULT FALSE;

CREATE TABLE merchant_onboarding_ubo (
    id                      BIGINT       NOT NULL AUTO_INCREMENT,
    onboarding_id           BIGINT       NOT NULL,   -- FK; multiple per app
    director_id             BIGINT       NULL,       -- optional FK merchant_onboarding_directors.id (same app; validated); not auto-UBO

    full_name               VARCHAR(255) NOT NULL,
    pan_number_encrypted    VARBINARY(512) NOT NULL, -- AES-256-GCM; no plaintext PAN; masked; not logged
    ownership_percentage    DECIMAL(5,2) NOT NULL,   -- 0..100; total computed backend
    is_pep                  BOOLEAN      NOT NULL DEFAULT FALSE, -- DECLARATION; not independent screening

    created_at              DATETIME(6)  NOT NULL,
    updated_at              DATETIME(6)  NOT NULL,
    created_by              VARCHAR(100) NOT NULL,
    updated_by              VARCHAR(100) NOT NULL,
    version                 BIGINT       NOT NULL DEFAULT 0,

    PRIMARY KEY (id),
    CONSTRAINT fk_ubo_onboarding FOREIGN KEY (onboarding_id) REFERENCES merchant_onboarding (id) ON DELETE CASCADE,
    CONSTRAINT fk_ubo_director FOREIGN KEY (director_id) REFERENCES merchant_onboarding_directors (id) ON DELETE SET NULL,
    CONSTRAINT chk_ubo_percentage CHECK (ownership_percentage >= 0 AND ownership_percentage <= 100),
    KEY idx_ubo_onboarding (onboarding_id),
    KEY idx_ubo_director (director_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
