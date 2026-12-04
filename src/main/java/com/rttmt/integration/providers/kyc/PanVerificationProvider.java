package com.rttmt.integration.providers.kyc;

/**
 * Abstraction for PAN verification. No live provider invented; default
 * `UnavailablePanVerificationProvider`. Simulated never becomes genuinely
 * VERIFIED. No PAN logged.
 */
public interface PanVerificationProvider {

    PanVerificationResult verifyPan(String pan, String name);
}
