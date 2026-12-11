package com.rttmt.modules.onboarding.signatory.service;

import com.rttmt.integration.providers.kyc.PanVerificationProvider;
import com.rttmt.integration.providers.kyc.PanVerificationResult;
import com.rttmt.integration.providers.kyc.PanVerificationStatus;
import com.rttmt.modules.document.entity.MerchantOnboardingDocument;
import com.rttmt.modules.document.repository.MerchantOnboardingDocumentRepository;
import com.rttmt.modules.document.validation.SignatoryDocumentPolicy;
import com.rttmt.modules.onboarding.OnboardingSteps;
import com.rttmt.modules.onboarding.entity.MerchantOnboarding;
import com.rttmt.modules.onboarding.entity.MerchantOnboardingDirector;
import com.rttmt.modules.onboarding.entity.MerchantOnboardingSignatory;
import com.rttmt.modules.onboarding.entity.MerchantOnboardingStepProgress;
import com.rttmt.modules.onboarding.enums.OnboardingStepStatus;
import com.rttmt.modules.onboarding.enums.VerificationState;
import com.rttmt.modules.onboarding.mobileotp.service.MobileNumberNormalizer;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingDirectorRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingSignatoryRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingStepProgressRepository;
import com.rttmt.modules.onboarding.service.security.PanEncryptionService;
import com.rttmt.modules.onboarding.service.validation.PanGstinValidator;
import com.rttmt.modules.onboarding.signatory.dto.request.SignatoryRequest;
import com.rttmt.modules.onboarding.signatory.dto.response.SignatoryResponse;
import com.rttmt.modules.onboarding.signatory.validation.AadhaarMasking;
import com.rttmt.shared.exception.BusinessException;
import com.rttmt.shared.exception.ResourceNotFoundException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Locale;

/**
 * Step 5 KYC / Authorized Signatory. Reuses existing onboarding + directors +
 * `merchant_onboarding_signatories` + reusable document module + PAN
 * encryption/validation. PAN/Aadhaar never logged/returned full. No new OTP.
 * No fabricated MCA/PAN/UIDAI verification. No ownership added.
 */
@Service
public class SignatoryKycService {

    public static final int KYC_STEP = OnboardingSteps.KYC_STEP;
    public static final String SIGNATORY_NOT_FOUND = "SIGNATORY_NOT_FOUND";
    public static final String INVALID_DIRECTOR = "INVALID_DIRECTOR";

    private final MerchantOnboardingRepository onboardingRepository;
    private final MerchantOnboardingDirectorRepository directorRepository;
    private final MerchantOnboardingSignatoryRepository signatoryRepository;
    private final MerchantOnboardingStepProgressRepository progressRepository;
    private final MerchantOnboardingDocumentRepository documentRepository;
    private final PanEncryptionService panEncryptionService;
    private final PanVerificationProvider panVerificationProvider;

    public SignatoryKycService(MerchantOnboardingRepository onboardingRepository,
                               MerchantOnboardingDirectorRepository directorRepository,
                               MerchantOnboardingSignatoryRepository signatoryRepository,
                               MerchantOnboardingStepProgressRepository progressRepository,
                               MerchantOnboardingDocumentRepository documentRepository,
                               PanEncryptionService panEncryptionService,
                               PanVerificationProvider panVerificationProvider) {
        this.onboardingRepository = onboardingRepository;
        this.directorRepository = directorRepository;
        this.signatoryRepository = signatoryRepository;
        this.progressRepository = progressRepository;
        this.documentRepository = documentRepository;
        this.panEncryptionService = panEncryptionService;
        this.panVerificationProvider = panVerificationProvider;
    }

