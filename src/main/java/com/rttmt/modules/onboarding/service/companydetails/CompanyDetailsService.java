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
            // mark truthful status; don't invent records; don't delete existing valid director data;
            // NOT VERIFIED; failed/uncertain attempt never marked verified; merchant data untouched
            details.setRegistryVerificationStatus(failureStatus(result.status()));
            // a failed re-verification attempt has NO current provider verify_id; clear stale success reference.
            // registry_verified_at is NOT advanced on failure (records time of last SUCCESSFUL verification);
            // history retained via @AuditableEntity(@Version, updated_at); status=FAILED reflects latest attempt.
            details.setRegistryVerificationReference(null);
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

        // capture PREVIOUS saved (normalized) identifiers BEFORE overwriting, to detect actual change
        String previousCin = normalizeCin(details.getCinNumber());
        String previousGstin = normalizeGstin(details.getGstin());

        details.setEntityType(request.entityType());
        String newCin = CinValidator.normalizeCin(request.cinNumber());
        details.setCinNumber(newCin);
        details.setLegalEntityName(request.legalEntityName().trim());
        details.setIncorporationDate(request.incorporationDate());
        // company PAN encrypted at rest; never plaintext; never returned; PAN NOT touched by verification-staleness reset
        details.setCompanyPanEncrypted(panEncryptionService.encrypt(request.companyPan().trim().toUpperCase()));
        String newGstin = normalizeGstin(request.gstin());
        details.setGstin(newGstin);

        // ---- verification-staleness reset: ONLY when the relevant identifier actually changed ----
        boolean cinChanged = !java.util.Objects.equals(previousCin, newCin);
        boolean gstinChanged = !java.util.Objects.equals(previousGstin, newGstin);
        if (cinChanged) resetCinVerification(details);    // independent; GSTIN not touched when only CIN changes
        if (gstinChanged) resetGstinVerification(details); // independent; CIN not touched when only GSTIN changes
        // unchanged identifier -> preserve existing verification result; no CrimeScan call; no merchant data reset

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
        details.setEntityType(entityType);          // merchant-submitted type preserved; NOT overwritten by provider
        details.setCinNumber(cin);                  // normalized; provider CIN match already validated
        if (result.legalEntityName() != null && !result.legalEntityName().isBlank()) {
            details.setLegalEntityName(result.legalEntityName());   // provider legal name; preserve merchant if absent
        }
        if (result.incorporationDate() != null) {
            details.setIncorporationDate(result.incorporationDate()); // provider date; preserve merchant if absent
        }
        details.setRegistryVerificationStatus(result.isSimulated()
                ? RegistryVerificationStatus.SIMULATED : RegistryVerificationStatus.VERIFIED);
        // operational company status (e.g. Active) is SEPARATE from verification outcome; never implies VERIFIED
        if (result.companyStatus() != null) {
            details.setCompanyStatus(result.companyStatus());
        }
        details.setRegistryProvider(result.provider());
        details.setRegistryVerifiedAt(Instant.now());
        // provider verification reference (e.g. CrimeScan verify_id); not a credential; not provider name
        details.setRegistryVerificationReference(result.verificationReference());

        // ---- CrimeScan provider-returned data mapped onto existing/additive fields; null-safe; merchant data preserved ----
        CompanyVerificationResult.ProviderCompanyData p = result.providerCompanyData();
        if (p != null) {
            // provider CIN already validated to match submitted; store provider-returned canonical form if present
            if (p.cin() != null && !p.cin().isBlank()) {
                details.setCinNumber(p.cin().trim().toUpperCase(java.util.Locale.ROOT));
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
            setIfPresent(p.registrationNumber(), details::setCompanyRegistrationNumber);
            setIfPresent(p.companyCategory(), details::setCompanyCategory);
            setIfPresent(p.classOfCompany(), details::setClassOfCompany);
            setIfPresent(p.companySubCategory(), details::setCompanySubCategory);
            setIfPresent(p.companyEmail(), details::setCompanyEmail);
            setIfPresent(p.authorisedCapital(), details::setAuthorisedCapital);
            setIfPresent(p.paidUpCapital(), details::setPaidUpCapital);
            setIfPresent(p.industry(), details::setIndustry);
            setIfPresent(p.entityType(), details::setProviderEntityType);   // provider entity_type; merchant entity_type untouched
            if (p.lastBalanceSheetDate() != null) {
                details.setLastBalanceSheetDate(p.lastBalanceSheetDate());
            }
            if (p.lastAgmDate() != null) {
                details.setLastAgmDate(p.lastAgmDate());
            }
            // registered address: provider raw string -> existing reg_address_line; ONLY if merchant hasn't supplied Step-4 address
            applyProviderRegisteredAddress(details, p.registeredAddress());
        }
    }

    /** Only set provider value when non-blank; preserve existing/merchant value otherwise. */
    private static void setIfPresent(String value, java.util.function.Consumer<String> setter) {
        if (value != null && !value.isBlank()) {
            setter.accept(value.trim());
        }
    }

    /**
     * Provider registered_address (single raw string):
     * <ul>
     *   <li>raw FULL provider original retained in separate `provider_registered_address` (no truncation;
     *       provider source distinct from merchant Step-4 `reg_*`; not overwritten by Step-4 / GSTIN;
     *       not force-parsed into city/state/PIN).</li>
     *   <li>Step-4 `registeredAddress.addressLine` prefilled ONLY if merchant `reg_address_line` blank
     *       AND provider value fits VARCHAR(255); no partial truncated string; no invention; no Step-4 overwrite;
     *       no silent data loss into `reg_address_line` (full original retained in `provider_registered_address`;
     *       merchant can complete/edit Step-4).</li>
     * </ul>
     */
    private static void applyProviderRegisteredAddress(MerchantOnboardingDetails details, String providerAddress) {
        if (providerAddress == null || providerAddress.isBlank()) return;
        String line = providerAddress.trim();
        if (line.isEmpty()) return;
        // ORIGINAL provider address retained separately + full + unaltered; Step-4 `reg_*` separate + merchant-priority
        details.setProviderRegisteredAddress(line);   // never cleared/truncated/overwritten by Step-4; GSTIN can't touch
        // prefill Step-4 registered addressLine ONLY if merchant hasn't supplied it AND provider value fits VARCHAR(255)
        com.rttmt.modules.onboarding.entity.Address addr = details.getRegisteredAddress();
        boolean merchantHasAddress = addr != null && !isBlank(addr.getAddressLine());
        if (merchantHasAddress) return; // preserve merchant-submitted address; never overwrite
        if (line.length() > 255) return; // don't silently truncate; don't write partial; no silent data loss
        if (addr == null) addr = new com.rttmt.modules.onboarding.entity.Address();
        addr.setAddressLine(line);
        details.setRegisteredAddress(addr);
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    // ---------------- verification-staleness reset (identifier changed) ----------------

    private static String normalizeCin(String value) {
        return CinValidator.normalizeCin(value);   // trim + uppercase; null-safe
    }

    private static String normalizeGstin(String value) {
        if (value == null || value.isBlank()) return null;   // value-to-null / null-to-value safe
        return value.trim().toUpperCase(java.util.Locale.ROOT);
    }

    /** CIN changed: clear stale CIN verification; leave GSTIN + merchant + PAN + address + incorporation + entity untouched. */
    private static void resetCinVerification(MerchantOnboardingDetails d) {
        d.setRegistryVerificationStatus(RegistryVerificationStatus.NOT_STARTED);
        d.setRegistryVerificationReference(null);   // clear stale verify_id
        d.setRegistryVerifiedAt(null);             // clear verification timestamp
        d.setRegistryProvider(null);
        d.setCompanyStatus(null);                  // provider-returned GST... CIN operational status; not merchant-entered
        // stale CIN provider verification metadata no longer valid for new CIN
        d.setCompanyRegistrationNumber(null);
        d.setCompanyCategory(null);
        d.setClassOfCompany(null);
        d.setCompanySubCategory(null);
        d.setCompanyEmail(null);
        d.setLastBalanceSheetDate(null);
        d.setLastAgmDate(null);
        d.setAuthorisedCapital(null);
        d.setPaidUpCapital(null);
        d.setIndustry(null);
        d.setProviderEntityType(null);
        d.setProviderRegisteredAddress(null);   // stale provider-original address no longer valid for new CIN
        // `legal_entity_name`, `incorporation_date`, `entity_type`, `cin_number`, `gstin`, PAN, address untouched here
        // `reg_*` registered address + Step-4 address NOT modified; no GSTIN field touched
    }

    /** GSTIN changed: clear stale GST verification; leave CIN verification + merchant + PAN + address + incorporation + entity untouched. */
    private static void resetGstinVerification(MerchantOnboardingDetails d) {
        d.setGstinVerificationStatus(RegistryVerificationStatus.NOT_STARTED);
        d.setGstinVerificationReference(null);      // clear stale verify_id
        d.setGstinVerifiedAt(null);                // clear verification timestamp
        d.setGstinVerifiedGstin(null);             // clear verified GSTIN (old value)
        // stale GST provider metadata belonging to previous GSTIN
        d.setGstinStatus(null);
        d.setGstinLegalName(null);
        d.setGstinTradeName(null);
        d.setGstinRegistrationDate(null);
        d.setGstinConstitutionOfBusiness(null);
        d.setGstinNatureOfBusinessConstitution(null);
        d.setGstinTaxpayerType(null);
        d.setGstinCancellationDate(null);
        d.setGstinBusinessActivities(null);
        d.setGstinStateJurisdiction(null);
        d.setGstinCentralJurisdiction(null);
        d.setGstinAadhaarVerificationFlag(null);
        d.setGstinAadhaarVerificationDate(null);
        d.setGstinEkycVerificationFlag(null);
        d.setGstinFieldVisitConducted(null);
        d.setGstinEInvoiceStatus(null);
        d.setGstinCompositionRegistration(null);
        d.setGstinHsnSacDetails(null);
        // `gstin`, `cinNumber`, `registry_*`, PAN, address, merchant `legal_entity_name`, `entity_type`, incorporation NOT touched
    }

    /** Truthful existing registry status on provider failure; never VERIFIED. */
    private static RegistryVerificationStatus failureStatus(String providerStatus) {
        if (providerStatus == null) return RegistryVerificationStatus.UNAVAILABLE;
        return switch (providerStatus.toUpperCase(java.util.Locale.ROOT)) {
            case "FAILED" -> RegistryVerificationStatus.FAILED;
            case "PENDING" -> RegistryVerificationStatus.PENDING;
            case "SIMULATED" -> RegistryVerificationStatus.SIMULATED;   // simulated is NOT verified
            case "NOT_STARTED" -> RegistryVerificationStatus.NOT_STARTED;
            default -> RegistryVerificationStatus.UNAVAILABLE;          // incl. UNAVAILABLE
        };
    }

    /**
     * Reconciliation by DIN. NOT blindly deleting/recreating. Updates matching
     * existing directors, inserts new, skips duplicate DINs in provider list;
     * does NOT remove existing records on this successful call (preserve
     * historical/valid data); on provider failure this isn't called at all.
     */
    private void persistDirectors(MerchantOnboarding app, List<CompanyVerificationResult.DirectorInfo> directors) {
        List<CompanyVerificationResult.DirectorInfo> infos = directors == null ? List.of() : directors;

        // existing indexed TWO ways; includes NULL-DIN (MySQL UNIQUE doesn't block duplicate NULLs)
        java.util.Map<String, MerchantOnboardingDirector> byDin = new java.util.HashMap<>();
        java.util.Map<String, MerchantOnboardingDirector> byName = new java.util.HashMap<>();
        for (MerchantOnboardingDirector existing : directorRepository.findByOnboarding_Id(app.getId())) {
            String existingDin = normalizeDin(existing.getDinNumber());
            if (existingDin != null) byDin.put(dinKey(existingDin), existing);
            String existingName = nameKey(existing.getFullName());
            if (existingName != null) byName.putIfAbsent(existingName, existing); // first wins; no dup
        }

        java.util.Set<String> seen = new java.util.HashSet<>();
        for (CompanyVerificationResult.DirectorInfo info : infos) {
            if (info == null || info.fullName() == null || info.fullName().isBlank()) {
                continue;
            }
            String din = normalizeDin(info.dinNumber());            // trim; blank->null; over-long->null; NOT invented
            String fullName = info.fullName().trim();
            String keyDin = din != null ? dinKey(din) : null;
            String keyName = nameKey(fullName);
            // dedupe within provider payload by BOTH keys; duplicate DIN / duplicate null-DIN name prevented
            if ((keyDin != null && seen.contains(keyDin)) || seen.contains(keyName)) {
                continue;
            }

            // ---- matching: DIN first when available; safe name fallback; never match conflicting DINs ----
            MerchantOnboardingDirector match = null;
            if (keyDin != null) match = byDin.get(keyDin);
            if (match == null) {
                MerchantOnboardingDirector nameMatch = byName.get(keyName);
                if (nameMatch != null) {
                    String existingDin = normalizeDin(nameMatch.getDinNumber());
                    boolean conflictingDin = din != null && existingDin != null && !existingDin.equalsIgnoreCase(din);
                    if (!conflictingDin) match = nameMatch; // provider-null-DIN or existing-null-DIN; same person
                }
            }

            MerchantOnboardingDirector d;
            if (match != null) {
                d = match;                                  // reconcile existing; no delete/recreate; no duplicate
                // existing DIN preserved; provider DIN only fills a missing/blank existing DIN (never cleared to null)
                if (din != null && normalizeDin(d.getDinNumber()) == null) {
                    d.setDinNumber(din);
                }
            } else {
                d = new MerchantOnboardingDirector();
                d.setOnboarding(app);
                d.setDinNumber(din);                        // null stays null; NOT false/"No"
            }
            d.setFullName(fullName);
            d.setDesignation(info.designation());
            d.setAppointmentDate(info.appointmentDate());
            d.setDirectorStatus(info.directorStatus());
            // provider raw values; null if missing; NEVER converted to false/"No"; missing not invented
            d.setDisqualified1642(info.disqualified1642());
            d.setDinDeactivated(info.dinDeactivated());
            d.setSource(info.source() != null ? info.source() : companyVerificationProvider.providerName());
            d.setRetrievedAt(Instant.now());
            directorRepository.save(d);                     // @Version + UNIQUE(onboarding_id,din_number)

            // mark processed (both keys) to prevent duplicates in this payload
            if (keyDin != null) seen.add(keyDin);
            seen.add(keyName);
            // reflect just-processed record for subsequent provider entries in same payload
            if (keyDin != null) byDin.putIfAbsent(keyDin, d);
            byName.putIfAbsent(keyName, d);
        }
    }

    /** DIN trim; blank->null; over-long->null (din_number VARCHAR(8)); NOT invented; NOT converted to false/"No". */
    private static String normalizeDin(String din) {
        if (din == null) return null;
        String t = din.trim();
        if (t.isEmpty()) return null;
        if (t.length() > 8) return null;
        return t;
    }

    private static String dinKey(String din) {
        return "din:" + din.trim().toUpperCase(java.util.Locale.ROOT);
    }

    private static String nameKey(String fullName) {
        if (fullName == null || fullName.isBlank()) return null;
        return "name:" + fullName.trim().toLowerCase(java.util.Locale.ROOT);
    }

    private CompanyDetailsResponse toResponse(String onboardingReference, MerchantOnboardingDetails details,
                                              List<MerchantOnboardingDirector> directors) {
        return CompanyDetailsResponse.from(onboardingReference, details, directors);
    }
}











