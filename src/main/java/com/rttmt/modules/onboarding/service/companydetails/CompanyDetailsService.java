package com.rttmt.modules.onboarding.service.companydetails;

import com.rttmt.integration.providers.company.CompanyVerificationProvider;
import com.rttmt.integration.providers.company.CompanyVerificationResult;
import com.rttmt.modules.onboarding.dto.request.CompanyDetailsRequest;
import com.rttmt.modules.onboarding.dto.response.CompanyDetailsResponse;
import com.rttmt.modules.onboarding.entity.MerchantOnboarding;
import com.rttmt.modules.onboarding.entity.MerchantOnboardingDetails;
import com.rttmt.modules.onboarding.entity.MerchantOnboardingDirector;
import com.rttmt.modules.onboarding.entity.MerchantOnboardingStepProgress;
import com.rttmt.modules.onboarding.enums.BusinessEntityType;
import com.rttmt.modules.onboarding.enums.OnboardingStepStatus;
import com.rttmt.modules.onboarding.enums.RegistryVerificationStatus;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingDetailsRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingDirectorRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingStepProgressRepository;
import com.rttmt.modules.onboarding.OnboardingSteps;
import com.rttmt.modules.onboarding.service.security.PanEncryptionService;
import com.rttmt.modules.onboarding.service.validation.CinValidator;
import com.rttmt.modules.onboarding.service.validation.PanGstinValidator;
import com.rttmt.shared.exception.BusinessException;
import com.rttmt.shared.exception.ResourceNotFoundException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Step 3 Company Details. Transactional; reuses existing `merchant_onboarding`
 * + `merchant_onboarding_details` + `merchant_onboarding_step_progress` +
 * `merchant_onboarding_directors`. PAN encrypted (AES-256-GCM), never plaintext/
 * logged/returned (masked). No Step4+. No OTP/MSG91 changes. No ownership.
 */
@Service
public class CompanyDetailsService {

    public static final int COMPANY_DETAILS_STEP = OnboardingSteps.COMPANY_DETAILS_STEP;
    public static final String VERIFICATION_STATE_CHANGED = "VERIFICATION_STATE_CHANGED";

    private final MerchantOnboardingRepository onboardingRepository;
    private final MerchantOnboardingDetailsRepository detailsRepository;
    private final MerchantOnboardingStepProgressRepository progressRepository;
    private final MerchantOnboardingDirectorRepository directorRepository;
    private final CompanyVerificationProvider companyVerificationProvider;
    private final PanEncryptionService panEncryptionService;
    private final TransactionTemplate transactionTemplate;

