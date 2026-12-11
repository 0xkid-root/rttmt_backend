package com.rttmt.modules.onboarding.signatory.service;

import com.rttmt.integration.providers.kyc.digilocker.DigiLockerFetchRequest;
import com.rttmt.integration.providers.kyc.digilocker.DigiLockerFetchResponse;
import com.rttmt.integration.providers.kyc.digilocker.DigiLockerInitiateRequest;
import com.rttmt.integration.providers.kyc.digilocker.DigiLockerInitiateResponse;
import com.rttmt.integration.providers.kyc.digilocker.DigiLockerProperties;
import com.rttmt.integration.providers.kyc.digilocker.DigiLockerStatus;
import com.rttmt.integration.providers.kyc.digilocker.DigiLockerVerificationProvider;
import com.rttmt.modules.onboarding.OnboardingSteps;
import com.rttmt.modules.onboarding.entity.MerchantOnboarding;
import com.rttmt.modules.onboarding.entity.MerchantOnboardingSignatory;
import com.rttmt.modules.onboarding.enums.DigiLockerOperationState;
import com.rttmt.modules.onboarding.enums.VerificationState;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingSignatoryRepository;
import com.rttmt.modules.onboarding.service.security.PanEncryptionService;
import com.rttmt.modules.onboarding.signatory.dto.response.DigiLockerCheckResponse;
import com.rttmt.modules.onboarding.signatory.dto.response.DigiLockerStartResponse;
import com.rttmt.modules.onboarding.signatory.validation.AadhaarMasking;
import com.rttmt.shared.exception.BusinessException;
import com.rttmt.shared.exception.ResourceNotFoundException;
import com.rttmt.shared.security.OnboardingPrincipal;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.Locale;

/**
 * Step 5 Aadhaar verification. Provider communication/JSON/HTTP + provider
 * response validation/normalization are exclusively in DigiLocker integration.
 * This service validates editable onboarding, authentication, existing-onboarding
 * ownership conventions, signatory association, provider-result business state,
 * strict holder-name match, masked persistence, verification references, KYC
 * progression. No full Aadhaar/DOB/address/photo/XML/raw response is stored or
 * returned. No PAN/company-PAN modification. No Steps 1–4/6–9 changes.
 */
@Service
public class DigiLockerKycService {

    public static final String SIGNATORY_NOT_FOUND = "SIGNATORY_NOT_FOUND";
    public static final String UNAUTHENTICATED = "UNAUTHENTICATED";
    public static final String ONBOARDING_OWNERSHIP_MISMATCH = "ONBOARDING_OWNERSHIP_MISMATCH";
    public static final String DIGILOCKER_RESULT_ID_MISSING = "DIGILOCKER_RESULT_ID_MISSING";

    private final MerchantOnboardingRepository onboardingRepository;
    private final MerchantOnboardingSignatoryRepository signatoryRepository;
    private final DigiLockerVerificationProvider digiLockerVerificationProvider;
    private final SignatoryKycService signatoryKycService;
    private final PanEncryptionService panEncryptionService;   // existing AES-GCM; protects temporary authorization URL at rest
    private final DigiLockerProperties digiLockerProperties;
    private final TransactionTemplate transactionTemplate;

    public DigiLockerKycService(
            MerchantOnboardingRepository onboardingRepository,
            MerchantOnboardingSignatoryRepository signatoryRepository,
            DigiLockerVerificationProvider digiLockerVerificationProvider,
            SignatoryKycService signatoryKycService,
            PanEncryptionService panEncryptionService,
            DigiLockerProperties digiLockerProperties,
            TransactionTemplate transactionTemplate) {
        this.onboardingRepository = onboardingRepository;
        this.signatoryRepository = signatoryRepository;
        this.digiLockerVerificationProvider = digiLockerVerificationProvider;
        this.signatoryKycService = signatoryKycService;
        this.panEncryptionService = panEncryptionService;
        this.digiLockerProperties = digiLockerProperties;
        this.transactionTemplate = transactionTemplate;
    }

