package com.rttmt.modules.onboarding.service;

import com.rttmt.modules.document.dto.DocumentResponse;
import com.rttmt.modules.document.entity.MerchantOnboardingDocument;
import com.rttmt.modules.document.enums.DocumentType;
import com.rttmt.modules.document.enums.DocumentUploadStatus;
import com.rttmt.modules.document.repository.MerchantOnboardingDocumentRepository;
import com.rttmt.modules.document.validation.SignatoryDocumentPolicy;
import com.rttmt.modules.onboarding.OnboardingSteps;
import com.rttmt.modules.onboarding.dto.request.SubmitRequest;
import com.rttmt.modules.onboarding.dto.response.ReviewResponse;
import com.rttmt.modules.onboarding.dto.response.SubmitResponse;
import com.rttmt.modules.onboarding.entity.Address;
import com.rttmt.modules.onboarding.entity.BankDetails;
import com.rttmt.modules.onboarding.entity.MerchantOnboarding;
import com.rttmt.modules.onboarding.entity.MerchantOnboardingDetails;
import com.rttmt.modules.onboarding.entity.MerchantOnboardingSignatory;
import com.rttmt.modules.onboarding.entity.MerchantOnboardingStepProgress;
import com.rttmt.modules.onboarding.entity.MerchantOnboardingUBO;
import com.rttmt.modules.onboarding.enums.OnboardingStatus;
import com.rttmt.modules.onboarding.enums.OnboardingStepStatus;
import com.rttmt.modules.onboarding.enums.BusinessEntityType;
import com.rttmt.modules.onboarding.enums.VerificationState;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingDetailsRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingStepProgressRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingSignatoryRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingUBORepository;
import com.rttmt.modules.onboarding.bank.BankAccountMasking;
import com.rttmt.modules.onboarding.service.kyb.KybDocumentRequirements;
import com.rttmt.modules.onboarding.service.validation.PanMasking;
import com.rttmt.shared.exception.BusinessException;
import com.rttmt.shared.exception.ResourceNotFoundException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Step 9 Review & Submit. Read-only consolidated review + final transactional
 * submission. Reuses Steps1–8 entities/repos + `OnboardingSteps` +
 * `OnboardingStatus` + `merchant_onboarding_step_progress` + `@Transactional` +
 * `PESSIMISTIC_WRITE` + `@Version` + `Clock` + `DocumentResponse` + masking +
 * `PanEncryptionService` (not exposing encrypted). No rewrite Steps1–8; no
 * second validation ruleset; no duplicate storage; no Step10.
 *
 * <p>GET does NOT mutate. POST rechecks lifecycle + Steps1–8 + docs + progress +
 * signatory + both declarations under lock; atomic; server timestamps; not
 * trusting client; no `SUBMITTED` before; already-submitted safe; concurrency.
 */
@Service
public class OnboardingReviewService {

    public static final int REVIEW_STEP = OnboardingSteps.REVIEW_STEP; // 9
    public static final String ALREADY_SUBMITTED = "ALREADY_SUBMITTED";
    public static final String INVALID_LIFECYCLE = "INVALID_LIFECYCLE";
    public static final String SUBMISSION_INCOMPLETE = "SUBMISSION_INCOMPLETE";
    public static final String MISSING_DECLARATION = "MISSING_DECLARATION";
    public static final String SIGNATORY_INCONSISTENT = "SIGNATORY_INCONSISTENT";

    private static final List<String> STEP_LABELS = List.of(
            "Account & Security Credentials", "Commercial Profile & Forecasts", "Entity Legal Details & Address",
            "Business Address", "Signatory KYC", "Corporate KYB", "Settlement Account", "Compliance & Policies", "Statutory Final Declarations");

    private final MerchantOnboardingRepository onboardingRepository;
    private final MerchantOnboardingDetailsRepository detailsRepository;
    private final MerchantOnboardingSignatoryRepository signatoryRepository;
    private final MerchantOnboardingUBORepository uboRepository;
    private final MerchantOnboardingDocumentRepository documentRepository;
    private final MerchantOnboardingStepProgressRepository progressRepository;
    private final ComplianceService complianceService;
    private final Clock clock;

