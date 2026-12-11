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
import com.rttmt.modules.onboarding.enums.BusinessEntityType;
import com.rttmt.modules.onboarding.enums.OnboardingStepStatus;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingDetailsRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingDirectorRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingStepProgressRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingUBORepository;
import com.rttmt.modules.onboarding.service.kyb.KybDocumentRequirements;
import com.rttmt.modules.onboarding.service.kyb.KybOwnershipPolicy;
import com.rttmt.modules.onboarding.service.security.PanEncryptionService;
import com.rttmt.modules.onboarding.service.security.PanFingerprintService;
import com.rttmt.modules.onboarding.service.validation.PanGstinValidator;
import com.rttmt.shared.exception.BusinessException;
import com.rttmt.shared.exception.ResourceNotFoundException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Step 6 KYB Documents & UBO.
 *
 * <p>KYB docs reuse the reusable {@code modules.document} pipeline +
 * {@code merchant_onboarding_documents}. The required document matrix is
 * entity-specific ({@link KybDocumentRequirements}) and completion uses the
 * actual persisted entity type plus GST registration state.
 *
 * <p>UBOs are independent of directors; multiple per application. UBO PAN is
 * normalized, validated, encrypted (AES-256-GCM), fingerprinted with a keyed
 * HMAC-SHA-256 for duplicate detection, never returned, never logged, masked in
 * responses. Ownership percentage DECIMAL 0–100 per owner; total holding is
 * backend-calculated and NOT trusted from frontend.
 * {@code noSingleIndividualHoldsThreshold} is an explicit declaration; it is
 * validated against the per-entity threshold, never auto-accepted. PEP is a
 * separate DECLARATION; no independent screening is claimed.
 *
 * <p>Sole proprietorship has no separate UBO threshold; the verified signatory
 * represents the sole beneficial owner, so UBO declaration is N/A.
 */
@Service
public class KybService {

    public static final int KYB_STEP = OnboardingSteps.KYB_STEP;
    public static final String INVALID_DIRECTOR = "INVALID_DIRECTOR";
    public static final String UBO_NOT_FOUND = "UBO_NOT_FOUND";
    public static final String UBO_NOT_APPLICABLE = "UBO_NOT_APPLICABLE";
    public static final String OWNERSHIP_INVALID = "OWNERSHIP_INVALID";
    public static final String DECLARATION_CONFLICT = "DECLARATION_CONFLICT";
    public static final String OWNERSHIP_TOTAL_EXCEEDED = "OWNERSHIP_TOTAL_EXCEEDED";
    public static final String DUPLICATE_UBO_PAN = "DUPLICATE_UBO_PAN";
    public static final String INVALID_FULL_NAME = "INVALID_FULL_NAME";
    public static final String MASKED_PAN = "XXXXXXXXX";

    private static final BigDecimal HUNDRED = new BigDecimal("100");
    private static final int FULL_NAME_MAX_LENGTH = 255;

    private final MerchantOnboardingRepository onboardingRepository;
    private final MerchantOnboardingDetailsRepository detailsRepository;
    private final MerchantOnboardingDirectorRepository directorRepository;
    private final MerchantOnboardingUBORepository uboRepository;
    private final MerchantOnboardingStepProgressRepository progressRepository;
    private final MerchantOnboardingDocumentRepository documentRepository;
    private final PanEncryptionService panEncryptionService;
    private final PanFingerprintService panFingerprintService;
    private final KybOwnershipPolicy ownershipPolicy;
    private final Clock clock;

    public KybService(MerchantOnboardingRepository onboardingRepository,
                      MerchantOnboardingDetailsRepository detailsRepository,
                      MerchantOnboardingDirectorRepository directorRepository,
                      MerchantOnboardingUBORepository uboRepository,
                      MerchantOnboardingStepProgressRepository progressRepository,
                      MerchantOnboardingDocumentRepository documentRepository,
                      PanEncryptionService panEncryptionService,
                      PanFingerprintService panFingerprintService,
                      KybOwnershipPolicy ownershipPolicy,
                      Clock clock) {
        this.onboardingRepository = onboardingRepository;
        this.detailsRepository = detailsRepository;
        this.directorRepository = directorRepository;
        this.uboRepository = uboRepository;
        this.progressRepository = progressRepository;
        this.documentRepository = documentRepository;
        this.panEncryptionService = panEncryptionService;
        this.panFingerprintService = panFingerprintService;
        this.ownershipPolicy = ownershipPolicy;
        this.clock = clock;
    }

    // ------------------------------------------------------------- UBO CRUD