    /** Public Start. No provider call while DB reservation + provider call + finalization are accidentally nested in one DB tx. */
    public DigiLockerStartResponse start(String onboardingReference, Authentication authentication) {
        StartPlan plan = transactionTemplate.execute(status -> reserveStart(onboardingReference, authentication));
        if (plan == null) throw new BusinessException("DIGILOCKER_OPERATION_FAILED", "Unable to reserve verification.", HttpStatus.SERVICE_UNAVAILABLE);
        if (plan.immediateResponse() != null) return plan.immediateResponse();

        DigiLockerInitiateResponse result;
        try {
            // EXTERNAL CALL: NO DB TRANSACTION + NO row lock held; only persisted INITIATING reservation prevents duplicates.
            result = digiLockerVerificationProvider.initiate(DigiLockerInitiateRequest.fresh());
        } catch (RuntimeException providerFailure) {
            // Integration normally returns UNAVAILABLE/FAILED; unknown remote outcome is NOT retried + NOT claimed successful.
            result = new DigiLockerInitiateResponse(DigiLockerStatus.UNAVAILABLE, null, null,
                    null, null, null, "PROVIDER_TIMEOUT_OR_UNKNOWN");
        }
        if (result == null) result = new DigiLockerInitiateResponse(
                DigiLockerStatus.FAILED, null, null, null, null, null, "PROVIDER_MALFORMED_RESPONSE");
        DigiLockerInitiateResponse providerResult = result;

        try {
            return transactionTemplate.execute(status -> finalizeStart(onboardingReference, plan.operationId(), providerResult, plan.authentication()));
        } catch (RuntimeException persistenceFailure) {
            // Provider result is NOT rolled back remotely; no invented result_id + no verified + no automatic retry.
            recoverStartPersistence(onboardingReference, plan.operationId());
            throw persistenceFailure;
        }
    }

    /** Short reservation transaction. Pessimistic app lock serializes + persisted INITIATING prevents duplicate provider calls. */
    private StartPlan reserveStart(String onboardingReference, Authentication authentication) {
        MerchantOnboarding app = findEditableOwned(onboardingReference, authentication);
        MerchantOnboardingSignatory s = requireSignatory(app);
        VerificationState current = verificationState(s);
        DigiLockerOperationState operationState = operationState(s);
        Instant now = Instant.now();

        if (current == VerificationState.VERIFIED) return StartPlan.immediate(new DigiLockerStartResponse(
                app.getOnboardingReference(), VerificationState.VERIFIED, null, "Aadhaar verification is already complete.", false));

        if (operationState == DigiLockerOperationState.INITIATING) {
            if (reservationStale(s, now)) {
                clearAadhaarVerification(s);
                clearOperation(s);
                s.setAadhaarVerificationStatus(VerificationState.UNAVAILABLE);
                signatoryRepository.save(s);
                return StartPlan.immediate(new DigiLockerStartResponse(app.getOnboardingReference(), VerificationState.UNAVAILABLE,
                        null, "Stale verification reservation cleared; explicit retry required.", true));
            }
            return StartPlan.immediate(pendingStart(app.getOnboardingReference(), null,
                    "DigiLocker verification is already initiating; check verification status."));
        }

        if (operationState == DigiLockerOperationState.CHECKING) {
            if (reservationStale(s, now)) clearOperation(s);   // Fetch can safely recheck stored result_id; no new Initiate
            else return StartPlan.immediate(pendingStart(app.getOnboardingReference(), null,
                    "DigiLocker check is already in progress; check verification status."));
        }

        // PENDING + result_id + IDLE + unexpired recovery: return same active attempt; no Initiate + no overwrite.
        if (operationState != DigiLockerOperationState.INITIATING
                && current == VerificationState.PENDING && notBlank(s.getAadhaarResultId())) {
            String recoveredDigilockerUrl = recoverStoredDigilockerUrl(s);
            return StartPlan.immediate(new DigiLockerStartResponse(app.getOnboardingReference(), VerificationState.PENDING,
                    recoveredDigilockerUrl,
                    recoveredDigilockerUrl == null
                            ? "Check verification status; authorization URL recovery expired or unavailable."
                            : "Open recovered DigiLocker authorization URL; then check verification status.",
                    true));
        }

        // Explicit controlled retry:
        // FAILED/NAME_MISMATCH/UNAVAILABLE/NOT_STARTED/PENDING-without-result/PENDING-after-stale starts ONE new attempt.
        // No automatic retry. Terminal retry only occurs because caller explicitly invoked Start.
        clearAadhaarVerification(s);
        s.setAadhaarVerificationStatus(VerificationState.PENDING);   // reset stale verified + verification references + masked value
        s.setAadhaarOperationState(DigiLockerOperationState.INITIATING);
        s.setAadhaarOperationId(java.util.UUID.randomUUID().toString()); // reservation token; not provider result/unique/response id
        s.setAadhaarOperationStartedAt(now);
        s.setAadhaarVerifiedAt(null);
        s.setAadhaarMasked(null);
        signatoryRepository.save(s);
        // reservation transaction COMMITS here; provider called only after lock released + reservation persisted
        return StartPlan.providerCall(s.getAadhaarOperationId(), authentication);
    }

