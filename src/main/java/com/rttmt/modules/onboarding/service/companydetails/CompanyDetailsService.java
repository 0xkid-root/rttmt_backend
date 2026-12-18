
package com.rttmt.modules.onboarding.service.companydetails;

import com.rttmt.integration.providers.company.CompanyVerificationProvider;
import com.rttmt.integration.providers.company.CompanyVerificationResult;
import com.rttmt.modules.onboarding.OnboardingSteps;
import com.rttmt.modules.onboarding.dto.request.CompanyDetailsRequest;
import com.rttmt.modules.onboarding.dto.response.CompanyDetailsResponse;
import com.rttmt.modules.onboarding.entity.Address;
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
import java.util.List;
import java.util.Objects;

@Service
public class CompanyDetailsService {

    public static final int COMPANY_DETAILS_STEP =
            OnboardingSteps.COMPANY_DETAILS_STEP;

    public static final String VERIFICATION_STATE_CHANGED =
            "VERIFICATION_STATE_CHANGED";

    private final MerchantOnboardingRepository onboardingRepository;
    private final MerchantOnboardingDetailsRepository detailsRepository;
    private final MerchantOnboardingStepProgressRepository progressRepository;
    private final MerchantOnboardingDirectorRepository directorRepository;
    private final CompanyVerificationProvider companyVerificationProvider;
    private final PanEncryptionService panEncryptionService;
    private final TransactionTemplate transactionTemplate;