    public OnboardingReviewService(MerchantOnboardingRepository onboardingRepository,
                                   MerchantOnboardingDetailsRepository detailsRepository,
                                   MerchantOnboardingSignatoryRepository signatoryRepository,
                                   MerchantOnboardingUBORepository uboRepository,
                                   MerchantOnboardingDocumentRepository documentRepository,
                                   MerchantOnboardingStepProgressRepository progressRepository,
                                   ComplianceService complianceService,
                                   Clock clock) {
        this.onboardingRepository = onboardingRepository;
        this.detailsRepository = detailsRepository;
        this.signatoryRepository = signatoryRepository;
        this.uboRepository = uboRepository;
        this.documentRepository = documentRepository;
        this.progressRepository = progressRepository;
        this.complianceService = complianceService;
        this.clock = clock;
    }

    // ----------------------------------------------------------- GET review

    @Transactional(readOnly = true)
    public ReviewResponse getReview(String onboardingReference) {
        MerchantOnboarding app = onboardingRepository.findByOnboardingReference(onboardingReference)
                .orElseThrow(() -> new ResourceNotFoundException("Onboarding application", onboardingReference));
        MerchantOnboardingDetails d = detailsRepository.findByOnboarding_Id(app.getId()).orElse(null);
        List<MerchantOnboardingDocument> docs = documentRepository.findByOnboarding_Id(app.getId());
        List<MerchantOnboardingUBO> ubos = uboRepository.findByOnboarding_Id(app.getId());
        MerchantOnboardingSignatory s = signatoryRepository.findByOnboarding_Id(app.getId()).orElse(null);
        List<MerchantOnboardingStepProgress> progress = app.getStepProgress();

        List<ReviewResponse.MissingItem> missing = computeMissing(app, d, docs, ubos, s, progress);
        boolean canSubmit = app.isEditable() && app.getStatus() != OnboardingStatus.SUBMITTED && baseComplete(app, d, docs, ubos, s, progress);
        int completed = (int) progress.stream().filter(p -> p.getStepStatus() == OnboardingStepStatus.COMPLETED).count();

        return new ReviewResponse(
                app.getOnboardingReference(), app.getCurrentStep(), app.getCurrentStage(), app.getStatus(),
                new ReviewResponse.Completion(completed, OnboardingSteps.TOTAL_STEPS, canSubmit, missing),
                buildSections(app, d, docs, ubos, s),
                new ReviewResponse.FinalDeclarations(app.isDeclarationAccepted(), app.isAuthorizedSignatoryConfirmation(),
                        app.getDeclarationAcceptedAt(), app.getAuthorizedSignatoryConfirmedAt(), app.getDeclarationPolicyVersion()),
                progress.stream().sorted((a, b) -> Integer.compare(a.getStepNumber(), b.getStepNumber()))
                        .map(p -> new ReviewResponse.StepProgressReview(p.getStepNumber(), p.getStepStatus(), p.getCompletedAt())).toList());
    }

    // ----------------------------------------------------------- POST submit

