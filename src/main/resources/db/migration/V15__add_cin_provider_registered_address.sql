-- CIN provider-original registered address retained separately from merchant Step-4 address.
-- ADDITIVE ONLY; no change to applied V1-V14. No new table; no rename; no drop; no overwrite.
-- `provider_registered_address`: raw CrimeScan `registered_address` for currently verified CIN; 
--   Step-4 `reg_*` / `opr_*` remain merchant-editable; provider source separate from merchant edits;
--   NOT truncated; empty->NULL; populated only by CIN verification; never touched by Step-4 save;
--   cleared only on CIN change verification-staleness reset; NOT written by GSTIN.
ALTER TABLE merchant_onboarding_details
    ADD COLUMN provider_registered_address TEXT NULL;
