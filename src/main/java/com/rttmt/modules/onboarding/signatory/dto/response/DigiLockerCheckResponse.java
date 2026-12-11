package com.rttmt.modules.onboarding.signatory.dto.response;

import com.rttmt.modules.onboarding.enums.VerificationState;

import java.time.Instant;

/** Public check response. Masked Aadhaar only; no raw provider data, result ids, signed URLs, DOB, address, or photo. */
public record DigiLockerCheckResponse(
        String onboardingReference,
        VerificationState aadhaarVerificationStatus,
        Boolean nameMatch,            // true VERIFIED, false NAME_MISMATCH, null otherwise
        String aadhaarMasked,         // masked only
        Instant aadhaarVerifiedAt,
        boolean checkAgain,
        String verificationStatusMessage
) {
}