    @Transactional
    public SubmitResponse submit(String onboardingReference, SubmitRequest request) {
        // 1. find + lock; 2. recheck lifecycle
        MerchantOnboarding app = onboardingRepository.findByOnboardingReferenceForUpdate(onboardingReference) // PESSIMISTIC_WRITE
                .orElseThrow(() -> new ResourceNotFoundException("Onboarding application", onboardingReference));

        if (app.getStatus() == OnboardingStatus.SUBMITTED) {           // idempotent; no duplicate; submittedAt NOT reset
            return toResponse(app, true);
        }
        if (!app.isEditable()) {                                       // existing lifecycle rules
            throw new BusinessException(INVALID_LIFECYCLE, "Application is not editable in its current status.", HttpStatus.CONFLICT);
        }
        // 3. both declarations explicitly accepted (not preselected/auto; @Valid also; missing != true)
        if (!Boolean.TRUE.equals(request.declarationAccepted()) || !Boolean.TRUE.equals(request.authorizedSignatoryConfirmation())) {
            throw new BusinessException(MISSING_DECLARATION, "Both final declarations must be explicitly accepted.", HttpStatus.BAD_REQUEST);
        }

        MerchantOnboardingDetails d = detailsRepository.findByOnboarding_Id(app.getId()).orElse(null);
        List<MerchantOnboardingDocument> docs = documentRepository.findByOnboarding_Id(app.getId());
        List<MerchantOnboardingUBO> ubos = uboRepository.findByOnboarding_Id(app.getId());
        MerchantOnboardingSignatory s = signatoryRepository.findByOnboarding_Id(app.getId()).orElse(null);
        List<MerchantOnboardingStepProgress> progress = app.getStepProgress();

        // 4-8. recheck all Steps1-8 + progress + docs + signatory consistency; no silent skip; no invented verification
        List<ReviewResponse.MissingItem> blockers = computeMissing(app, d, docs, ubos, s, progress).stream()
                .filter(m -> m.step() < REVIEW_STEP).toList();
        if (!blockers.isEmpty()) {
            throw new BusinessException(SUBMISSION_INCOMPLETE, "Application incomplete; cannot submit.", HttpStatus.BAD_REQUEST);
        }
        validateProgress1to8(progress);
        requireConsistentSignatory(app, s);

        Instant now = clock.instant();
        String policyVersion = d != null ? d.getComplianceVersion() : null; // applicable declaration/policy version; derived

        // 9. persist final declarations + server timestamps + version
        app.setDeclarationAccepted(true);
        app.setAuthorizedSignatoryConfirmation(true);
        app.setDeclarationAcceptedAt(now);
        app.setAuthorizedSignatoryConfirmedAt(now);
        app.setDeclarationPolicyVersion(policyVersion);

        // Step9 progress (separate from lifecycle)
        MerchantOnboardingStepProgress p9 = progress.stream().filter(p -> p.getStepNumber() == REVIEW_STEP).findFirst()
                .orElseGet(() -> { MerchantOnboardingStepProgress p = new MerchantOnboardingStepProgress(); p.setOnboarding(app); p.setStepNumber(REVIEW_STEP); app.getStepProgress().add(p); return p; });
        p9.setStepStatus(OnboardingStepStatus.COMPLETED);
        p9.setCompletedAt(now);

        // 11-12. lifecycle SUBMITTED + submission timestamp; atomic; not currentStep==9 alone
        app.setStatus(OnboardingStatus.SUBMITTED);
        app.setSubmittedAt(now);
        app.setCurrentStep(REVIEW_STEP);                                // 9
        app.setCurrentStage(OnboardingSteps.stageForStep(REVIEW_STEP)); // 6 (existing mapping; not hardcoded new)
        onboardingRepository.save(app);                                 // 13. commit atomically (@Transactional + @Version)
        return toResponse(app, false);
    }

    // ----------------------------------------------------------- validation

    private boolean baseComplete(MerchantOnboarding app, MerchantOnboardingDetails d, List<MerchantOnboardingDocument> docs,
                                 List<MerchantOnboardingUBO> ubos, MerchantOnboardingSignatory s, List<MerchantOnboardingStepProgress> progress) {
        return computeMissing(app, d, docs, ubos, s, progress).stream().noneMatch(m -> m.step() < REVIEW_STEP);
    }

    public List<ReviewResponse.MissingItem> computeMissing(MerchantOnboarding app, MerchantOnboardingDetails d,
                                                           List<MerchantOnboardingDocument> docs, List<MerchantOnboardingUBO> ubos,
                                                           MerchantOnboardingSignatory s, List<MerchantOnboardingStepProgress> progress) {
        List<ReviewResponse.MissingItem> m = new ArrayList<>();
        // reuse existing progress + recheck actual data; honest; no fake verified
        if (!stepCompleted(progress, 1) || app.getEmailVerifiedAt() == null || app.getMobileVerifiedAt() == null || isBlank(app.getEmail()) || isBlank(app.getMobile()))
            m.add(missing(1, "Account verification is incomplete"));
        if (!stepCompleted(progress, 2) || d == null || isBlank(d.getBusinessOperatingName()) || d.getBusinessCategory() == null
                || isBlank(d.getBusinessSubcategory()) || isBlank(d.getBusinessDescription()) || d.getExpectedMonthlyVolume() == null
                || d.getAverageTransactionValue() == null)
            m.add(missing(2, "Business profile is incomplete"));
        if (!stepCompleted(progress, 3) || d == null || isBlank(d.getLegalEntityName()) || d.getEntityType() == null
                || d.getCompanyPanEncrypted() == null
                || (d.getEntityType().isCinRequired() && isBlank(d.getCinNumber())))
            m.add(missing(3, "Company details are incomplete"));
        if (!stepCompleted(progress, 4) || d == null || d.getRegisteredAddress() == null || !addressOk(d.getRegisteredAddress())
                || d.getOperatingAddress() == null || !addressOk(d.getOperatingAddress()))
            m.add(missing(4, "Business address is incomplete"));
        if (!stepCompleted(progress, 5) || s == null || isBlank(s.getFullName()) || isBlank(s.getDesignation())
                || s.getPanNumberEncrypted() == null || !kycDocsPresent(docs, s.getId()) || s.getKycStatus() == VerificationState.FAILED)
            m.add(missing(5, "Signatory KYC documents are incomplete"));
        if (!stepCompleted(progress, 6) || d == null || !kybDocsPresent(docs, d) || !uboSatisfied(app, d, ubos))
            m.add(missing(6, "KYB documents / UBO declaration are incomplete"));
        if (!stepCompleted(progress, 7) || d == null || d.getBankDetails() == null || !bankOk(d.getBankDetails()))
            m.add(missing(7, "Settlement bank details are incomplete"));
        if (!stepCompleted(progress, 8) || d == null || !complianceService.isStep8Complete(d))
            m.add(missing(8, "Compliance declarations are incomplete"));
        // Step9 final declarations not preselected/auto; not a Steps1-8 blocker for GET canSubmit; enforced by POST
        return m;
    }