    /** Finalize INITIATING only for matching reservation token; stale/concurrent workers cannot overwrite newer attempt. */
    private DigiLockerStartResponse finalizeStart(
            String onboardingReference,
            String operationId,
            DigiLockerInitiateResponse result,
            Authentication authentication) {
        MerchantOnboarding app = findEditableOwned(onboardingReference, authentication);   // recheck caller + editable under new lock
        MerchantOnboardingSignatory s = requireSignatory(app);
        if (operationState(s) != DigiLockerOperationState.INITIATING || !operationId.equals(s.getAadhaarOperationId())) {
            return currentStart(app, s);   // reservation replaced/recovered; do not overwrite newer attempt
        }

        s.setAadhaarProviderRequestId(trimmedOrNull(result.providerRequestId()));
        s.setAadhaarProviderResponseId(trimmedOrNull(result.providerResponseId()));
        s.setAadhaarVerifiedAt(null);   // Initiate is never verification; no old verified timestamp
        s.setAadhaarMasked(null);
        s.setAadhaarVerificationStatus(VerificationState.PENDING);

        String digilockerUrl = null;
        if (result.status() == DigiLockerStatus.PROVIDER_SUCCESS) {
            String resultId = trimmedOrNull(result.resultId());
            String returnedUrl = trimmedOrNull(result.digilockerUrl());
            if (resultId == null || returnedUrl == null) {
                s.setAadhaarVerificationStatus(VerificationState.FAILED);   // no invented provider value + no verified
            } else {
                s.setAadhaarResultId(resultId);                         // actual Initiate result_id; NOT uniqueId/response_id
                s.setAadhaarVerificationStatus(VerificationState.PENDING); // merchant authorization + Fetch still required
                digilockerUrl = returnedUrl;
                s.setAadhaarDigilockerUrlEncrypted(panEncryptionService.encrypt(digilockerUrl));   // AES-GCM at rest
                s.setAadhaarDigilockerUrlExpiresAt(Instant.now().plus(digiLockerProperties.getAuthorizationUrlRecoveryTtl()));
            }
        } else if (result.status() == DigiLockerStatus.PENDING) {
            s.setAadhaarVerificationStatus(VerificationState.PENDING);   // not failed + not verified
            s.setAadhaarResultId(trimmedOrNull(result.resultId()));
        } else if (result.status() == DigiLockerStatus.UNAVAILABLE) {
            s.setAadhaarVerificationStatus(VerificationState.UNAVAILABLE); // unknown/temporary; no auto retry
        } else {
            s.setAadhaarVerificationStatus(VerificationState.FAILED);   // malformed/rejected; no auto retry + no verified
        }

        clearOperation(s);              // release reservation + commit result atomically
        signatoryRepository.save(s);
        signatoryKycService.refreshKycAndProgress(app, s);

        VerificationState status = verificationState(s);
        return new DigiLockerStartResponse(app.getOnboardingReference(), status, digilockerUrl,
                status == VerificationState.PENDING
                        ? (digilockerUrl == null ? "Check verification status." : "Open DigiLocker authorization URL; then check verification status.")
                        : safeStatusMessage(status),
                status == VerificationState.PENDING);
    }

    private DigiLockerStartResponse currentStart(MerchantOnboarding app, MerchantOnboardingSignatory s) {
        VerificationState status = verificationState(s);
        if (status == VerificationState.VERIFIED) return new DigiLockerStartResponse(
                app.getOnboardingReference(), status, null, "Aadhaar verification is already complete.", false);
        if (status == VerificationState.PENDING) return new DigiLockerStartResponse(
                app.getOnboardingReference(), status, null, "Check verification status; another verification operation completed.", true);
        return new DigiLockerStartResponse(app.getOnboardingReference(), status, null, safeStatusMessage(status), false);
    }

    /** Public Check. Concurrent callers serialize + persisted CHECKING reservation; repeated terminal states return stored outcome. */
    public DigiLockerCheckResponse check(String onboardingReference, Authentication authentication) {
        CheckPlan plan = transactionTemplate.execute(status -> reserveCheck(onboardingReference, authentication));
        if (plan == null) throw new BusinessException("DIGILOCKER_OPERATION_FAILED", "Unable to reserve verification check.", HttpStatus.SERVICE_UNAVAILABLE);
        if (plan.immediateResponse() != null) return plan.immediateResponse();

        DigiLockerFetchResponse result;
        try {
            // EXTERNAL CALL outside DB transaction + outside row lock. CHECKING reservation + app lock do not remain held.
            result = digiLockerVerificationProvider.fetch(DigiLockerFetchRequest.fresh(plan.resultId()));
        } catch (RuntimeException providerFailure) {
            result = new DigiLockerFetchResponse(DigiLockerStatus.UNAVAILABLE, plan.resultId(), null, null, null,
                    null, null, null, "PROVIDER_TIMEOUT_OR_UNKNOWN");
        }
        if (result == null) result = new DigiLockerFetchResponse(DigiLockerStatus.FAILED, plan.resultId(),
                null, null, null, null, null, null, "PROVIDER_MALFORMED_RESPONSE");
        DigiLockerFetchResponse providerResult = result;

        try {
            return transactionTemplate.execute(status -> finalizeCheck(
                    onboardingReference, plan.operationId(), providerResult, plan.authentication(), plan.resultId()));
        } catch (RuntimeException persistenceFailure) {
            recoverCheckPersistence(onboardingReference, plan.operationId());   // release reservation; recheck safe; no auto Fetch retry
            throw persistenceFailure;
        }
    }

