package com.rttmt.modules.onboarding.service;

import com.rttmt.modules.onboarding.OnboardingSteps;
import com.rttmt.modules.onboarding.dto.request.ComplianceRequest;
import com.rttmt.modules.onboarding.dto.response.ComplianceResponse;
import com.rttmt.modules.onboarding.entity.MerchantOnboarding;
import com.rttmt.modules.onboarding.entity.MerchantOnboardingDetails;
import com.rttmt.modules.onboarding.entity.MerchantOnboardingStepProgress;
import com.rttmt.modules.onboarding.enums.FatcaCrsClassification;
import com.rttmt.modules.onboarding.enums.OnboardingStepStatus;
import com.rttmt.modules.onboarding.enums.PepStatus;
import com.rttmt.modules.onboarding.enums.TaxResidencyStatus;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingDetailsRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingStepProgressRepository;
import com.rttmt.modules.onboarding.service.security.PanEncryptionService;
import com.rttmt.modules.onboarding.service.validation.GrievancePhoneValidator;
import com.rttmt.modules.onboarding.service.validation.HttpsUrlValidator;
import com.rttmt.shared.exception.BusinessException;
import com.rttmt.shared.exception.ResourceNotFoundException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;

/**
 * Step 8 Compliance, Public Policies & Declarations. Reuses `merchant_onboarding_details`
 * + `OnboardingSteps` + `@Transactional` + `PESSIMISTIC_WRITE` + `@Version` +
 * `Clock` + `PanEncryptionService`. No separate table; no duplicate UBO.
 *
 * <p>Affirmative declarations NOT auto-accepted; missing != true; no fake
 * verification; no invented regulatory rules; applicant DECLARATION distinct
 * from actual screening/verification. Sensitive tax ids encrypted; never
 * logged; not exposed. Step8 (stage6) needs all mandatory fields + conditional
 * + declarations; on complete -> Step9 (`stageForStep(9)=6`); lifecycle status
 * NOT set SUBMITTED. No Step9 implementation. No new auth.
 */
@Service
public class ComplianceService {

    public static final int COMPLIANCE_STEP = OnboardingSteps.COMPLIANCE_STEP; // 8
    public static final String INVALID_DECLARATION = "INVALID_DECLARATION";
    public static final String CONDITIONAL_FIELD_REQUIRED = "CONDITIONAL_FIELD_REQUIRED";
    public static final String INVALID_GRIEVANCE_EMAIL = "INVALID_GRIEVANCE_EMAIL";
    public static final String INVALID_FIELD_LENGTH = "INVALID_FIELD_LENGTH";

    /** Must stay within VARBINARY(512) after AES-GCM IV+tag overhead. */
    private static final int MAX_SENSITIVE_ID_LENGTH = 100;

    private final MerchantOnboardingRepository onboardingRepository;
    private final MerchantOnboardingDetailsRepository detailsRepository;
    private final MerchantOnboardingStepProgressRepository progressRepository;
    private final PanEncryptionService panEncryptionService;
    private final Clock clock;
    private final String policyVersion;

    public ComplianceService(MerchantOnboardingRepository onboardingRepository,
                             MerchantOnboardingDetailsRepository detailsRepository,
                             MerchantOnboardingStepProgressRepository progressRepository,
                             PanEncryptionService panEncryptionService,
                             Clock clock,
                             @Value("${rttmt.compliance.policy-version:2026.1}") String policyVersion) {
        this.onboardingRepository = onboardingRepository;
        this.detailsRepository = detailsRepository;
        this.progressRepository = progressRepository;
        this.panEncryptionService = panEncryptionService;
        this.clock = clock;
        if (policyVersion == null || policyVersion.isBlank()) {
            throw new IllegalStateException("rttmt.compliance.policy-version must be configured; refusing to start.");
        }
        this.policyVersion = policyVersion.trim();
    }

    @Transactional
    public ComplianceResponse saveCompliance(String onboardingReference, ComplianceRequest request) {
        return apply(onboardingReference, request);
    }

    @Transactional
    public ComplianceResponse updateCompliance(String onboardingReference, ComplianceRequest request) {
        return apply(onboardingReference, request);
    }

