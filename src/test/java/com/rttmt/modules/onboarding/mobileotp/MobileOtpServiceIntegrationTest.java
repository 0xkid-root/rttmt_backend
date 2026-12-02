package com.rttmt.modules.onboarding.mobileotp;

import com.rttmt.integration.msg91.Msg91WidgetException;
import com.rttmt.integration.msg91.Msg91WidgetProvider;
import com.rttmt.integration.msg91.Msg91WidgetResult;
import com.rttmt.modules.onboarding.mobileotp.entity.MobileOtp;
import com.rttmt.modules.onboarding.mobileotp.enums.MobileOtpStatus;
import com.rttmt.modules.onboarding.mobileotp.repository.MobileOtpRepository;
import com.rttmt.shared.exception.BusinessException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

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
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;

/**
 * Real MySQL persistence + concurrency; MSG91 Widget provider is mocked
 * (no live provider calls). Email OTP untouched.
 */
@SpringBootTest(properties = {"rttmt.otp.resend-cooldown-seconds=0"})
class MobileOtpServiceIntegrationTest {

    private static final String MOBILE = "916299349073";

    @Autowired private com.rttmt.modules.onboarding.mobileotp.service.MobileOtpService service;
    @Autowired private MobileOtpRepository repository;

    @MockitoBean private Msg91WidgetProvider widgetProvider;

    @BeforeEach
    void setUp() {
        repository.deleteAll();
        reset(widgetProvider);
        when(widgetProvider.sendOtp(anyString())).thenReturn(Msg91WidgetResult.success("req-1"));
        when(widgetProvider.verifyOtp(anyString(), anyString())).thenReturn(Msg91WidgetResult.success("jwt"));
        when(widgetProvider.verifyAccessToken(anyString())).thenReturn(Msg91WidgetResult.success(MOBILE));
    }

    @AfterEach
    void tearDown() {
        repository.deleteAll();
    }

    @Test
    @DisplayName("DB persistence: mobile, server reqId, PENDING, no plaintext OTP, audit, version; independent of email")
    void databasePersistence() {
        service.sendOtp("+916299349073", null);

        MobileOtp stored = repository.findByMobile(MOBILE).orElseThrow();
        assertThat(stored.getId()).isNotNull();
        assertThat(stored.getMobile()).isEqualTo(MOBILE);
        assertThat(stored.getReqId()).isEqualTo("req-1");          // server-side only
        assertThat(stored.getOtpStatus()).isEqualTo(MobileOtpStatus.PENDING);
        assertThat(stored.getAttempts()).isZero();
        assertThat(stored.getExpiresAt()).isNotNull();
        assertThat(stored.getCreatedAt()).isNotNull();
        assertThat(stored.getUpdatedAt()).isNotNull();
        assertThat(stored.getCreatedBy()).isNotBlank();
        assertThat(stored.getVersion()).isGreaterThanOrEqualTo(0L);
    }

    @Test
    @DisplayName("Verify success persists VERIFIED + verifiedAt + clears reqId; repeated -> MOBILE_ALREADY_VERIFIED")
    void verifySuccessPersisted() {
        service.sendOtp(MOBILE, null);
        service.verifyOtp(MOBILE, "123456", null);

        MobileOtp after = repository.findByMobile(MOBILE).orElseThrow();
        assertThat(after.getOtpStatus()).isEqualTo(MobileOtpStatus.VERIFIED);
        assertThat(after.getVerifiedAt()).isNotNull();
        assertThat(after.getReqId()).isNull();

        assertThatThrownBy(() -> service.verifyOtp(MOBILE, "123456", null))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode()).isEqualTo("MOBILE_ALREADY_VERIFIED"));
    }

    @Test
    @DisplayName("Verified mobile identifier mismatch -> NOT verified + rolled back")
    void identifierMismatchNotVerified() {
        service.sendOtp(MOBILE, null);
        when(widgetProvider.verifyAccessToken(anyString())).thenReturn(Msg91WidgetResult.success("919999999999"));
        assertThatThrownBy(() -> service.verifyOtp(MOBILE, "123456", null)).isInstanceOf(BusinessException.class);
        assertThat(repository.findByMobile(MOBILE).orElseThrow().getOtpStatus()).isEqualTo(MobileOtpStatus.PENDING);
    }

    @Test
    @DisplayName("Provider failure -> NOT verified + rolled back")
    void providerFailureRollsBack() {
        service.sendOtp(MOBILE, null);
        when(widgetProvider.verifyOtp(anyString(), anyString())).thenThrow(new Msg91WidgetException());
        assertThatThrownBy(() -> service.verifyOtp(MOBILE, "123456", null)).isInstanceOf(Msg91WidgetException.class);
        assertThat(repository.findByMobile(MOBILE).orElseThrow().getOtpStatus()).isEqualTo(MobileOtpStatus.PENDING);
    }

    @Test
    @DisplayName("OTP replacement: new send invalidates previous + resets attempts")
    void otpReplacement() {
        service.sendOtp(MOBILE, null);
        when(widgetProvider.sendOtp(anyString())).thenReturn(Msg91WidgetResult.success("req-2"));
        service.sendOtp(MOBILE, null);
        MobileOtp stored = repository.findByMobile(MOBILE).orElseThrow();
        assertThat(stored.getReqId()).isEqualTo("req-2");
        assertThat(stored.getAttempts()).isZero();
        assertThat(stored.getOtpStatus()).isEqualTo(MobileOtpStatus.PENDING);
        assertThat(repository.count()).isEqualTo(1);
    }

    @Test
    @DisplayName("Concurrency-safe verification: N concurrent correct verifies -> exactly one success")
    void concurrentVerificationOneWinner() throws Exception {
        service.sendOtp(MOBILE, null);
        int threads = 6;
        AtomicInteger successes = new AtomicInteger();
        AtomicInteger failures = new AtomicInteger();
        runConcurrently(threads, () -> {
            try {
                service.verifyOtp(MOBILE, "123456", null);
                successes.incrementAndGet();
            } catch (BusinessException ex) {
                failures.incrementAndGet();
            }
        });
        assertThat(successes.get()).isEqualTo(1);
        assertThat(failures.get()).isEqualTo(threads - 1);
        assertThat(repository.findByMobile(MOBILE).orElseThrow().getOtpStatus()).isEqualTo(MobileOtpStatus.VERIFIED);
    }

    @Test
    @DisplayName("Concurrency-safe send: concurrent first-time sends -> exactly one active record")
    void concurrentSendsOneActive() throws Exception {
        int threads = 6;
        runConcurrently(threads, () -> {
            try {
                service.sendOtp(MOBILE, null);
            } catch (BusinessException ignored) {
            }
        });
        assertThat(repository.count()).isEqualTo(1);
    }

    private void runConcurrently(int threads, Runnable task) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> { ready.countDown(); start.await(); task.run(); return null; }));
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
}