    /** Check reservation. Repeated VERIFIED/NAME_MISMATCH returns stored; PENDING + repeated check + operation checks don't duplicate. */
    private CheckPlan reserveCheck(String onboardingReference, Authentication authentication) {
        MerchantOnboarding app = findEditableOwned(onboardingReference, authentication);
        MerchantOnboardingSignatory s = requireSignatory(app);
        VerificationState current = verificationState(s);
        DigiLockerOperationState operationState = operationState(s);
        Instant now = Instant.now();

        if (current == VerificationState.VERIFIED) return CheckPlan.immediate(checkResponse(app, s));
        if (current == VerificationState.NAME_MISMATCH) return CheckPlan.immediate(checkResponse(app, s)); // stored; retry uses Start
        if (current == VerificationState.NOT_STARTED) return CheckPlan.immediate(checkResponse(app, s));   // no provider + no synthetic result

        if (operationState == DigiLockerOperationState.INITIATING) return CheckPlan.immediate(checkResponse(app, s));
        if (operationState == DigiLockerOperationState.CHECKING) {
            if (reservationStale(s, now)) clearOperation(s);   // recover crash; re-reserve Fetch only, no remote assumption
            else return CheckPlan.immediate(checkResponse(app, s));
        }

        String resultId = trimmedOrNull(s.getAadhaarResultId());
        if (resultId == null) {
            if (current == VerificationState.UNAVAILABLE) return CheckPlan.immediate(checkResponse(app, s)); // explicit Start retry needed
            // PENDING-without-result + FAILED-without-result + stale pending etc. no synthetic id + no provider.
            clearAuthorizationUrlRecovery(s);
            s.setAadhaarVerificationStatus(VerificationState.FAILED);
            s.setAadhaarVerifiedAt(null);
            s.setAadhaarMasked(null);
            clearOperation(s);
            signatoryRepository.save(s);
            signatoryKycService.refreshKycAndProgress(app, s);
            return CheckPlan.immediate(checkResponse(app, s));
        }

        if (current != VerificationState.PENDING && current != VerificationState.FAILED && current != VerificationState.UNAVAILABLE) {
            return CheckPlan.immediate(checkResponse(app, s));
        }

        String operationId = java.util.UUID.randomUUID().toString();
        s.setAadhaarOperationState(DigiLockerOperationState.CHECKING);
        s.setAadhaarOperationId(operationId);
        s.setAadhaarOperationStartedAt(now);
        // verification remains PENDING/FAILED/UNAVAILABLE until provider result + finalization; no false verified.
        signatoryRepository.save(s);
        return CheckPlan.providerCall(operationId, resultId, authentication);
    }