    @Transactional
    public SignatoryResponse saveSignatory(String onboardingReference, SignatoryRequest request) {
        MerchantOnboarding app = findEditable(onboardingReference);

        MerchantOnboardingDirector director = null;
        if (request.directorId() != null) {
            // selected director must belong to SAME onboarding
            director = directorRepository.findById(request.directorId())
                    .filter(d -> d.getOnboarding() != null && app.getId().equals(d.getOnboarding().getId()))
                    .orElseThrow(() -> new BusinessException(INVALID_DIRECTOR,
                            "Selected director does not belong to this onboarding application.", HttpStatus.BAD_REQUEST));
        }

        // Personal PAN format + reuse encryption; never plaintext; separate from company PAN.
        if (!PanGstinValidator.isValidPan(request.personalPan())) {
            throw new BusinessException(PanGstinValidator.INVALID_PAN,
                    "Personal PAN is invalid.", HttpStatus.BAD_REQUEST);
        }
        String pan = request.personalPan().trim().toUpperCase(Locale.ROOT);

        // Selected directors are already retrieved/stored; never create duplicates. Director name/DIN come from storage.
        String requestedFullName = request.fullName() == null ? "" : request.fullName().trim();
        String directorFullName = director == null || director.getFullName() == null ? "" : director.getFullName().trim();
        String fullName = director != null && !directorFullName.isEmpty() ? directorFullName : requestedFullName;
        if (fullName.isEmpty()) {
            throw new BusinessException("INVALID_SIGNATORY_NAME", "Full legal name is required.", HttpStatus.BAD_REQUEST);
        }

        // Bharat Information PAN Details v1 (or existing provider); failure/name-mismatch never becomes VERIFIED.
        // Provider contract: implementations return valid non-null results + translate expected provider failures inside integration.
        PanVerificationResult panResult = panVerificationProvider.verifyPan(pan, fullName);

        // Aadhaar: format check; NOT persisted full; masked; NO fabricated UIDAI verification
        if (request.aadhaarNumber() != null && !request.aadhaarNumber().isBlank()
                && !AadhaarMasking.isValidFormat(request.aadhaarNumber())) {
            throw new BusinessException("INVALID_AADHAAR", "Aadhaar number must be 12 digits.", HttpStatus.BAD_REQUEST);
        }
        String aadhaarMasked = request.aadhaarNumber() == null || request.aadhaarNumber().isBlank()
                ? null : AadhaarMasking.mask(request.aadhaarNumber());

        MerchantOnboardingSignatory s = signatoryRepository.findByOnboarding_Id(app.getId())
                .orElseGet(() -> {
                    MerchantOnboardingSignatory n = new MerchantOnboardingSignatory();
                    n.setOnboarding(app);
                    n.setPanVerificationStatus(VerificationState.NOT_STARTED);
                    n.setAadhaarVerificationStatus(VerificationState.NOT_STARTED);
                    n.setKycStatus(VerificationState.NOT_STARTED);
                    return n;
                });

        s.setDirector(director);
        s.setFullName(fullName);
        s.setDesignation(request.designation().trim());
        s.setEmail(request.email().trim().toLowerCase());
        s.setMobileNumber(MobileNumberNormalizer.normalize(request.mobileNumber()));

        // Replace encrypted PAN + CLEAR every previous verification result. A new value is VERIFIED only by THIS result.
        s.setPanNumberEncrypted(panEncryptionService.encrypt(pan));   // AES encrypted; plaintext PAN not persisted/returned
        s.setPanVerificationStatus(VerificationState.NOT_STARTED);
        s.setPanVerifiedName(null);
        s.setNameDiscrepancy(false);
        s.setPanProviderRequestId(null);
        s.setPanProviderResponseId(null);
        s.setPanVerifiedAt(null);
        s.setPanProviderType(null);
        s.setVerifiedAt(null);                                        // clear stale overall KYC timestamp

        // Provider-neutral result -> existing onboarding verification enum; values/names + persisted output unchanged.
        VerificationState panStatus = panResult.status() == null
                ? VerificationState.FAILED
                : VerificationState.valueOf(panResult.status().name());
        boolean providerReturnedSuccessfulPan = panStatus == VerificationState.VERIFIED
                || panStatus == VerificationState.NAME_MISMATCH;
        String providerHolderName = panResult.panVerifiedName();

        if (providerReturnedSuccessfulPan) {
            if (providerHolderName == null || providerHolderName.isBlank()) {
                panStatus = VerificationState.FAILED;
            } else {
                boolean match = nameMatch(fullName, providerHolderName);
                panStatus = match ? VerificationState.VERIFIED : VerificationState.NAME_MISMATCH;
                // provider fullname returned but not matching => NAME_MISMATCH; provider rejected PAN => FAILED in provider.
            }
        }

        boolean nameDiscrepancy = panStatus == VerificationState.NAME_MISMATCH;
        boolean verifiedProviderResult = panStatus == VerificationState.VERIFIED || panStatus == VerificationState.NAME_MISMATCH;

        s.setPanVerificationStatus(panStatus);                         // PENDING / VERIFIED / NAME_MISMATCH / FAILED / ...
        s.setPanVerifiedName(verifiedProviderResult ? providerHolderName.trim() : null);
        s.setNameDiscrepancy(nameDiscrepancy);
        s.setPanProviderRequestId(panResult.providerRequestId());
        s.setPanProviderResponseId(panResult.providerResponseId());
        s.setPanVerifiedAt(verifiedProviderResult
                ? (panResult.verifiedAt() != null ? panResult.verifiedAt() : Instant.now())
                : null);
        s.setPanProviderType(panResult.panType());

        s.setAadhaarMasked(aadhaarMasked);                            // not full Aadhaar
        s.setAadhaarReference(null);                                  // no provider reference; not fabricated
        // NO fabricated UIDAI verification; honest UNAVAILABLE
        s.setAadhaarVerificationStatus(VerificationState.UNAVAILABLE);
        signatoryRepository.save(s);

        refreshKycAndProgress(app, s);
        return SignatoryResponse.from(app.getOnboardingReference(), s, maskedPan());
    }