    private void validateProgress1to8(List<MerchantOnboardingStepProgress> progress) {
        for (int step = 1; step <= OnboardingSteps.COMPLIANCE_STEP; step++) {
            if (!stepCompleted(progress, step)) {
                throw new BusinessException(SUBMISSION_INCOMPLETE, "Step " + step + " is not complete.", HttpStatus.BAD_REQUEST);
            }
        }
    }

    private void requireConsistentSignatory(MerchantOnboarding app, MerchantOnboardingSignatory s) {
        if (s == null || s.getOnboarding() == null || !app.getId().equals(s.getOnboarding().getId())
                || isBlank(s.getFullName()) || isBlank(s.getDesignation())) {
            throw new BusinessException(SIGNATORY_INCONSISTENT, "Authorized signatory is missing or inconsistent.", HttpStatus.BAD_REQUEST);
        }
    }

    // ----------------------------------------------------------- sections

    private ReviewResponse.Sections buildSections(MerchantOnboarding app, MerchantOnboardingDetails d,
                                                  List<MerchantOnboardingDocument> docs, List<MerchantOnboardingUBO> ubos,
                                                  MerchantOnboardingSignatory s) {
        boolean noSingle = d != null && d.isNoSingleIndividualHoldsThreshold();
        BigDecimal total = ubos.stream().map(MerchantOnboardingUBO::getOwnershipPercentage).reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, RoundingMode.HALF_UP);
        List<ReviewResponse.UboReview> uboReviews = ubos.stream().map(u -> new ReviewResponse.UboReview(
                u.getId(), u.getFullName(), PanMasking.MASKED, u.getOwnershipPercentage(), u.isPep(), u.getDirector() != null ? u.getDirector().getId() : null)).toList();
        List<DocumentResponse> kycDocs = docs.stream().filter(x -> Arrays.stream(DocumentType.SIGNATORY_KYC_TYPES).anyMatch(t -> t.name().equals(x.getDocumentType()))).map(DocumentResponse::from).toList();
        java.util.Set<DocumentType> allowedKyb = (d != null && d.getEntityType() != null)
                ? KybDocumentRequirements.allowedDocuments(d.getEntityType()) : java.util.Set.of();
        List<DocumentResponse> kybDocs = docs.stream().filter(x -> {
            DocumentType t = DocumentType.from(x.getDocumentType());
            if (t == null || !t.isKyb()) return false;
            return allowedKyb.isEmpty() || allowedKyb.contains(t);
        }).map(DocumentResponse::from).toList();

        String panDocName = docs.stream().filter(x -> DocumentType.SIGNATORY_PAN.name().equals(x.getDocumentType()))
                .map(MerchantOnboardingDocument::getOriginalFilename).findFirst().orElse(null); // metadata only; no path

        BankDetails bank = d != null ? d.getBankDetails() : null;

