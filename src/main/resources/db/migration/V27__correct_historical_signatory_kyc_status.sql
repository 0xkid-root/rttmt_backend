-- Correct aggregate KYC values written by the previous permissive calculation.
-- Only aggregate status and its timestamp are changed; PAN status and documents are retained.
-- The predicates mirror SignatoryKycService's current aggregate requirements.
UPDATE merchant_onboarding_signatories s
SET s.kyc_status = CASE
        WHEN BINARY s.kyc_status = BINARY 'VERIFIED' THEN 'PENDING'
        ELSE s.kyc_status
    END,
    s.verified_at = NULL
WHERE (BINARY s.kyc_status = BINARY 'VERIFIED' OR s.verified_at IS NOT NULL)
  AND (
      BINARY COALESCE(s.pan_verification_status, '') <> BINARY 'VERIFIED'
      OR s.pan_number_encrypted IS NULL
      OR NULLIF(TRIM(COALESCE(s.full_name, '')), '') IS NULL
      OR NULLIF(TRIM(COALESCE(s.designation, '')), '') IS NULL
      OR NULLIF(TRIM(COALESCE(s.email, '')), '') IS NULL
      OR NULLIF(TRIM(COALESCE(s.mobile_number, '')), '') IS NULL
      OR NOT EXISTS (
          SELECT 1 FROM merchant_onboarding_documents d
          WHERE d.onboarding_id = s.onboarding_id AND d.signatory_id = s.id
            AND BINARY d.document_type = BINARY 'SIGNATORY_AADHAAR_FRONT'
            AND BINARY d.upload_status = BINARY 'UPLOADED'
      )
      OR NOT EXISTS (
          SELECT 1 FROM merchant_onboarding_documents d
          WHERE d.onboarding_id = s.onboarding_id AND d.signatory_id = s.id
            AND BINARY d.document_type = BINARY 'SIGNATORY_AADHAAR_BACK'
            AND BINARY d.upload_status = BINARY 'UPLOADED'
      )
      OR NOT EXISTS (
          SELECT 1 FROM merchant_onboarding_documents d
          WHERE d.onboarding_id = s.onboarding_id AND d.signatory_id = s.id
            AND BINARY d.document_type = BINARY 'SIGNATORY_PAN'
            AND BINARY d.upload_status = BINARY 'UPLOADED'
      )
      OR NOT EXISTS (
          SELECT 1 FROM merchant_onboarding_documents d
          WHERE d.onboarding_id = s.onboarding_id AND d.signatory_id = s.id
            AND BINARY d.document_type = BINARY 'SIGNATORY_ADDRESS_PROOF'
            AND BINARY d.upload_status = BINARY 'UPLOADED'
      )
  );
