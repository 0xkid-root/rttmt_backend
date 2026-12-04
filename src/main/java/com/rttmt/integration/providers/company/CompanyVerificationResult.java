package com.rttmt.integration.providers.company;

import java.time.LocalDate;
import java.util.List;

/**
 * Structured, vendor-neutral company verification result. NOT raw provider
 * response. No invented records. Verification status distinct from
 * applicant-entered data. No sensitive IDs beyond what provider returns.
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
        String message
) {
    public CompanyVerificationResult {
        directors = directors == null ? List.of() : directors;
    }

    public static CompanyVerificationResult unavailable(String provider, String message) {
        return new CompanyVerificationResult(false, false, provider, null, null, null, null, null, null,
                List.of(), "UNAVAILABLE", message);
    }

    /** @param fullName, din, designation, appointmentDate, status, source */
    public record DirectorInfo(
            String dinNumber,
            String fullName,
            String designation,
            LocalDate appointmentDate,
            String directorStatus,
            String source
    ) {
    }
}
