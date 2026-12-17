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
        BusinessEntityType entityType,          // merchant-submitted
        String cinNumber,
        String legalEntityName,
        LocalDate incorporationDate,
        String companyPanMasked,                // never full PAN
        GstinDetailsResponse gstinDetails,     // nested persisted GSTIN verification; null if not verified
        RegistryVerificationStatus registryVerificationStatus,
        String companyStatus,                   // provider operational status; separate from verification outcome
        String registryProvider,
        Instant registryVerifiedAt,
        String registryVerificationReference,   // provider verify_id; nullable; never a credential
        // ---- CrimeScan provider-returned (additive; distinct from merchant-submitted; never secrets) ----
        String companyRegistrationNumber,
        String companyCategory,
        String classOfCompany,
        String companySubCategory,
        String companyEmail,
        LocalDate lastBalanceSheetDate,
        LocalDate lastAgmDate,
        String authorisedCapital,
        String paidUpCapital,
        String industry,
        String providerEntityType,
        List<DirectorResponse> directors,
        boolean completed
) {
    public CompanyDetailsResponse withCompleted(boolean completed) {
        return new CompanyDetailsResponse(onboardingReference, entityType, cinNumber, legalEntityName, incorporationDate,
                companyPanMasked, gstinDetails, registryVerificationStatus, companyStatus, registryProvider, registryVerifiedAt,
                registryVerificationReference, companyRegistrationNumber, companyCategory, classOfCompany,
                companySubCategory, companyEmail, lastBalanceSheetDate, lastAgmDate, authorisedCapital, paidUpCapital,
                industry, providerEntityType, directors, completed);
    }

    public static CompanyDetailsResponse from(String onboardingReference, MerchantOnboardingDetails d,
                                               List<MerchantOnboardingDirector> directors) {
        List<DirectorResponse> dirs = directors == null ? List.of()
                : directors.stream().map(DirectorResponse::from).toList();
        if (d == null) {
            return new CompanyDetailsResponse(onboardingReference,
                    null, null, null, null, null, null, null, null, null, null, null, // core fields null
                    null, null, null, null, null, null, null, null, null, null, null, // provider fields null
                    dirs, false);
        }
        return new CompanyDetailsResponse(onboardingReference, d.getEntityType(), d.getCinNumber(), d.getLegalEntityName(),
                d.getIncorporationDate(), maskPan(d), GstinDetailsResponse.from(d), d.getRegistryVerificationStatus(), d.getCompanyStatus(),
                d.getRegistryProvider(), d.getRegistryVerifiedAt(), d.getRegistryVerificationReference(),
                d.getCompanyRegistrationNumber(), d.getCompanyCategory(), d.getClassOfCompany(), d.getCompanySubCategory(),
                d.getCompanyEmail(), d.getLastBalanceSheetDate(), d.getLastAgmDate(), d.getAuthorisedCapital(),
                d.getPaidUpCapital(), d.getIndustry(), d.getProviderEntityType(), dirs, false);
    }

    /** Mask PAN; full PAN never returned. */
    static String maskPan(MerchantOnboardingDetails d) {
        // we don't decrypt for response; always masked
        return d.getCompanyPanEncrypted() != null && d.getCompanyPanEncrypted().length > 0 ? "XXXXXXXXX" : null;
    }

    /** @param no sensitive PAN/Aadhaar; no invented disqualification/DIN values */
    public record DirectorResponse(
            String dinNumber,
            String fullName,
            String designation,
            LocalDate appointmentDate,
            String directorStatus,
            String source,
            Instant retrievedAt,
            String disqualified1642,   // raw provider; null if missing; NOT defaulted to false/"No"
            String dinDeactivated      // raw provider; null if missing; NOT defaulted to false/"No"
    ) {
        static DirectorResponse from(MerchantOnboardingDirector d) {
            return new DirectorResponse(d.getDinNumber(), d.getFullName(), d.getDesignation(), d.getAppointmentDate(),
                    d.getDirectorStatus(), d.getSource(), d.getRetrievedAt(), d.getDisqualified1642(), d.getDinDeactivated());
        }
    }
}
