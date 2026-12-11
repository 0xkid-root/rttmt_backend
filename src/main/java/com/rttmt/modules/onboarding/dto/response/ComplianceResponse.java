package com.rttmt.modules.onboarding.dto.response;

import com.rttmt.modules.onboarding.entity.MerchantOnboardingDetails;
import com.rttmt.modules.onboarding.enums.FatcaCrsClassification;
import com.rttmt.modules.onboarding.enums.PepStatus;
import com.rttmt.modules.onboarding.enums.TaxResidencyStatus;

import java.time.Instant;

/**
 * Step 8 response. Reload saved values. Sensitive tax identifiers NOT returned
 * full; masked + presence flag; nothing sensitive logged. No fake verification
 * state. No Step9. `consentTimestamp` + policy versions + timestamps persisted.
 */
public record ComplianceResponse(
        String refundPolicyUrl,
        String termsOfServiceUrl,
        String privacyPolicyUrl,
        String grievanceEmail,
        String grievancePhone,

        boolean restrictedBusinessDeclaration,
        Instant restrictedBusinessDeclarationAt,
        String restrictedBusinessPolicyVersion,

        PepStatus pepStatus,
        String pepDetails,                       // applicant disclosure; not screening; not logged
        boolean pepEnhancedReviewRequired,       // true only for UNKNOWN (Pending Inquiry); never verified/cleared
        Instant pepDeclarationAt,

        TaxResidencyStatus taxResidency,
        String taxResidencyCountry,
        boolean hasForeignTaxId,
        String foreignTaxIdNumberMasked,         // masked; full not returned

        FatcaCrsClassification fatcaCrsClassification,
        boolean hasFatcaCrsGiinOrTin,
        String fatcaCrsGiinOrTinMasked,          // masked; full not returned
        boolean fatcaSelfCertificationConfirmed,
        Instant fatcaCertificationAt,
        String fatcaPolicyVersion,
        boolean externallyVerified,              // always false; no external FATCA/CRS verification

        boolean transactionMonitoringConsent,
        Instant transactionMonitoringConsentAt,
        String transactionMonitoringPolicyVersion,

        String complianceVersion,
        Instant consentTimestamp,
        String step8Status
) {
    public static ComplianceResponse from(MerchantOnboardingDetails d, String step8Status) {
        return new ComplianceResponse(
                d.getRefundPolicyUrl(), d.getTermsOfServiceUrl(), d.getPrivacyPolicyUrl(),
                d.getGrievanceEmail(), d.getGrievancePhone(),
                d.isRestrictedBusinessDeclaration(), d.getRestrictedBusinessDeclarationAt(), d.getRestrictedBusinessPolicyVersion(),
                d.getPepStatus(), d.getPepDetails(), d.getPepStatus() == PepStatus.UNKNOWN, d.getPepDeclarationAt(),
                d.getTaxResidency(), d.getTaxResidencyCountry(),
                d.getForeignTaxIdNumberEncrypted() != null, maskTax(d, true),
                d.getFatcaCrsClassification(),
                d.getFatcaCrsGiinOrTinEncrypted() != null, maskTax(d, false),
                d.isFatcaSelfCertificationConfirmed(), d.getFatcaCertificationAt(), d.getFatcaPolicyVersion(), false,
                d.isTransactionMonitoringConsent(), d.getTransactionMonitoringConsentAt(), d.getTransactionMonitoringPolicyVersion(),
                d.getComplianceVersion(), d.getConsentTimestamp(), step8Status);
    }

    private static String maskTax(MerchantOnboardingDetails d, boolean foreign) {
        byte[] enc = foreign ? d.getForeignTaxIdNumberEncrypted() : d.getFatcaCrsGiinOrTinEncrypted();
        return enc != null && enc.length > 0 ? "****" : null;   // never expose full
    }
}
