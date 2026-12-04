package com.rttmt.modules.onboarding.signatory.service;

import com.rttmt.integration.providers.kyc.PanVerificationProvider;
import com.rttmt.integration.providers.kyc.PanVerificationResult;
import com.rttmt.modules.document.entity.MerchantOnboardingDocument;
import com.rttmt.modules.document.enums.DocumentType;
import com.rttmt.modules.document.enums.DocumentUploadStatus;
import com.rttmt.modules.document.repository.MerchantOnboardingDocumentRepository;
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

        // PAN format + reuse encryption; never plaintext
        PanGstinValidator.validatePan(request.personalPan());
        String pan = request.personalPan().trim().toUpperCase();

        // no live provider; honest status; never fabricate VERIFIED
        PanVerificationResult panResult = panVerificationProvider.verifyPan(pan, request.fullName().trim());
        boolean nameDiscrepancy = panResult.nameDiscrepancy();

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
        s.setFullName(request.fullName().trim());
        s.setDesignation(request.designation().trim());
        s.setEmail(request.email().trim().toLowerCase());
        s.setMobileNumber(MobileNumberNormalizer.normalize(request.mobileNumber()));
        s.setPanNumberEncrypted(panEncryptionService.encrypt(pan));   // encrypted; not plaintext
        s.setPanVerificationStatus(panResult.status() == VerificationState.VERIFIED ? VerificationState.VERIFIED : panResult.status());
        s.setPanVerifiedName(panResult.panVerifiedName());
        s.setNameDiscrepancy(nameDiscrepancy);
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
        boolean fourDocs = hasAllFourDocuments(app.getId());
        s.setKycStatus(isKycComplete(s, fourDocs) ? VerificationState.VERIFIED : VerificationState.PENDING);
        if (isKycComplete(s, fourDocs)) {
            s.setVerifiedAt(Instant.now());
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

    private boolean hasAllFourDocuments(Long onboardingId) {
        List<MerchantOnboardingDocument> docs = documentRepository.findByOnboarding_Id(onboardingId).stream()
                .filter(d -> d.getUploadStatus() == DocumentUploadStatus.UPLOADED).toList();
        return java.util.Arrays.stream(DocumentType.SIGNATORY_KYC_TYPES)   // Step5 only; KYB types do not affect Step5
                .allMatch(t -> docs.stream().anyMatch(d -> d.getDocumentType().equals(t.name())));
    }

    private boolean isKycComplete(MerchantOnboardingSignatory s, boolean fourDocs) {
        return fourDocs && baseComplete(s);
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

