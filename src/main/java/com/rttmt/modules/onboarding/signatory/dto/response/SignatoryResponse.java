package com.rttmt.modules.onboarding.signatory.dto.response;

import com.rttmt.modules.onboarding.entity.MerchantOnboardingSignatory;
import com.rttmt.modules.onboarding.enums.VerificationState;

/** Step 5 response. No entity. Full PAN/Aadhaar never returned; PAN masked. */
public record SignatoryResponse(
        String onboardingReference,
        Long directorId,
        String fullName,
        String designation,
        String email,
        String mobileNumber,
        String panMasked,
        VerificationState panVerificationStatus,
        String panVerifiedName,
        boolean nameDiscrepancy,
        String aadhaarMasked,
        VerificationState aadhaarVerificationStatus,
        VerificationState kycStatus
) {
    public static SignatoryResponse from(String onboardingReference, MerchantOnboardingSignatory s, String panMasked) {
        return new SignatoryResponse(onboardingReference, s.getDirector() != null ? s.getDirector().getId() : null,
                s.getFullName(), s.getDesignation(), s.getEmail(), s.getMobileNumber(), panMasked,
                s.getPanVerificationStatus(), s.getPanVerifiedName(), s.isNameDiscrepancy(), s.getAadhaarMasked(),
                s.getAadhaarVerificationStatus(), s.getKycStatus());
    }
}
