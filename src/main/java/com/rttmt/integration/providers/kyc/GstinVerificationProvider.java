package com.rttmt.integration.providers.kyc;

/**
 * Abstraction for GSTIN verification. <b>Separate from CIN verification</b>
 * ({@code CompanyVerificationProvider}); no DIN/PAN/TAN; no GST advance
 * address. No live provider invented; no fabricated fields. Simulated never
 * becomes genuinely VERIFIED. GST registration status (Active/Cancelled/...)
 * is separate from verification outcome. No token logged/returned.
 */
public interface GstinVerificationProvider {

    /** Verify GSTIN + retrieve available registry details. */
    GstinVerificationResult verifyGstin(String gstinNumber);

    /** Provider name. */
    String providerName();
}