    @Transactional(readOnly = true)
    public ComplianceResponse getCompliance(String onboardingReference) {
        MerchantOnboarding app = onboardingRepository.findByOnboardingReference(onboardingReference)
                .orElseThrow(() -> new ResourceNotFoundException("Onboarding application", onboardingReference));
        MerchantOnboardingDetails d = detailsRepository.findByOnboarding_Id(app.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Onboarding details", onboardingReference));
        return ComplianceResponse.from(d, currentStatus(app));
    }

    private ComplianceResponse apply(String onboardingReference, ComplianceRequest request) {
        MerchantOnboarding app = findEditable(onboardingReference);
        MerchantOnboardingDetails d = detailsRepository.findByOnboarding_Id(app.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Onboarding details", onboardingReference));

        validate(request);   // conditional + declarations; no invented rules

        // A. policy URLs (HTTPS; merchant-specific; trimmed)
        d.setRefundPolicyUrl(trim(request.refundPolicyUrl()));
        d.setTermsOfServiceUrl(trim(request.termsOfServiceUrl()));
        d.setPrivacyPolicyUrl(trim(request.privacyPolicyUrl()));

        // B. grievance contact
        d.setGrievanceEmail(trim(request.grievanceEmail()).toLowerCase());
        d.setGrievancePhone(GrievancePhoneValidator.require(request.grievancePhone())); // normalized; not logged

        // C. restricted activity declaration (affirmative; server timestamp + authoritative backend version)
        d.setRestrictedBusinessDeclaration(Boolean.TRUE.equals(request.restrictedBusinessDeclaration()));
        d.setRestrictedBusinessDeclarationAt(clock.instant());
        d.setRestrictedBusinessPolicyVersion(policyVersion);

        // D. PEP applicant declaration (not screening; not duplicate UBO)
        d.setPepStatus(request.pepStatus());
        d.setPepDetails(request.pepStatus() == PepStatus.NO ? null : trimOrNull(request.pepDetails())); // conditional; not logged
        d.setPepDeclarationAt(clock.instant());

        // E. tax residency
        d.setTaxResidency(request.taxResidency());
        if (request.taxResidency() == TaxResidencyStatus.OTHER) {
            d.setTaxResidencyCountry(trim(request.taxResidencyCountry()));
            d.setForeignTaxIdNumberEncrypted(encrypt(trim(request.foreignTaxIdNumber()))); // sensitive; encrypted; not logged; not returned
        } else {
            d.setTaxResidencyCountry(null);
            d.setForeignTaxIdNumberEncrypted(null);
        }

        // F. FATCA/CRS
        d.setFatcaCrsClassification(request.fatcaCrsClassification());
        if (request.fatcaCrsClassification() == FatcaCrsClassification.REPORTABLE_US
                || request.fatcaCrsClassification() == FatcaCrsClassification.REPORTABLE_OTHER) {
            d.setFatcaCrsGiinOrTinEncrypted(encrypt(trim(request.fatcaCrsGiinOrTin()))); // sensitive; encrypted; not logged; not returned
        } else {
            d.setFatcaCrsGiinOrTinEncrypted(null);
        }
        d.setFatcaSelfCertificationConfirmed(Boolean.TRUE.equals(request.fatcaSelfCertificationConfirmed())); // affirmative; not externally verified
        d.setFatcaCertificationAt(clock.instant());
        d.setFatcaPolicyVersion(policyVersion);

        // G. monitoring consent (explicit; not auto; not external credit check)
        d.setTransactionMonitoringConsent(Boolean.TRUE.equals(request.transactionMonitoringConsent()));
        d.setTransactionMonitoringConsentAt(clock.instant());
        d.setTransactionMonitoringPolicyVersion(policyVersion);

        // declaration/policy version + timestamp (backend-configured version; server Clock; not client-supplied)
        d.setComplianceVersion(policyVersion);
        d.setConsentTimestamp(clock.instant());

        detailsRepository.save(d);
        recomputeStep8Progress(app, d);
        return ComplianceResponse.from(d, currentStatus(app));
    }

    /** validate required + conditional + declarations; never auto-accept; never invent rules. */
    public void validate(ComplianceRequest r) {
        // A
        HttpsUrlValidator.validate(r.refundPolicyUrl(), "refundPolicyUrl");
        HttpsUrlValidator.validate(r.termsOfServiceUrl(), "termsOfServiceUrl");
        HttpsUrlValidator.validate(r.privacyPolicyUrl(), "privacyPolicyUrl");
        // B
        if (r.grievanceEmail() == null || !r.grievanceEmail().trim().matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")) {
            throw new BusinessException(INVALID_GRIEVANCE_EMAIL, "Invalid grievance email.", HttpStatus.BAD_REQUEST);
        }
        GrievancePhoneValidator.require(r.grievancePhone());
        // C
        if (!Boolean.TRUE.equals(r.restrictedBusinessDeclaration())) {
            throw new BusinessException(INVALID_DECLARATION, "Prohibited & restricted activity declaration must be actively confirmed.", HttpStatus.BAD_REQUEST);
        }
        // D PEP conditional
        if (r.pepStatus() == null) throw new BusinessException(CONDITIONAL_FIELD_REQUIRED, "PEP status is required.", HttpStatus.BAD_REQUEST);
        if ((r.pepStatus() == PepStatus.YES || r.pepStatus() == PepStatus.UNKNOWN) && isBlank(r.pepDetails())) {
            throw new BusinessException(CONDITIONAL_FIELD_REQUIRED, "PEP disclosure details are required.", HttpStatus.BAD_REQUEST);
        }
        // E tax conditional
        if (r.taxResidency() == null) throw new BusinessException(CONDITIONAL_FIELD_REQUIRED, "Tax residency is required.", HttpStatus.BAD_REQUEST);
        if (r.taxResidency() == TaxResidencyStatus.OTHER) {
            if (isBlank(r.taxResidencyCountry())) throw new BusinessException(CONDITIONAL_FIELD_REQUIRED, "Foreign country/jurisdiction is required.", HttpStatus.BAD_REQUEST);
            if (isBlank(r.foreignTaxIdNumber())) throw new BusinessException(CONDITIONAL_FIELD_REQUIRED, "Foreign tax ID is required.", HttpStatus.BAD_REQUEST);
        }
        // sensitive length guard (never echo the submitted value; keeps ciphertext within VARBINARY(512))
        if (r.foreignTaxIdNumber() != null && r.foreignTaxIdNumber().length() > MAX_SENSITIVE_ID_LENGTH) {
            throw new BusinessException(INVALID_FIELD_LENGTH, "Foreign tax identifier is too long.", HttpStatus.BAD_REQUEST);
        }
        // F FATCA/CRS
        if (r.fatcaCrsClassification() == null) throw new BusinessException(CONDITIONAL_FIELD_REQUIRED, "FATCA/CRS classification is required.", HttpStatus.BAD_REQUEST);
        if (r.fatcaCrsClassification() == FatcaCrsClassification.REPORTABLE_US || r.fatcaCrsClassification() == FatcaCrsClassification.REPORTABLE_OTHER) {
            if (isBlank(r.fatcaCrsGiinOrTin())) throw new BusinessException(CONDITIONAL_FIELD_REQUIRED, "GIIN or reporting TIN is required.", HttpStatus.BAD_REQUEST);
        }
        if (r.fatcaCrsGiinOrTin() != null && r.fatcaCrsGiinOrTin().length() > MAX_SENSITIVE_ID_LENGTH) {
            throw new BusinessException(INVALID_FIELD_LENGTH, "FATCA/CRS GIIN or TIN is too long.", HttpStatus.BAD_REQUEST);
        }
        if (!Boolean.TRUE.equals(r.fatcaSelfCertificationConfirmed())) {
            throw new BusinessException(INVALID_DECLARATION, "FATCA/CRS affirmative certification is required.", HttpStatus.BAD_REQUEST);
        }
        // G
        if (!Boolean.TRUE.equals(r.transactionMonitoringConsent())) {
            throw new BusinessException(INVALID_DECLARATION, "Transaction monitoring consent must be explicitly provided.", HttpStatus.BAD_REQUEST);
        }
        // Policy version is backend-configured; any legacy client-supplied value is ignored.
    }

    private void recomputeStep8Progress(MerchantOnboarding app, MerchantOnboardingDetails d) {
        boolean complete = isStep8Complete(d);
        MerchantOnboardingStepProgress progress = app.getStepProgress().stream()
                .filter(p -> p.getStepNumber() == COMPLIANCE_STEP).findFirst()
                .orElseGet(() -> {
                    MerchantOnboardingStepProgress p = new MerchantOnboardingStepProgress();
                    p.setOnboarding(app);
                    p.setStepNumber(COMPLIANCE_STEP);
                    app.getStepProgress().add(p);
                    return p;
                });
        if (complete) {
            progress.setStepStatus(OnboardingStepStatus.COMPLETED);
            progress.setCompletedAt(clock.instant());
            if (allPriorStepsComplete(app)) {
                // Progress to Step9 only when Steps 1-8 are genuinely complete.
                if (app.getCurrentStep() <= COMPLIANCE_STEP) {
                    app.setCurrentStep(OnboardingSteps.REVIEW_STEP);           // 9
                    app.setCurrentStage(OnboardingSteps.stageForStep(OnboardingSteps.REVIEW_STEP));
                }
            } else if (app.getCurrentStep() > COMPLIANCE_STEP) {
                // Never leave a stale currentStep at Step9 when earlier steps are incomplete.
                app.setCurrentStep(COMPLIANCE_STEP);                           // 8
                app.setCurrentStage(OnboardingSteps.stageForStep(COMPLIANCE_STEP));
            }
        } else {
            progress.setStepStatus(OnboardingStepStatus.IN_PROGRESS);
            progress.setCompletedAt(null);
            // Recalculate the boundary when Step8 becomes incomplete; do not skip earlier steps.
            if (app.getCurrentStep() > COMPLIANCE_STEP) {
                app.setCurrentStep(COMPLIANCE_STEP);                           // 8
                app.setCurrentStage(OnboardingSteps.stageForStep(COMPLIANCE_STEP));
            }
        }
        // lifecycle status NOT changed to SUBMITTED; kept separate
        onboardingRepository.save(app);
    }

    /** Steps 1-7 must be completed before Step8 may advance the application to Step9. */
    private boolean allPriorStepsComplete(MerchantOnboarding app) {
        for (int step = 1; step < COMPLIANCE_STEP; step++) {
            final int s = step;
            boolean done = app.getStepProgress().stream()
                    .anyMatch(p -> p.getStepNumber() == s && p.getStepStatus() == OnboardingStepStatus.COMPLETED);
            if (!done) return false;
        }
        return true;
    }

    /** Step8 complete only when all mandatory + conditional + declarations valid + persisted. */
    public boolean isStep8Complete(MerchantOnboardingDetails d) {
        return !isBlank(d.getRefundPolicyUrl()) && HttpsUrlValidator.isValidHttpsUrl(d.getRefundPolicyUrl())
                && !isBlank(d.getTermsOfServiceUrl()) && HttpsUrlValidator.isValidHttpsUrl(d.getTermsOfServiceUrl())
                && !isBlank(d.getPrivacyPolicyUrl()) && HttpsUrlValidator.isValidHttpsUrl(d.getPrivacyPolicyUrl())
                && !isBlank(d.getGrievanceEmail()) && d.getGrievanceEmail().matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")
                && !isBlank(d.getGrievancePhone())
                && d.isRestrictedBusinessDeclaration() && d.getRestrictedBusinessDeclarationAt() != null && !isBlank(d.getRestrictedBusinessPolicyVersion())
                && d.getPepStatus() != null
                && (d.getPepStatus() == PepStatus.NO || !isBlank(d.getPepDetails()))
                && d.getTaxResidency() != null
                && (d.getTaxResidency() != TaxResidencyStatus.OTHER
                    || (!isBlank(d.getTaxResidencyCountry()) && d.getForeignTaxIdNumberEncrypted() != null))
                && d.getFatcaCrsClassification() != null
                && ((d.getFatcaCrsClassification() != FatcaCrsClassification.REPORTABLE_US
                     && d.getFatcaCrsClassification() != FatcaCrsClassification.REPORTABLE_OTHER)
                    || d.getFatcaCrsGiinOrTinEncrypted() != null)
                && d.isFatcaSelfCertificationConfirmed() && d.getFatcaCertificationAt() != null && !isBlank(d.getFatcaPolicyVersion())
                && d.isTransactionMonitoringConsent() && d.getTransactionMonitoringConsentAt() != null && !isBlank(d.getTransactionMonitoringPolicyVersion())
                && !isBlank(d.getComplianceVersion()) && d.getConsentTimestamp() != null;
    }

    private String currentStatus(MerchantOnboarding app) {
        return app.getStepProgress().stream()
                .filter(p -> p.getStepNumber() == COMPLIANCE_STEP)
                .map(p -> p.getStepStatus().name()).findFirst().orElse("NOT_STARTED");
    }

    private byte[] encrypt(String sensitive) { return panEncryptionService.encrypt(sensitive); } // not logged

    private MerchantOnboarding findEditable(String onboardingReference) {
        MerchantOnboarding app = onboardingRepository.findByOnboardingReferenceForUpdate(onboardingReference) // PESSIMISTIC_WRITE
                .orElseThrow(() -> new ResourceNotFoundException("Onboarding application", onboardingReference));
        if (!app.isEditable()) {
            throw new BusinessException(OnboardingSteps.ONBOARDING_NOT_EDITABLE, "Application is not editable.", HttpStatus.CONFLICT);
        }
        return app;
    }

    private static boolean isBlank(String s) { return s == null || s.isBlank(); }
    private static String trim(String s) { return s == null ? null : s.trim(); }
    private static String trimOrNull(String s) { return s == null || s.isBlank() ? null : s.trim(); }
}
