package com.rttmt.modules.onboarding.emailotp;

import com.rttmt.modules.onboarding.emailotp.entity.EmailOtp;
import com.rttmt.modules.onboarding.emailotp.dto.response.EmailOtpVerifiedResponse;
import com.rttmt.modules.onboarding.emailotp.enums.EmailOtpStatus;
import com.rttmt.modules.onboarding.emailotp.repository.EmailOtpRepository;
import com.rttmt.modules.onboarding.emailotp.service.EmailOtpService;

import com.rttmt.integration.providers.email.EmailDeliveryException;
import com.rttmt.integration.providers.email.EmailDeliveryRequest;
import com.rttmt.integration.providers.email.EmailProvider;
import com.rttmt.shared.exception.BusinessException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;

/**
 * Real-database tests against MySQL (test DB). Email provider is mocked;
 * no external provider is called.
 */
@SpringBootTest
class EmailOtpServiceIntegrationTest {

    private static final String EMAIL = "merchant@example.com";
    private static final Pattern OTP_PATTERN = Pattern.compile("\\b(\\d{6})\\b");

    @Autowired private EmailOtpService service;
    @Autowired private EmailOtpRepository repository;

    @MockitoBean private EmailProvider emailProvider;

    @BeforeEach
    void setUp() {
        repository.deleteAll();
        reset(emailProvider);
        org.mockito.Mockito.lenient().when(emailProvider.send(org.mockito.ArgumentMatchers.any())).thenReturn(com.rttmt.integration.providers.email.EmailDeliveryResult.success("test", null, "OK"));
    }

    @AfterEach
    void tearDown() {
        repository.deleteAll();
    }

    // ----------------------------------------------------- persistence

    @Test
    @DisplayName("DB persistence: OTP stored hashed, 5-min expiry, PENDING, attempts=0, audit+version, not plaintext")
    void databasePersistence() {
        String otp = sendAndCaptureOtp(EMAIL);

        EmailOtp stored = repository.findByEmail(EMAIL).orElseThrow();

        assertThat(stored.getId()).isNotNull();
        assertThat(stored.getEmail()).isEqualTo(EMAIL);
        assertThat(stored.getOtpHash()).isNotBlank();
        assertThat(stored.getOtpHash()).isNotEqualTo(otp);       // not plaintext
        assertThat(stored.getOtpHash()).doesNotContain(otp);
        assertThat(stored.getOtpStatus()).isEqualTo(EmailOtpStatus.PENDING);
        assertThat(stored.getAttempts()).isZero();
        assertThat(stored.getExpiresAt()).isAfter(Instant.now().plusSeconds(240));
        assertThat(stored.getExpiresAt()).isBefore(Instant.now().plusSeconds(360));
        assertThat(stored.getLastSentAt()).isNotNull();
        assertThat(stored.getCreatedAt()).isNotNull();
        assertThat(stored.getUpdatedAt()).isNotNull();
        assertThat(stored.getCreatedBy()).isNotBlank();
        assertThat(stored.getUpdatedBy()).isNotBlank();
        assertThat(stored.getVersion()).isGreaterThanOrEqualTo(0L);
        // raw OTP is never persisted anywhere
        assertThat(stored.toString()).doesNotContain(otp);
    }

    @Test
    @DisplayName("Email normalization is consistent across send and verify")
    void emailNormalizationAcrossSendAndVerify() {
        String otp = sendAndCaptureOtp("  Merchant@Example.COM ");
        assertThat(repository.findByEmail(EMAIL)).isPresent();

        EmailOtpVerifiedResponse verified = service.verifyOtp(" merchant@example.com ", otp);
        assertThat(verified.verified()).isTrue();
    }

