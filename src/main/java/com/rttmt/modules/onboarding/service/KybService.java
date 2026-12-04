package com.rttmt.modules.onboarding.service;

import com.rttmt.modules.document.entity.MerchantOnboardingDocument;
import com.rttmt.modules.document.enums.DocumentType;
import com.rttmt.modules.document.enums.DocumentUploadStatus;
import com.rttmt.modules.document.repository.MerchantOnboardingDocumentRepository;
import com.rttmt.modules.onboarding.OnboardingSteps;
import com.rttmt.modules.onboarding.entity.MerchantOnboarding;
import com.rttmt.modules.onboarding.entity.MerchantOnboardingDetails;
import com.rttmt.modules.onboarding.entity.MerchantOnboardingDirector;
import com.rttmt.modules.onboarding.entity.MerchantOnboardingStepProgress;
import com.rttmt.modules.onboarding.entity.MerchantOnboardingUBO;
import com.rttmt.modules.onboarding.enums.OnboardingStepStatus;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingDetailsRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingDirectorRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingStepProgressRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingUBORepository;
import com.rttmt.modules.onboarding.service.security.PanEncryptionService;
import com.rttmt.modules.onboarding.service.validation.PanGstinValidator;
import com.rttmt.shared.exception.BusinessException;
import com.rttmt.shared.exception.ResourceNotFoundException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;

/**
 * Step 6 KYB Documents & UBO.
 *
 * <p>KYB docs reuse the reusable {@code modules.document} pipeline +
 * {@code merchant_onboarding_documents}. UBOs are independent of directors;
 * multiple per app. UBO PAN is validated, encrypted (AES-256-GCM), never
 * plaintext, never returned, never logged, masked in responses. Ownership
 * percentage DECIMAL 0–100 per owner; total holding backend-calculated; NOT
 * trusted from frontend. `noSingleIndividualHoldsThreshold` is an explicit
 * user declaration; NOT auto-accepted; backend re-checks consistency against
 * declared ownership; applicable threshold configurable. PEP is a separate
 * DECLARATION; no independent screening is claimed; nothing infers it.
 *
 * <p>No live GST/MCA/PEP screening provider is fabricated. Step6 needs all
 * KYB docs + UBO. On complete -> Step7 (`SETTLEMENT_BANK_STEP`). No Step8/9.
 * Concurrency `@Transactional` + `PESSIMISTIC_WRITE` + `@Version`. No PAN/Aadhaar logged.
 */
@Service
public class KybService {

    public static final int KYB_STEP = OnboardingSteps.KYB_STEP;
    public static final String INVALID_DIRECTOR = "INVALID_DIRECTOR";
    public static final String UBO_NOT_FOUND = "UBO_NOT_FOUND";
    public static final String OWNERSHIP_INVALID = "OWNERSHIP_INVALID";
    public static final String DECLARATION_CONFLICT = "DECLARATION_CONFLICT";
    public static final String OWNERSHIP_TOTAL_EXCEEDED = "OWNERSHIP_TOTAL_EXCEEDED";
    public static final String MASKED_PAN = "XXXXXXXXX";

    private static final BigDecimal HUNDRED = new BigDecimal("100");

    private final MerchantOnboardingRepository onboardingRepository;
    private final MerchantOnboardingDetailsRepository detailsRepository;
    private final MerchantOnboardingDirectorRepository directorRepository;
    private final MerchantOnboardingUBORepository uboRepository;
    private final MerchantOnboardingStepProgressRepository progressRepository;
    private final MerchantOnboardingDocumentRepository documentRepository;
    private final PanEncryptionService panEncryptionService;
    private final Clock clock;

    /** Applicable ownership threshold (configurable; NOT a hardcoded universal legal rule). */
    @Value("${rttmt.kyb.ownership-threshold-percent:10.0}")
    private BigDecimal ownershipThresholdPercent = new BigDecimal("10.0");

    public KybService(MerchantOnboardingRepository onboardingRepository,
                      MerchantOnboardingDetailsRepository detailsRepository,
                      MerchantOnboardingDirectorRepository directorRepository,
                      MerchantOnboardingUBORepository uboRepository,
                      MerchantOnboardingStepProgressRepository progressRepository,
                      MerchantOnboardingDocumentRepository documentRepository,
                      PanEncryptionService panEncryptionService,
                      Clock clock) {
        this.onboardingRepository = onboardingRepository;
        this.detailsRepository = detailsRepository;
        this.directorRepository = directorRepository;
        this.uboRepository = uboRepository;
        this.progressRepository = progressRepository;
        this.documentRepository = documentRepository;
        this.panEncryptionService = panEncryptionService;
        this.clock = clock;
    }

    // ------------------------------------------------------------- UBO CRUD

