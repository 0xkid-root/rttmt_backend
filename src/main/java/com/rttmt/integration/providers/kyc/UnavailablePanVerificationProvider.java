package com.rttmt.integration.providers.kyc;

import com.rttmt.modules.onboarding.enums.VerificationState;

/** No live PAN provider; honest UNAVAILABLE; never fabricates VERIFIED. */
public class UnavailablePanVerificationProvider implements PanVerificationProvider {

    @Override
    public PanVerificationResult verifyPan(String pan, String name) {
        return new PanVerificationResult(VerificationState.UNAVAILABLE, null, false,
                "No live PAN verification provider configured; verification unavailable. Not simulated VERIFIED.");
    }
}
