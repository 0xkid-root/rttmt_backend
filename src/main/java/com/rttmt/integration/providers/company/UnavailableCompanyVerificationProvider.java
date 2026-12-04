package com.rttmt.integration.providers.company;

/**
 * Default {@link CompanyVerificationProvider}: no live MCA/company provider
 * configured. Returns {@code UNAVAILABLE}; <b>no invented company/director
 * records</b>; not claimed as real MCA verification. CIN format validation
 * still applied by the caller. Real provider can replace this.
 */
public class UnavailableCompanyVerificationProvider implements CompanyVerificationProvider {

    public static final String PROVIDER_NAME = "UNAVAILABLE";

    @Override
    public CompanyVerificationResult verifyCin(String cinNumber, String entityType) {
        return CompanyVerificationResult.unavailable(PROVIDER_NAME,
                "No live company/CIN registry provider configured; verification unavailable. Not simulated MCA.");
    }

    @Override
    public String providerName() {
        return PROVIDER_NAME;
    }
}
