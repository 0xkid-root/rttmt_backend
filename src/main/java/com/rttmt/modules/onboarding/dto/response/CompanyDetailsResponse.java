package com.rttmt.modules.onboarding.dto.response;

import com.rttmt.modules.onboarding.enums.BusinessEntityType;
import com.rttmt.modules.onboarding.enums.RegistryVerificationStatus;
import com.rttmt.modules.onboarding.entity.MerchantOnboardingDetails;
import com.rttmt.modules.onboarding.entity.MerchantOnboardingDirector;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/** Step 3 response. No entity exposure. Company PAN masked; never returned. */
public record CompanyDetailsResponse(
        String onboardingReference,
        BusinessEntityType entityType,
        String cinNumber,
        String legalEntityName,
        LocalDate incorporationDate,
        String companyPanMasked,            // never full PAN
        String gstin,
        RegistryVerificationStatus registryVerificationStatus,
        String companyStatus,
        String registryProvider,
        Instant registryVerifiedAt,
        List<DirectorResponse> directors,
        boolean completed
) {
    public CompanyDetailsResponse withCompleted(boolean completed) {
        return new CompanyDetailsResponse(onboardingReference, entityType, cinNumber, legalEntityName, incorporationDate,
                companyPanMasked, gstin, registryVerificationStatus, companyStatus, registryProvider, registryVerifiedAt,
                directors, completed);
    }

    public static CompanyDetailsResponse from(String onboardingReference, MerchantOnboardingDetails d,
                                              List<MerchantOnboardingDirector> directors) {
        List<DirectorResponse> dirs = directors == null ? List.of()
                : directors.stream().map(DirectorResponse::from).toList();
        if (d == null) {
            return new CompanyDetailsResponse(onboardingReference, null, null, null, null, null, null, null, null, null, null, dirs, false);
        }
        return new CompanyDetailsResponse(onboardingReference, d.getEntityType(), d.getCinNumber(), d.getLegalEntityName(),
                d.getIncorporationDate(), maskPan(d), d.getGstin(), d.getRegistryVerificationStatus(), d.getCompanyStatus(),
                d.getRegistryProvider(), d.getRegistryVerifiedAt(), dirs, false);
    }

    /** Mask PAN; full PAN never returned. */
    static String maskPan(MerchantOnboardingDetails d) {
        // we don't decrypt for response; always masked
        return d.getCompanyPanEncrypted() != null && d.getCompanyPanEncrypted().length > 0 ? "XXXXXXXXX" : null;
    }

    /** @param no sensitive PAN/Aadhaar */
    public record DirectorResponse(
            String dinNumber,
            String fullName,
            String designation,
            LocalDate appointmentDate,
            String directorStatus,
            String source,
            Instant retrievedAt
    ) {
        static DirectorResponse from(MerchantOnboardingDirector d) {
            return new DirectorResponse(d.getDinNumber(), d.getFullName(), d.getDesignation(), d.getAppointmentDate(),
                    d.getDirectorStatus(), d.getSource(), d.getRetrievedAt());
        }
    }
}