    /** Matching reservation token + pessimistic app lock + rechecks; applies provider result atomically + KYC progression. */
    private DigiLockerCheckResponse finalizeCheck(
            String onboardingReference,
            String operationId,
            DigiLockerFetchResponse result,
            Authentication authentication,
            String requestedResultId) {
        MerchantOnboarding app = findEditableOwned(onboardingReference, authentication);
        MerchantOnboardingSignatory s = requireSignatory(app);
        if (operationState(s) != DigiLockerOperationState.CHECKING || !operationId.equals(s.getAadhaarOperationId())) {
            return checkResponse(app, s);   // no overwriting verified/newer result from concurrent worker
        }

        // Any Fetch outcome must stay bound to the persisted/requested attempt. A provider-supplied id that
        // differs (even on PENDING/UNAVAILABLE) is rejected; PROVIDER_SUCCESS additionally requires the id.
        String persistedResultId = trimmedOrNull(s.getAadhaarResultId());
        String returnedResultId = trimmedOrNull(result.resultId());
        String requestedId = trimmedOrNull(requestedResultId);
        boolean resultIdConsistent = persistedResultId != null
                && persistedResultId.equals(requestedId)
                && (returnedResultId == null || returnedResultId.equals(requestedId))
                && (result.status() != DigiLockerStatus.PROVIDER_SUCCESS || returnedResultId != null);
        if (!resultIdConsistent) return rejectResultIdMismatch(app, s, result);   // no verified + original result_id retained

        if (result.status() == DigiLockerStatus.PENDING) {
            // HTTP 202 + pending + repeated pending: no FAILED/VERIFIED conversion; no verified data retained; safe retry by merchant.
            s.setAadhaarVerificationStatus(VerificationState.PENDING);   // PENDING not FAILED + not VERIFIED
            s.setAadhaarVerifiedAt(null);
            s.setAadhaarMasked(null);
            if (notBlank(result.resultId())) s.setAadhaarResultId(result.resultId().trim());   // keep/retain existing result_id; no new auth URL
            if (notBlank(result.providerRequestId())) s.setAadhaarProviderRequestId(result.providerRequestId().trim());
            if (notBlank(result.providerResponseId())) s.setAadhaarProviderResponseId(result.providerResponseId().trim());
        } else if (result.status() == DigiLockerStatus.PROVIDER_SUCCESS) {
            clearAuthorizationUrlRecovery(s);   // authorization consumed; encrypted URL no longer retained
            boolean match = nameMatch(s.getFullName(), result.name());
            s.setAadhaarVerificationStatus(match ? VerificationState.VERIFIED : VerificationState.NAME_MISMATCH);
            s.setAadhaarMasked(safeMaskedAadhaar(result.maskedAdharNumber()));   // masked/full filtered; no raw Aadhaar
            s.setAadhaarVerifiedAt(result.completedAt() != null ? result.completedAt() : Instant.now());
            s.setAadhaarProviderRequestId(trimmedOrNull(result.providerRequestId()));
            s.setAadhaarProviderResponseId(trimmedOrNull(result.providerResponseId()));
            if (notBlank(result.resultId())) s.setAadhaarResultId(result.resultId().trim());   // result_id + uniqueId + meta.response_id stay separate
            // provider `name`, `uniqueId`, `gender`, `dob`, `careOf`, `address`, `image`, `xmlResponse`, `digilockerFiles` not persisted
        } else if (result.status() == DigiLockerStatus.UNAVAILABLE) {
            clearAuthorizationUrlRecovery(s);
            s.setAadhaarVerificationStatus(VerificationState.UNAVAILABLE);   // safe retry; no auto retry + no verified
            s.setAadhaarVerifiedAt(null);
            s.setAadhaarMasked(null);
            if (notBlank(result.providerRequestId())) s.setAadhaarProviderRequestId(result.providerRequestId().trim());
            if (notBlank(result.providerResponseId())) s.setAadhaarProviderResponseId(result.providerResponseId().trim());
        } else {
            clearAuthorizationUrlRecovery(s);
            s.setAadhaarVerificationStatus(VerificationState.FAILED);   // malformed, HTTP error, invalid/mismatched result_id, rejected
            s.setAadhaarVerifiedAt(null);
            s.setAadhaarMasked(null);
            if (notBlank(result.providerRequestId())) s.setAadhaarProviderRequestId(result.providerRequestId().trim());
            if (notBlank(result.providerResponseId())) s.setAadhaarProviderResponseId(result.providerResponseId().trim());
        }

        clearOperation(s);
        signatoryRepository.save(s);
        signatoryKycService.refreshKycAndProgress(app, s);
        return checkResponse(app, s);
    }

    private DigiLockerStartResponse pendingStart(String onboardingReference, String digilockerUrl, String message) {
        return new DigiLockerStartResponse(onboardingReference, VerificationState.PENDING, digilockerUrl, message, true);
    }

    private record StartPlan(
            DigiLockerStartResponse immediateResponse, String operationId, Authentication authentication) {
        static StartPlan immediate(DigiLockerStartResponse response) { return new StartPlan(response, null, null); }
        static StartPlan providerCall(String operationId, Authentication authentication) {
            return new StartPlan(null, operationId, authentication);
        }
    }

    private record CheckPlan(
            DigiLockerCheckResponse immediateResponse,
            String operationId,
            String resultId,
            Authentication authentication) {
        static CheckPlan immediate(DigiLockerCheckResponse response) { return new CheckPlan(response, null, null, null); }
        static CheckPlan providerCall(String operationId, String resultId, Authentication authentication) {
            return new CheckPlan(null, operationId, resultId, authentication);
        }
    }

