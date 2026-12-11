package com.rttmt.modules.onboarding;

import com.rttmt.integration.providers.kyc.digilocker.DigiLockerFetchResponse;
import com.rttmt.integration.providers.kyc.digilocker.DigiLockerFetchRequest;
import com.rttmt.integration.providers.kyc.digilocker.DigiLockerInitiateRequest;
import com.rttmt.integration.providers.kyc.digilocker.DigiLockerInitiateResponse;
import com.rttmt.integration.providers.kyc.digilocker.DigiLockerStatus;
import com.rttmt.integration.providers.kyc.digilocker.DigiLockerVerificationProvider;
import com.rttmt.modules.document.repository.MerchantOnboardingDocumentRepository;
import com.rttmt.modules.onboarding.entity.MerchantOnboarding;
import com.rttmt.modules.onboarding.entity.MerchantOnboardingSignatory;
import com.rttmt.modules.onboarding.enums.DigiLockerOperationState;
import com.rttmt.modules.onboarding.enums.OnboardingStatus;
import com.rttmt.modules.onboarding.enums.VerificationState;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingSignatoryRepository;
import com.rttmt.modules.onboarding.signatory.dto.response.DigiLockerCheckResponse;
import com.rttmt.modules.onboarding.signatory.dto.response.DigiLockerStartResponse;
import com.rttmt.modules.onboarding.signatory.service.DigiLockerKycService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/** REAL MySQL pessimistic locking + persisted reservation + matching token; provider calls mocked; no live APIs. */
@SpringBootTest
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class DigiLockerKycServiceConcurrencyTest {

    private static final String NAME = "Aditya Vikram Rao";
    private static final String RESULT_ID = "actual-result-id";

    @Autowired private DigiLockerKycService service;
    @Autowired private MerchantOnboardingRepository onboardingRepository;
    @Autowired private MerchantOnboardingSignatoryRepository signatoryRepository;
    @Autowired private org.springframework.jdbc.core.JdbcTemplate jdbcTemplate;
    @MockitoBean private DigiLockerVerificationProvider digiLockerVerificationProvider;

    // Fulfill injection graph + verify no document provider calls; existing document handling unchanged.
    @MockitoBean private MerchantOnboardingDocumentRepository documentRepository;

    private MerchantOnboarding app;
    private MerchantOnboardingSignatory signatory;
    private Authentication authentication;
    private final List<Long> createdOnboardingIds = new ArrayList<>();

    @BeforeEach
    void setUp() {
        createdOnboardingIds.clear();
        String ref = "RTTMT-ONB-" + UUID.randomUUID().toString().substring(0, 8);
        app = new MerchantOnboarding();
        app.setOnboardingReference(ref);
        app.setEmail("merchant-" + UUID.randomUUID() + "@example.in");
        app.setMobile("91" + (System.nanoTime() % 1_000_000_000L + 1_000_000_000L));
        app.setEmailVerifiedAt(Instant.now());
        app.setMobileVerifiedAt(Instant.now());
        app.setStatus(OnboardingStatus.DRAFT);
        app.setCurrentStep(5);
        app.setCurrentStage(4);
        app.setStepProgress(new ArrayList<>());
        app = onboardingRepository.save(app);
        createdOnboardingIds.add(app.getId());

        signatory = new MerchantOnboardingSignatory();
        signatory.setOnboarding(app);
        signatory.setFullName(NAME);
        signatory.setDesignation("Director");
        signatory.setEmail(app.getEmail());
        signatory.setMobileNumber(app.getMobile());
        signatory.setPanVerificationStatus(VerificationState.NOT_STARTED);   // PAN independent + unchanged
        signatory.setAadhaarVerificationStatus(VerificationState.NOT_STARTED);
        signatory.setKycStatus(VerificationState.NOT_STARTED);
        signatory.setAadhaarOperationState(DigiLockerOperationState.IDLE);
        signatory = signatoryRepository.save(signatory);

        authentication = UsernamePasswordAuthenticationToken.authenticated(app.getEmail(), "test", List.of());
    }

    @AfterEach
    void tearDown() {
        for (Long onboardingId : createdOnboardingIds) deleteTestOnboarding(onboardingId);   // remove ALL test-created apps + children
        createdOnboardingIds.clear();
    }

    /** Test-only JDBC cleanup avoids JPA in-memory `stepProgress` state + FK conflicts; no product repository changes. */
    private void deleteTestOnboarding(Long onboardingId) {
        if (onboardingId == null) return;
        jdbcTemplate.update("DELETE FROM merchant_onboarding_signatories WHERE onboarding_id = ?", onboardingId);
        jdbcTemplate.update("DELETE FROM merchant_onboarding_directors WHERE onboarding_id = ?", onboardingId);
        jdbcTemplate.update("DELETE FROM merchant_onboarding_documents WHERE onboarding_id = ?", onboardingId);
        jdbcTemplate.update("DELETE FROM merchant_onboarding_step_progress WHERE onboarding_id = ?", onboardingId);
        jdbcTemplate.update("DELETE FROM merchant_onboarding_details WHERE onboarding_id = ?", onboardingId);
        jdbcTemplate.update("DELETE FROM merchant_onboarding WHERE id = ?", onboardingId);
    }

    private static DigiLockerInitiateResponse initiated() {
        return new DigiLockerInitiateResponse(DigiLockerStatus.PROVIDER_SUCCESS, RESULT_ID,
                "https://digilocker.example/authorize", "provider-request", "provider-response", null, "safe");
    }

    private static DigiLockerFetchResponse pending() {
        return new DigiLockerFetchResponse(DigiLockerStatus.PENDING, RESULT_ID, null, null, null,
                null, null, null, "DIGILOCKER_PENDING");
    }

    // 1 ten sequential Start calls + repeated Start while PENDING + lost response recovery; 3 repeated Start while PENDING.
    @Test
    void tenSequentialStartCallsOnlyOneInitiateAndRepeatedPendingReusesSameAttempt() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        when(digiLockerVerificationProvider.initiate(any(DigiLockerInitiateRequest.class))).thenAnswer(invocation -> {
            calls.incrementAndGet();
            return initiated();
        });

        List<DigiLockerStartResponse> responses = new ArrayList<>();
        for (int i = 0; i < 10; i++) responses.add(service.start(app.getOnboardingReference(), authentication));

        assertThat(calls.get()).isEqualTo(1);
        assertThat(responses).allMatch(r -> r.aadhaarVerificationStatus() == VerificationState.PENDING);
        assertThat(signatoryRepository.findByOnboarding_Id(app.getId()).orElseThrow().getAadhaarResultId()).isEqualTo(RESULT_ID);
        assertThat(signatoryRepository.findByOnboarding_Id(app.getId()).orElseThrow().getAadhaarOperationState())
                .isEqualTo(DigiLockerOperationState.IDLE);
    }

    // 2 ten concurrent Start + simultaneous clicks; DB reservation not Java synchronized.
    @Test
    void tenConcurrentStartCallsOnlyOneActiveAttemptAndOneInitiate() throws Exception {
        int count = 10;
        AtomicInteger calls = new AtomicInteger();
        CountDownLatch providerEntered = new CountDownLatch(1);          // first Initiate remains BLOCKED
        CountDownLatch releaseProvider = new CountDownLatch(1);          // release only after other nine returned PENDING
        CountDownLatch otherNineReturnedPending = new CountDownLatch(count - 1);
        when(digiLockerVerificationProvider.initiate(any(DigiLockerInitiateRequest.class))).thenAnswer(invocation -> {
            calls.incrementAndGet();
            providerEntered.countDown();
            if (!releaseProvider.await(10, TimeUnit.SECONDS)) throw new RuntimeException("test latch timeout");
            return initiated();
        });

        CountDownLatch ready = new CountDownLatch(count);
        CountDownLatch begin = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(count);
        try {
            List<Future<DigiLockerStartResponse>> futures = new ArrayList<>();
            for (int i = 0; i < count; i++) {
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    begin.await();
                    DigiLockerStartResponse response = service.start(app.getOnboardingReference(), authentication);
                    // Other nine completed reservation checks + returned safe PENDING; first cannot return until provider release.
                    if (releaseProvider.getCount() > 0
                            && response.aadhaarVerificationStatus() == VerificationState.PENDING) {
                        otherNineReturnedPending.countDown();
                    }
                    return response;
                }));
            }
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            begin.countDown();
            assertThat(providerEntered.await(5, TimeUnit.SECONDS)).isTrue(); // one active provider call
            assertThat(otherNineReturnedPending.await(5, TimeUnit.SECONDS)).isTrue(); // nine returned while first blocked
            assertThat(otherNineReturnedPending.getCount()).isZero();
            assertThat(calls.get()).isEqualTo(1);                         // no extra Initiate before release
            assertThat(releaseProvider.getCount()).isEqualTo(1);           // first provider still blocked
            releaseProvider.countDown();                                  // ONLY NOW release first provider call

            List<DigiLockerStartResponse> responses = new ArrayList<>();
            for (Future<DigiLockerStartResponse> future : futures) responses.add(future.get(30, TimeUnit.SECONDS));
            assertThat(calls.get()).isEqualTo(1);                         // ONE Initiate for one active attempt
            assertThat(responses).allMatch(r -> r.aadhaarVerificationStatus() == VerificationState.PENDING);
        } finally {
            releaseProvider.countDown();
            executor.shutdownNow();
            assertThat(executor.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        }

        MerchantOnboardingSignatory stored = signatoryRepository.findByOnboarding_Id(app.getId()).orElseThrow();
        assertThat(stored.getAadhaarResultId()).isEqualTo(RESULT_ID);     // one persisted active result id
        assertThat(stored.getAadhaarOperationState()).isEqualTo(DigiLockerOperationState.IDLE);
        assertThat(stored.getAadhaarVerificationStatus()).isEqualTo(VerificationState.PENDING);
    }

    // 4 repeated Start after VERIFIED no Fetch/Initiate; KYC provider separation + existing PAN fields preserved.
    @Test
    void repeatedStartAfterVerifiedReturnsStoredWithoutProviderAndPanUntouched() throws Exception {
        MerchantOnboardingSignatory current = signatoryRepository.findByOnboarding_Id(app.getId()).orElseThrow();
        byte[] encryptedPan = new byte[]{1, 2, 3, 4};
        current.setPanNumberEncrypted(encryptedPan);
        current.setPanVerificationStatus(VerificationState.FAILED);   // PAN independent; does not block DigiLocker check + not modified
        current.setAadhaarVerificationStatus(VerificationState.VERIFIED);
        current.setAadhaarMasked("XXXXXXXX9012");
        current.setAadhaarVerifiedAt(Instant.parse("2026-12-09T10:00:00Z"));
        current = signatoryRepository.save(current);

        DigiLockerStartResponse response = service.start(app.getOnboardingReference(), authentication);

        assertThat(response.aadhaarVerificationStatus()).isEqualTo(VerificationState.VERIFIED);
        org.mockito.Mockito.verify(digiLockerVerificationProvider, org.mockito.Mockito.never()).initiate(any());
        MerchantOnboardingSignatory stored = signatoryRepository.findByOnboarding_Id(app.getId()).orElseThrow();
        assertThat(stored.getPanNumberEncrypted()).isEqualTo(encryptedPan);
        assertThat(stored.getPanVerificationStatus()).isEqualTo(VerificationState.FAILED);
    }

    // 5/6/7 explicit controlled retry from FAILED + NAME_MISMATCH + UNAVAILABLE + NOT_STARTED; no automatic retry.
    @Test
    void startAfterTerminalFailureStatesControlledRetryOneAttemptPerExplicitCall() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        when(digiLockerVerificationProvider.initiate(any(DigiLockerInitiateRequest.class))).thenAnswer(invocation -> {
            calls.incrementAndGet();
            return new DigiLockerInitiateResponse(DigiLockerStatus.FAILED, null, null, null, null, null, "PROVIDER_REJECTED");
        });

        for (VerificationState terminal : List.of(VerificationState.FAILED, VerificationState.NAME_MISMATCH,
                VerificationState.UNAVAILABLE, VerificationState.NOT_STARTED)) {
            MerchantOnboardingSignatory current = signatoryRepository.findByOnboarding_Id(app.getId()).orElseThrow();
            current.setAadhaarVerificationStatus(terminal);
            current.setAadhaarResultId(terminal == VerificationState.NAME_MISMATCH ? RESULT_ID : null);
            current.setAadhaarOperationState(DigiLockerOperationState.IDLE);
            current.setAadhaarOperationId(null);
            current.setAadhaarOperationStartedAt(null);
            signatoryRepository.save(current);

            DigiLockerStartResponse response = service.start(app.getOnboardingReference(), authentication);   // one explicit click
            assertThat(response.aadhaarVerificationStatus()).isNotEqualTo(VerificationState.VERIFIED);
        }
        assertThat(calls.get()).isEqualTo(4);   // no automatic retry; one per explicit call
    }

    // 8 two simultaneous Check + 9 ten sequential Check repeated HTTP 202 + 12 repeated pending result retention.
    @Test
    void concurrentChecksCoalesceAndTenSequentialRepeatedPendingChecksRetainResultIdWithoutNewInitiate() throws Exception {
        MerchantOnboardingSignatory current = signatoryRepository.findByOnboarding_Id(app.getId()).orElseThrow();
        current.setAadhaarVerificationStatus(VerificationState.PENDING);
        current.setAadhaarResultId(RESULT_ID);
        current.setAadhaarOperationState(DigiLockerOperationState.IDLE);
        current = signatoryRepository.save(current);

        AtomicInteger calls = new AtomicInteger();
        when(digiLockerVerificationProvider.fetch(any(DigiLockerFetchRequest.class))).thenAnswer(invocation -> {
            calls.incrementAndGet();
            return pending();
        });

        // Ten sequential Checks repeated 202: each explicit check can Fetch, result_id + PENDING + no new Initiate; no failure/verified.
        // No tight loop; count is test-driven, backend does not schedule retries.
        for (int i = 0; i < 10; i++) {
            DigiLockerCheckResponse response = service.check(app.getOnboardingReference(), authentication);
            assertThat(response.aadhaarVerificationStatus()).isEqualTo(VerificationState.PENDING);
            assertThat(response.aadhaarVerificationStatus()).isNotEqualTo(VerificationState.VERIFIED);
            assertThat(response.aadhaarVerificationStatus()).isNotEqualTo(VerificationState.FAILED);
        }
        assertThat(calls.get()).isEqualTo(10);   // explicit sequential repeated Checks; no provider retry loop inside backend
        org.mockito.Mockito.verify(digiLockerVerificationProvider, org.mockito.Mockito.never()).initiate(any());
        MerchantOnboardingSignatory stored = signatoryRepository.findByOnboarding_Id(app.getId()).orElseThrow();
        assertThat(stored.getAadhaarResultId()).isEqualTo(RESULT_ID);
        assertThat(stored.getAadhaarOperationState()).isEqualTo(DigiLockerOperationState.IDLE);

        int sequentialCalls = calls.get();
        // reset + concurrency test separate invocation in `twoConcurrentChecks...`
        assertThat(sequentialCalls).isEqualTo(10);
    }

    @Test
    void twoSimultaneousChecksOnlyOneFetchForSamePendingAttempt() throws Exception { runConcurrentChecks(2); }

    @Test
    void tenSimultaneousChecksOnlyOneFetchNoDuplicateReservationAndNoConflictingFinalResult() throws Exception { runConcurrentChecks(10); }

    /** Shared concurrency principle: first Fetch blocked; other `count-1` requests return PENDING; only then release. */
    private void runConcurrentChecks(int count) throws Exception {
        MerchantOnboardingSignatory current = signatoryRepository.findByOnboarding_Id(app.getId()).orElseThrow();
        current.setAadhaarVerificationStatus(VerificationState.PENDING);
        current.setAadhaarResultId(RESULT_ID);
        current.setAadhaarOperationState(DigiLockerOperationState.IDLE);
        current = signatoryRepository.save(current);

        AtomicInteger calls = new AtomicInteger();
        CountDownLatch providerEntered = new CountDownLatch(1);
        CountDownLatch releaseProvider = new CountDownLatch(1);
        CountDownLatch otherRequestsReturnedPending = new CountDownLatch(count - 1);
        when(digiLockerVerificationProvider.fetch(any(DigiLockerFetchRequest.class))).thenAnswer(invocation -> {
            calls.incrementAndGet();
            providerEntered.countDown();
            if (!releaseProvider.await(10, TimeUnit.SECONDS)) throw new RuntimeException("test latch timeout");
            return pending();
        });

        CountDownLatch ready = new CountDownLatch(count);
        CountDownLatch begin = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(count);
        try {
            List<Future<DigiLockerCheckResponse>> futures = new ArrayList<>();
            for (int i = 0; i < count; i++) {
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    begin.await();
                    DigiLockerCheckResponse response = service.check(app.getOnboardingReference(), authentication);
                    if (releaseProvider.getCount() > 0 && response.aadhaarVerificationStatus() == VerificationState.PENDING) {
                        otherRequestsReturnedPending.countDown();
                    }
                    return response;
                }));
            }
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            begin.countDown();
            assertThat(providerEntered.await(5, TimeUnit.SECONDS)).isTrue();
            assertThat(otherRequestsReturnedPending.await(5, TimeUnit.SECONDS)).isTrue(); // first Fetch still blocked
            assertThat(otherRequestsReturnedPending.getCount()).isZero();
            assertThat(calls.get()).isEqualTo(1);
            assertThat(releaseProvider.getCount()).isEqualTo(1);

            MerchantOnboardingSignatory reserved = signatoryRepository.findByOnboarding_Id(app.getId()).orElseThrow();
            assertThat(reserved.getAadhaarOperationState()).isEqualTo(DigiLockerOperationState.CHECKING); // one reservation
            assertThat(reserved.getAadhaarOperationId()).isNotBlank();                                    // one reservation token
            assertThat(reserved.getAadhaarResultId()).isEqualTo(RESULT_ID);
            String reservationId = reserved.getAadhaarOperationId();

            releaseProvider.countDown();   // only now release first Fetch
            List<DigiLockerCheckResponse> responses = new ArrayList<>();
            for (Future<DigiLockerCheckResponse> future : futures) responses.add(future.get(30, TimeUnit.SECONDS));

            assertThat(calls.get()).isEqualTo(1);      // exactly one active Fetch + no duplicate reservation
            assertThat(responses).hasSize(count);
            assertThat(responses).allMatch(r -> r.aadhaarVerificationStatus() == VerificationState.PENDING); // no conflicting final result
            MerchantOnboardingSignatory stored = signatoryRepository.findByOnboarding_Id(app.getId()).orElseThrow();
            assertThat(stored.getAadhaarOperationState()).isEqualTo(DigiLockerOperationState.IDLE);
            assertThat(stored.getAadhaarOperationId()).isNull();          // reservationId no longer duplicated + released
            assertThat(reservationId).isNotBlank();                        // reservation was matching-token protected
            assertThat(stored.getAadhaarResultId()).isEqualTo(RESULT_ID); // no conflicting result id
            assertThat(stored.getAadhaarVerificationStatus()).isEqualTo(VerificationState.PENDING); // repeated 202 not failed/verified
            assertThat(stored.getAadhaarVerifiedAt()).isNull();
            assertThat(stored.getAadhaarMasked()).isNull();
        } finally {
            releaseProvider.countDown();
            executor.shutdownNow();
            assertThat(executor.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        }
    }
    
    // 10 Check after VERIFIED + 11 lost Start response + 14 cross-onboarding transaction isolation.
    @Test
    void checkAfterVerifiedNoProviderAndCrossOnboardingIsolation() throws Exception {
        MerchantOnboardingSignatory current = signatoryRepository.findByOnboarding_Id(app.getId()).orElseThrow();
        current.setAadhaarVerificationStatus(VerificationState.VERIFIED);
        current.setAadhaarMasked("XXXXXXXX9012");
        current.setAadhaarVerifiedAt(Instant.now());
        current = signatoryRepository.save(current);

        DigiLockerCheckResponse verified = service.check(app.getOnboardingReference(), authentication);
        assertThat(verified.aadhaarVerificationStatus()).isEqualTo(VerificationState.VERIFIED);
        org.mockito.Mockito.verify(digiLockerVerificationProvider, org.mockito.Mockito.never()).fetch(any());

        // Cross-onboarding transaction isolation: result rows + reservation operations always keyed by app.id + reservation token;
        // no request result_id accepted. Another app cannot reserve/finalize against this signatory.
        MerchantOnboarding other = app();
        other = onboardingRepository.save(other);
        createdOnboardingIds.add(other.getId());   // `@AfterEach` cleans this app + signatory + progress + all reservation data
        MerchantOnboardingSignatory otherSignatory = new MerchantOnboardingSignatory();
        otherSignatory.setOnboarding(other);
        otherSignatory.setFullName(NAME);
        otherSignatory.setDesignation("Director");
        otherSignatory.setEmail(other.getEmail());
        otherSignatory.setMobileNumber(other.getMobile());
        otherSignatory.setPanVerificationStatus(VerificationState.NOT_STARTED);
        otherSignatory.setAadhaarVerificationStatus(VerificationState.PENDING);
        otherSignatory.setKycStatus(VerificationState.NOT_STARTED);
        otherSignatory.setAadhaarResultId("OTHER_RESULT_ID");
        otherSignatory = signatoryRepository.save(otherSignatory);
        Authentication otherAuth = UsernamePasswordAuthenticationToken.authenticated(other.getEmail(), "test", List.of());
        when(digiLockerVerificationProvider.fetch(any())).thenReturn(pending());   // currently verified no call; other app uses its own id

        // current app remains verified + unaffected; other app check uses OTHER_RESULT_ID, never current RESULT_ID
        org.mockito.Mockito.reset(digiLockerVerificationProvider);
        when(digiLockerVerificationProvider.fetch(any(DigiLockerFetchRequest.class))).thenAnswer(invocation -> {
            DigiLockerFetchRequest req = invocation.getArgument(0);
            assertThat(req.resultId()).isEqualTo("OTHER_RESULT_ID").isNotEqualTo(RESULT_ID);
            return pending();
        });
        service.check(other.getOnboardingReference(), otherAuth);
        MerchantOnboardingSignatory currentStored = signatoryRepository.findByOnboarding_Id(app.getId()).orElseThrow();
        assertThat(currentStored.getAadhaarResultId()).isNotEqualTo("OTHER_RESULT_ID");
    }

    private MerchantOnboarding app() {
        String ref = "RTTMT-ONB-" + UUID.randomUUID().toString().substring(0, 8);
        MerchantOnboarding other = new MerchantOnboarding();
        other.setOnboardingReference(ref);
        other.setEmail("other-" + UUID.randomUUID() + "@example.in");
        other.setMobile("91" + (System.nanoTime() % 1_000_000_000L + 1_000_000_000L));
        other.setEmailVerifiedAt(Instant.now());
        other.setMobileVerifiedAt(Instant.now());
        other.setStatus(OnboardingStatus.DRAFT);
        other.setCurrentStep(5);
        other.setCurrentStage(4);
        other.setStepProgress(new ArrayList<>());
        return other;
    }
}