    public CompanyDetailsService(MerchantOnboardingRepository onboardingRepository,
                                 MerchantOnboardingDetailsRepository detailsRepository,
                                 MerchantOnboardingStepProgressRepository progressRepository,
                                 MerchantOnboardingDirectorRepository directorRepository,
                                 CompanyVerificationProvider companyVerificationProvider,
                                 PanEncryptionService panEncryptionService,
                                 PlatformTransactionManager transactionManager) {
        this.onboardingRepository = onboardingRepository;
        this.detailsRepository = detailsRepository;
        this.progressRepository = progressRepository;
        this.directorRepository = directorRepository;
        this.companyVerificationProvider = companyVerificationProvider;
        this.panEncryptionService = panEncryptionService;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    // --------------------------------------------------------------- CIN verify

    /**
     * Verify/re-verify CIN + retrieve company/directors.
     *
     * <p><b>Concurrency:</b> NOT one long transaction. Phase 1 short read-only
     * check; provider called OUTSIDE any transaction/row lock; Phase 2 re-opens
     * a transaction, re-locks, and RE-CHECKS editability/state before persisting.
     */
    public CompanyDetailsResponse verifyCin(String onboardingReference, BusinessEntityType entityType, String cinNumber) {
        // Phase 1: SHORT read-only transaction; release before slow provider call. (Avoids self-invocation issues.)
        String cin = transactionTemplate.execute(status -> readVerificationContext(onboardingReference, entityType, cinNumber));

        // Provider call OUTSIDE any transaction/row lock.
        CompanyVerificationResult result = companyVerificationProvider.verifyCin(cin, entityType.name());

        // Phase 2: NEW transaction; re-lock; RE-CHECK editability/state; persist.
        return transactionTemplate.execute(status -> persistVerification(onboardingReference, entityType, cin, result));
    }

    private String readVerificationContext(String onboardingReference, BusinessEntityType entityType, String cinNumber) {
        findEditableReadOnly(onboardingReference);                 // short read-only check
        CinValidator.validate(entityType, cinNumber);
        return CinValidator.normalizeCin(cinNumber);
    }

    private CompanyDetailsResponse persistVerification(String onboardingReference, BusinessEntityType entityType,
                                                       String cin, CompanyVerificationResult result) {
        // recheck current state under lock (may have changed during provider call)
        MerchantOnboarding app = findEditable(onboardingReference);

        // CONCURRENCY: confirm entity type + CIN/LLPIN still match the ORIGINAL verification request.
        // Do not let an old provider response overwrite newer company details.
        MerchantOnboardingDetails current = detailsRepository.findByOnboarding_Id(app.getId()).orElse(null);
        if (current != null) {
            if (current.getEntityType() != null && current.getEntityType() != entityType) {
                throw new BusinessException(VERIFICATION_STATE_CHANGED,
                        "Entity type changed during verification; please re-verify.", HttpStatus.CONFLICT);
            }
            if (current.getCinNumber() != null && !current.getCinNumber().equalsIgnoreCase(cin)) {
                throw new BusinessException(VERIFICATION_STATE_CHANGED,
                        "CIN/LLPIN changed during verification; please re-verify.", HttpStatus.CONFLICT);
            }
        }
        // re-run format validation against current request values under lock
        CinValidator.validate(entityType, cin);

        MerchantOnboardingDetails details = (current != null) ? current : newDetails(app);

        // Persist provider info + directors ONLY on provider success; don't wipe on failure.
        if (result.verified()) {
            applyProvider(details, entityType, cin, result);
            detailsRepository.save(details);
            persistDirectors(app, result.directors());
        } else {
            // mark status; don't invent records; don't delete existing valid director data
            details.setRegistryVerificationStatus(RegistryVerificationStatus.UNAVAILABLE);
            detailsRepository.save(details);
        }

        return toResponse(app.getOnboardingReference(), details, directorRepository.findByOnboarding_Id(app.getId()));
    }

    // ------------------------------------------------------- save company details

    @Transactional
    public CompanyDetailsResponse saveCompanyDetails(String onboardingReference, CompanyDetailsRequest request) {
        MerchantOnboarding app = findEditable(onboardingReference);

        CinValidator.validate(request.entityType(), request.cinNumber());
        PanGstinValidator.validatePan(request.companyPan());
        PanGstinValidator.validateGstin(request.gstin());

        MerchantOnboardingDetails details = detailsRepository.findByOnboarding_Id(app.getId())
                .orElseGet(() -> newDetails(app));

        details.setEntityType(request.entityType());
        details.setCinNumber(CinValidator.normalizeCin(request.cinNumber()));
        details.setLegalEntityName(request.legalEntityName().trim());
        details.setIncorporationDate(request.incorporationDate());
        // company PAN encrypted at rest; never plaintext; never returned
        details.setCompanyPanEncrypted(panEncryptionService.encrypt(request.companyPan().trim().toUpperCase()));
        details.setGstin(request.gstin() == null || request.gstin().isBlank() ? null : request.gstin().trim().toUpperCase());
        if (details.getRegistryVerificationStatus() == null) {
            details.setRegistryVerificationStatus(RegistryVerificationStatus.NOT_STARTED);
        }
        detailsRepository.save(details);
        app.setDetails(details);

        // Step 3 progress COMPLETED only after validation + persistence; same transaction
        MerchantOnboardingStepProgress progress = app.getStepProgress().stream()
                .filter(p -> p.getStepNumber() == COMPANY_DETAILS_STEP).findFirst()
                .orElseGet(() -> {
                    MerchantOnboardingStepProgress p = new MerchantOnboardingStepProgress();
                    p.setOnboarding(app);
                    p.setStepNumber(COMPANY_DETAILS_STEP);
                    app.getStepProgress().add(p);
                    return p;
                });
        progress.setStepStatus(OnboardingStepStatus.COMPLETED);
        progress.setCompletedAt(Instant.now());

        // advance current stage/step only after successful persistence (stage3 -> stage4/step4); don't touch step4+
        if (app.getCurrentStep() <= COMPANY_DETAILS_STEP) {
            app.setCurrentStep(OnboardingSteps.BUSINESS_ADDRESS_STEP);
            app.setCurrentStage(OnboardingSteps.stageForStep(OnboardingSteps.BUSINESS_ADDRESS_STEP));
        }
        onboardingRepository.save(app);

        return toResponse(app.getOnboardingReference(), details, directorRepository.findByOnboarding_Id(app.getId()));
    }

    @Transactional(readOnly = true)
    public CompanyDetailsResponse getCompanyDetails(String onboardingReference) {
        MerchantOnboarding app = onboardingRepository.findByOnboardingReference(onboardingReference)
                .orElseThrow(() -> new ResourceNotFoundException("Onboarding application", onboardingReference));
        MerchantOnboardingDetails details = detailsRepository.findByOnboarding_Id(app.getId()).orElse(null);
        boolean completed = app.getStepProgress().stream()
                .anyMatch(p -> p.getStepNumber() == COMPANY_DETAILS_STEP && p.getStepStatus() == OnboardingStepStatus.COMPLETED);
        List<MerchantOnboardingDirector> directors = directorRepository.findByOnboarding_Id(app.getId());
        return toResponse(app.getOnboardingReference(), details, directors).withCompleted(completed);
    }

    // --------------------------------------------------------------- internals

    private MerchantOnboarding findEditableReadOnly(String onboardingReference) {
        MerchantOnboarding app = onboardingRepository.findByOnboardingReference(onboardingReference)
                .orElseThrow(() -> new ResourceNotFoundException("Onboarding application", onboardingReference));
        if (!app.isEditable()) {
            throw new BusinessException(OnboardingSteps.ONBOARDING_NOT_EDITABLE,
                    "Application is not editable in its current status.", HttpStatus.CONFLICT);
        }
        return app;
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

    private MerchantOnboardingDetails newDetails(MerchantOnboarding app) {
        MerchantOnboardingDetails d = new MerchantOnboardingDetails();
        d.setOnboarding(app);
        app.setDetails(d);
        return d;
    }

    private void applyProvider(MerchantOnboardingDetails details, BusinessEntityType entityType, String cin,
                               CompanyVerificationResult result) {
        details.setEntityType(entityType);
        details.setCinNumber(cin);
        if (result.legalEntityName() != null && !result.legalEntityName().isBlank()) {
            details.setLegalEntityName(result.legalEntityName());
        }
        if (result.incorporationDate() != null) {
            details.setIncorporationDate(result.incorporationDate());
        }
        details.setRegistryVerificationStatus(result.isSimulated()
                ? RegistryVerificationStatus.SIMULATED : RegistryVerificationStatus.VERIFIED);
        details.setCompanyStatus(result.companyStatus());
        details.setRegistryProvider(result.provider());
        details.setRegistryVerifiedAt(Instant.now());
    }

    /**
     * Reconciliation by DIN. NOT blindly deleting/recreating. Updates matching
     * existing directors, inserts new, skips duplicate DINs in provider list;
     * does NOT remove existing records on this successful call (preserve
     * historical/valid data); on provider failure this isn't called at all.
     */
    private void persistDirectors(MerchantOnboarding app, List<CompanyVerificationResult.DirectorInfo> directors) {
        List<CompanyVerificationResult.DirectorInfo> infos = directors == null ? List.of() : directors;

        // existing keyed; includes NULL-DIN keyed by normalized name (MySQL UNIQUE doesn't block duplicate NULLs)
        java.util.Map<String, MerchantOnboardingDirector> byKey = new java.util.HashMap<>();
        for (MerchantOnboardingDirector existing : directorRepository.findByOnboarding_Id(app.getId())) {
            byKey.put(directorKey(existing.getDinNumber(), existing.getFullName()), existing);
        }

        java.util.Set<String> seen = new java.util.HashSet<>();
        for (CompanyVerificationResult.DirectorInfo info : infos) {
            if (info == null || info.fullName() == null || info.fullName().isBlank()) {
                continue;
            }
            String din = info.dinNumber() == null || info.dinNumber().isBlank() ? null : info.dinNumber().trim();
            String fullName = info.fullName().trim();
            String key = directorKey(din, fullName);
            if (!seen.add(key)) {
                continue; // dedupe within provider list (incl. duplicate NULL-DIN same name)
            }

            MerchantOnboardingDirector d;
            if (byKey.containsKey(key)) {
                d = byKey.get(key);                 // reconcile existing; no delete/recreate; no duplicate NULL-DIN
            } else {
                d = new MerchantOnboardingDirector();
                d.setOnboarding(app);
                d.setDinNumber(din);
            }
            d.setFullName(fullName);
            d.setDesignation(info.designation());
            d.setAppointmentDate(info.appointmentDate());
            d.setDirectorStatus(info.directorStatus());
            d.setSource(info.source() != null ? info.source() : companyVerificationProvider.providerName());
            d.setRetrievedAt(Instant.now());
            directorRepository.save(d);             // @Version + UNIQUE(onboarding_id,din_number)
        }
    }

    /** Reconciliation key: DIN when present, else normalized name (prevents duplicate NULL-DIN records). */
    private static String directorKey(String din, String fullName) {
        if (din != null && !din.isBlank()) {
            return "din:" + din.trim().toUpperCase(java.util.Locale.ROOT);
        }
        return "name:" + fullName.trim().toLowerCase(java.util.Locale.ROOT);
    }

    private CompanyDetailsResponse toResponse(String onboardingReference, MerchantOnboardingDetails details,
                                              List<MerchantOnboardingDirector> directors) {
        return CompanyDetailsResponse.from(onboardingReference, details, directors);
    }
}