    @Transactional
    public MerchantOnboardingUBO addUbo(String onboardingReference, UboRequest request) {
        MerchantOnboarding app = findEditable(onboardingReference);
        MerchantOnboardingDirector director = resolveDirector(app, request.directorId());
        String pan = validatePanAndOwnership(request);

        MerchantOnboardingUBO u = new MerchantOnboardingUBO();
        u.setOnboarding(app);
        u.setDirector(director);                                  // optional; NOT auto-UBO; independent of directors
        u.setFullName(request.fullName().trim());
        u.setPanNumberEncrypted(panEncryptionService.encrypt(pan)); // encrypted; never plaintext; never returned; never logged
        u.setOwnershipPercentage(request.ownershipPercentage().setScale(2, RoundingMode.HALF_UP));
        u.setPep(request.pep());                                  // separate PEP DECLARATION
        MerchantOnboardingUBO saved = uboRepository.save(u);

        reconcileAfterOwnershipChange(app);
        return saved;
    }

    @Transactional(readOnly = true)
    public List<MerchantOnboardingUBO> listUbos(String onboardingReference) {
        return uboRepository.findByOnboarding_Id(findApp(onboardingReference).getId());
    }

    @Transactional(readOnly = true)
    public MerchantOnboardingUBO getUbo(String onboardingReference, Long uboId) {
        MerchantOnboarding app = findApp(onboardingReference);
        return uboRepository.findByIdAndOnboarding_Id(uboId, app.getId())
                .orElseThrow(() -> new ResourceNotFoundException("UBO", String.valueOf(uboId)));
    }

    /** Backend-calculated total holding; never trusts client-supplied total. */
    @Transactional(readOnly = true)
    public BigDecimal totalHolding(String onboardingReference) {
        return totalHolding(findApp(onboardingReference).getId());
    }

    @Transactional
    public MerchantOnboardingUBO updateUbo(String onboardingReference, Long uboId, UboRequest request) {
        MerchantOnboarding app = findEditable(onboardingReference);
        MerchantOnboardingUBO u = uboRepository.findByIdAndOnboarding_Id(uboId, app.getId())
                .orElseThrow(() -> new ResourceNotFoundException("UBO", String.valueOf(uboId)));
        MerchantOnboardingDirector director = resolveDirector(app, request.directorId());
        String pan = validatePanAndOwnership(request);

        u.setDirector(director);
        u.setFullName(request.fullName().trim());
        u.setPanNumberEncrypted(panEncryptionService.encrypt(pan));
        u.setOwnershipPercentage(request.ownershipPercentage().setScale(2, RoundingMode.HALF_UP));
        u.setPep(request.pep());
        MerchantOnboardingUBO saved = uboRepository.save(u);

        reconcileAfterOwnershipChange(app);
        return saved;
    }

    @Transactional
    public void deleteUbo(String onboardingReference, Long uboId) {
        MerchantOnboarding app = findEditable(onboardingReference);
        uboRepository.findByIdAndOnboarding_Id(uboId, app.getId())
                .orElseThrow(() -> new ResourceNotFoundException("UBO", String.valueOf(uboId)));
        uboRepository.deleteByIdAndOnboarding_Id(uboId, app.getId());
        reconcileAfterOwnershipChange(app);
    }