    /** Best-effort recovery if FINALIZATION DB tx failed; no auto retry + no invented provider result_id + no verified. */
    private void recoverStartPersistence(String onboardingReference, String operationId) {
        try {
            transactionTemplate.execute(status -> {
                MerchantOnboarding app = onboardingRepository.findByOnboardingReferenceForUpdate(onboardingReference).orElse(null);
                if (app != null) {
                    signatoryRepository.findByOnboarding_Id(app.getId()).ifPresent(s -> {
                        if (operationState(s) == DigiLockerOperationState.INITIATING
                                && operationId.equals(s.getAadhaarOperationId())) {
                            clearAadhaarVerification(s);
                            clearOperation(s);
                            s.setAadhaarVerificationStatus(VerificationState.UNAVAILABLE);
                            s.setAadhaarVerifiedAt(null);
                            s.setAadhaarMasked(null);
                            signatoryRepository.save(s);
                        }
                    });
                }
                return null;
            });
        } catch (RuntimeException recoveryFailure) {
            // Original persistence exception rethrown. If DB recovery itself cannot commit, persisted stale INITIATING
            // uses `aadhaar_operation_started_at` + `operation-reservation-ttl`; no automatic provider retry occurs.
        }
    }

    /** Release CHECKING on finalization DB failure; preserve result_id + verification; safe merchant recheck; no auto retry. */
    private void recoverCheckPersistence(String onboardingReference, String operationId) {
        try {
            transactionTemplate.execute(status -> {
                MerchantOnboarding app = onboardingRepository.findByOnboardingReferenceForUpdate(onboardingReference).orElse(null);
                if (app != null) {
                    signatoryRepository.findByOnboarding_Id(app.getId()).ifPresent(s -> {
                        if (operationState(s) == DigiLockerOperationState.CHECKING && operationId.equals(s.getAadhaarOperationId())) {
                            clearOperation(s);   // do not claim FAILED/VERIFIED/UNAVAILABLE based on DB persistence failure
                            signatoryRepository.save(s);
                        }
                    });
                }
                return null;
            });
        } catch (RuntimeException recoveryFailure) {
            // Original DB exception rethrown; stale CHECKING can recover after operation-reservation-ttl. No sensitive output.
        }
    }

    /** Reject invalid/mismatched provider result id safely; preserve original result_id + no verified + no overwrite. */
    private DigiLockerCheckResponse rejectResultIdMismatch(
            MerchantOnboarding app, MerchantOnboardingSignatory s, DigiLockerFetchResponse result) {
        clearAuthorizationUrlRecovery(s);
        s.setAadhaarVerificationStatus(VerificationState.FAILED);
        s.setAadhaarVerifiedAt(null);
        s.setAadhaarMasked(null);
        if (notBlank(result.providerRequestId())) s.setAadhaarProviderRequestId(result.providerRequestId().trim());
        if (notBlank(result.providerResponseId())) s.setAadhaarProviderResponseId(result.providerResponseId().trim());
        // Deliberately no `setAadhaarResultId(...)`; original persisted/requested result_id remains + no replacement.
        clearOperation(s);
        signatoryRepository.save(s);
        signatoryKycService.refreshKycAndProgress(app, s);
        return checkResponse(app, s);
    }

    /** Clear reservation only; public verification status + result_id + verification metadata remain unchanged. */
    private static void clearOperation(MerchantOnboardingSignatory s) {
        s.setAadhaarOperationState(DigiLockerOperationState.IDLE);
        s.setAadhaarOperationId(null);
        s.setAadhaarOperationStartedAt(null);
    }

    private static VerificationState verificationState(MerchantOnboardingSignatory s) {
        return s.getAadhaarVerificationStatus() == null ? VerificationState.NOT_STARTED : s.getAadhaarVerificationStatus();
    }

    private static DigiLockerOperationState operationState(MerchantOnboardingSignatory s) {
        return s.getAadhaarOperationState() == null ? DigiLockerOperationState.IDLE : s.getAadhaarOperationState();
    }

    /** `@Version`, DB reservation + pessimistic app lock + matching operation token; no in-memory lock. */
    private boolean reservationStale(MerchantOnboardingSignatory s, Instant now) {
        Instant startedAt = s.getAadhaarOperationStartedAt();
        java.time.Duration ttl = digiLockerProperties.getOperationReservationTtl();
        if (ttl == null || ttl.isZero() || ttl.isNegative()) return true;
        return startedAt == null || !startedAt.plus(ttl).isAfter(now);
    }