    public CompanyDetailsService(
            MerchantOnboardingRepository onboardingRepository,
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

    // ---------------------------------------------------------------
    // CIN VERIFICATION
    // ---------------------------------------------------------------
    // CIN VERIFICATION (STEP 3) - CrimeScan
    // ---------------------------------------------------------------

    /**
     * Stale PENDING recovery guard. If a previous process crashed after phase 1 (attempt marked PENDING + committed)
     * and before phase 3 persisted the provider result, the attempt would otherwise block retries forever.
     * We treat PENDING as active only within this window; older PENDING attempts are recovered as a new attempt.
     * No scheduler/Redis/Kafka: this is a simple timestamp-based recovery using the existing audited updatedAt.
     */
    private static final java.time.Duration PENDING_ATTEMPT_RECOVERY_TIMEOUT = java.time.Duration.ofMinutes(2);

    public CompanyDetailsResponse verifyCin(
            String onboardingReference,
            String cinNumber) {

        VerificationDecision decision = transactionTemplate.execute(
                status -> beginOrResolveCinVerification(onboardingReference, cinNumber)
        );

        if (decision == null) {
            throw new BusinessException(
                    "CIN_VERIFICATION_START_FAILED",
                    "Unable to start CIN verification.",
                    HttpStatus.CONFLICT
            );
        }

        if (decision.response() != null) {
            return decision.response();
        }

        CompanyVerificationResult result =
                companyVerificationProvider.verifyCin(decision.cin(), null);

        return transactionTemplate.execute(
                status -> persistCinVerificationResult(
                        onboardingReference,
                        decision.attemptId(),
                        decision.cin(),
                        result
                )
        );
    }

    private VerificationDecision beginOrResolveCinVerification(
            String onboardingReference,
            String cinNumber) {

        MerchantOnboarding app = findEditable(onboardingReference);
        String cin = validateCinFormat(cinNumber);

        MerchantOnboardingDetails details =
                detailsRepository.findByOnboarding_Id(app.getId())
                        .orElseGet(() -> newDetails(app));

        String existingCin = normalizeCin(details.getCinNumber());
        boolean sameCin = existingCin != null && existingCin.equals(cin);

        // Case B: same CIN + VERIFIED with a valid persisted successful result -> reuse, no provider call / no new attempt.
        if (sameCin && details.getRegistryVerificationStatus() == RegistryVerificationStatus.VERIFIED) {
            return VerificationDecision.reuse(toResponse(
                    app.getOnboardingReference(),
                    details,
                    directorRepository.findByOnboarding_Id(app.getId())
            ));
        }

        // Case E: same CIN + active PENDING -> block duplicate concurrent request.
        if (sameCin
                && details.getRegistryVerificationStatus() == RegistryVerificationStatus.PENDING
                && details.getCinVerificationAttemptId() != null
                && !isStalePendingAttempt(details)) {
            throw new BusinessException(
                    "CIN_VERIFICATION_IN_PROGRESS",
                    "CIN verification is already in progress for this CIN. Please wait for the current attempt to complete.",
                    HttpStatus.CONFLICT
            );
        }

        // Cases A/C/D/E(stale PENDING recovery): start a new attempt. Clears stale provider verification data/directors.
        String attemptId = java.util.UUID.randomUUID().toString();
        details.setCinNumber(cin);
        details.setCinVerificationAttemptId(attemptId);
        details.setRegistryVerificationStatus(RegistryVerificationStatus.PENDING);
        details.setRegistryVerificationReference(null);
        details.setRegistryVerifiedAt(null);
        details.setRegistryProvider(null);
        details.setCompanyStatus(null);
        details.setCompanyRegistrationNumber(null);
        details.setCompanyCategory(null);
        details.setClassOfCompany(null);
        details.setCompanySubCategory(null);
        details.setCompanyEmail(null);
        details.setLastBalanceSheetDate(null);
        details.setLastAgmDate(null);
        details.setAuthorisedCapital(null);
        details.setPaidUpCapital(null);
        details.setIndustry(null);
        details.setProviderEntityType(null);
        details.setProviderRegisteredAddress(null);
        detailsRepository.saveAndFlush(details);

        // Old directors belong to the previous CIN verification state and must not be exposed while a new attempt is pending.
        directorRepository.deleteByOnboarding_Id(app.getId());
        directorRepository.flush();

        return VerificationDecision.start(attemptId, cin);
    }

    private static boolean isStalePendingAttempt(MerchantOnboardingDetails details) {
        Instant updatedAt = details.getUpdatedAt();
        if (updatedAt == null) {
            // No timestamp means we cannot prove the attempt is active; allow safe recovery/retry.
            return true;
        }
        return updatedAt.isBefore(Instant.now().minus(PENDING_ATTEMPT_RECOVERY_TIMEOUT));
    }

    private CompanyDetailsResponse persistCinVerificationResult(
            String onboardingReference,
            String attemptId,
            String cin,
            CompanyVerificationResult result) {

        MerchantOnboarding app = findEditable(onboardingReference);
        MerchantOnboardingDetails details = detailsRepository.findByOnboarding_Id(app.getId()).orElse(null);
        if (details == null
                || !attemptId.equals(details.getCinVerificationAttemptId())
                || !cin.equals(normalizeCin(details.getCinNumber()))) {
            MerchantOnboardingDetails current = detailsRepository.findByOnboarding_Id(app.getId()).orElse(null);
            return toResponse(onboardingReference, current, directorRepository.findByOnboarding_Id(app.getId()));
        }

        if (result == null || !result.verified()) {
            details.setRegistryVerificationStatus(
                    failureStatus(result == null ? null : result.status())
            );
            details.setRegistryVerificationReference(null);
            details.setRegistryVerifiedAt(null);
            detailsRepository.save(details);
            return toResponse(
                    app.getOnboardingReference(),
                    details,
                    directorRepository.findByOnboarding_Id(app.getId())
            );
        }

        applyProvider(details, details.getEntityType(), cin, result);
        detailsRepository.save(details);

        // Delete once, then persist provider directors for this verification only.
        directorRepository.deleteByOnboarding_Id(app.getId());
        directorRepository.flush();
        persistDirectors(app, result.directors());

        return toResponse(
                app.getOnboardingReference(),
                details,
                directorRepository.findByOnboarding_Id(app.getId())
        );
    }

    private record VerificationDecision(String attemptId, String cin, CompanyDetailsResponse response) {
        static VerificationDecision reuse(CompanyDetailsResponse response) {
            return new VerificationDecision(null, null, response);
        }

        static VerificationDecision start(String attemptId, String cin) {
            return new VerificationDecision(attemptId, cin, null);
        }
    }

    @Transactional
    public CompanyDetailsResponse saveCompanyDetails(
            String onboardingReference,
            CompanyDetailsRequest request) {

        MerchantOnboarding app = findEditable(onboardingReference);

        CinValidator.validate(
                request.entityType(),
                request.cinNumber()
        );

        PanGstinValidator.validatePan(request.companyPan());
        PanGstinValidator.validateGstin(request.gstin());

        MerchantOnboardingDetails details =
                detailsRepository.findByOnboarding_Id(app.getId())
                        .orElseGet(() -> newDetails(app));

        // Capture previous identifiers before overwriting.
        String previousCin =
                normalizeCin(details.getCinNumber());

        String previousGstin =
                normalizeGstin(details.getGstin());

        details.setEntityType(request.entityType());

        String newCin =
                CinValidator.normalizeCin(request.cinNumber());

        details.setCinNumber(newCin);
        details.setLegalEntityName(request.legalEntityName().trim());
        details.setIncorporationDate(request.incorporationDate());

        // Company PAN encrypted at rest.
        details.setCompanyPanEncrypted(
                panEncryptionService.encrypt(
                        request.companyPan().trim().toUpperCase()
                )
        );

        String newGstin = normalizeGstin(request.gstin());
        details.setGstin(newGstin);

        // Reset verification metadata only when identifiers change.
        boolean cinChanged =
                !Objects.equals(previousCin, newCin);

        boolean gstinChanged =
                !Objects.equals(previousGstin, newGstin);

        if (cinChanged) {
            resetCinVerification(details);
            // Old directors belong to the previous CIN verification; they must not remain associated with a new CIN.
            directorRepository.deleteByOnboarding_Id(app.getId());
            directorRepository.flush();
        }

        if (gstinChanged) {
            resetGstinVerification(details);
        }

        if (details.getRegistryVerificationStatus() == null) {
            details.setRegistryVerificationStatus(
                    RegistryVerificationStatus.NOT_STARTED
            );
        }

        detailsRepository.save(details);
        app.setDetails(details);

        // Step 3 progress COMPLETED after successful persistence.
        MerchantOnboardingStepProgress progress =
                app.getStepProgress().stream()
                        .filter(p ->
                                p.getStepNumber() == COMPANY_DETAILS_STEP
                        )
                        .findFirst()
                        .orElseGet(() -> {
                            MerchantOnboardingStepProgress p =
                                    new MerchantOnboardingStepProgress();

                            p.setOnboarding(app);
                            p.setStepNumber(COMPANY_DETAILS_STEP);
                            app.getStepProgress().add(p);

                            return p;
                        });

        progress.setStepStatus(OnboardingStepStatus.COMPLETED);
        progress.setCompletedAt(Instant.now());

        // Advance to Step 4 only after successful persistence.
        if (app.getCurrentStep() <= COMPANY_DETAILS_STEP) {
            app.setCurrentStep(
                    OnboardingSteps.BUSINESS_ADDRESS_STEP
            );

            app.setCurrentStage(
                    OnboardingSteps.stageForStep(
                            OnboardingSteps.BUSINESS_ADDRESS_STEP
                    )
            );
        }

        onboardingRepository.save(app);

        return toResponse(
                app.getOnboardingReference(),
                details,
                directorRepository.findByOnboarding_Id(app.getId())
        );
    }

    // ---------------------------------------------------------------
    // GET COMPANY DETAILS
    // ---------------------------------------------------------------

    @Transactional(readOnly = true)
    public CompanyDetailsResponse getCompanyDetails(
            String onboardingReference) {

        MerchantOnboarding app =
                onboardingRepository.findByOnboardingReference(
                        onboardingReference
                ).orElseThrow(() ->
                        new ResourceNotFoundException(
                                "Onboarding application",
                                onboardingReference
                        )
                );

        MerchantOnboardingDetails details =
                detailsRepository.findByOnboarding_Id(app.getId())
                        .orElse(null);

        boolean completed =
                app.getStepProgress().stream()
                        .anyMatch(p ->
                                p.getStepNumber() == COMPANY_DETAILS_STEP
                                        && p.getStepStatus()
                                        == OnboardingStepStatus.COMPLETED
                        );

        List<MerchantOnboardingDirector> directors =
                directorRepository.findByOnboarding_Id(app.getId());

        return toResponse(
                app.getOnboardingReference(),
                details,
                directors
        ).withCompleted(completed);
    }

    // ---------------------------------------------------------------
    // ONBOARDING HELPERS
    // ---------------------------------------------------------------

    private MerchantOnboarding findEditable(
            String onboardingReference) {

        MerchantOnboarding app =
                onboardingRepository.findByOnboardingReferenceForUpdate(
                        onboardingReference
                ).orElseThrow(() ->
                        new ResourceNotFoundException(
                                "Onboarding application",
                                onboardingReference
                        )
                );

        if (!app.isEditable()) {
            throw new BusinessException(
                    OnboardingSteps.ONBOARDING_NOT_EDITABLE,
                    "Application is not editable in its current status.",
                    HttpStatus.CONFLICT
            );
        }

        return app;
    }

    private MerchantOnboardingDetails newDetails(
            MerchantOnboarding app) {

        MerchantOnboardingDetails details =
                new MerchantOnboardingDetails();

        details.setOnboarding(app);
        app.setDetails(details);

        return details;
    }

    // ---------------------------------------------------------------
    // APPLY PROVIDER RESPONSE
    // ---------------------------------------------------------------

    private void applyProvider(
            MerchantOnboardingDetails details,
            BusinessEntityType entityType,
            String cin,
            CompanyVerificationResult result) {

        if (entityType != null) {
            details.setEntityType(entityType);
        }
        details.setCinNumber(cin);

        if (result.legalEntityName() != null
                && !result.legalEntityName().isBlank()) {

            details.setLegalEntityName(result.legalEntityName());
        }

        if (result.incorporationDate() != null) {
            details.setIncorporationDate(result.incorporationDate());
        }

        details.setRegistryVerificationStatus(
                result.isSimulated()
                        ? RegistryVerificationStatus.SIMULATED
                        : RegistryVerificationStatus.VERIFIED
        );

        if (result.companyStatus() != null) {
            details.setCompanyStatus(result.companyStatus());
        }

        details.setRegistryProvider(result.provider());
        details.setRegistryVerifiedAt(Instant.now());
        details.setRegistryVerificationReference(
                result.verificationReference()
        );

        CompanyVerificationResult.ProviderCompanyData p =
                result.providerCompanyData();

        if (p != null) {

            if (p.cin() != null && !p.cin().isBlank()) {
                details.setCinNumber(
                        p.cin().trim().toUpperCase(java.util.Locale.ROOT)
                );
            }

            if (p.companyName() != null && !p.companyName().isBlank()) {
                details.setLegalEntityName(p.companyName().trim());
            }

            if (p.incorporationDate() != null) {
                details.setIncorporationDate(p.incorporationDate());
            }

            if (p.companyStatus() != null) {
                details.setCompanyStatus(p.companyStatus());
            }

            setIfPresent(
                    p.registrationNumber(),
                    details::setCompanyRegistrationNumber
            );

            setIfPresent(
                    p.companyCategory(),
                    details::setCompanyCategory
            );

            setIfPresent(
                    p.classOfCompany(),
                    details::setClassOfCompany
            );

            setIfPresent(
                    p.companySubCategory(),
                    details::setCompanySubCategory
            );

            setIfPresent(
                    p.companyEmail(),
                    details::setCompanyEmail
            );

            setIfPresent(
                    p.authorisedCapital(),
                    details::setAuthorisedCapital
            );

            setIfPresent(
                    p.paidUpCapital(),
                    details::setPaidUpCapital
            );

            setIfPresent(
                    p.industry(),
                    details::setIndustry
            );

            setIfPresent(
                    p.entityType(),
                    details::setProviderEntityType
            );

            if (p.lastBalanceSheetDate() != null) {
                details.setLastBalanceSheetDate(
                        p.lastBalanceSheetDate()
                );
            }

            if (p.lastAgmDate() != null) {
                details.setLastAgmDate(p.lastAgmDate());
            }

            applyProviderRegisteredAddress(
                    details,
                    p.registeredAddress()
            );
        }
    }

    private static void setIfPresent(
            String value,
            java.util.function.Consumer<String> setter) {

        if (value != null && !value.isBlank()) {
            setter.accept(value.trim());
        }
    }

    // ---------------------------------------------------------------
    // PROVIDER REGISTERED ADDRESS
    // ---------------------------------------------------------------

    private static void applyProviderRegisteredAddress(
            MerchantOnboardingDetails details,
            String providerAddress) {

        if (providerAddress == null || providerAddress.isBlank()) {
            return;
        }

        String line = providerAddress.trim();

        if (line.isEmpty()) {
            return;
        }

        // Preserve the complete original provider address separately.
        details.setProviderRegisteredAddress(line);

        Address address = details.getRegisteredAddress();

        boolean merchantHasAddress =
                address != null
                        && !isBlank(address.getAddressLine());

        // Never overwrite merchant-submitted Step 4 address.
        if (merchantHasAddress) {
            return;
        }

        // Do not silently truncate a long provider address.
        if (line.length() > 255) {
            return;
        }

        if (address == null) {
            address = new Address();
        }

        address.setAddressLine(line);
        details.setRegisteredAddress(address);
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    // ---------------------------------------------------------------
    // VERIFICATION STALENESS RESET
    // ---------------------------------------------------------------

    private static String normalizeCin(String value) {
        return CinValidator.normalizeCin(value);
    }

    private static String validateCinFormat(String value) {
        String cin = normalizeCin(value);
        if (cin == null || cin.isBlank()) {
            throw new BusinessException(CinValidator.CIN_REQUIRED, "CIN is required.", HttpStatus.BAD_REQUEST);
        }
        if (cin.length() > 21) {
            throw new BusinessException(CinValidator.REGISTRATION_TOO_LONG, "Registration identifier is too long.", HttpStatus.BAD_REQUEST);
        }
        // Keep existing verification format validation: valid corporate CIN or LLPIN is accepted;
        // no saved entity type is required and no comparison to saved entity type is made.
        if (!CinValidator.isValidCinFormat(cin) && !CinValidator.isValidLlpinFormat(cin)) {
            throw new BusinessException(CinValidator.INVALID_CIN, "CIN must be a valid 21-character Corporate Identity Number or LLPIN.", HttpStatus.BAD_REQUEST);
        }
        return cin;
    }

    private static String normalizeGstin(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }

        return value.trim().toUpperCase(java.util.Locale.ROOT);
    }

    /**
     * CIN changed:
     * Clear old CIN verification metadata.
     * Do not modify GSTIN, PAN, merchant address or incorporation data.
     */
    private static void resetCinVerification(
            MerchantOnboardingDetails details) {

        details.setRegistryVerificationStatus(
                RegistryVerificationStatus.NOT_STARTED
        );

        details.setRegistryVerificationReference(null);
        details.setRegistryVerifiedAt(null);
        details.setRegistryProvider(null);
        details.setCinVerificationAttemptId(null);
        details.setCompanyStatus(null);

        details.setCompanyRegistrationNumber(null);
        details.setCompanyCategory(null);
        details.setClassOfCompany(null);
        details.setCompanySubCategory(null);
        details.setCompanyEmail(null);

        details.setLastBalanceSheetDate(null);
        details.setLastAgmDate(null);

        details.setAuthorisedCapital(null);
        details.setPaidUpCapital(null);
        details.setIndustry(null);
        details.setProviderEntityType(null);

        details.setProviderRegisteredAddress(null);

        // Merchant legal name, incorporation date, entity type,
        // CIN, GSTIN, PAN and Step 4 address remain untouched.
    }

    /**
     * GSTIN changed:
     * Clear old GSTIN verification metadata.
     * Do not modify CIN verification metadata.
     */
    private static void resetGstinVerification(
            MerchantOnboardingDetails details) {

        details.setGstinVerificationStatus(
                RegistryVerificationStatus.NOT_STARTED
        );

        details.setGstinVerificationReference(null);
        details.setGstinVerifiedAt(null);
        details.setGstinVerifiedGstin(null);

        details.setGstinStatus(null);
        details.setGstinLegalName(null);
        details.setGstinTradeName(null);
        details.setGstinRegistrationDate(null);
        details.setGstinConstitutionOfBusiness(null);
        details.setGstinNatureOfBusinessConstitution(null);
        details.setGstinTaxpayerType(null);
        details.setGstinCancellationDate(null);
        details.setGstinBusinessActivities(null);
        details.setGstinStateJurisdiction(null);
        details.setGstinCentralJurisdiction(null);
        details.setGstinAadhaarVerificationFlag(null);
        details.setGstinAadhaarVerificationDate(null);
        details.setGstinEkycVerificationFlag(null);
        details.setGstinFieldVisitConducted(null);
        details.setGstinEInvoiceStatus(null);
        details.setGstinCompositionRegistration(null);
        details.setGstinHsnSacDetails(null);

        // CIN verification, PAN, address, merchant legal name,
        // entity type and incorporation date remain untouched.
    }

    // ---------------------------------------------------------------
    // PROVIDER FAILURE STATUS
    // ---------------------------------------------------------------

    private static RegistryVerificationStatus failureStatus(
            String providerStatus) {

        if (providerStatus == null) {
            return RegistryVerificationStatus.UNAVAILABLE;
        }

        return switch (
                providerStatus.toUpperCase(java.util.Locale.ROOT)
        ) {
            case "FAILED" ->
                    RegistryVerificationStatus.FAILED;

            case "PENDING" ->
                    RegistryVerificationStatus.PENDING;

            case "SIMULATED" ->
                    RegistryVerificationStatus.SIMULATED;

            case "NOT_STARTED" ->
                    RegistryVerificationStatus.NOT_STARTED;

            default ->
                    RegistryVerificationStatus.UNAVAILABLE;
        };
    }

    // ---------------------------------------------------------------
    // DIRECTOR RECONCILIATION
    // ---------------------------------------------------------------

    /**
     * Reconcile provider directors using DIN first and name as fallback.
     * Does not blindly delete and recreate existing directors.
     */
    private void persistDirectors(
            MerchantOnboarding app,
            List<CompanyVerificationResult.DirectorInfo> directors) {

        List<CompanyVerificationResult.DirectorInfo> infos =
                directors == null ? List.of() : directors;

        java.util.Map<String, MerchantOnboardingDirector> byDin =
                new java.util.HashMap<>();

        java.util.Map<String, MerchantOnboardingDirector> byName =
                new java.util.HashMap<>();

        for (MerchantOnboardingDirector existing :
                directorRepository.findByOnboarding_Id(app.getId())) {

            String existingDin =
                    normalizeDin(existing.getDinNumber());

            if (existingDin != null) {
                byDin.put(dinKey(existingDin), existing);
            }

            String existingName =
                    nameKey(existing.getFullName());

            if (existingName != null) {
                byName.putIfAbsent(existingName, existing);
            }
        }

        java.util.Set<String> seen =
                new java.util.HashSet<>();

        for (CompanyVerificationResult.DirectorInfo info : infos) {

            if (info == null
                    || info.fullName() == null
                    || info.fullName().isBlank()) {
                continue;
            }

            String din = normalizeDin(info.dinNumber());
            String fullName = info.fullName().trim();

            String keyDin =
                    din != null ? dinKey(din) : null;

            String keyName = nameKey(fullName);

            // Avoid duplicate DINs and duplicate names in provider payload.
            if ((keyDin != null && seen.contains(keyDin))
                    || seen.contains(keyName)) {
                continue;
            }

            // Match by DIN first.
            MerchantOnboardingDirector match = null;

            if (keyDin != null) {
                match = byDin.get(keyDin);
            }

            // Name fallback only when DINs do not conflict.
            if (match == null) {

                MerchantOnboardingDirector nameMatch =
                        byName.get(keyName);

                if (nameMatch != null) {

                    String existingDin =
                            normalizeDin(nameMatch.getDinNumber());

                    boolean conflictingDin =
                            din != null
                                    && existingDin != null
                                    && !existingDin.equalsIgnoreCase(din);

                    if (!conflictingDin) {
                        match = nameMatch;
                    }
                }
            }

            MerchantOnboardingDirector director;

            if (match != null) {

                director = match;

                // Fill missing DIN only. Never clear an existing DIN.
                if (din != null
                        && normalizeDin(director.getDinNumber()) == null) {
                    director.setDinNumber(din);
                }

            } else {

                director = new MerchantOnboardingDirector();
                director.setOnboarding(app);
                director.setDinNumber(din);
            }

            director.setFullName(fullName);
            director.setDesignation(info.designation());
            director.setAppointmentDate(info.appointmentDate());
            director.setDirectorStatus(info.directorStatus());

            director.setDisqualified1642(info.disqualified1642());
            director.setDinDeactivated(info.dinDeactivated());

            director.setSource(
                    info.source() != null
                            ? info.source()
                            : companyVerificationProvider.providerName()
            );

            director.setRetrievedAt(Instant.now());

            directorRepository.save(director);

            // Mark processed to prevent duplicates in this payload.
            if (keyDin != null) {
                seen.add(keyDin);
            }

            seen.add(keyName);

            if (keyDin != null) {
                byDin.putIfAbsent(keyDin, director);
            }

            byName.putIfAbsent(keyName, director);
        }
    }

    /**
     * DIN normalization:
     * Blank or over-length DIN becomes null.
     * Never invent a DIN.
     */
    private static String normalizeDin(String din) {

        if (din == null) {
            return null;
        }

        String normalized = din.trim();

        if (normalized.isEmpty() || normalized.length() > 8) {
            return null;
        }

        return normalized;
    }

    private static String dinKey(String din) {
        return "din:" +
                din.trim().toUpperCase(java.util.Locale.ROOT);
    }

    private static String nameKey(String fullName) {

        if (fullName == null || fullName.isBlank()) {
            return null;
        }

        return "name:" +
                fullName.trim().toLowerCase(java.util.Locale.ROOT);
    }

    // ---------------------------------------------------------------
    // RESPONSE MAPPER
    // ---------------------------------------------------------------

    private CompanyDetailsResponse toResponse(
            String onboardingReference,
            MerchantOnboardingDetails details,
            List<MerchantOnboardingDirector> directors) {

        return CompanyDetailsResponse.from(
                onboardingReference,
                details,
                directors
        );
    }
}
