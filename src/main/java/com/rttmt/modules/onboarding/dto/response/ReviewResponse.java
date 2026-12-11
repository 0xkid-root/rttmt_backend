package com.rttmt.modules.onboarding.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.rttmt.modules.document.dto.DocumentResponse;
import com.rttmt.modules.onboarding.entity.Address;
import com.rttmt.modules.onboarding.enums.BusinessCategory;
import com.rttmt.modules.onboarding.enums.BusinessEntityType;
import com.rttmt.modules.onboarding.enums.ExpectedMonthlyVolume;
import com.rttmt.modules.onboarding.enums.FatcaCrsClassification;
import com.rttmt.modules.onboarding.enums.OnboardingStatus;
import com.rttmt.modules.onboarding.enums.OnboardingStepStatus;
import com.rttmt.modules.onboarding.enums.PepStatus;
import com.rttmt.modules.onboarding.enums.RegistryVerificationStatus;
import com.rttmt.modules.onboarding.enums.TaxResidencyStatus;
import com.rttmt.modules.onboarding.enums.VerificationState;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * Step 9 consolidated review DTO. Dedicated; no JPA entity exposure; no OTP/
 * password/secret; no plaintext PAN/Aadhaar; no full bank account; no encrypted
 * DB value; no storage key/path; no file bytes; no fake verification; honest
 * `SIMULATED`/`UNAVAILABLE`; no mutation. Nullable fields explicit; `@JsonInclude(NON_NULL)`.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ReviewResponse(
        String onboardingReference,
        int currentStep,
        int currentStage,
        OnboardingStatus lifecycleStatus,
        Completion completion,
        Sections sections,
        FinalDeclarations finalDeclarations,
        List<StepProgressReview> stepProgress
) {
    public record Completion(int completedSteps, int totalSteps, boolean canSubmit, List<MissingItem> missingItems) {}
    public record MissingItem(int step, String label, String message) {}
    public record FinalDeclarations(
            boolean declarationAccepted, boolean authorizedSignatoryConfirmation,
            Instant declarationAcceptedAt, Instant authorizedSignatoryConfirmedAt, String declarationPolicyVersion) {}
    public record StepProgressReview(int stepNumber, OnboardingStepStatus stepStatus, Instant completedAt) {}

    public record Sections(
            AccountVerificationReview accountVerification,
            BusinessProfileReview businessProfile,
            CompanyDetailsReview companyDetails,
            BusinessAddressReview businessAddress,
            SignatoryKycReview signatoryKyc,
            KybDocumentsReview kybDocuments,
            SettlementBankReview settlementBank,
            CompliancePoliciesReview compliancePolicies
    ) {}

    public record AccountVerificationReview(
            String email, String mobile, boolean emailVerified, boolean mobileVerified,
            Instant emailVerifiedAt, Instant mobileVerifiedAt, String agreementConsentStatus) {} // no OTP/secret; agreementConsentStatus nullable (no backend field)

    public record BusinessProfileReview(
            String brandName, BusinessCategory businessCategory, String industrySubcategory, String websiteUrl,
            String mobileAppUrl, String businessDescription, ExpectedMonthlyVolume expectedMonthlyVolume, BigDecimal averageTransactionValue) {}

    public record CompanyDetailsReview(
            String legalEntityName, BusinessEntityType entityType, String cinOrLlpin, String entityPanMasked,
            String gstin, LocalDate incorporationDate, RegistryVerificationStatus registryVerificationStatus,
            String registryProvider, Instant registryVerifiedAt, String companyStatus) {} // no encrypted PAN

    public record BusinessAddressReview(Address registeredAddress, Address operatingAddress, boolean operatingAddressSame) {}

    public record SignatoryKycReview(
            String signatoryName, String designation, VerificationState kycStatus, VerificationState panVerificationStatus,
            VerificationState aadhaarVerificationStatus, String panMasked, String aadhaarMasked,
            String signatoryPanDocumentName, boolean requiredKycDocumentsPresent, List<DocumentResponse> documents) {}

    public record KybDocumentsReview(
            VerificationState corporateKybStatus, boolean certificateOfIncorporation, boolean moaAoa, boolean boardResolution,
            boolean companyPan, boolean gstRegistrationCertificate, List<DocumentResponse> kybDocuments,
            BeneficialOwnerSummary beneficialOwnerSummary, int numberOfDeclaredUbos, BigDecimal totalUboHolding,
            boolean noSingleIndividualHoldsThreshold, List<UboReview> ubos,
            /** Entity type the requirements below are evaluated for; null when not yet saved. */
            BusinessEntityType entityType,
            /**
             * True only for PRIVATE_LIMITED / PUBLIC_LIMITED. When false, the five
             * company-specific booleans above are not applicable and must not be
             * rendered as missing; use {@code documentRequirements} instead.
             */
            boolean companySpecificDocumentFlagsApplicable,
            /** Entity-specific requirements from the shared Step 6 matrix (required + optional, uploaded state). */
            List<DocumentRequirementReview> documentRequirements) {}
    public record DocumentRequirementReview(String documentType, String label, boolean required, boolean uploaded) {}
    public record BeneficialOwnerSummary(int numberOfDeclaredUbos, BigDecimal totalHolding, boolean noSingleIndividualHoldsThreshold) {}
    public record UboReview(Long id, String fullName, String panMasked, BigDecimal ownershipPercentage, boolean pep, Long directorId) {}

    public record SettlementBankReview(
            String bankName, String accountType, String accountNumberMasked, String ifsc, String branchName,
            String bankVerificationStatus, String bankVerificationProvider, String bankVerificationReference, Instant verifiedAt) {}

    public record CompliancePoliciesReview(
            PepStatus pepStatus, String pepDetails, boolean pepEnhancedReviewRequired, Instant pepDeclarationAt,
            TaxResidencyStatus taxResidency, String taxResidencyCountry,
            boolean hasForeignTaxId, String foreignTaxIdNumberMasked,
            String refundPolicyUrl, String termsOfServiceUrl, String privacyPolicyUrl,
            String grievanceEmail, String grievancePhone,
            FatcaCrsClassification fatcaCrsClassification,
            boolean hasFatcaCrsGiinOrTin, String fatcaCrsGiinOrTinMasked,
            boolean fatcaSelfCertificationConfirmed, Instant fatcaCertificationAt, String fatcaPolicyVersion,
            boolean restrictedBusinessDeclaration, Instant restrictedBusinessDeclarationAt, String restrictedBusinessPolicyVersion,
            boolean transactionMonitoringConsent, Instant transactionMonitoringConsentAt, String transactionMonitoringPolicyVersion,
            String complianceVersion, Instant consentTimestamp, boolean externallyVerified) {} // no encrypted/plaintext tax ids
}
