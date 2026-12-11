package com.rttmt.modules.onboarding.auth.verification;

import com.rttmt.modules.onboarding.auth.verification.entity.VerificationGrant;
import com.rttmt.modules.onboarding.auth.verification.entity.VerificationSession;
import com.rttmt.modules.onboarding.auth.verification.repository.VerificationGrantRepository;
import com.rttmt.modules.onboarding.auth.verification.repository.VerificationSessionRepository;
import com.rttmt.shared.exception.BusinessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Real MySQL persistence for the single-use verification grant lifecycle,
 * including binding to a server-issued verification session.
 */
@SpringBootTest
class VerificationGrantServiceTest {

    private static final String EMAIL = "grant@example.com";
    private static final String MOBILE = "916299349073";

    @Autowired private VerificationGrantService service;
    @Autowired private VerificationGrantRepository repository;
    @Autowired private VerificationSessionService sessionService;
    @Autowired private VerificationSessionRepository sessionRepository;

    @BeforeEach
    void setUp() {
        repository.deleteAll();
        sessionRepository.deleteAll();
    }

    private String newSession() {
        return sessionService.create().token();
    }

    @Test
    @DisplayName("Issue -> validate -> consume -> replay is rejected")
    void issueValidateConsumeReplay() {
        String session = newSession();
        String emailGrant = service.issue(VerificationChannel.EMAIL, EMAIL, Instant.now(), session);
        String mobileGrant = service.issue(VerificationChannel.MOBILE, MOBILE, Instant.now(), session);

        var emailProof = service.validate(emailGrant, VerificationChannel.EMAIL, EMAIL);
        var mobileProof = service.validate(mobileGrant, VerificationChannel.MOBILE, MOBILE);
        service.consume(emailProof, mobileProof, emailProof.verificationSessionId());

        assertThatThrownBy(() -> service.validate(emailGrant, VerificationChannel.EMAIL, EMAIL))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode())
                        .isEqualTo(VerificationGrantService.VERIFICATION_GRANT_ALREADY_USED));
        assertThatThrownBy(() -> service.validate(mobileGrant, VerificationChannel.MOBILE, MOBILE))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode())
                        .isEqualTo(VerificationGrantService.VERIFICATION_GRANT_ALREADY_USED));
    }

    @Test
    @DisplayName("Grant records the server-side verification session it was issued in")
    void grantRecordsSession() {
        String sessionToken = newSession();
        VerificationSession session = sessionService.requireActive(sessionToken);
        String grant = service.issue(VerificationChannel.EMAIL, EMAIL, Instant.now(), sessionToken);

        var proof = service.validate(grant, VerificationChannel.EMAIL, EMAIL);
        assertThat(proof.verificationSessionId()).isEqualTo(session.getId());
        assertThat(proof.belongsTo(session.getId())).isTrue();
    }

    @Test
    @DisplayName("Expired grant is rejected")
    void expiredGrantIsRejected() {
        String token = service.issue(VerificationChannel.EMAIL, EMAIL, Instant.now(), newSession());
        VerificationGrant grant = repository
                .findByGrantHash(VerificationGrantService.hash(token)).orElseThrow();
        grant.setExpiresAt(Instant.now().minusSeconds(1));
        repository.saveAndFlush(grant);

        assertThatThrownBy(() -> service.validate(token, VerificationChannel.EMAIL, EMAIL))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode())
                        .isEqualTo(VerificationGrantService.VERIFICATION_GRANT_EXPIRED));
    }

    @Test
    @DisplayName("Issue rejects an already-stale verification")
    void issueRejectsStaleVerification() {
        assertThatThrownBy(() -> service.issue(
                VerificationChannel.EMAIL, EMAIL, Instant.now().minus(Duration.ofHours(1)), newSession()))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode())
                        .isEqualTo(VerificationGrantService.VERIFICATION_GRANT_EXPIRED));
    }

    @Test
    @DisplayName("A grant cannot be issued for an unknown or expired verification session")
    void issueRequiresActiveSession() {
        assertThatThrownBy(() -> service.issue(
                VerificationChannel.EMAIL, EMAIL, Instant.now(), "not-a-session"))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode())
                        .isEqualTo(VerificationSessionService.VERIFICATION_SESSION_INVALID));

        String expiredToken = newSession();
        VerificationSession expired = sessionRepository.findAll().get(0);
        expired.setExpiresAt(Instant.now().minusSeconds(1));
        sessionRepository.saveAndFlush(expired);

        assertThatThrownBy(() -> service.issue(
                VerificationChannel.EMAIL, EMAIL, Instant.now(), expiredToken))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode())
                        .isEqualTo(VerificationSessionService.VERIFICATION_SESSION_EXPIRED));
    }

    @Test
    @DisplayName("A grant cannot be used for a different contact")
    void contactMismatchIsRejected() {
        String token = service.issue(VerificationChannel.EMAIL, EMAIL, Instant.now(), newSession());

        assertThatThrownBy(() -> service.validate(token, VerificationChannel.EMAIL, "other@example.com"))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode())
                        .isEqualTo(VerificationGrantService.VERIFICATION_GRANT_CONTACT_MISMATCH));
    }

    @Test
    @DisplayName("A grant cannot be used for a different channel")
    void channelMismatchIsRejected() {
        String token = service.issue(VerificationChannel.EMAIL, EMAIL, Instant.now(), newSession());

        assertThatThrownBy(() -> service.validate(token, VerificationChannel.MOBILE, EMAIL))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode())
                        .isEqualTo(VerificationGrantService.VERIFICATION_GRANT_CONTACT_MISMATCH));
    }

    @Test
    @DisplayName("Invalidating a contact removes its unused grant")
    void invalidateRemovesUnusedGrant() {
        String token = service.issue(VerificationChannel.MOBILE, MOBILE, Instant.now(), newSession());
        service.invalidate(VerificationChannel.MOBILE, MOBILE);

        assertThatThrownBy(() -> service.validate(token, VerificationChannel.MOBILE, MOBILE))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode())
                        .isEqualTo(VerificationGrantService.VERIFICATION_GRANT_INVALID));
    }

    @Test
    @DisplayName("Grants from different sessions cannot be consumed together")
    void consumeRejectsDifferentSessions() {
        String sessionA = newSession();
        String sessionB = newSession();
        String emailGrant = service.issue(VerificationChannel.EMAIL, EMAIL, Instant.now(), sessionA);
        String mobileGrant = service.issue(VerificationChannel.MOBILE, MOBILE, Instant.now(), sessionB);

        var emailProof = service.validate(emailGrant, VerificationChannel.EMAIL, EMAIL);
        var mobileProof = service.validate(mobileGrant, VerificationChannel.MOBILE, MOBILE);

        assertThatThrownBy(() -> service.consume(emailProof, mobileProof,
                emailProof.verificationSessionId()))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode())
                        .isEqualTo(VerificationSessionService.VERIFICATION_SESSION_MISMATCH));

        assertThat(repository.findAll())
                .allSatisfy(g -> assertThat(g.getConsumedAt()).isNull());
    }

    @Test
    @DisplayName("Missing grant is rejected")
    void missingGrantIsRejected() {
        assertThatThrownBy(() -> service.validate(" ", VerificationChannel.EMAIL, EMAIL))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode())
                        .isEqualTo(VerificationGrantService.VERIFICATION_GRANT_REQUIRED));
    }

    @Test
    @DisplayName("A new verification for the same contact replaces an older grant, even from another session")
    void reverificationReplacesOlderGrant() {
        String firstSession = newSession();
        String first = service.issue(VerificationChannel.EMAIL, EMAIL, Instant.now(), firstSession);
        String secondSession = newSession();
        service.issue(VerificationChannel.EMAIL, EMAIL, Instant.now(), secondSession);

        assertThatThrownBy(() -> service.validate(first, VerificationChannel.EMAIL, EMAIL))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode())
                        .isEqualTo(VerificationGrantService.VERIFICATION_GRANT_INVALID));
    }

    @Test
    @DisplayName("Concurrent consumption of the same grant pair succeeds exactly once")
    void concurrentConsumeExactlyOneWinner() throws Exception {
        String session = newSession();
        String emailGrant = service.issue(VerificationChannel.EMAIL, EMAIL, Instant.now(), session);
        String mobileGrant = service.issue(VerificationChannel.MOBILE, MOBILE, Instant.now(), session);

        var emailProof = service.validate(emailGrant, VerificationChannel.EMAIL, EMAIL);
        var mobileProof = service.validate(mobileGrant, VerificationChannel.MOBILE, MOBILE);
        Long sessionId = emailProof.verificationSessionId();

        int threads = 6;
        AtomicInteger successes = new AtomicInteger();
        AtomicInteger failures = new AtomicInteger();
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    try {
                        service.consume(emailProof, mobileProof, sessionId);
                        successes.incrementAndGet();
                    } catch (BusinessException ex) {
                        assertThat(ex.getErrorCode())
                                .isEqualTo(VerificationGrantService.VERIFICATION_GRANT_ALREADY_USED);
                        failures.incrementAndGet();
                    }
                    return null;
                }));
            }
            start.countDown();
            for (Future<?> future : futures) {
                future.get(30, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
            pool.awaitTermination(10, TimeUnit.SECONDS);
        }

        assertThat(successes.get()).isEqualTo(1);
        assertThat(failures.get()).isEqualTo(threads - 1);
        assertThat(repository.findAll())
                .allSatisfy(grant -> assertThat(grant.getConsumedAt()).isNotNull());
    }
}
