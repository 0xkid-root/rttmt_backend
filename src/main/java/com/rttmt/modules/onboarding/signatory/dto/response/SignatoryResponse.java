package com.rttmt.modules.onboarding.signatory.dto.response;

import com.rttmt.modules.onboarding.entity.MerchantOnboardingSignatory;
import com.rttmt.modules.onboarding.enums.VerificationState;

/** Step 5 response. No entity. Full PAN/Aadhaar never returned; PAN masked. */
public record SignatoryResponse(
        String onboardingReference,
        Long directorId,
        /** MCA-retrieved DIN when signatory was selected from stored director; nullable. */
        String dinNumber,
        String fullName,
        String designation,
        String email,
        String mobileNumber,
        String panMasked,
        VerificationState panVerificationStatus,
        String panVerifiedName,
        boolean nameDiscrepancy,
        /** Provider verification timestamp for provider-successful PAN + holder checks (VERIFIED or NAME_MISMATCH); null on failed verification. */
        java.time.Instant panVerifiedAt,
        String aadhaarMasked,
        VerificationState aadhaarVerificationStatus,
        VerificationState kycStatus
) {
    public static SignatoryResponse from(String onboardingReference, MerchantOnboardingSignatory s, String panMasked) {
        String dinNumber = s.getDirector() != null ? s.getDirector().getDinNumber() : null;
        return new SignatoryResponse(onboardingReference, s.getDirector() != null ? s.getDirector().getId() : null,
                dinNumber, s.getFullName(), s.getDesignation(), s.getEmail(), s.getMobileNumber(), panMasked,
                s.getPanVerificationStatus(), s.getPanVerifiedName(), s.isNameDiscrepancy(), s.getPanVerifiedAt(),
                s.getAadhaarMasked(), s.getAadhaarVerificationStatus(), s.getKycStatus());
    }
}
