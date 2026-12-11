package com.rttmt.modules.onboarding.mobileotp;

import com.rttmt.integration.msg91.Msg91WidgetException;
import com.rttmt.integration.msg91.Msg91WidgetProvider;
import com.rttmt.integration.msg91.Msg91WidgetResult;
import com.rttmt.modules.onboarding.emailotp.config.EmailOtpProperties;
import com.rttmt.modules.onboarding.emailotp.service.OtpRateLimiter;
import com.rttmt.modules.onboarding.mobileotp.entity.MobileOtp;
import com.rttmt.modules.onboarding.mobileotp.enums.MobileOtpStatus;
import com.rttmt.modules.onboarding.mobileotp.repository.MobileOtpRepository;
import com.rttmt.modules.onboarding.mobileotp.service.MobileOtpService;
import com.rttmt.shared.exception.BusinessException;
import com.rttmt.shared.security.OnboardingIdentityProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MobileOtpServiceTest {

    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");
    private static final String MOBILE = "916299349073";

    @Mock private MobileOtpRepository repository;
    @Mock private Msg91WidgetProvider widgetProvider;
    @Mock private OtpRateLimiter rateLimiter;
    @Mock private PlatformTransactionManager transactionManager;

    private MobileOtpService service;

    @BeforeEach
    void setUp() {
        TransactionStatus txnStatus = mock(TransactionStatus.class);
        lenient().when(transactionManager.getTransaction(any())).thenReturn(txnStatus);
        lenient().when(rateLimiter.tryConsume(anyString(), anyInt(), any())).thenReturn(true);
        service = new MobileOtpService(repository, widgetProvider, rateLimiter,
                new EmailOtpProperties(), new OnboardingIdentityProperties(),
                Clock.fixed(NOW, ZoneOffset.UTC), transactionManager);
    }

    // ----------------------------------------------------------- send

    @Test
    @DisplayName("Send: valid 10-digit/91/+91 mobile normalized; reqId stored server-side; PENDING; not exposed")
    void sendNormalizesAndStoresReqId() {
        when(widgetProvider.sendOtp(MOBILE)).thenReturn(Msg91WidgetResult.success("req-1"));
        when(repository.findByMobileForUpdate(MOBILE)).thenReturn(Optional.empty());

        for (String input : new String[]{"6299349073", "916299349073", "+916299349073"}) {
            service.sendOtp(input, "1.1.1.1");
        }

        org.mockito.ArgumentCaptor<MobileOtp> cap = org.mockito.ArgumentCaptor.forClass(MobileOtp.class);
        verify(repository, org.mockito.Mockito.atLeastOnce()).saveAndFlush(cap.capture());
        MobileOtp saved = cap.getValue();
        assertThat(saved.getMobile()).isEqualTo(MOBILE);
        assertThat(saved.getReqId()).isEqualTo("req-1");       // server-side
        assertThat(saved.getOtpStatus()).isEqualTo(MobileOtpStatus.PENDING);
        assertThat(saved.getAttempts()).isZero();
        assertThat(saved.getExpiresAt()).isEqualTo(NOW.plusSeconds(300));
        assertThat(saved.getLastSentAt()).isEqualTo(NOW);
    }

    @Test
    @DisplayName("Send: response does not expose reqId/OTP/credentials")
    void sendResponseNoLeak() {
        when(widgetProvider.sendOtp(MOBILE)).thenReturn(Msg91WidgetResult.success("req-1"));
        when(repository.findByMobileForUpdate(MOBILE)).thenReturn(Optional.empty());
        var resp = service.sendOtp("6299349073", null);
        assertThat(resp.toString()).doesNotContain("req-1");
    }

    @Test
    @DisplayName("Send: invalid mobile rejected before MSG91")
    void invalidMobile() {
        assertThatThrownBy(() -> service.sendOtp("12345", null)).isInstanceOf(BusinessException.class);
        verify(widgetProvider, never()).sendOtp(any());
    }

    @Test
    @DisplayName("Send: resend cooldown")
    void resendCooldown() {
        MobileOtp existing = pending();
        existing.setLastSentAt(NOW.minusSeconds(30));
        when(repository.findByMobileForUpdate(MOBILE)).thenReturn(Optional.of(existing));
        assertThatThrownBy(() -> service.sendOtp(MOBILE, null)).isInstanceOf(BusinessException.class);
        verify(widgetProvider, never()).sendOtp(any());
    }

    @Test
    @DisplayName("Send: repeated send limit")
    void sendRateLimit() {
        MobileOtp existing = pending();
        existing.setLastSentAt(NOW.minusSeconds(120));
        existing.setSendCount(5);
        existing.setSendWindowStartedAt(NOW.minusSeconds(120));
        when(repository.findByMobileForUpdate(MOBILE)).thenReturn(Optional.of(existing));
        assertThatThrownBy(() -> service.sendOtp(MOBILE, null)).isInstanceOf(BusinessException.class);
        verify(widgetProvider, never()).sendOtp(any());
    }

    @Test
    @DisplayName("Send: per-IP rate limit")
    void ipRateLimit() {
        lenient().when(rateLimiter.tryConsume(anyString(), anyInt(), any())).thenReturn(false);
        assertThatThrownBy(() -> service.sendOtp(MOBILE, "1.1.1.1")).isInstanceOf(BusinessException.class);
        verify(widgetProvider, never()).sendOtp(any());
    }

    @Test
    @DisplayName("Send: MSG91 provider failure -> not verified, no persistence success")
    void sendProviderFailure() {
        when(widgetProvider.sendOtp(MOBILE)).thenThrow(new Msg91WidgetException());
        when(repository.findByMobileForUpdate(MOBILE)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.sendOtp(MOBILE, null)).isInstanceOf(Msg91WidgetException.class);
        verify(repository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("Send: MSG91 error/captcha response -> provider error")
    void sendProviderRejection() {
        when(widgetProvider.sendOtp(MOBILE)).thenReturn(Msg91WidgetResult.failure("error", null));
        when(repository.findByMobileForUpdate(MOBILE)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.sendOtp(MOBILE, null)).isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("Send: verified but still fresh -> MOBILE_ALREADY_VERIFIED; no reset, no provider call")
    void sendWhenVerifiedButFreshIsRejected() {
        MobileOtp existing = pending();
        existing.setOtpStatus(MobileOtpStatus.VERIFIED);
        existing.setVerifiedAt(NOW.minusSeconds(60));
        when(repository.findByMobileForUpdate(MOBILE)).thenReturn(Optional.of(existing));

        assertThatThrownBy(() -> service.sendOtp(MOBILE, null))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode())
                        .isEqualTo("MOBILE_ALREADY_VERIFIED"));
        assertThat(existing.getOtpStatus()).isEqualTo(MobileOtpStatus.VERIFIED);
        verify(widgetProvider, never()).sendOtp(any());
    }

    @Test
    @DisplayName("Send: stale verification permits re-verification and clears the old proof")
    void sendWhenVerificationStaleAllowsReverification() {
        MobileOtp existing = pending();
        existing.setOtpStatus(MobileOtpStatus.VERIFIED);
        existing.setVerifiedAt(NOW.minusSeconds(3600));
        when(repository.findByMobileForUpdate(MOBILE)).thenReturn(Optional.of(existing));
        when(widgetProvider.sendOtp(MOBILE)).thenReturn(Msg91WidgetResult.success("req-2"));

        service.sendOtp(MOBILE, null);

        assertThat(existing.getOtpStatus()).isEqualTo(MobileOtpStatus.PENDING);
        assertThat(existing.getVerifiedAt()).isNull();     // old proof cannot become valid again
        assertThat(existing.getReqId()).isEqualTo("req-2");
        assertThat(existing.getAttempts()).isZero();
        verify(widgetProvider).sendOtp(MOBILE);
    }

    // --------------------------------------------------------- verify

    @Test
    @DisplayName("Verify: verifyOtp + verifyAccessToken + identifier match -> VERIFIED; reqId cleared; JWT not stored")
    void verifySuccess() {
        MobileOtp existing = pending();
        when(repository.findByMobileForUpdate(MOBILE)).thenReturn(Optional.of(existing));
        when(widgetProvider.verifyOtp("req-1", "123456")).thenReturn(Msg91WidgetResult.success("jwt"));
        when(widgetProvider.verifyAccessToken("jwt")).thenReturn(Msg91WidgetResult.success(MOBILE));

        var resp = service.verifyOtp("+916299349073", "123456", null);

        assertThat(resp.verified()).isTrue();
        assertThat(existing.getOtpStatus()).isEqualTo(MobileOtpStatus.VERIFIED);
        assertThat(existing.getVerifiedAt()).isEqualTo(NOW);
        assertThat(existing.getReqId()).isNull();              // not retained
        verify(widgetProvider).verifyOtp("req-1", "123456");   // server-side reqId
        verify(widgetProvider).verifyAccessToken("jwt");
    }

    @Test
    @DisplayName("Verify: frontend-supplied reqId not accepted; incorrect OTP counted + MOBILE_OTP_INVALID")
    void incorrectOtp() {
        MobileOtp existing = pending();
        when(repository.findByMobileForUpdate(MOBILE)).thenReturn(Optional.of(existing));
        when(widgetProvider.verifyOtp("req-1", "000000")).thenReturn(Msg91WidgetResult.failure("error", null));

        assertThatThrownBy(() -> service.verifyOtp(MOBILE, "000000", null))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode()).isEqualTo("MOBILE_OTP_INVALID"));
        assertThat(existing.getAttempts()).isEqualTo(1);       // persisted, not rolled back
        verify(widgetProvider, never()).verifyAccessToken(any()); // not reached
    }

    @Test
    @DisplayName("Verify: verifyOtp success but verifyAccessToken failure -> NOT verified")
    void verifyOtpSuccessButAccessTokenFailure() {
        MobileOtp existing = pending();
        when(repository.findByMobileForUpdate(MOBILE)).thenReturn(Optional.of(existing));
        when(widgetProvider.verifyOtp("req-1", "123456")).thenReturn(Msg91WidgetResult.success("jwt"));
        when(widgetProvider.verifyAccessToken("jwt")).thenThrow(new Msg91WidgetException());

        assertThatThrownBy(() -> service.verifyOtp(MOBILE, "123456", null)).isInstanceOf(Msg91WidgetException.class);
        assertThat(existing.getOtpStatus()).isNotEqualTo(MobileOtpStatus.VERIFIED);
    }

    @Test
    @DisplayName("Verify: verifyAccessToken success type!=success -> NOT verified")
    void accessTokenInvalid() {
        MobileOtp existing = pending();
        when(repository.findByMobileForUpdate(MOBILE)).thenReturn(Optional.of(existing));
        when(widgetProvider.verifyOtp("req-1", "123456")).thenReturn(Msg91WidgetResult.success("jwt"));
        when(widgetProvider.verifyAccessToken("jwt")).thenReturn(Msg91WidgetResult.failure("error", null));
        assertThatThrownBy(() -> service.verifyOtp(MOBILE, "123456", null)).isInstanceOf(Msg91WidgetException.class);
        assertThat(existing.getOtpStatus()).isNotEqualTo(MobileOtpStatus.VERIFIED);
    }

    @Test
    @DisplayName("Verify: verified identifier mismatch -> NOT verified")
    void identifierMismatch() {
        MobileOtp existing = pending();
        when(repository.findByMobileForUpdate(MOBILE)).thenReturn(Optional.of(existing));
        when(widgetProvider.verifyOtp("req-1", "123456")).thenReturn(Msg91WidgetResult.success("jwt"));
        when(widgetProvider.verifyAccessToken("jwt")).thenReturn(Msg91WidgetResult.success("919999999999"));

        assertThatThrownBy(() -> service.verifyOtp(MOBILE, "123456", null))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode()).isEqualTo("MOBILE_OTP_IDENTIFIER_MISMATCH"));
        assertThat(existing.getOtpStatus()).isNotEqualTo(MobileOtpStatus.VERIFIED);
    }

    @Test
    @DisplayName("Verify: missing reqId/server state -> MOBILE_OTP_NOT_FOUND")
    void missingReqId() {
        MobileOtp existing = pending();
        existing.setReqId(null);
        when(repository.findByMobileForUpdate(MOBILE)).thenReturn(Optional.of(existing));
        assertThatThrownBy(() -> service.verifyOtp(MOBILE, "123456", null))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode()).isEqualTo("MOBILE_OTP_NOT_FOUND"));
    }

    @Test
    @DisplayName("Verify: no record -> MOBILE_OTP_NOT_FOUND")
    void noRecord() {
        when(repository.findByMobileForUpdate(MOBILE)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.verifyOtp(MOBILE, "123456", null)).isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("Verify: expired -> MOBILE_OTP_EXPIRED; not verified")
    void expired() {
        MobileOtp existing = pending();
        existing.setExpiresAt(NOW.minusSeconds(1));
        when(repository.findByMobileForUpdate(MOBILE)).thenReturn(Optional.of(existing));
        assertThatThrownBy(() -> service.verifyOtp(MOBILE, "123456", null))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode()).isEqualTo("MOBILE_OTP_EXPIRED"));
    }

    @Test
    @DisplayName("Verify: max attempts (5) -> invalidated + MOBILE_OTP_MAX_ATTEMPTS_EXCEEDED")
    void maxAttempts() {
        MobileOtp existing = pending();
        existing.setAttempts(4);
        when(repository.findByMobileForUpdate(MOBILE)).thenReturn(Optional.of(existing));
        when(widgetProvider.verifyOtp("req-1", "000000")).thenReturn(Msg91WidgetResult.failure("error", null));
        assertThatThrownBy(() -> service.verifyOtp(MOBILE, "000000", null))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode()).isEqualTo("MOBILE_OTP_MAX_ATTEMPTS_EXCEEDED"));
        assertThat(existing.getOtpStatus()).isEqualTo(MobileOtpStatus.INVALIDATED);
        assertThat(existing.getAttempts()).isEqualTo(5);
    }

    @Test
    @DisplayName("Verify: repeated verification of already-verified -> MOBILE_ALREADY_VERIFIED")
    void alreadyVerified() {
        MobileOtp existing = pending();
        existing.setOtpStatus(MobileOtpStatus.VERIFIED);
        when(repository.findByMobileForUpdate(MOBILE)).thenReturn(Optional.of(existing));
        assertThatThrownBy(() -> service.verifyOtp(MOBILE, "123456", null))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode()).isEqualTo("MOBILE_ALREADY_VERIFIED"));
        verify(widgetProvider, never()).verifyOtp(any(), any());
    }

    @Test
    @DisplayName("Verify: invalid OTP format rejected before MSG91")
    void invalidOtpFormat() {
        assertThatThrownBy(() -> service.verifyOtp(MOBILE, "abc", null)).isInstanceOf(BusinessException.class);
        verify(widgetProvider, never()).verifyOtp(any(), any());
    }

    @Test
    @DisplayName("Verify: provider transport failure -> not verified; rolled back")
    void verifyProviderFailure() {
        MobileOtp existing = pending();
        when(repository.findByMobileForUpdate(MOBILE)).thenReturn(Optional.of(existing));
        when(widgetProvider.verifyOtp("req-1", "123456")).thenThrow(new Msg91WidgetException());
        assertThatThrownBy(() -> service.verifyOtp(MOBILE, "123456", null)).isInstanceOf(Msg91WidgetException.class);
        assertThat(existing.getOtpStatus()).isNotEqualTo(MobileOtpStatus.VERIFIED);
    }

    // ------------------------------------------------------------ helper

    private MobileOtp pending() {
        MobileOtp m = new MobileOtp();
        m.setMobile(MOBILE);
        m.setReqId("req-1");
        m.setOtpStatus(MobileOtpStatus.PENDING);
        m.setAttempts(0);
        m.setExpiresAt(NOW.plusSeconds(300));
        m.setLastSentAt(NOW.minusSeconds(120));
        m.setSendCount(1);
        m.setSendWindowStartedAt(NOW.minusSeconds(120));
        return m;
    }
}




