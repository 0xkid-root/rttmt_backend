package com.rttmt.integration.providers.kyc;

import com.rttmt.modules.onboarding.enums.VerificationState;

public record PanVerificationResult(
        VerificationState status,      // VERIFIED/SIMULATED/UNAVAILABLE/FAILED; SIMULATED != VERIFIED
        String panVerifiedName,        // provider-returned holder name
        boolean nameDiscrepancy,
        String message
) {
}
