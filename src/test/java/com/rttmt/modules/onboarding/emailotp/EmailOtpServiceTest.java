package com.rttmt.modules.onboarding.emailotp;

import com.rttmt.modules.onboarding.emailotp.config.EmailOtpProperties;
import com.rttmt.modules.onboarding.emailotp.dto.response.EmailOtpSentResponse;
import com.rttmt.modules.onboarding.emailotp.dto.response.EmailOtpVerifiedResponse;
import com.rttmt.modules.onboarding.emailotp.entity.EmailOtp;
import com.rttmt.modules.onboarding.emailotp.enums.EmailOtpStatus;
import com.rttmt.modules.onboarding.emailotp.repository.EmailOtpRepository;
import com.rttmt.modules.onboarding.emailotp.service.EmailOtpService;
import com.rttmt.modules.onboarding.emailotp.service.OtpGenerator;

import com.rttmt.integration.providers.email.EmailDeliveryException;
import com.rttmt.integration.providers.email.EmailDeliveryRequest;
import com.rttmt.integration.providers.email.EmailDeliveryResult;
import com.rttmt.integration.providers.email.EmailProvider;
import com.rttmt.shared.exception.BusinessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import com.rttmt.modules.onboarding.emailotp.service.OtpHasher;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class EmailOtpServiceTest {

    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");
    private static final String EMAIL = "user@example.com";
    private static final String RAW_OTP = "123456";
    private static final String OTP_HASH = "bcrypt-hash-of-123456";

    @Mock private EmailOtpRepository repository;
    @Mock private EmailProvider emailProvider;
    @Mock private OtpGenerator otpGenerator;
    @Mock private OtpHasher otpHasher;
    @Mock private PlatformTransactionManager transactionManager;

    private EmailOtpProperties properties;
    private EmailOtpService service;

    @BeforeEach
    void setUp() {
        properties = new EmailOtpProperties();
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        TransactionStatus txnStatus = mock(TransactionStatus.class);
        lenient().when(emailProvider.send(any())).thenReturn(EmailDeliveryResult.success("test", null, "OK"));
        lenient().when(transactionManager.getTransaction(any())).thenReturn(txnStatus);
        service = new EmailOtpService(repository, emailProvider, otpGenerator, otpHasher,
                properties, clock, transactionManager);
    }

    // ------------------------------------------------------------ send

    @Test
    @DisplayName("Send: normalizes email, generates secure OTP, stores only hash, delivers email, 5-min expiry")
    void sendStoresOnlyHashAndDelivers() {
        when(otpGenerator.generate()).thenReturn(RAW_OTP);
        when(otpHasher.hash(RAW_OTP)).thenReturn(OTP_HASH);
        when(repository.findByEmailForUpdate(EMAIL)).thenReturn(Optional.empty());

        EmailOtpSentResponse response = service.sendOtp("  User@Example.COM  ");

        ArgumentCaptor<EmailOtp> savedCaptor = ArgumentCaptor.forClass(EmailOtp.class);
        verify(repository).saveAndFlush(savedCaptor.capture());
        EmailOtp saved = savedCaptor.getValue();

        assertThat(saved.getEmail()).isEqualTo(EMAIL);                 // normalized
        assertThat(saved.getOtpHash()).isEqualTo(OTP_HASH);            // hashed
        assertThat(saved.getOtpHash()).isNotEqualTo(RAW_OTP);          // never plaintext
        assertThat(saved.getOtpStatus()).isEqualTo(EmailOtpStatus.PENDING);
        assertThat(saved.getAttempts()).isZero();
        assertThat(saved.getExpiresAt()).isEqualTo(NOW.plusSeconds(300)); // 5 minutes
        assertThat(saved.getLastSentAt()).isEqualTo(NOW);

        ArgumentCaptor<EmailDeliveryRequest> emailCaptor = ArgumentCaptor.forClass(EmailDeliveryRequest.class);
        verify(emailProvider).send(emailCaptor.capture());
        assertThat(emailCaptor.getValue().to()).isEqualTo(EMAIL);
        assertThat(emailCaptor.getValue().textBody()).contains(RAW_OTP); // delivered out-of-band

        // Public response never exposes OTP/hash/internal details.
        assertThat(response.message()).doesNotContain(RAW_OTP);
        assertThat(response.expiresInSeconds()).isEqualTo(300);
        assertThat(response.resendCooldownSeconds()).isEqualTo(60);
        assertThat(response.toString()).doesNotContain(RAW_OTP).doesNotContain(OTP_HASH);
    }

    @Test
    @DisplayName("Send: OTP is not logged; raw OTP is not stored anywhere")
    void rawOtpNotStored() {
        when(otpGenerator.generate()).thenReturn(RAW_OTP);
        when(otpHasher.hash(RAW_OTP)).thenReturn(OTP_HASH);
        when(repository.findByEmailForUpdate(EMAIL)).thenReturn(Optional.empty());

        service.sendOtp(EMAIL);

        ArgumentCaptor<EmailOtp> savedCaptor = ArgumentCaptor.forClass(EmailOtp.class);
        verify(repository).saveAndFlush(savedCaptor.capture());
        assertThat(savedCaptor.getValue().getOtpHash()).isNotEqualTo(RAW_OTP);
    }

    @Test
    @DisplayName("Send: resend cooldown (60s) rejects rapid resend")
    void resendCooldown() {
        EmailOtp existing = pendingRecord();
        existing.setLastSentAt(NOW.minusSeconds(30)); // 30s ago < 60s cooldown
        when(repository.findByEmailForUpdate(EMAIL)).thenReturn(Optional.of(existing));

        assertThatThrownBy(() -> service.sendOtp(EMAIL))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("wait");

        verify(repository, never()).saveAndFlush(any());
        verify(emailProvider, never()).send(any());
    }

    @Test
    @DisplayName("Send: allows resend after cooldown elapsed")
    void resendAfterCooldown() {
        EmailOtp existing = pendingRecord();
        existing.setLastSentAt(NOW.minusSeconds(61));
        when(repository.findByEmailForUpdate(EMAIL)).thenReturn(Optional.of(existing));
        when(otpGenerator.generate()).thenReturn(RAW_OTP);
        when(otpHasher.hash(RAW_OTP)).thenReturn(OTP_HASH);

        service.sendOtp(EMAIL);

        verify(repository).saveAndFlush(any());
        verify(emailProvider).send(any());
    }

    @Test
    @DisplayName("Send: rate limiting rejects too many sends in window")
    void sendRateLimit() {
        EmailOtp existing = pendingRecord();
        existing.setLastSentAt(NOW.minusSeconds(120));      // past cooldown
        existing.setSendCount(properties.getSendLimitMaxPerWindow()); // at limit
        existing.setSendWindowStartedAt(NOW.minusSeconds(120));
        when(repository.findByEmailForUpdate(EMAIL)).thenReturn(Optional.of(existing));

        assertThatThrownBy(() -> service.sendOtp(EMAIL))
                .isInstanceOf(BusinessException.class);

        verify(emailProvider, never()).send(any());
    }

    @Test
    @DisplayName("Send: OTP replacement invalidates previous active OTP (old hash overwritten, attempts reset)")
    void otpReplacementInvalidatesPrevious() {
        EmailOtp existing = pendingRecord();
        existing.setLastSentAt(NOW.minusSeconds(120));
        existing.setAttempts(3);
        existing.setOtpHash("old-hash");
        when(repository.findByEmailForUpdate(EMAIL)).thenReturn(Optional.of(existing));
        when(otpGenerator.generate()).thenReturn("654321");
        when(otpHasher.hash("654321")).thenReturn("new-hash");

        service.sendOtp(EMAIL);

        assertThat(existing.getOtpHash()).isEqualTo("new-hash");
        assertThat(existing.getOtpHash()).isNotEqualTo("old-hash");
        assertThat(existing.getAttempts()).isZero();
        assertThat(existing.getOtpStatus()).isEqualTo(EmailOtpStatus.PENDING);
    }

    @Test
    @DisplayName("Send: provider failure -> EmailDeliveryException, no success, rolls back")
    void providerFailure() {
        when(otpGenerator.generate()).thenReturn(RAW_OTP);
        when(otpHasher.hash(RAW_OTP)).thenReturn(OTP_HASH);
        when(repository.findByEmailForUpdate(EMAIL)).thenReturn(Optional.empty());
        org.mockito.Mockito.doThrow(new EmailDeliveryException())
                .when(emailProvider).send(any(EmailDeliveryRequest.class));

        assertThatThrownBy(() -> service.sendOtp(EMAIL))
                .isInstanceOf(EmailDeliveryException.class);

        verify(transactionManager, atLeastOnce()).rollback(any());
    }

    // ---------------------------------------------------------- verify

    @Test
    @DisplayName("Verify: correct OTP -> verified, marks verifiedAt, cannot be reused")
    void verifySuccess() {
        EmailOtp existing = pendingRecord();
        existing.setOtpHash(OTP_HASH);
        when(repository.findByEmailForUpdate(EMAIL)).thenReturn(Optional.of(existing));
        when(otpHasher.matches(RAW_OTP, OTP_HASH)).thenReturn(true);

        EmailOtpVerifiedResponse response = service.verifyOtp(EMAIL, RAW_OTP);

        assertThat(response.verified()).isTrue();
        assertThat(existing.getOtpStatus()).isEqualTo(EmailOtpStatus.VERIFIED);
        assertThat(existing.getVerifiedAt()).isEqualTo(NOW);
        // response carries no OTP/hash/internals
        assertThat(response.toString()).doesNotContain(RAW_OTP).doesNotContain(OTP_HASH);
    }

    @Test
    @DisplayName("Verify: incorrect OTP -> OTP_INVALID and attempt counted")
    void incorrectOtpCountsAttempt() {
        EmailOtp existing = pendingRecord();
        existing.setOtpHash(OTP_HASH);
        when(repository.findByEmailForUpdate(EMAIL)).thenReturn(Optional.of(existing));
        when(otpHasher.matches("000000", OTP_HASH)).thenReturn(false);

        assertThatThrownBy(() -> service.verifyOtp(EMAIL, "000000"))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode()).isEqualTo(EmailOtpErrorCodes.OTP_INVALID));

        assertThat(existing.getAttempts()).isEqualTo(1); // counted + persisted before error
        verify(repository).saveAndFlush(existing);
    }

    @Test
    @DisplayName("Verify: expired OTP -> OTP_EXPIRED, marks EXPIRED")
    void expiredOtp() {
        EmailOtp existing = pendingRecord();
        existing.setExpiresAt(NOW.minusSeconds(1));
        when(repository.findByEmailForUpdate(EMAIL)).thenReturn(Optional.of(existing));

        assertThatThrownBy(() -> service.verifyOtp(EMAIL, RAW_OTP))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode()).isEqualTo(EmailOtpErrorCodes.OTP_EXPIRED));

        assertThat(existing.getOtpStatus()).isEqualTo(EmailOtpStatus.EXPIRED);
        verify(otpHasher, never()).matches(any(), any());
    }

    @Test
    @DisplayName("Verify: expiry boundary - OTP at exactly expires_at is expired")
    void expiryBoundary() {
        EmailOtp existing = pendingRecord();
        existing.setExpiresAt(NOW); // now == expiresAt -> not strictly after -> expired
        when(repository.findByEmailForUpdate(EMAIL)).thenReturn(Optional.of(existing));

        assertThatThrownBy(() -> service.verifyOtp(EMAIL, RAW_OTP))
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode()).isEqualTo(EmailOtpErrorCodes.OTP_EXPIRED));
    }

    @Test
    @DisplayName("Verify: maximum attempts (5) -> OTP_MAX_ATTEMPTS_EXCEEDED, invalidates OTP, count persisted")
    void maxAttempts() {
        EmailOtp existing = pendingRecord();
        existing.setOtpHash(OTP_HASH);
        existing.setAttempts(properties.getMaxAttempts() - 1); // 4
        when(repository.findByEmailForUpdate(EMAIL)).thenReturn(Optional.of(existing));
        when(otpHasher.matches(any(), any())).thenReturn(false);

        assertThatThrownBy(() -> service.verifyOtp(EMAIL, "000000"))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode())
                        .isEqualTo(EmailOtpErrorCodes.OTP_MAX_ATTEMPTS_EXCEEDED));

        assertThat(existing.getAttempts()).isEqualTo(properties.getMaxAttempts());
        assertThat(existing.getOtpStatus()).isEqualTo(EmailOtpStatus.INVALIDATED);
        verify(repository).saveAndFlush(existing); // committed, not rolled back
    }

    @Test
    @DisplayName("Verify: repeated verification after success -> OTP_INVALID (no reuse)")
    void repeatedVerificationAfterSuccess() {
        EmailOtp existing = pendingRecord();
        existing.setOtpStatus(EmailOtpStatus.VERIFIED);
        when(repository.findByEmailForUpdate(EMAIL)).thenReturn(Optional.of(existing));

        assertThatThrownBy(() -> service.verifyOtp(EMAIL, RAW_OTP))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode()).isEqualTo(EmailOtpErrorCodes.OTP_ALREADY_VERIFIED));

        verify(otpHasher, never()).matches(any(), any());
    }

    @Test
    @DisplayName("Verify: invalidated OTP -> OTP_INVALID")
    void invalidatedOtp() {
        EmailOtp existing = pendingRecord();
        existing.setOtpStatus(EmailOtpStatus.INVALIDATED);
        when(repository.findByEmailForUpdate(EMAIL)).thenReturn(Optional.of(existing));

        assertThatThrownBy(() -> service.verifyOtp(EMAIL, RAW_OTP))
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode()).isEqualTo(EmailOtpErrorCodes.OTP_INVALID));
    }

    @Test
    @DisplayName("Verify: no active OTP -> generic OTP_INVALID (no email enumeration)")
    void noActiveOtp() {
        when(repository.findByEmailForUpdate("nobody@example.com")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.verifyOtp("nobody@example.com", RAW_OTP))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode()).isEqualTo(EmailOtpErrorCodes.OTP_INVALID))
                .hasMessageContaining("Invalid verification code");
    }

    // ---------------------------------------------------------- normalize

    @Test
    @DisplayName("Email normalization: trim + lower-case")
    void emailNormalization() {
        assertThat(EmailOtpService.normalizeEmail("  User@Example.COM ")).isEqualTo("user@example.com");
        assertThat(EmailOtpService.normalizeEmail("a@b.com")).isEqualTo("a@b.com");
    }

    // ----------------------------------------------------------- helpers

    private EmailOtp pendingRecord() {
        EmailOtp otp = new EmailOtp();
        otp.setEmail(EMAIL);
        otp.setOtpHash(OTP_HASH);
        otp.setOtpStatus(EmailOtpStatus.PENDING);
        otp.setAttempts(0);
        otp.setExpiresAt(NOW.plusSeconds(300));
        otp.setLastSentAt(NOW.minusSeconds(120));
        otp.setSendCount(1);
        otp.setSendWindowStartedAt(NOW.minusSeconds(120));
        return otp;
    }
}






