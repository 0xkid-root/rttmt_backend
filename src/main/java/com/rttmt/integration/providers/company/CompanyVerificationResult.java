package com.rttmt.integration.providers.company;

import java.time.LocalDate;
import java.util.List;

/**
 * Structured, vendor-neutral company verification result. NOT raw provider
 * response. No invented records. Verification status distinct from
 * applicant-entered data. No sensitive IDs beyond what provider returns.
 *
 * <p>{@code verificationReference} = provider verification reference
 * (e.g. CrimeScan {@code verify_id}); persisted when supported.
 * {@code providerCompanyData} = optional rich provider-returned company data;
 * null-safe; never fabricated. Provider-returned data is distinct from
 * merchant-submitted data; callers decide what to persist (preserve existing
 * merchant data where appropriate).
 */
public record CompanyVerificationResult(
        boolean verified,
        boolean isSimulated,                 // NOT real MCA verification if true
        String provider,
        String identifier,                   // CIN
        String entityType,
        String legalEntityName,
        LocalDate incorporationDate,
        String panNumber,                    // provider-returned; not exposed in API/logs
        String companyStatus,
        List<DirectorInfo> directors,
        String status,                       // VERIFIED/UNAVAILABLE/FAILED/SIMULATED
        String message,
        String verificationReference,        // provider verify_id; nullable
        ProviderCompanyData providerCompanyData // optional rich provider data; nullable
) {
    public CompanyVerificationResult {
        directors = directors == null ? List.of() : directors;
    }

    /**
     * Backward-compatible constructor (existing 12-field shape).
     */
    public CompanyVerificationResult(boolean verified, boolean isSimulated, String provider, String identifier,
                                     String entityType, String legalEntityName, LocalDate incorporationDate,
                                     String panNumber, String companyStatus, List<DirectorInfo> directors,
                                     String status, String message) {
        this(verified, isSimulated, provider, identifier, entityType, legalEntityName, incorporationDate,
                panNumber, companyStatus, directors, status, message, null, null);
    }

    public static CompanyVerificationResult unavailable(String provider, String message) {
        return new CompanyVerificationResult(false, false, provider, null, null, null, null, null, null,
                List.of(), "UNAVAILABLE", message, null, null);
    }

    /**
     * Provider-returned company data mapped 1:1 from provider JSON.
     * Every field nullable; NOTHING defaulted (missing != false/"No"/0).
     * Provider fields with no DB column are carried here and documented;
     * persistence only maps fields supported by existing schema.
     */
    public record ProviderCompanyData(
            String cin,
            String companyName,
            String registrationNumber,       // provider registration_number; distinct from CIN
            String companyCategory,
            String classOfCompany,
            String companySubCategory,
            String companyEmail,             // provider email_id; NOT merchant grievance email
            String registeredAddress,        // provider raw string; not force-parsed
            String companyStatus,
            LocalDate incorporationDate,
            LocalDate lastBalanceSheetDate,  // last_bs_date (dd-MM-yyyy); null if missing/invalid
            LocalDate lastAgmDate,           // last_agm_date (dd-MM-yyyy); null if missing/invalid
            String authorisedCapital,        // raw provider string (may include symbols/commas)
            String paidUpCapital,            // raw provider string
            String industry,
            String entityType                // provider entity_type (e.g. COMPANY); NOT merchant entity_type
    ) {
    }

    /**
     * Provider-returned director.
     * @param dinNumber matching identifier when available; null if missing (never invented)
     * @param fullName director name
     * @param designation
     * @param appointmentDate (dd-MM-yyyy parsed; null if missing/invalid)
     * @param directorStatus provider status if present; CrimeScan does not send one -> null
     * @param source provider name
     * @param disqualified1642 raw provider value; null if missing; NOT defaulted to false/"No"
     * @param dinDeactivated raw provider value; null if missing; NOT defaulted to false/"No"
     */
    public record DirectorInfo(
            String dinNumber,
            String fullName,
            String designation,
            LocalDate appointmentDate,
            String directorStatus,
            String source,
            String disqualified1642,
            String dinDeactivated
    ) {
        /** Backward-compatible constructor (existing 6-field shape). */
        public DirectorInfo(String dinNumber, String fullName, String designation,
                            LocalDate appointmentDate, String directorStatus, String source) {
            this(dinNumber, fullName, designation, appointmentDate, directorStatus, source, null, null);
        }
    }
}