    private DigiLockerCheckResponse checkResponse(MerchantOnboarding app, MerchantOnboardingSignatory s) {
        VerificationState status = s.getAadhaarVerificationStatus() == null
                ? VerificationState.NOT_STARTED : s.getAadhaarVerificationStatus();
        Boolean nameMatch = status == VerificationState.VERIFIED ? Boolean.TRUE
                : status == VerificationState.NAME_MISMATCH ? Boolean.FALSE : null;
        return new DigiLockerCheckResponse(
                app.getOnboardingReference(),
                status,
                nameMatch,
                s.getAadhaarMasked(),   // only masked value stored
                s.getAadhaarVerifiedAt(),
                status == VerificationState.PENDING || status == VerificationState.FAILED
                        || status == VerificationState.UNAVAILABLE || status == VerificationState.NAME_MISMATCH,
                safeStatusMessage(status));
    }

    private static String safeStatusMessage(VerificationState status) {
        return switch (status) {
            case VERIFIED -> "Aadhaar provider verification + name match complete; independent XML signature check not claimed.";
            case NAME_MISMATCH -> "Provider check completed; holder name mismatch; Aadhaar not verified.";
            case PENDING -> "DigiLocker verification pending; check again later.";
            case FAILED -> "Aadhaar verification failed; start again or check again.";
            case UNAVAILABLE -> "Aadhaar verification temporarily unavailable; check again.";
            case NOT_STARTED -> "Aadhaar verification not started.";
            case SIMULATED -> "Simulated verification is not genuinely verified.";
        };
    }

    /**
     * Recover provider authorization URL only for authenticated + owned current
     * attempt. Raw URL exists only in HTTP response + decrypted memory; at rest
     * AES-GCM encrypted + locally short-lived. Provider token expiry may be shorter.
     */
    private String recoverStoredDigilockerUrl(MerchantOnboardingSignatory s) {
        byte[] encryptedUrl = s.getAadhaarDigilockerUrlEncrypted();
        Instant expiresAt = s.getAadhaarDigilockerUrlExpiresAt();
        if (encryptedUrl == null || encryptedUrl.length == 0 || expiresAt == null || !expiresAt.isAfter(Instant.now())) {
            clearAuthorizationUrlRecovery(s);
            return null;
        }
        try {
            String recovered = panEncryptionService.decrypt(encryptedUrl);   // safe failure; no raw error/URL log
            if (!notBlank(recovered)) { clearAuthorizationUrlRecovery(s); return null; }
            return recovered;
        } catch (RuntimeException decryptionFailure) {   // corrupted/expired local encrypted value; not a provider failure
            clearAuthorizationUrlRecovery(s);
            return null;
        }
    }

    private static void clearAuthorizationUrlRecovery(MerchantOnboardingSignatory s) {
        s.setAadhaarDigilockerUrlEncrypted(null);
        s.setAadhaarDigilockerUrlExpiresAt(null);
    }

    private static void clearAadhaarVerification(MerchantOnboardingSignatory s) {
        clearAuthorizationUrlRecovery(s);
        s.setAadhaarResultId(null);
        s.setAadhaarProviderRequestId(null);
        s.setAadhaarProviderResponseId(null);
        s.setAadhaarVerifiedAt(null);
        s.setAadhaarMasked(null);       // previous masked number + verified state cleared before new attempt
        s.setAadhaarReference(null);    // no raw/stale reference; existing reusable documents are not created
    }

    /** Strict existing KYC matching convention: trim + case fold + collapsed whitespace; no fuzzy/material-name relaxation. */
    static boolean nameMatch(String merchantName, String providerName) {
        if (merchantName == null || providerName == null) return false;
        return normalizeName(merchantName).equals(normalizeName(providerName));
    }

    private static String normalizeName(String value) {
        return value.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    /**
     * Allow-list recognized provider-masked values. Detect accidental FULL
     * Aadhaar with ordinary/unexpected separators + mask it; NEVER return or
     * persist raw. Unrecognized, blank, or malformed values return {@code null}.
     * Recognized masked formats are returned trimmed; full format is normalized
     * to existing {@code XXXX-XXXX-1234} convention.
     */
    static String safeMaskedAadhaar(String value) {
        if (value == null || value.isBlank()) return null;
        String trimmed = value.trim();

        if (AadhaarMasking.isValidFormat(trimmed)) return AadhaarMasking.mask(trimmed);   // existing validation + masking
        String fullDigits = extractFullAadhaarDigits(trimmed);
        if (fullDigits != null) return AadhaarMasking.mask(fullDigits);                   // raw + unexpected separators discarded
        if (isRecognizedMaskedAadhaar(trimmed)) return trimmed;
        return null;                                                                      // reject unknown safely + no raw storage
    }

    /** Extract exactly 12 ASCII digits only when all non-digits are separators; arbitrary letters/content rejected. */
    private static String extractFullAadhaarDigits(String value) {
        StringBuilder digits = new StringBuilder(12);
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (ch >= '0' && ch <= '9') {
                digits.append(ch);
            } else if (isAadhaarSeparator(ch)) {
                // allowed separator only; result requires exactly twelve digits + no other content
            } else {
                return null;
            }
        }
        return digits.length() == 12 ? digits.toString() : null;
    }

