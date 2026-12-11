package com.rttmt.integration.providers.kyc;

/** No live PAN provider; honest UNAVAILABLE; never fabricates VERIFIED. */
public class UnavailablePanVerificationProvider implements PanVerificationProvider {

    @Override
    public PanVerificationResult verifyPan(String pan, String name) {
        return new PanVerificationResult(PanVerificationStatus.UNAVAILABLE, null, false,
                "No live PAN verification provider configured; verification unavailable. Not simulated VERIFIED.");
    }
}
