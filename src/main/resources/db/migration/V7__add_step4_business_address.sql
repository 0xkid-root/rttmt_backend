-- Step 4 Business Address. NOT a separate table; NOT JSON. No change to applied V1-V6.
-- @Embeddable Address embedded twice on merchant_onboarding_details (reg_*, opr_*).
-- Address Line1/2, Landmark, City, State, PIN; Indian 6-digit PIN; no country (not in UI; defaults India).
ALTER TABLE merchant_onboarding_details
    -- registered office
    ADD COLUMN reg_address_line    VARCHAR(255) NULL,
    ADD COLUMN reg_address_line2   VARCHAR(255) NULL,
    ADD COLUMN reg_landmark        VARCHAR(255) NULL,
    ADD COLUMN reg_city            VARCHAR(150) NULL,
    ADD COLUMN reg_state           VARCHAR(100) NULL,
    ADD COLUMN reg_pin_code        VARCHAR(6)   NULL,
    -- operating / physical
    ADD COLUMN opr_address_line    VARCHAR(255) NULL,
    ADD COLUMN opr_address_line2   VARCHAR(255) NULL,
    ADD COLUMN opr_landmark        VARCHAR(255) NULL,
    ADD COLUMN opr_city            VARCHAR(150) NULL,
    ADD COLUMN opr_state           VARCHAR(100) NULL,
    ADD COLUMN opr_pin_code        VARCHAR(6)   NULL,
    -- same-address selection
    ADD COLUMN is_operating_address_same BOOLEAN NOT NULL DEFAULT FALSE;
