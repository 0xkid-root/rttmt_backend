-- Reusable document storage provider. ADDITIVE ONLY. No change to applied V1-V16. No new table.
-- storage_provider. 
-- endered. 
ALTER TABLE merchant_onboarding_documents
    ADD COLUMN storage_provider VARCHAR(50) NULL;
