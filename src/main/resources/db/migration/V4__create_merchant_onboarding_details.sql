-- One-to-one merchant_onboarding_details. Step 2 Business Profile fields only (no future Step 3-9 fields).
-- Details cannot exist without parent. MySQL 8 / InnoDB utf8mb4.
CREATE TABLE merchant_onboarding_details (
    id                          BIGINT       NOT NULL AUTO_INCREMENT,

    onboarding_id               BIGINT       NOT NULL,         -- FK 1:1

    -- Step 2 Business Profile (business_operating_name per task; see report re: architecture-doc 'business_name')
    business_operating_name     VARCHAR(255) NOT NULL,
    business_category           VARCHAR(150) NOT NULL,         -- stable code
    business_subcategory        VARCHAR(150) NOT NULL,         -- validated string code
    website_url                 VARCHAR(500) NOT NULL,
    mobile_app_url              VARCHAR(500) NULL,
    business_description        TEXT         NOT NULL,
    expected_monthly_volume     VARCHAR(50)  NOT NULL,         -- e.g. TIER_3
    average_transaction_value   DECIMAL(19,2) NOT NULL,

    created_at                  DATETIME(6)  NOT NULL,
    updated_at                  DATETIME(6)  NOT NULL,
    created_by                  VARCHAR(100) NOT NULL,
    updated_by                  VARCHAR(100) NOT NULL,
    version                     BIGINT       NOT NULL DEFAULT 0,

    PRIMARY KEY (id),

    CONSTRAINT uk_onboarding_details_onboarding UNIQUE (onboarding_id),
    CONSTRAINT fk_onboarding_details_onboarding
        FOREIGN KEY (onboarding_id) REFERENCES merchant_onboarding (id) ON DELETE CASCADE,

    CONSTRAINT chk_onboarding_details_volume CHECK (average_transaction_value >= 0)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