    @Test
    @DisplayName("Verified status persisted; OTP cannot be reused (repeated verification fails)")
    void repeatedVerificationAfterSuccess() {
        String otp = sendAndCaptureOtp(EMAIL);

        service.verifyOtp(EMAIL, otp); // first succeeds
        EmailOtp after = repository.findByEmail(EMAIL).orElseThrow();
        assertThat(after.getOtpStatus()).isEqualTo(EmailOtpStatus.VERIFIED);
        assertThat(after.getVerifiedAt()).isNotNull();

        assertThatThrownBy(() -> service.verifyOtp(EMAIL, otp))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode()).isEqualTo(EmailOtpErrorCodes.OTP_ALREADY_VERIFIED));
    }

    // ------------------------------------------------------ replacement

    @Test
    @DisplayName("OTP replacement: issuing a new OTP invalidates the previous active OTP")
    void otpReplacementInvalidatesPrevious() {
        String firstOtp = sendAndCaptureOtp(EMAIL);

        // bypass resend cooldown in test
        EmailOtp e = repository.findByEmail(EMAIL).orElseThrow();
        e.setLastSentAt(Instant.now().minusSeconds(120));
        repository.save(e);

        String secondOtp = sendAndCaptureOtp(EMAIL);
        assertThat(secondOtp).isNotEqualTo(firstOtp);

        // old OTP no longer works
        assertThatThrownBy(() -> service.verifyOtp(EMAIL, firstOtp))
                .isInstanceOf(BusinessException.class);

        // new OTP works
        assertThat(service.verifyOtp(EMAIL, secondOtp).verified()).isTrue();
    }

    // ------------------------------------------------------- cooldown

    @Test
    @DisplayName("Resend cooldown enforced against real DB state")
    void resendCooldownAgainstDb() {
        sendAndCaptureOtp(EMAIL);

        assertThatThrownBy(() -> service.sendOtp(EMAIL))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode()).isEqualTo(EmailOtpErrorCodes.OTP_RESEND_COOLDOWN));
    }

    // -------------------------------------------------------- expired

    @Test
    @DisplayName("Expired OTP handled against real DB state")
    void expiredOtpAgainstDb() {
        String otp = sendAndCaptureOtp(EMAIL);
        EmailOtp e = repository.findByEmail(EMAIL).orElseThrow();
        e.setExpiresAt(Instant.now().minusSeconds(5));
        repository.save(e);

        assertThatThrownBy(() -> service.verifyOtp(EMAIL, otp))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode()).isEqualTo(EmailOtpErrorCodes.OTP_EXPIRED));
    }

    // --------------------------------------------------- max attempts

    @Test
    @DisplayName("Maximum attempts (5) enforced against real DB; incorrect OTPs counted; OTP invalidated")
    void maxAttemptsAgainstDb() {
        String otp = sendAndCaptureOtp(EMAIL);
        String wrong = otp.equals("000000") ? "111111" : "000000";

        for (int i = 1; i <= 4; i++) {
            assertThatThrownBy(() -> service.verifyOtp(EMAIL, wrong)).isInstanceOf(BusinessException.class);
            assertThat(repository.findByEmail(EMAIL).orElseThrow().getAttempts()).isEqualTo(i);
        }

        // 5th incorrect attempt -> max exceeded + invalidated
        assertThatThrownBy(() -> service.verifyOtp(EMAIL, wrong))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode()).isEqualTo(EmailOtpErrorCodes.OTP_MAX_ATTEMPTS_EXCEEDED));

        EmailOtp after = repository.findByEmail(EMAIL).orElseThrow();
        assertThat(after.getAttempts()).isEqualTo(5);
        assertThat(after.getOtpStatus()).isEqualTo(EmailOtpStatus.INVALIDATED);

        // even the CORRECT otp can no longer verify after invalidation
        assertThatThrownBy(() -> service.verifyOtp(EMAIL, otp)).isInstanceOf(BusinessException.class);
    }

    // ---------------------------------------------- provider failure

    @Test
    @DisplayName("Provider failure: no success, no OTP persisted (transaction rolled back), generic error")
    void providerFailureRollsBack() {
        doThrow(new EmailDeliveryException()).when(emailProvider).send(any(EmailDeliveryRequest.class));

        assertThatThrownBy(() -> service.sendOtp(EMAIL))
                .isInstanceOf(EmailDeliveryException.class);

        assertThat(repository.findByEmail(EMAIL)).isEmpty(); // rolled back
    }

    // ---------------------------------------------------- concurrency

    @Test
    @DisplayName("Concurrency-safe verification: N concurrent correct verifies -> exactly one success")
    void concurrentVerificationExactlyOneWinner() throws Exception {
        String otp = sendAndCaptureOtp(EMAIL);
        int threads = 8;

        AtomicInteger successes = new AtomicInteger();
        AtomicInteger failures = new AtomicInteger();
        runConcurrently(threads, () -> {
            try {
                service.verifyOtp(EMAIL, otp);
                successes.incrementAndGet();
            } catch (BusinessException ex) {
                failures.incrementAndGet();
            }
        });

        assertThat(successes.get()).isEqualTo(1);
        assertThat(failures.get()).isEqualTo(threads - 1);
        assertThat(repository.findByEmail(EMAIL).orElseThrow().getOtpStatus()).isEqualTo(EmailOtpStatus.VERIFIED);
    }

    @Test
    @DisplayName("Concurrency-safe attempt counting: concurrent incorrect verifies never exceed max attempts")
    void concurrentAttemptsCannotExceedMax() throws Exception {
        String otp = sendAndCaptureOtp(EMAIL);
        String wrong = otp.equals("000000") ? "111111" : "000000";
        int threads = 10;

        runConcurrently(threads, () -> {
            try {
                service.verifyOtp(EMAIL, wrong);
            } catch (BusinessException ignored) {
                // expected
            }
        });

        EmailOtp after = repository.findByEmail(EMAIL).orElseThrow();
        assertThat(after.getAttempts()).isLessThanOrEqualTo(5);
        assertThat(after.getOtpStatus()).isEqualTo(EmailOtpStatus.INVALIDATED);
    }

    @Test
    @DisplayName("Concurrency-safe send: concurrent first-time sends leave exactly one active record")
    void concurrentSendsLeaveOneActiveRecord() throws Exception {
        int threads = 6;
        runConcurrently(threads, () -> {
            try {
                service.sendOtp(EMAIL);
            } catch (BusinessException ignored) {
                // resend-cooldown / rate-limit rejections are acceptable under concurrency
            }
        });

        assertThat(repository.count()).isEqualTo(1);
        EmailOtp stored = repository.findByEmail(EMAIL).orElseThrow();
        assertThat(stored.getOtpStatus()).isEqualTo(EmailOtpStatus.PENDING);
    }

    // ----------------------------------------------------------- utils

    private void runConcurrently(int threads, Runnable task) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    start.await();
                    task.run();
                    return null;
                }));
            }
            ready.await();
            start.countDown();
            for (Future<?> f : futures) {
                f.get(60, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
            pool.awaitTermination(10, TimeUnit.SECONDS);
        }
    }

    private String sendAndCaptureOtp(String email) {
        service.sendOtp(email);
        ArgumentCaptor<EmailDeliveryRequest> captor = ArgumentCaptor.forClass(EmailDeliveryRequest.class);
        verify(emailProvider, atLeastOnce()).send(captor.capture());
        List<EmailDeliveryRequest> messages = captor.getAllValues();
        String body = messages.get(messages.size() - 1).textBody();
        Matcher matcher = OTP_PATTERN.matcher(body);
        assertThat(matcher.find()).as("OTP present in delivered email body").isTrue();
        return matcher.group(1);
    }
}




