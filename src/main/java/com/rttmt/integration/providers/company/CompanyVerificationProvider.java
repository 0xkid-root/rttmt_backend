package com.rttmt.integration.providers.company;

/**
 * Abstraction for company/CIN registry verification. Kept independent of any
 * vendor. OTP-style provider separation. No duplicate contract; inspected
 * existing integrations (`integration.crimescan`, `integration.msg91`,
 * `integration.providers`) — none provided company/CIN retrieval.
 *
 * <p>No live MCA/provider is invented; default implementation reports
 * {@code UNAVAILABLE}. Real provider can be added without changing onboarding logic.
 */
public interface CompanyVerificationProvider {

    /** Verify CIN/registration + retrieve company + directors when supported. */
    CompanyVerificationResult verifyCin(String cinNumber, String entityType);

    /** Provider name. */
    String providerName();
}