    /** Explicit no-single-individual declaration; NOT auto-accepted; re-validated. */
    @Transactional
    public void setNoSingleIndividualDeclaration(String onboardingReference, boolean noSingleIndividual) {
        MerchantOnboarding app = findEditable(onboardingReference);
        MerchantOnboardingDetails details = detailsRepository.findByOnboarding_Id(app.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Onboarding details", onboardingReference));
        details.setNoSingleIndividualHoldsThreshold(noSingleIndividual);
        detailsRepository.save(details);
        reconcileAfterOwnershipChange(app);
    }

    /** Re-evaluate Step6 progress after KYB doc upload. */
    @Transactional
    public void reevaluateKybProgress(String onboardingReference) {
        MerchantOnboarding app = onboardingRepository.findByOnboardingReferenceForUpdate(onboardingReference)
                .orElseThrow(() -> new ResourceNotFoundException("Onboarding application", onboardingReference));
        reconcileAfterOwnershipChange(app);
    }

    public BigDecimal getOwnershipThresholdPercent() {
        return ownershipThresholdPercent;
    }

    // ------------------------------------------------------------- rules

    private void reconcileAfterOwnershipChange(MerchantOnboarding app) {
        boolean noSingle = detailsRepository.findByOnboarding_Id(app.getId())
                .map(MerchantOnboardingDetails::isNoSingleIndividualHoldsThreshold).orElse(false);
        validateOwnershipTotal(app.getId());
        validateNoSingleDeclaration(app.getId(), noSingle); // never auto-set; never silently accept conflicts
        recomputeStep6Progress(app);
    }

    /** no-single must not conflict with declared ownership; configurable threshold. */
    public void validateNoSingleDeclaration(Long onboardingId, boolean noSingleIndividual) {
        if (!noSingleIndividual) return;
        boolean anyAtOrAboveThreshold = uboRepository.findByOnboarding_Id(onboardingId).stream()
                .anyMatch(o -> o.getOwnershipPercentage().compareTo(ownershipThresholdPercent) >= 0);
        if (anyAtOrAboveThreshold) {
            throw new BusinessException(DECLARATION_CONFLICT,
                    "'No single individual holds threshold' conflicts with declared ownership records.", HttpStatus.BAD_REQUEST);
        }
    }

    /** Per-owner 0-100 already enforced; total across owners must not exceed 100. */
    public void validateOwnershipTotal(Long onboardingId) {
        if (totalHolding(onboardingId).compareTo(HUNDRED) > 0) {
            throw new BusinessException(OWNERSHIP_TOTAL_EXCEEDED,
                    "Total holding across owners must not exceed 100.", HttpStatus.BAD_REQUEST);
        }
    }

    private void recomputeStep6Progress(MerchantOnboarding app) {
        boolean complete = hasAllKybDocuments(app.getId()) && uboRequirementSatisfied(app.getId());

        MerchantOnboardingStepProgress progress = app.getStepProgress().stream()
                .filter(p -> p.getStepNumber() == KYB_STEP).findFirst()
                .orElseGet(() -> {
                    MerchantOnboardingStepProgress p = new MerchantOnboardingStepProgress();
                    p.setOnboarding(app);
                    p.setStepNumber(KYB_STEP);
                    app.getStepProgress().add(p);
                    return p;
                });
        if (complete) {
            progress.setStepStatus(OnboardingStepStatus.COMPLETED);
            progress.setCompletedAt(clock.instant());
            if (app.getCurrentStep() <= KYB_STEP) {                 // progress to Step7
                app.setCurrentStep(OnboardingSteps.SETTLEMENT_BANK_STEP);
                app.setCurrentStage(OnboardingSteps.stageForStep(OnboardingSteps.SETTLEMENT_BANK_STEP));
            }
        } else {
            progress.setStepStatus(OnboardingStepStatus.IN_PROGRESS);
            progress.setCompletedAt(null);
        }
        onboardingRepository.save(app);
    }

    /** Step6 NOT complete merely because docs uploaded; KYB docs + UBO required. */
    private boolean uboRequirementSatisfied(Long onboardingId) {
        boolean hasUbo = !uboRepository.findByOnboarding_Id(onboardingId).isEmpty();
        boolean noSingle = detailsRepository.findByOnboarding_Id(onboardingId)
                .map(MerchantOnboardingDetails::isNoSingleIndividualHoldsThreshold).orElse(false);
        return hasUbo || noSingle;   // no-single only after explicit declaration + consistency check
    }

    private boolean hasAllKybDocuments(Long onboardingId) {
        List<MerchantOnboardingDocument> docs = documentRepository.findByOnboarding_Id(onboardingId).stream()
                .filter(d -> d.getUploadStatus() == DocumentUploadStatus.UPLOADED).toList();
        return Arrays.stream(DocumentType.KYB_TYPES)
                .allMatch(t -> docs.stream().anyMatch(d -> t.name().equals(d.getDocumentType())));
    }

    private BigDecimal totalHolding(Long onboardingId) {
        return uboRepository.findByOnboarding_Id(onboardingId).stream()
                .map(MerchantOnboardingUBO::getOwnershipPercentage)
                .reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, RoundingMode.HALF_UP);
    }

    private String validatePanAndOwnership(UboRequest request) {
        PanGstinValidator.validatePan(request.personalPan());       // PAN format; no fabricated registry verification
        validateOwnership(request.ownershipPercentage());
        return request.personalPan().trim().toUpperCase();          // value to encrypt; not returned; not logged
    }

    private void validateOwnership(BigDecimal pct) {
        if (pct == null || pct.compareTo(BigDecimal.ZERO) < 0 || pct.compareTo(HUNDRED) > 0) {
            throw new BusinessException(OWNERSHIP_INVALID, "Ownership percentage must be between 0 and 100.", HttpStatus.BAD_REQUEST);
        }
    }

    /** selected director must belong to SAME onboarding; null clears; independent of UBO itself. */
    private MerchantOnboardingDirector resolveDirector(MerchantOnboarding app, Long directorId) {
        if (directorId == null) return null;
        return directorRepository.findById(directorId)
                .filter(d -> d.getOnboarding() != null && app.getId().equals(d.getOnboarding().getId()))
                .orElseThrow(() -> new BusinessException(INVALID_DIRECTOR,
                        "Selected director does not belong to this onboarding application.", HttpStatus.BAD_REQUEST));
    }

    private MerchantOnboarding findEditable(String onboardingReference) {
        MerchantOnboarding app = onboardingRepository.findByOnboardingReferenceForUpdate(onboardingReference) // PESSIMISTIC_WRITE
                .orElseThrow(() -> new ResourceNotFoundException("Onboarding application", onboardingReference));
        if (!app.isEditable()) {
            throw new BusinessException(OnboardingSteps.ONBOARDING_NOT_EDITABLE, "Application is not editable.", HttpStatus.CONFLICT);
        }
        return app;
    }

    private MerchantOnboarding findApp(String onboardingReference) {
        return onboardingRepository.findByOnboardingReference(onboardingReference)
                .orElseThrow(() -> new ResourceNotFoundException("Onboarding application", onboardingReference));
    }

    /** UBO request DTO (service-level). PAN `personalPan` validated + encrypted; never returned. */
    public record UboRequest(Long directorId, String fullName, String personalPan, BigDecimal ownershipPercentage, boolean pep) {}
}