    private static boolean isAadhaarSeparator(char ch) {
        return Character.isWhitespace(ch)
                || ch == '-' || ch == '_' || ch == '.' || ch == ',' || ch == '/'
                || ch == 'X' || ch == 'x';   // unexpected X separator between twelve-digit groups; raw has no X mask letters + 12 digits
    }

    /** Conservative recognized masked formats; no invented provider format + no raw digit groups matching full. */
    private static boolean isRecognizedMaskedAadhaar(String value) {
        String compact = value.toUpperCase(Locale.ROOT).replaceAll("[\\s-]+", "");   // case/punctuation normalization; no content retention
        return compact.matches("X{4}\\d{4}")
                || compact.matches("X{8}\\d{4}")
                || compact.matches("X{12}\\d{4}")
                || compact.matches("\\d{4}X{4}\\d{4}")
                || compact.matches("\\d{4}X{8}\\d{4}");
    }

    private MerchantOnboardingSignatory requireSignatory(MerchantOnboarding app) {
        MerchantOnboardingSignatory s = signatoryRepository.findByOnboarding_Id(app.getId())
                .orElseThrow(() -> new BusinessException(SIGNATORY_NOT_FOUND,
                        "Save authorized-signatory details before Aadhaar verification.", HttpStatus.BAD_REQUEST));
        if (s.getOnboarding() == null || !app.getId().equals(s.getOnboarding().getId())) {
            throw new BusinessException(ONBOARDING_OWNERSHIP_MISMATCH, "Access is denied.", HttpStatus.FORBIDDEN);
        }
        return s;
    }

    private MerchantOnboarding findEditableOwned(String onboardingReference, Authentication authentication) {
        MerchantOnboarding app = onboardingRepository.findByOnboardingReferenceForUpdate(onboardingReference)
                .orElseThrow(() -> new ResourceNotFoundException("Onboarding application", onboardingReference));
        verifyMerchantOwnership(app, authentication);   // trusted server-side auth; NOT request-supplied identity
        if (!app.isEditable()) {
            throw new BusinessException(OnboardingSteps.ONBOARDING_NOT_EDITABLE,
                    "Application is not editable in its current status.", HttpStatus.CONFLICT);
        }
        return app;
    }

    /**
     * Existing `GstinVerificationService` convention: authenticated caller must
     * match stored onboarding email/mobile; anonymous rejected. `onboardingReference`
     * + request fields never establish caller identity. Real merchant-owner linkage
     * still depends on platform authentication + owner id; no schema invented here.
     */
    private static void verifyMerchantOwnership(MerchantOnboarding app, Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()) {
            throw new BusinessException(UNAUTHENTICATED, "Authentication is required.", HttpStatus.UNAUTHORIZED);
        }
        String caller = authentication.getName();
        if (!notBlank(caller) || "anonymousUser".equals(caller.trim())) {
            throw new BusinessException(ONBOARDING_OWNERSHIP_MISMATCH, "Access is denied.", HttpStatus.FORBIDDEN);
        }
        if (!callerMatchesOnboarding(app, authentication)) {
            throw new BusinessException(ONBOARDING_OWNERSHIP_MISMATCH, "Access is denied.", HttpStatus.FORBIDDEN);
        }
    }

    /**
     * Onboarding JWT principals expose the stable merchant ID as their name and
     * carry server-resolved verified contacts; legacy string principals continue
     * to be matched as before. Full ownership enforcement remains Phase 2.
     */
    private static boolean callerMatchesOnboarding(MerchantOnboarding app, Authentication authentication) {
        if (authentication.getPrincipal() instanceof OnboardingPrincipal principal) {
            return equalsIgnoreCase(app.getEmail(), principal.email())
                    || equalsIgnoreCase(app.getMobile(), principal.mobile());
        }
        String caller = authentication.getName();
        return equalsIgnoreCase(app.getEmail(), caller) || equalsIgnoreCase(app.getMobile(), caller);
    }

    private static boolean equalsIgnoreCase(String value, String caller) {
        return value != null && value.trim().equalsIgnoreCase(caller);
    }

    private static boolean notBlank(String value) { return value != null && !value.isBlank(); }
    private static String trimmedOrNull(String value) { return value == null || value.isBlank() ? null : value.trim(); }
}