        BusinessEntityType entityType = d != null ? d.getEntityType() : null;
        boolean gstRegistered = d != null && d.getGstin() != null && !d.getGstin().isBlank();
        List<ReviewResponse.DocumentRequirementReview> kybRequirements =
                KybDocumentRequirements.forEntity(entityType).stream()
                        .map(r -> new ReviewResponse.DocumentRequirementReview(
                                r.type().name(), KybDocumentRequirements.label(r.type()),
                                r.isRequired(gstRegistered), has(docs, r.type())))
                        .toList();
        boolean companySpecificDocumentFlagsApplicable =
                entityType == BusinessEntityType.PRIVATE_LIMITED || entityType == BusinessEntityType.PUBLIC_LIMITED;

        return new ReviewResponse.Sections(
                new ReviewResponse.AccountVerificationReview(app.getEmail(), app.getMobile(), app.getEmailVerifiedAt() != null,
                        app.getMobileVerifiedAt() != null, app.getEmailVerifiedAt(), app.getMobileVerifiedAt(), null), // no OTP/secret; no backend agreeToTerms
                d == null ? null : new ReviewResponse.BusinessProfileReview(d.getBusinessOperatingName(), d.getBusinessCategory(),
                        d.getBusinessSubcategory(), d.getWebsiteUrl(), d.getMobileAppUrl(), d.getBusinessDescription(),
                        d.getExpectedMonthlyVolume(), d.getAverageTransactionValue()),
                d == null ? null : new ReviewResponse.CompanyDetailsReview(d.getLegalEntityName(), d.getEntityType(), d.getCinNumber(),
                        d.getCompanyPanEncrypted() != null ? PanMasking.MASKED : null, d.getGstin(), d.getIncorporationDate(),
                        d.getRegistryVerificationStatus(), d.getRegistryProvider(), d.getRegistryVerifiedAt(), d.getCompanyStatus()), // no encrypted PAN
                d == null ? null : new ReviewResponse.BusinessAddressReview(d.getRegisteredAddress(), d.getOperatingAddress(), d.isOperatingAddressSame()),
                s == null ? null : new ReviewResponse.SignatoryKycReview(s.getFullName(), s.getDesignation(), s.getKycStatus(),
                        s.getPanVerificationStatus(), s.getAadhaarVerificationStatus(),
                        s.getPanNumberEncrypted() != null ? PanMasking.MASKED : null, s.getAadhaarMasked(), panDocName, kycDocsPresent(docs, s == null ? null : s.getId()), kycDocs),
                new ReviewResponse.KybDocumentsReview(VerificationState.UNAVAILABLE, has(docs, DocumentType.COMPANY_CERTIFICATE_OF_INCORPORATION),
                        has(docs, DocumentType.COMPANY_MOA_AOA), has(docs, DocumentType.BOARD_RESOLUTION_AUTHORIZED_SIGNATORY),
                        has(docs, DocumentType.COMPANY_PAN), has(docs, DocumentType.COMPANY_GST_REGISTRATION), kybDocs,
                        new ReviewResponse.BeneficialOwnerSummary(ubos.size(), total, noSingle), ubos.size(), total, noSingle, uboReviews,
                        entityType, companySpecificDocumentFlagsApplicable, kybRequirements),
                bank == null ? null : new ReviewResponse.SettlementBankReview(bank.getBankName(), bank.getBankAccountType(),
                        BankAccountMasking.mask(bank.getBankAccountNumber()), bank.getBankIfsc(), bank.getBankBranchName(), // masked; no full
                        bank.getBankVerificationStatus(), bank.getBankVerificationProvider(), bank.getBankVerificationReference(), bank.getBankVerifiedAt()), // honest provider status
                d == null ? null : new ReviewResponse.CompliancePoliciesReview(
                        d.getPepStatus(), d.getPepDetails(), d.getPepStatus() == com.rttmt.modules.onboarding.enums.PepStatus.UNKNOWN,
                        d.getPepDeclarationAt(),
                        d.getTaxResidency(), d.getTaxResidencyCountry(),
                        d.getForeignTaxIdNumberEncrypted() != null, maskEncrypted(d.getForeignTaxIdNumberEncrypted()),
                        d.getRefundPolicyUrl(), d.getTermsOfServiceUrl(), d.getPrivacyPolicyUrl(),
                        d.getGrievanceEmail(), d.getGrievancePhone(),
                        d.getFatcaCrsClassification(),
                        d.getFatcaCrsGiinOrTinEncrypted() != null, maskEncrypted(d.getFatcaCrsGiinOrTinEncrypted()),
                        d.isFatcaSelfCertificationConfirmed(), d.getFatcaCertificationAt(), d.getFatcaPolicyVersion(),
                        d.isRestrictedBusinessDeclaration(), d.getRestrictedBusinessDeclarationAt(), d.getRestrictedBusinessPolicyVersion(),
                        d.isTransactionMonitoringConsent(), d.getTransactionMonitoringConsentAt(), d.getTransactionMonitoringPolicyVersion(),
                        d.getComplianceVersion(), d.getConsentTimestamp(), false)); // masked only; no encrypted/plaintext tax ids; no external verification
    }

    // ----------------------------------------------------------- helpers

    private boolean uboSatisfied(MerchantOnboarding app, MerchantOnboardingDetails d, List<MerchantOnboardingUBO> ubos) {
        if (d != null && d.getEntityType() == BusinessEntityType.SOLE_PROPRIETORSHIP) {
            return true;   // UBO N/A; verified signatory represents the sole beneficial owner
        }
        boolean noSingle = d != null && d.isNoSingleIndividualHoldsThreshold();
        return !ubos.isEmpty() || noSingle;   // existing Step6 semantics; not invented; total checked by Step6
    }

    /** Entity-specific Step6 document requirements (actual persisted entity type + GST state). */
    private boolean kybDocsPresent(List<MerchantOnboardingDocument> docs, MerchantOnboardingDetails d) {
        if (d == null || d.getEntityType() == null) {
            return false;
        }
        boolean gstRegistered = d.getGstin() != null && !d.getGstin().isBlank();
        java.util.Set<DocumentType> required = KybDocumentRequirements.requiredDocuments(d.getEntityType(), gstRegistered);
        return !required.isEmpty() && required.stream().allMatch(t -> has(docs, t));
    }
    private boolean kycDocsPresent(List<MerchantOnboardingDocument> docs, Long signatoryId) {
        return SignatoryDocumentPolicy.hasAllRequiredSignatoryDocuments(docs, signatoryId);
    }
    private boolean has(List<MerchantOnboardingDocument> docs, DocumentType t) {
        return docs.stream().anyMatch(x -> x.getUploadStatus() == DocumentUploadStatus.UPLOADED && t.name().equals(x.getDocumentType()));
    }
    private boolean bankOk(BankDetails b) {
        return !isBlank(b.getBankName()) && !isBlank(b.getBankAccountNumber()) && !isBlank(b.getBankIfsc())
                && !isBlank(b.getBankAccountType())
                && VerificationState.isSuccessfulBankVerification(b.getBankVerificationStatus())   // VERIFIED or SIMULATED; not FAILED/PENDING/unknown
                && !isBlank(b.getBankVerificationReference()) && b.getBankVerifiedAt() != null;
    }
    private boolean addressOk(Address a) { return !isBlank(a.getAddressLine()) && !isBlank(a.getCity()) && !isBlank(a.getState()) && !isBlank(a.getPinCode()); }
    private boolean stepCompleted(List<MerchantOnboardingStepProgress> progress, int step) {
        return progress.stream().anyMatch(p -> p.getStepNumber() == step && p.getStepStatus() == OnboardingStepStatus.COMPLETED);
    }
    private static ReviewResponse.MissingItem missing(int step, String message) { return new ReviewResponse.MissingItem(step, STEP_LABELS.get(step - 1), message); }

    private SubmitResponse toResponse(MerchantOnboarding app, boolean alreadySubmitted) {
        return new SubmitResponse(app.getOnboardingReference(), app.getStatus(), OnboardingStepStatus.COMPLETED, app.getCurrentStep(),
                app.getCurrentStage(), app.getSubmittedAt(), app.isDeclarationAccepted(), app.isAuthorizedSignatoryConfirmation(),
                app.getDeclarationAcceptedAt(), app.getAuthorizedSignatoryConfirmedAt(), app.getDeclarationPolicyVersion(), alreadySubmitted);
    }

    private static boolean isBlank(String s) { return s == null || s.isBlank(); }

    /** Presence-only representation; never decrypts or exposes the underlying sensitive value. */
    private static String maskEncrypted(byte[] encrypted) {
        return encrypted != null && encrypted.length > 0 ? "****" : null;
    }
}
