package com.rttmt.modules.onboarding.signatory.dto.response;

import com.rttmt.modules.onboarding.enums.VerificationState;

/** Public start response. No result_id, provider secrets, raw response, or stored authorization URL history. */
public record DigiLockerStartResponse(
        String onboardingReference,
        VerificationState aadhaarVerificationStatus,
        String digilockerUrl,       // temporary merchant authorization URL returned by provider; not persisted
        String verificationStatusMessage,
        boolean checkAgain
) {
}
