package com.rttmt.modules.onboarding.signatory.service;

/* Step 5 DigiLocker + existing personal-PAN separation tests; no live provider. */

import com.rttmt.integration.providers.kyc.digilocker.DigiLockerFetchResponse;
import com.rttmt.integration.providers.kyc.digilocker.DigiLockerFetchRequest;
import com.rttmt.integration.providers.kyc.digilocker.DigiLockerInitiateRequest;
import com.rttmt.integration.providers.kyc.digilocker.DigiLockerInitiateResponse;
import com.rttmt.integration.providers.kyc.digilocker.DigiLockerProperties;
import com.rttmt.integration.providers.kyc.digilocker.DigiLockerStatus;
import com.rttmt.integration.providers.kyc.digilocker.DigiLockerVerificationProvider;
import com.rttmt.modules.onboarding.entity.MerchantOnboarding;
import com.rttmt.modules.onboarding.entity.MerchantOnboardingSignatory;
import com.rttmt.modules.onboarding.enums.OnboardingStatus;
import com.rttmt.modules.onboarding.enums.VerificationState;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingSignatoryRepository;
import com.rttmt.modules.onboarding.service.security.PanEncryptionService;
import com.rttmt.modules.onboarding.signatory.dto.response.DigiLockerCheckResponse;
import com.rttmt.modules.onboarding.signatory.dto.response.DigiLockerStartResponse;
import com.rttmt.modules.onboarding.signatory.service.DigiLockerKycService;
import com.rttmt.modules.onboarding.signatory.service.SignatoryKycService;
import com.rttmt.shared.exception.BusinessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.Authentication;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SignatoryKycDigiLockerTest {

    private static final String REF = "RTTMT-ONB-AADHAAR";
    private static final String RESULT_ID = "provider-result-id";
    private static final String NAME = "Aditya Vikram Rao";

    @Mock private MerchantOnboardingRepository onboardingRepository;
    @Mock private MerchantOnboardingSignatoryRepository signatoryRepository;
    @Mock private DigiLockerVerificationProvider digiLockerVerificationProvider;
    @Mock private SignatoryKycService signatoryKycService;
    @Mock private org.springframework.transaction.support.TransactionTemplate transactionTemplate;
    @Mock private Authentication authentication;

    private DigiLockerKycService service;
    private MerchantOnboarding app;
    private MerchantOnboardingSignatory signatory;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        PanEncryptionService panEncryptionService = new PanEncryptionService("AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=");
        DigiLockerProperties digiLockerProperties = new DigiLockerProperties();
        org.mockito.Mockito.lenient()
                .when(transactionTemplate.execute(org.mockito.ArgumentMatchers.any(org.springframework.transaction.support.TransactionCallback.class)))
                .thenAnswer(invocation -> invocation.getArgument(0, org.springframework.transaction.support.TransactionCallback.class)
                        .doInTransaction(null));
        service = new DigiLockerKycService(onboardingRepository, signatoryRepository, digiLockerVerificationProvider,
                signatoryKycService, panEncryptionService, digiLockerProperties, transactionTemplate);

        app = new MerchantOnboarding();
        app.setId(1L);
        app.setOnboardingReference(REF);
        app.setEmail("merchant@example.in");
        app.setMobile("919876543210");
        app.setStatus(OnboardingStatus.DRAFT);
        app.setStepProgress(new java.util.ArrayList<>());

        signatory = new MerchantOnboardingSignatory();
        signatory.setOnboarding(app);
        signatory.setFullName(NAME);
        signatory.setAadhaarVerificationStatus(VerificationState.NOT_STARTED);
        signatory.setPanVerificationStatus(VerificationState.VERIFIED);   // personal PAN unaffected
    }

    private void authAndSignatory() {
        when(authentication.isAuthenticated()).thenReturn(true);
        when(authentication.getName()).thenReturn("merchant@example.in");
        when(onboardingRepository.findByOnboardingReferenceForUpdate(REF)).thenReturn(Optional.of(app));
        when(signatoryRepository.findByOnboarding_Id(1L)).thenReturn(Optional.of(signatory));
    }

    private static DigiLockerInitiateResponse initiated() {
        return new DigiLockerInitiateResponse(DigiLockerStatus.PROVIDER_SUCCESS, RESULT_ID,
                "https://digilocker.example/authorize", "request-id", "response-id", null, "safe");
    }

    private static DigiLockerFetchResponse providerSuccess(String name) {
        return new DigiLockerFetchResponse(DigiLockerStatus.PROVIDER_SUCCESS, RESULT_ID, "unique-id",
                "XXXXXXXX9012", name, "fetch-request-id", "fetch-response-id",
                Instant.parse("2026-12-09T10:15:30Z"), "safe");
    }

    @Test
    void startInitiateStoresOnlyResultReferenceAgainstCorrectOnboardingAndSignatoryAndReturnsAuthorizationUrl() {
        authAndSignatory();
        signatory.setAadhaarVerificationStatus(VerificationState.UNAVAILABLE);
        signatory.setAadhaarResultId("old-result");
        signatory.setAadhaarProviderRequestId("old-request");
        signatory.setAadhaarProviderResponseId("old-response");
        signatory.setAadhaarVerifiedAt(Instant.parse("2020-01-01T00:00:00Z"));
        signatory.setAadhaarMasked("XXXX-XXXX-9012");
        when(digiLockerVerificationProvider.initiate(any(DigiLockerInitiateRequest.class))).thenReturn(initiated());

        DigiLockerStartResponse response = service.start(REF, authentication);

        assertThat(response.aadhaarVerificationStatus()).isEqualTo(VerificationState.PENDING); // not verified from authorization screen
        assertThat(response.digilockerUrl()).isEqualTo("https://digilocker.example/authorize");
        assertThat(signatory.getOnboarding().getId()).isEqualTo(app.getId());
        assertThat(signatory.getAadhaarResultId()).isEqualTo(RESULT_ID);
        assertThat(signatory.getAadhaarResultId()).isNotEqualTo("unique-id");   // result_id + provider unique id + response id separate
        assertThat(signatory.getAadhaarProviderRequestId()).isEqualTo("request-id");
        assertThat(signatory.getAadhaarProviderResponseId()).isEqualTo("response-id");
        assertThat(signatory.getAadhaarVerifiedAt()).isNull();
        assertThat(signatory.getAadhaarMasked()).isNull();
        assertThat(signatory.getPanVerificationStatus()).isEqualTo(VerificationState.VERIFIED);   // PAN not overwritten
        verify(signatoryRepository, org.mockito.Mockito.atLeastOnce()).save(signatory);
        verify(signatoryKycService).refreshKycAndProgress(app, signatory);
    }

    @Test
    void startFailureClearsStaleVerifiedAndDoesNotClaimVerified() {
        authAndSignatory();
        signatory.setAadhaarVerificationStatus(VerificationState.PENDING);
        signatory.setAadhaarVerifiedAt(Instant.now());
        when(digiLockerVerificationProvider.initiate(any())).thenReturn(new DigiLockerInitiateResponse(
                DigiLockerStatus.FAILED, null, null, null, null, null, "PROVIDER_REJECTED"));

        DigiLockerStartResponse response = service.start(REF, authentication);
        assertThat(response.aadhaarVerificationStatus()).isEqualTo(VerificationState.FAILED);
        assertThat(response.aadhaarVerificationStatus()).isNotEqualTo(VerificationState.VERIFIED);
        assertThat(response.digilockerUrl()).isNull();
        assertThat(signatory.getAadhaarVerifiedAt()).isNull();
    }

    @Test
    void repeatedStartWhilePendingDoesNotCreateAnotherProviderRequestOrOverwriteResultId() {
        authAndSignatory();
        signatory.setAadhaarVerificationStatus(VerificationState.PENDING);
        signatory.setAadhaarResultId(RESULT_ID);

        DigiLockerStartResponse first = service.start(REF, authentication);
        // simulate second request after first; already-pending + result_id stored
        DigiLockerStartResponse second = service.start(REF, authentication);

        assertThat(first.aadhaarVerificationStatus()).isEqualTo(VerificationState.PENDING);
        assertThat(second.aadhaarVerificationStatus()).isEqualTo(VerificationState.PENDING);
        assertThat(signatory.getAadhaarResultId()).isEqualTo(RESULT_ID);
        verify(digiLockerVerificationProvider, never()).initiate(any(DigiLockerInitiateRequest.class));
    }

    @Test
    void lostStartResponseCanRecoverShortLivedEncryptedAuthorizationUrlWithoutReinitiating() {
        PanEncryptionService panEncryptionService = new PanEncryptionService("AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=");
        DigiLockerProperties properties = new DigiLockerProperties();   // conservative local TTL; provider token expiry may be shorter
        service = new DigiLockerKycService(onboardingRepository, signatoryRepository, digiLockerVerificationProvider,
                signatoryKycService, panEncryptionService, properties, transactionTemplate);
        authAndSignatory();
        when(digiLockerVerificationProvider.initiate(any(DigiLockerInitiateRequest.class))).thenReturn(initiated());

        DigiLockerStartResponse first = service.start(REF, authentication);      // response lost to browser/network in scenario
        byte[] encryptedStoredUrl = signatory.getAadhaarDigilockerUrlEncrypted();
        assertThat(encryptedStoredUrl).isNotNull().isNotEmpty();
        assertThat(new String(encryptedStoredUrl, java.nio.charset.StandardCharsets.UTF_8))
                .doesNotContain("digilocker.example", "authorize");
        assertThat(panEncryptionService.decrypt(encryptedStoredUrl)).isEqualTo(first.digilockerUrl());
        assertThat(signatory.getAadhaarDigilockerUrlExpiresAt()).isAfter(Instant.now());

        org.mockito.Mockito.clearInvocations(digiLockerVerificationProvider);
        DigiLockerStartResponse recovered = service.start(REF, authentication);   // browser refresh / repeated start

        assertThat(recovered.aadhaarVerificationStatus()).isEqualTo(VerificationState.PENDING); // not verified
        assertThat(recovered.digilockerUrl()).isEqualTo(first.digilockerUrl());
        assertThat(signatory.getAadhaarResultId()).isEqualTo(RESULT_ID);         // not replaced + not exposed in API output
        assertThat(recovered.toString()).contains("digilockerUrl");              // field name only, not verification secret proof
        verify(digiLockerVerificationProvider, never()).initiate(any(DigiLockerInitiateRequest.class));
    }

    @Test
    void expiredAuthorizationUrlRecoveryReturnsCheckAgainWithoutReinitiating() {
        PanEncryptionService panEncryptionService = new PanEncryptionService("AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=");
        service = new DigiLockerKycService(onboardingRepository, signatoryRepository, digiLockerVerificationProvider,
                signatoryKycService, panEncryptionService, new DigiLockerProperties(), transactionTemplate);
        authAndSignatory();
        signatory.setAadhaarVerificationStatus(VerificationState.PENDING);
        signatory.setAadhaarResultId(RESULT_ID);
        signatory.setAadhaarDigilockerUrlEncrypted(panEncryptionService.encrypt("https://digilocker.example/authorize"));
        signatory.setAadhaarDigilockerUrlExpiresAt(Instant.now().minusSeconds(1));

        DigiLockerStartResponse response = service.start(REF, authentication);

        assertThat(response.aadhaarVerificationStatus()).isEqualTo(VerificationState.PENDING); // pending remains; not verified
        assertThat(response.digilockerUrl()).isNull();
        assertThat(response.checkAgain()).isTrue();
        assertThat(signatory.getAadhaarDigilockerUrlEncrypted()).isNull();
        assertThat(signatory.getAadhaarDigilockerUrlExpiresAt()).isNull();
        verify(digiLockerVerificationProvider, never()).initiate(any(DigiLockerInitiateRequest.class));
    }

    @Test
    void repeatedStartWhenVerifiedDoesNotCallProvider() {
        authAndSignatory();
        signatory.setAadhaarVerificationStatus(VerificationState.VERIFIED);
        DigiLockerStartResponse response = service.start(REF, authentication);
        assertThat(response.aadhaarVerificationStatus()).isEqualTo(VerificationState.VERIFIED);
        verify(digiLockerVerificationProvider, never()).initiate(any());
    }

    @Test
    void aadhaarVerificationDoesNotDependOnPersonalPanVerificationProviderChecks() {
        authAndSignatory();
        signatory.setPanVerificationStatus(VerificationState.FAILED);   // personal PAN independently failed/unverified
        signatory.setAadhaarVerificationStatus(VerificationState.PENDING);
        signatory.setAadhaarResultId(RESULT_ID);
        when(digiLockerVerificationProvider.fetch(any())).thenReturn(providerSuccess(NAME));

        DigiLockerCheckResponse response = service.check(REF, authentication);

        assertThat(response.aadhaarVerificationStatus()).isEqualTo(VerificationState.VERIFIED); // DigiLocker itself satisfied
        assertThat(response.nameMatch()).isTrue();
        assertThat(signatory.getPanVerificationStatus()).isEqualTo(VerificationState.FAILED); // no PAN overwrite/requirement added
        verify(signatoryKycService).refreshKycAndProgress(app, signatory);   // existing overall KYC rules decide combination
        // No PAN provider injected/called; only DigiLocker provider is independently checked.
    }

    @Test
    void providerTimeoutWithUnknownRemoteOutcomeMarksUnavailableNoRetryNoResultIdNoVerified() {
        authAndSignatory();
        when(digiLockerVerificationProvider.initiate(any(DigiLockerInitiateRequest.class)))
                .thenReturn(new DigiLockerInitiateResponse(DigiLockerStatus.UNAVAILABLE, null, null,
                        null, null, null, "PROVIDER_TIMEOUT_OR_UNKNOWN"));

        DigiLockerStartResponse response = service.start(REF, authentication);

        assertThat(response.aadhaarVerificationStatus()).isEqualTo(VerificationState.UNAVAILABLE); // not FAILED + not verified
        assertThat(response.digilockerUrl()).isNull();
        assertThat(signatory.getAadhaarResultId()).isNull();   // no invented remote result id + no synthetic recovery
        assertThat(signatory.getAadhaarOperationState()).isEqualTo(com.rttmt.modules.onboarding.enums.DigiLockerOperationState.IDLE);
        assertThat(signatory.getAadhaarVerifiedAt()).isNull();
        org.mockito.Mockito.verify(digiLockerVerificationProvider, org.mockito.Mockito.times(1)).initiate(any()); // no auto retry
    }

    @Test
    void providerRuntimeFailureWithUnknownRemoteOutcomeDoesNotRetryOrClaimVerified() {
        authAndSignatory();
        when(digiLockerVerificationProvider.initiate(any(DigiLockerInitiateRequest.class))).thenThrow(new RuntimeException("unknown provider outcome"));
        DigiLockerStartResponse response = service.start(REF, authentication);
        assertThat(response.aadhaarVerificationStatus()).isEqualTo(VerificationState.UNAVAILABLE);
        assertThat(signatory.getAadhaarVerificationStatus()).isNotEqualTo(VerificationState.VERIFIED);
        assertThat(signatory.getAadhaarResultId()).isNull();
        org.mockito.Mockito.verify(digiLockerVerificationProvider, org.mockito.Mockito.times(1)).initiate(any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void providerSuccessFollowedByDatabasePersistenceFailureReleasesReservationNoResultClaimedNoAutoRetry() {
        authAndSignatory();
        when(digiLockerVerificationProvider.initiate(any(DigiLockerInitiateRequest.class))).thenReturn(initiated());
        org.mockito.Mockito.reset(transactionTemplate);   // replace permissive test tx stubbing with phase-sensitive failure
        AtomicInteger phase = new AtomicInteger();
        when(transactionTemplate.execute(org.mockito.ArgumentMatchers.any(org.springframework.transaction.support.TransactionCallback.class)))
                .thenAnswer(invocation -> {
                    int current = phase.incrementAndGet();
                    if (current == 2) throw new IllegalStateException("simulated database persistence failure");
                    return invocation.getArgument(0, org.springframework.transaction.support.TransactionCallback.class).doInTransaction(null);
                });

        assertThatThrownBy(() -> service.start(REF, authentication)).isInstanceOf(IllegalStateException.class);

        // If DB recovery itself can commit, no INITIATING reservation remains; no false verified + no result id invention.
        assertThat(signatory.getAadhaarVerificationStatus()).isEqualTo(VerificationState.UNAVAILABLE);
        assertThat(signatory.getAadhaarVerificationStatus()).isNotEqualTo(VerificationState.VERIFIED);
        assertThat(signatory.getAadhaarResultId()).isNull();   // provider returned result id but DB could not persist it; not invented + not returned
        assertThat(signatory.getAadhaarOperationState()).isEqualTo(com.rttmt.modules.onboarding.enums.DigiLockerOperationState.IDLE);
        verify(digiLockerVerificationProvider, org.mockito.Mockito.times(1)).initiate(any());   // no automatic retry
        // Phase 3 recovery transaction attempted; provider success + DB persistence original error rethrown.
        assertThat(phase.get()).isEqualTo(3);
    }

    @Test
    void backendCrashAfterInitiatingReservationStaleRecoveryIsSafeNoProviderOutcomeAssumed() {
        authAndSignatory();
        signatory.setAadhaarVerificationStatus(VerificationState.PENDING);
        signatory.setAadhaarOperationState(com.rttmt.modules.onboarding.enums.DigiLockerOperationState.INITIATING);
        signatory.setAadhaarOperationId("crashed-operation");
        signatory.setAadhaarOperationStartedAt(Instant.now().minus(java.time.Duration.ofMinutes(10))); // operation TTL default 5m
        // result_id intentionally null: provider success + DB persistence + remote result id cannot be invented after crash.

        DigiLockerStartResponse response = service.start(REF, authentication);

        assertThat(response.aadhaarVerificationStatus()).isEqualTo(VerificationState.UNAVAILABLE);
        assertThat(response.aadhaarVerificationStatus()).isNotEqualTo(VerificationState.VERIFIED);
        assertThat(response.digilockerUrl()).isNull();
        assertThat(signatory.getAadhaarResultId()).isNull();
        assertThat(signatory.getAadhaarOperationState()).isEqualTo(com.rttmt.modules.onboarding.enums.DigiLockerOperationState.IDLE);
        verify(digiLockerVerificationProvider, never()).initiate(any());   // no automatic provider retry in same recovery
    }

    @Test
    void backendCrashWhileCheckingCanSafelyRecheckStoredResultIdWithoutNewInitiate() {
        authAndSignatory();
        signatory.setAadhaarVerificationStatus(VerificationState.PENDING);
        signatory.setAadhaarResultId(RESULT_ID);
        signatory.setAadhaarOperationState(com.rttmt.modules.onboarding.enums.DigiLockerOperationState.CHECKING);
        signatory.setAadhaarOperationId("crashed-check");
        signatory.setAadhaarOperationStartedAt(Instant.now().minus(java.time.Duration.ofMinutes(10)));
        when(digiLockerVerificationProvider.fetch(any())).thenReturn(new DigiLockerFetchResponse(
                DigiLockerStatus.PENDING, RESULT_ID, null, null, null, null, null, null, "DIGILOCKER_PENDING"));

        DigiLockerCheckResponse response = service.check(REF, authentication);

        assertThat(response.aadhaarVerificationStatus()).isEqualTo(VerificationState.PENDING); // pending stays pending
        assertThat(signatory.getAadhaarResultId()).isEqualTo(RESULT_ID);
        verify(digiLockerVerificationProvider, never()).initiate(any());
        verify(digiLockerVerificationProvider).fetch(any(DigiLockerFetchRequest.class)); // safe Fetch only; no new Initiate
    }

    @Test
    void checkSuccessfulProviderResponseNameMatchSetsVerifiedMaskedReferenceAndTimestamp() {
        authAndSignatory();
        signatory.setAadhaarVerificationStatus(VerificationState.PENDING);
        signatory.setAadhaarResultId(RESULT_ID);
        signatory.setAadhaarVerifiedAt(Instant.parse("2020-01-01T00:00:00Z"));
        when(digiLockerVerificationProvider.fetch(any(DigiLockerFetchRequest.class))).thenReturn(providerSuccess(NAME));

        DigiLockerCheckResponse response = service.check(REF, authentication);

        assertThat(response.aadhaarVerificationStatus()).isEqualTo(VerificationState.VERIFIED);
        assertThat(response.nameMatch()).isTrue();
        assertThat(response.aadhaarMasked()).isEqualTo("XXXXXXXX9012");
        assertThat(response.aadhaarMasked()).doesNotContainPattern("\\d{12}");
        assertThat(response.aadhaarVerifiedAt()).isEqualTo(Instant.parse("2026-12-09T10:15:30Z"));
        assertThat(signatory.getAadhaarVerificationStatus()).isEqualTo(VerificationState.VERIFIED);
        assertThat(signatory.getAadhaarResultId()).isEqualTo(RESULT_ID);
        assertThat(signatory.getAadhaarProviderRequestId()).isEqualTo("fetch-request-id");
        assertThat(signatory.getAadhaarProviderResponseId()).isEqualTo("fetch-response-id");
        assertThat(signatory.getAadhaarDigilockerUrlEncrypted()).isNull();   // authorization consumed + short-lived recovery cleared
        assertThat(signatory.getAadhaarDigilockerUrlExpiresAt()).isNull();
        assertThat(signatory.getPanVerificationStatus()).isEqualTo(VerificationState.VERIFIED);
        verify(signatoryKycService).refreshKycAndProgress(app, signatory);
    }

    @Test
    void checkNameMatchNormalizationOnlyCaseAndWhitespace() {
        authAndSignatory();
        signatory.setAadhaarVerificationStatus(VerificationState.PENDING);
        signatory.setAadhaarResultId(RESULT_ID);
        when(digiLockerVerificationProvider.fetch(any())).thenReturn(providerSuccess("  aditya   vikram   rao "));
        DigiLockerCheckResponse response = service.check(REF, authentication);
        assertThat(response.aadhaarVerificationStatus()).isEqualTo(VerificationState.VERIFIED);
    }

    @Test
    void checkRejectsMismatchedFetchResultIdPreservesOriginalResultIdAndNeverVerified() {
        authAndSignatory();
        signatory.setAadhaarVerificationStatus(VerificationState.PENDING);
        signatory.setAadhaarResultId(RESULT_ID);
        signatory.setAadhaarOperationState(com.rttmt.modules.onboarding.enums.DigiLockerOperationState.IDLE); // reservation created in service
        when(digiLockerVerificationProvider.fetch(any(DigiLockerFetchRequest.class))).thenReturn(new DigiLockerFetchResponse(
                DigiLockerStatus.PROVIDER_SUCCESS, "DIFFERENT_RESULT_ID", null, "XXXXXXXX9012", NAME,
                "req", "resp", Instant.now(), "safe"));

        DigiLockerCheckResponse response = service.check(REF, authentication);

        assertThat(response.aadhaarVerificationStatus()).isEqualTo(VerificationState.FAILED); // reject safely + not verified
        assertThat(response.aadhaarVerificationStatus()).isNotEqualTo(VerificationState.VERIFIED);
        assertThat(response.aadhaarVerificationStatus()).isNotEqualTo(VerificationState.NAME_MISMATCH);
        assertThat(response.nameMatch()).isNull();
        assertThat(response.aadhaarVerifiedAt()).isNull();
        assertThat(response.aadhaarMasked()).isNull();
        assertThat(signatory.getAadhaarResultId()).isEqualTo(RESULT_ID);   // original requested + persisted id retained
        assertThat(signatory.getAadhaarResultId()).isNotEqualTo("DIFFERENT_RESULT_ID");
        assertThat(signatory.getAadhaarOperationState()).isEqualTo(com.rttmt.modules.onboarding.enums.DigiLockerOperationState.IDLE);
    }

    @Test
    void checkRejectsMissingFetchResultIdPreservesOriginalResultIdAndNeverVerified() {
        authAndSignatory();
        signatory.setAadhaarVerificationStatus(VerificationState.PENDING);
        signatory.setAadhaarResultId(RESULT_ID);
        when(digiLockerVerificationProvider.fetch(any(DigiLockerFetchRequest.class))).thenReturn(new DigiLockerFetchResponse(
                DigiLockerStatus.PROVIDER_SUCCESS, null, null, "XXXXXXXX9012", NAME, "req", "resp", Instant.now(), "safe"));

        DigiLockerCheckResponse response = service.check(REF, authentication);
        assertThat(response.aadhaarVerificationStatus()).isEqualTo(VerificationState.FAILED);
        assertThat(signatory.getAadhaarResultId()).isEqualTo(RESULT_ID);
        assertThat(signatory.getAadhaarVerificationStatus()).isNotEqualTo(VerificationState.VERIFIED);   // no false verification
    }

    @Test
    void checkRejectsMismatchedFetchResultIdOnPendingResponseAndPreservesOriginalResultId() {
        authAndSignatory();
        signatory.setAadhaarVerificationStatus(VerificationState.PENDING);
        signatory.setAadhaarResultId(RESULT_ID);
        when(digiLockerVerificationProvider.fetch(any(DigiLockerFetchRequest.class))).thenReturn(new DigiLockerFetchResponse(
                DigiLockerStatus.PENDING, "DIFFERENT_RESULT_ID", null, null, null, "req", "resp", null, "DIGILOCKER_PENDING"));

        DigiLockerCheckResponse response = service.check(REF, authentication);

        assertThat(response.aadhaarVerificationStatus()).isEqualTo(VerificationState.FAILED); // reject mismatched id on any outcome
        assertThat(response.aadhaarVerificationStatus()).isNotEqualTo(VerificationState.VERIFIED);
        assertThat(signatory.getAadhaarResultId()).isEqualTo(RESULT_ID);                      // original id retained + no overwrite
        assertThat(signatory.getAadhaarResultId()).isNotEqualTo("DIFFERENT_RESULT_ID");
        assertThat(signatory.getAadhaarOperationState()).isEqualTo(com.rttmt.modules.onboarding.enums.DigiLockerOperationState.IDLE);
    }

    @Test
    void checkProviderSuccessNameMismatchSetsNameMismatchNotVerified() {
        authAndSignatory();
        signatory.setAadhaarVerificationStatus(VerificationState.PENDING);
        signatory.setAadhaarResultId(RESULT_ID);
        when(digiLockerVerificationProvider.fetch(any())).thenReturn(providerSuccess("Aditya Vikram Raj"));

        DigiLockerCheckResponse response = service.check(REF, authentication);

        assertThat(response.aadhaarVerificationStatus()).isEqualTo(VerificationState.NAME_MISMATCH);
        assertThat(response.aadhaarVerificationStatus()).isNotEqualTo(VerificationState.VERIFIED);
        assertThat(response.nameMatch()).isFalse();
        assertThat(response.aadhaarMasked()).isEqualTo("XXXXXXXX9012");   // PAN? no; provider Aadhaar masked number
        assertThat(signatory.getAadhaarVerificationStatus()).isEqualTo(VerificationState.NAME_MISMATCH);
    }

    @Test
    void checkPendingIsNotVerificationFailureOrVerifiedAndRepeatedPendingSafe() {
        authAndSignatory();
        signatory.setAadhaarVerificationStatus(VerificationState.PENDING);
        signatory.setAadhaarResultId(RESULT_ID);
        when(digiLockerVerificationProvider.fetch(any())).thenReturn(new DigiLockerFetchResponse(
                DigiLockerStatus.PENDING, RESULT_ID, null, null, null, null, null, null, "DIGILOCKER_PENDING"));

        DigiLockerCheckResponse first = service.check(REF, authentication);
        DigiLockerCheckResponse second = service.check(REF, authentication);

        assertPending(first);
        assertPending(second);
        assertThat(signatory.getAadhaarResultId()).isEqualTo(RESULT_ID);
    }

    private static void assertPending(DigiLockerCheckResponse response) {
        assertThat(response.aadhaarVerificationStatus()).isEqualTo(VerificationState.PENDING);
        assertThat(response.aadhaarVerificationStatus()).isNotEqualTo(VerificationState.VERIFIED);
        assertThat(response.aadhaarVerificationStatus()).isNotEqualTo(VerificationState.FAILED);
        assertThat(response.nameMatch()).isNull();
        assertThat(response.aadhaarVerifiedAt()).isNull();
        assertThat(response.aadhaarMasked()).isNull();
        assertThat(response.checkAgain()).isTrue();
    }

    @Test
    void checkFailureClearsVerifiedAndMaskedButPreservesRetryReference() {
        authAndSignatory();
        signatory.setAadhaarVerificationStatus(VerificationState.VERIFIED);
        // verified check shortcut applies; reset pending for failed check test
        signatory.setAadhaarVerificationStatus(VerificationState.PENDING);
        signatory.setAadhaarResultId(RESULT_ID);
        signatory.setAadhaarMasked("XXXX-XXXX-9012");
        when(digiLockerVerificationProvider.fetch(any())).thenReturn(new DigiLockerFetchResponse(
                DigiLockerStatus.FAILED, resultIdOrBlank(), null, null, null, null, null, null, "PROVIDER_MALFORMED_RESPONSE"));

        DigiLockerCheckResponse response = service.check(REF, authentication);
        assertThat(response.aadhaarVerificationStatus()).isEqualTo(VerificationState.FAILED);
        assertThat(signatory.getAadhaarVerifiedAt()).isNull();
        assertThat(signatory.getAadhaarMasked()).isNull();
        assertThat(signatory.getAadhaarResultId()).isEqualTo(RESULT_ID);
    }

    private static String resultIdOrBlank() { return ""; }

    @Test
    void checkUnavailableSeparateFromNameMismatchAndFailed() {
        authAndSignatory();
        signatory.setAadhaarVerificationStatus(VerificationState.PENDING);
        signatory.setAadhaarResultId(RESULT_ID);
        when(digiLockerVerificationProvider.fetch(any())).thenReturn(new DigiLockerFetchResponse(
                DigiLockerStatus.UNAVAILABLE, RESULT_ID, null, null, null, null, null, null, "PROVIDER_TIMEOUT"));
        DigiLockerCheckResponse response = service.check(REF, authentication);
        assertThat(response.aadhaarVerificationStatus()).isEqualTo(VerificationState.UNAVAILABLE);
        assertThat(response.aadhaarVerificationStatus()).isNotEqualTo(VerificationState.NAME_MISMATCH);
        assertThat(response.aadhaarVerificationStatus()).isNotEqualTo(VerificationState.FAILED);
    }

    @Test
    void checkMissingResultIdRejectsWithoutProviderCallOrVerified() {
        authAndSignatory();
        signatory.setAadhaarVerificationStatus(VerificationState.PENDING);
        // `aadhaarResultId` intentionally null; no frontend result_id parameter exists

        DigiLockerCheckResponse response = service.check(REF, authentication);

        assertThat(response.aadhaarVerificationStatus()).isEqualTo(VerificationState.FAILED);
        assertThat(response.aadhaarVerificationStatus()).isNotEqualTo(VerificationState.VERIFIED);
        assertThat(response.aadhaarMasked()).isNull();
        verify(digiLockerVerificationProvider, never()).fetch(any(DigiLockerFetchRequest.class));
    }

    @Test
    void invalidOrMismatchedResultIdFromProviderIsFailedNotVerified() {
        authAndSignatory();
        signatory.setAadhaarVerificationStatus(VerificationState.PENDING);
        signatory.setAadhaarResultId(RESULT_ID);
        when(digiLockerVerificationProvider.fetch(any())).thenReturn(new DigiLockerFetchResponse(
                DigiLockerStatus.FAILED, RESULT_ID, null, null, null, null, null, null, "DIGILOCKER_RESULT_ID_MISMATCH"));
        DigiLockerCheckResponse response = service.check(REF, authentication);
        assertThat(response.aadhaarVerificationStatus()).isEqualTo(VerificationState.FAILED);
    }

    @Test
    void providerFetchReceivesOnlyStoredResultIdAndFreshRequestIdNotFrontendResultId() {
        authAndSignatory();
        signatory.setAadhaarVerificationStatus(VerificationState.PENDING);
        signatory.setAadhaarResultId(RESULT_ID);
        when(digiLockerVerificationProvider.fetch(any())).thenReturn(providerSuccess(NAME));

        service.check(REF, authentication);

        org.mockito.ArgumentCaptor<DigiLockerFetchRequest> captor = org.mockito.ArgumentCaptor.forClass(DigiLockerFetchRequest.class);
        verify(digiLockerVerificationProvider).fetch(captor.capture());
        DigiLockerFetchRequest sent = captor.getValue();
        assertThat(sent.resultId()).isEqualTo(RESULT_ID);
        assertThat(sent.requestId()).isNotBlank();
        java.util.UUID.fromString(sent.requestId());   // fresh UUID
    }

    @Test
    void repeatedSuccessfulCheckDoesNotCallProviderAgainOrOverwriteVerification() {
        authAndSignatory();
        signatory.setAadhaarVerificationStatus(VerificationState.VERIFIED);
        signatory.setAadhaarMasked("XXXXXXXX9012");
        Instant verifiedAt = Instant.parse("2026-12-09T10:15:30Z");
        signatory.setAadhaarVerifiedAt(verifiedAt);

        DigiLockerCheckResponse response = service.check(REF, authentication);
        assertThat(response.aadhaarVerificationStatus()).isEqualTo(VerificationState.VERIFIED);
        assertThat(response.aadhaarVerifiedAt()).isEqualTo(verifiedAt);
        verify(digiLockerVerificationProvider, never()).fetch(any());
    }

    @Test
    void safeMaskedAadhaarConvertsAccidentalFullValueToMaskedAndRejectsBlank() {
        assertThat(DigiLockerKycService.safeMaskedAadhaar("1234-5678-9012")).isEqualTo("XXXX-XXXX-9012");
        assertThat(DigiLockerKycService.safeMaskedAadhaar("1234 5678 9012")).isEqualTo("XXXX-XXXX-9012");
        assertThat(DigiLockerKycService.safeMaskedAadhaar(null)).isNull();
        assertThat(DigiLockerKycService.safeMaskedAadhaar("")).isNull();
    }

    @Test
    void safeMaskedAadhaarDetectsFullAadhaarWithUnexpectedSeparatorsAndReliablyMasks() {
        List.of(
                "123456789012",
                "1234-5678-9012",
                "1234 5678 9012",
                "1234_5678_9012",
                "1234.5678.9012",
                "1234,5678,9012",
                "1234/5678/9012",
                "1234X5678X9012").forEach(full -> {
            String safe = DigiLockerKycService.safeMaskedAadhaar(full);
            assertThat(safe).isEqualTo("XXXX-XXXX-9012");                  // raw full value discarded + masked
            assertThat(safe).doesNotContain("123456789012", "1234-5678-9012", "1234_5678_9012");
        });
    }

    @Test
    void safeMaskedAadhaarAcceptsOnlyRecognizedMaskedValuesAndRejectsUnrecognizedSafely() {
        assertThat(DigiLockerKycService.safeMaskedAadhaar("XXXX-XXXX-9012")).isEqualTo("XXXX-XXXX-9012");
        assertThat(DigiLockerKycService.safeMaskedAadhaar("XXXXXXXX9012")).isEqualTo("XXXXXXXX9012");
        assertThat(DigiLockerKycService.safeMaskedAadhaar("XXXXXXXXXXXX9012")).isEqualTo("XXXXXXXXXXXX9012");
        assertThat(DigiLockerKycService.safeMaskedAadhaar("XXXX XXXX XXXX 9012")).isEqualTo("XXXX XXXX XXXX 9012");
        assertThat(DigiLockerKycService.safeMaskedAadhaar("1234XXXXXXXX9012")).isEqualTo("1234XXXXXXXX9012");
        assertThat(DigiLockerKycService.safeMaskedAadhaar("1234XXXX9012")).isEqualTo("1234XXXX9012");

        assertThat(DigiLockerKycService.safeMaskedAadhaar("not-a-masked-aadhaar")).isNull();
        assertThat(DigiLockerKycService.safeMaskedAadhaar("12345678901X")).isNull();   // unrecognized not returned raw
        assertThat(DigiLockerKycService.safeMaskedAadhaar("1234X5678901X2 extra")).isNull();
    }

    @Test
    void ownershipAndAuthenticationRequiredNoProviderCall() {
        when(authentication.isAuthenticated()).thenReturn(true);
        when(authentication.getName()).thenReturn("attacker@example.in");
        when(onboardingRepository.findByOnboardingReferenceForUpdate(REF)).thenReturn(Optional.of(app));
        assertThatThrownBy(() -> service.start(REF, authentication)).isInstanceOf(BusinessException.class);
        verify(digiLockerVerificationProvider, never()).initiate(any());
    }

    @Test
    void anonymousRejectedAndNoProviderCall() {
        when(authentication.isAuthenticated()).thenReturn(false);
        when(onboardingRepository.findByOnboardingReferenceForUpdate(REF)).thenReturn(Optional.of(app));
        assertThatThrownBy(() -> service.start(REF, authentication)).isInstanceOf(BusinessException.class);
        verify(digiLockerVerificationProvider, never()).initiate(any());
    }

    @Test
    void crossOnboardingSignatoryRejectedNoProviderCall() {
        authAndSignatory();
        MerchantOnboarding other = new MerchantOnboarding();
        other.setId(999L);
        signatory.setOnboarding(other);
        assertThatThrownBy(() -> service.check(REF, authentication)).isInstanceOf(BusinessException.class);
        verify(digiLockerVerificationProvider, never()).fetch(any());
    }
}