    @Transactional
    public MerchantOnboardingUBO addUbo(String onboardingReference, UboRequest request) {
        MerchantOnboarding app = findEditable(onboardingReference);
        MerchantOnboardingDetails details = detailsFor(app);
        assertUboApplicable(details);
        MerchantOnboardingDirector director = resolveDirector(app, request.directorId());
        String pan = validatePanAndOwnership(request);
        String fullName = validateFullName(request.fullName());
        String fingerprint = panFingerprintService.fingerprint(pan);
        ensurePanNotDuplicate(app.getId(), fingerprint, null);

        MerchantOnboardingUBO u = new MerchantOnboardingUBO();
        u.setOnboarding(app);
        u.setDirector(director);                                  // optional; NOT auto-UBO; independent of directors
        u.setFullName(fullName);
        u.setPanNumberEncrypted(panEncryptionService.encrypt(pan)); // encrypted; never plaintext; never returned; never logged
        u.setPanFingerprint(fingerprint);                         // deterministic duplicate key; not plaintext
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
        MerchantOnboardingDetails details = detailsFor(app);
        assertUboApplicable(details);
        MerchantOnboardingUBO u = uboRepository.findByIdAndOnboarding_Id(uboId, app.getId())
                .orElseThrow(() -> new ResourceNotFoundException("UBO", String.valueOf(uboId)));
        MerchantOnboardingDirector director = resolveDirector(app, request.directorId());
        String pan = validatePanAndOwnership(request);
        String fullName = validateFullName(request.fullName());
        String fingerprint = panFingerprintService.fingerprint(pan);
        ensurePanNotDuplicate(app.getId(), fingerprint, uboId);

        u.setDirector(director);
        u.setFullName(fullName);
        u.setPanNumberEncrypted(panEncryptionService.encrypt(pan));
        u.setPanFingerprint(fingerprint);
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
        assertUboApplicable(details);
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

    /** @deprecated use {@link #getOwnershipThresholdPercent(BusinessEntityType)}. */
    @Deprecated
    public BigDecimal getOwnershipThresholdPercent() {
        return ownershipPolicy.thresholdFor(BusinessEntityType.PRIVATE_LIMITED);
    }

    /** Authoritative threshold for the entity, or {@code null} when UBO is N/A. */
    public BigDecimal getOwnershipThresholdPercent(BusinessEntityType entityType) {
        return ownershipPolicy.thresholdFor(entityType);
    }

    // ------------------------------------------------------------- rules

    private void reconcileAfterOwnershipChange(MerchantOnboarding app) {
        MerchantOnboardingDetails details = detailsFor(app);
        boolean noSingle = details != null && details.isNoSingleIndividualHoldsThreshold();
        BusinessEntityType entityType = details != null ? details.getEntityType() : null;
        validateOwnershipTotal(app.getId());
        validateNoSingleDeclaration(app.getId(), noSingle, entityType);
        recomputeStep6Progress(app, details);
    }

    /** Backward-compatible overload; resolves the persisted entity type. */
    public void validateNoSingleDeclaration(Long onboardingId, boolean noSingleIndividual) {
        BusinessEntityType entityType = detailsRepository.findByOnboarding_Id(onboardingId)
                .map(MerchantOnboardingDetails::getEntityType).orElse(null);
        validateNoSingleDeclaration(onboardingId, noSingleIndividual, entityType);
    }

    /** no-single must not conflict with declared ownership; per-entity threshold. */
    private void validateNoSingleDeclaration(Long onboardingId, boolean noSingleIndividual,
                                             BusinessEntityType entityType) {
        if (!noSingleIndividual) return;
        BigDecimal threshold = ownershipPolicy.thresholdFor(entityType);
        if (threshold == null) return;                  // Sole proprietorship: UBO N/A
        boolean anyAtOrAboveThreshold = uboRepository.findByOnboarding_Id(onboardingId).stream()
                .anyMatch(o -> o.getOwnershipPercentage() != null
                        && o.getOwnershipPercentage().compareTo(threshold) >= 0); // exact boundary is inclusive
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

    private void recomputeStep6Progress(MerchantOnboarding app, MerchantOnboardingDetails details) {
        boolean complete = hasAllKybDocuments(app.getId(), details)
                && uboRequirementSatisfied(app.getId(), details);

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
            if (app.getCurrentStep() <= KYB_STEP) {                 // progress to Step7 only from Step6
                app.setCurrentStep(OnboardingSteps.SETTLEMENT_BANK_STEP);
                app.setCurrentStage(OnboardingSteps.stageForStep(OnboardingSteps.SETTLEMENT_BANK_STEP));
            }
        } else {
            progress.setStepStatus(OnboardingStepStatus.IN_PROGRESS);
            progress.setCompletedAt(null);
            // Never leave a stale currentStep beyond Step6 when Step6 is incomplete.
            // Do not touch earlier steps; only the Step6 boundary is corrected.
            if (app.getCurrentStep() > KYB_STEP) {
                app.setCurrentStep(KYB_STEP);
                app.setCurrentStage(OnboardingSteps.stageForStep(KYB_STEP));
            }
        }
        onboardingRepository.save(app);
    }

    /** Step6 NOT complete merely because docs uploaded; entity-specific docs + UBO required. */
    private boolean uboRequirementSatisfied(Long onboardingId, MerchantOnboardingDetails details) {
        BusinessEntityType entityType = details != null ? details.getEntityType() : null;
        if (entityType == BusinessEntityType.SOLE_PROPRIETORSHIP) {
            return true;                                   // UBO N/A; signatory represents sole owner
        }
        boolean hasUbo = !uboRepository.findByOnboarding_Id(onboardingId).isEmpty();
        boolean noSingle = details != null && details.isNoSingleIndividualHoldsThreshold();
        return hasUbo || noSingle;   // no-single only after explicit declaration + consistency check
    }

    private boolean hasAllKybDocuments(Long onboardingId, MerchantOnboardingDetails details) {
        if (details == null || details.getEntityType() == null) {
            return false;                                  // actual entity type is required
        }
        boolean gstRegistered = details.getGstin() != null && !details.getGstin().isBlank();
        Set<DocumentType> required = KybDocumentRequirements.requiredDocuments(details.getEntityType(), gstRegistered);
        if (required.isEmpty()) {
            return false;
        }
        Set<String> uploadedTypes = documentRepository.findByOnboarding_Id(onboardingId).stream()
                .filter(d -> d.getUploadStatus() == DocumentUploadStatus.UPLOADED)
                .map(MerchantOnboardingDocument::getDocumentType)
                .collect(Collectors.toSet());
        return required.stream().allMatch(t -> uploadedTypes.contains(t.name()));
    }

    private BigDecimal totalHolding(Long onboardingId) {
        return uboRepository.findByOnboarding_Id(onboardingId).stream()
                .map(MerchantOnboardingUBO::getOwnershipPercentage)
                .filter(java.util.Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, RoundingMode.HALF_UP);
    }

    private String validatePanAndOwnership(UboRequest request) {
        PanGstinValidator.validatePan(request.personalPan());       // PAN format; normalization below
        validateOwnership(request.ownershipPercentage());
        return PanGstinValidator.normalizePan(request.personalPan()); // canonical; encrypted/fingerprinted; not returned
    }

    private void validateOwnership(BigDecimal pct) {
        if (pct == null || pct.compareTo(BigDecimal.ZERO) < 0 || pct.compareTo(HUNDRED) > 0) {
            throw new BusinessException(OWNERSHIP_INVALID, "Ownership percentage must be between 0 and 100.", HttpStatus.BAD_REQUEST);
        }
    }

    private String validateFullName(String fullName) {
        String name = fullName == null ? null : fullName.trim();
        if (name == null || name.isEmpty() || name.length() > FULL_NAME_MAX_LENGTH) {
            throw new BusinessException(INVALID_FULL_NAME,
                    "Full legal name must be between 1 and " + FULL_NAME_MAX_LENGTH + " characters.", HttpStatus.BAD_REQUEST);
        }
        return name;
    }

    /** selected director must belong to SAME onboarding; null clears; independent of UBO itself. */
    private MerchantOnboardingDirector resolveDirector(MerchantOnboarding app, Long directorId) {
        if (directorId == null) return null;
        return directorRepository.findById(directorId)
                .filter(d -> d.getOnboarding() != null && app.getId().equals(d.getOnboarding().getId()))
                .orElseThrow(() -> new BusinessException(INVALID_DIRECTOR,
                        "Selected director does not belong to this onboarding application.", HttpStatus.BAD_REQUEST));
    }

    /**
     * Duplicate PAN detection within one onboarding application. Comparison uses
     * the keyed HMAC fingerprint, never plaintext. Rows created before the
     * fingerprint migration are lazily backfilled when they are comparable.
     */
    private void ensurePanNotDuplicate(Long onboardingId, String fingerprint, Long excludeUboId) {
        for (MerchantOnboardingUBO existing : uboRepository.findByOnboarding_Id(onboardingId)) {
            if (excludeUboId != null && excludeUboId.equals(existing.getId())) continue;
            String existingFingerprint = existing.getPanFingerprint();
            if (existingFingerprint == null) {
                existingFingerprint = backfillFingerprint(existing);
            }
            if (fingerprint.equals(existingFingerprint)) {
                throw new BusinessException(DUPLICATE_UBO_PAN,
                        "A UBO with this PAN is already declared for this onboarding application.", HttpStatus.CONFLICT);
            }
        }
    }

    /** Best-effort legacy backfill; never logs or returns the PAN. */
    private String backfillFingerprint(MerchantOnboardingUBO existing) {
        try {
            if (existing.getPanNumberEncrypted() == null) return null;
            String normalized = PanGstinValidator.normalizePan(
                    panEncryptionService.decrypt(existing.getPanNumberEncrypted()));
            String fingerprint = panFingerprintService.fingerprint(normalized);
            existing.setPanFingerprint(fingerprint);
            uboRepository.save(existing);
            return fingerprint;
        } catch (RuntimeException ex) {
            return null;   // not comparable (e.g. legacy key); DB unique index still protects new rows
        }
    }

    private void assertUboApplicable(MerchantOnboardingDetails details) {
        if (details != null && !ownershipPolicy.isUboApplicable(details.getEntityType())) {
            throw new BusinessException(UBO_NOT_APPLICABLE,
                    "UBO declaration is not applicable for this entity type.", HttpStatus.BAD_REQUEST);
        }
    }

    private MerchantOnboardingDetails detailsFor(MerchantOnboarding app) {
        return detailsRepository.findByOnboarding_Id(app.getId()).orElse(null);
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