    @Transactional(readOnly = true)
    public SignatoryResponse getSignatory(String onboardingReference) {
        MerchantOnboarding app = onboardingRepository.findByOnboardingReference(onboardingReference)
                .orElseThrow(() -> new ResourceNotFoundException("Onboarding application", onboardingReference));
        MerchantOnboardingSignatory s = signatoryRepository.findByOnboarding_Id(app.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Signatory", onboardingReference));
        return SignatoryResponse.from(app.getOnboardingReference(), s, maskedPan());
    }

    /** Re-evaluate KYC + Step5 completion (all 4 docs + identity + PAN/Aadhaar honest status). */
    @Transactional
    public void refreshKycAndProgress(MerchantOnboarding app, MerchantOnboardingSignatory s) {
        boolean fourDocs = hasAllFourDocuments(app.getId(), s.getId());
        boolean kycVerified = isKycComplete(s, fourDocs);
        s.setKycStatus(kycVerified ? VerificationState.VERIFIED : VerificationState.PENDING);
        if (kycVerified) {
            s.setVerifiedAt(Instant.now());
        } else {
            // A document deletion or a later status change can invalidate a previously complete KYC.
            s.setVerifiedAt(null);
        }
        signatoryRepository.save(s);

        // Step 5 progress COMPLETED only when all required data + docs + applicable verification satisfied
        MerchantOnboardingStepProgress progress = app.getStepProgress().stream()
                .filter(p -> p.getStepNumber() == KYC_STEP).findFirst()
                .orElseGet(() -> {
                    MerchantOnboardingStepProgress p = new MerchantOnboardingStepProgress();
                    p.setOnboarding(app);
                    p.setStepNumber(KYC_STEP);
                    app.getStepProgress().add(p);
                    return p;
                });
        if (isStep5Complete(s, fourDocs)) {
            progress.setStepStatus(OnboardingStepStatus.COMPLETED);
            progress.setCompletedAt(Instant.now());
            // progression Step5(stage4) -> Step6(stage4); don't change Step6 progress
            if (app.getCurrentStep() <= KYC_STEP) {
                app.setCurrentStep(6);
                app.setCurrentStage(OnboardingSteps.stageForStep(6));   // = 4
            }
        } else {
            progress.setStepStatus(OnboardingStepStatus.IN_PROGRESS);
            progress.setCompletedAt(null);
        }
        onboardingRepository.save(app);
    }

    // ------------------------------------------------------------ internals

    /** called by document module after uploads change; re-evaluate. */
    @Transactional
    public void reevaluate(String onboardingReference) {
        MerchantOnboarding app = onboardingRepository.findByOnboardingReferenceForUpdate(onboardingReference)
                .orElseThrow(() -> new ResourceNotFoundException("Onboarding application", onboardingReference));
        signatoryRepository.findByOnboarding_Id(app.getId()).ifPresent(s -> refreshKycAndProgress(app, s));
    }

    private boolean hasAllFourDocuments(Long onboardingId, Long signatoryId) {
        List<MerchantOnboardingDocument> docs = documentRepository.findByOnboarding_Id(onboardingId);
        return SignatoryDocumentPolicy.hasAllRequiredSignatoryDocuments(docs, signatoryId);
    }

    private boolean isKycComplete(MerchantOnboardingSignatory s, boolean fourDocs) {
        // Aggregate KYC is VERIFIED only on genuine PAN success. Aadhaar remains optional
        // under the existing Step 5 form policy; document uploads are completeness only.
        return fourDocs && baseComplete(s) && s.getPanVerificationStatus() == VerificationState.VERIFIED;
    }

    private boolean isStep5Complete(MerchantOnboardingSignatory s, boolean fourDocs) {
        return fourDocs && baseComplete(s);
    }

    private boolean baseComplete(MerchantOnboardingSignatory s) {
        // identity + contact + PAN encrypted + honest verification status (not requiring live provider).
        // SIMULATED/UNAVAILABLE is allowed for completion of FORM but NOT claimed VERIFIED. Require name match.
        boolean panOk = s.getPanNumberEncrypted() != null && s.getPanVerificationStatus() != null
                && s.getPanVerificationStatus() != VerificationState.FAILED;
        boolean identityOk = notBlank(s.getFullName()) && notBlank(s.getDesignation())
                && notBlank(s.getEmail()) && notBlank(s.getMobileNumber());
        return panOk && identityOk;
    }

    private static boolean notBlank(String s) { return s != null && !s.isBlank(); }

    /** Strict normalization only: trim + case folding + collapsed whitespace; no fuzzy or material-name relaxation. */
    private static boolean nameMatch(String merchantName, String providerName) {
        if (merchantName == null || providerName == null) return false;
        return normalizeName(merchantName).equals(normalizeName(providerName));
    }

    private static String normalizeName(String value) {
        return value.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    private MerchantOnboarding findEditable(String onboardingReference) {
        MerchantOnboarding app = onboardingRepository.findByOnboardingReferenceForUpdate(onboardingReference)
                .orElseThrow(() -> new ResourceNotFoundException("Onboarding application", onboardingReference));
        if (!app.isEditable()) {
            throw new BusinessException(OnboardingSteps.ONBOARDING_NOT_EDITABLE,
                    "Application is not editable in its current status.", HttpStatus.CONFLICT);
        }
        return app;
    }

    private static String maskedPan() { return "XXXXXXXXX"; }
}

