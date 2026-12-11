package com.rttmt.modules.onboarding;

import com.rttmt.modules.onboarding.dto.request.CreateOnboardingRequest;
import com.rttmt.modules.onboarding.dto.response.OnboardingApplicationResponse;
import com.rttmt.modules.onboarding.emailotp.service.EmailOtpService;
import com.rttmt.modules.onboarding.entity.MerchantOnboarding;
import com.rttmt.modules.onboarding.enums.OnboardingStatus;
import com.rttmt.modules.onboarding.identity.entity.MerchantAccount;
import com.rttmt.modules.onboarding.identity.enums.MerchantAccountStatus;
import com.rttmt.modules.onboarding.identity.service.MerchantIdentityService;
import com.rttmt.modules.onboarding.mobileotp.service.MobileOtpService;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingRepository;
import com.rttmt.modules.onboarding.service.application.OnboardingApplicationService;
import com.rttmt.shared.exception.BusinessException;
import com.rttmt.shared.security.OnboardingIdentityProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.time.Clock;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OnboardingApplicationServiceTest {

    private static final String EMAIL = "merchant@example.com";
    private static final String MOBILE = "916299349073";
    private static final String MERCHANT_ID = "1";

    @Mock private MerchantOnboardingRepository repository;
    @Mock private EmailOtpService emailOtpService;
    @Mock private MobileOtpService mobileOtpService;
    @Mock private MerchantIdentityService merchantIdentityService;

    private OnboardingApplicationService service;
    private MerchantAccount account;
    private OnboardingIdentityProperties identityProperties;
    private Clock clock;

    @BeforeEach
    void setUp() {
        clock = Clock.fixed(Instant.parse("2026-01-01T00:20:00Z"), ZoneOffset.UTC);
        identityProperties = new OnboardingIdentityProperties();
        identityProperties.setVerificationTtl(java.time.Duration.ofMinutes(15));
        service = new OnboardingApplicationService(
                repository, emailOtpService, mobileOtpService, merchantIdentityService,
                identityProperties, clock);
        account = new MerchantAccount();
        account.setId(1L);
        account.setEmail(EMAIL);
        account.setMobile(MOBILE);
        account.setStatus(MerchantAccountStatus.ACTIVE);
        account.setTokenVersion(0L);
    }

    private void authenticatedMerchant() {
        when(merchantIdentityService.findById(1L)).thenReturn(Optional.of(account));
    }

    @Test
    @DisplayName("Create app after BOTH OTP verified; normalized contacts; verified timestamps; DRAFT; ref; step1 completed; step2 ready")
    void createAfterBothVerified() {
        authenticatedMerchant();
        when(emailOtpService.isEmailVerified(EMAIL)).thenReturn(true);
        when(mobileOtpService.isMobileVerified(MOBILE)).thenReturn(true);
        when(emailOtpService.emailVerifiedAt(EMAIL)).thenReturn(Instant.parse("2026-01-01T00:10:00Z"));
        when(mobileOtpService.mobileVerifiedAt(MOBILE)).thenReturn(Instant.parse("2026-01-01T00:11:00Z"));
        when(repository.findByOnboardingReference(anyString())).thenReturn(Optional.empty());
        when(repository.save(any(MerchantOnboarding.class))).thenAnswer(inv -> inv.getArgument(0));

        OnboardingApplicationResponse resp = service.createApplication(
                new CreateOnboardingRequest("  Merchant@Example.COM ", "+916299349073"), null, MERCHANT_ID);

        ArgumentCaptor<MerchantOnboarding> saved = ArgumentCaptor.forClass(MerchantOnboarding.class);
        org.mockito.Mockito.verify(repository).save(saved.capture());
        assertThat(saved.getValue().getMerchantId()).isEqualTo(1L);   // owner from validated principal
        assertThat(resp.status()).isEqualTo(OnboardingStatus.DRAFT);
        assertThat(resp.onboardingReference()).startsWith("RTTMT-ONB-");
        assertThat(resp.email()).isEqualTo(EMAIL);
        assertThat(resp.mobile()).isEqualTo(MOBILE);
        assertThat(resp.currentStage()).isEqualTo(2);
        assertThat(resp.currentStep()).isEqualTo(2);
        assertThat(resp.emailVerifiedAt()).isNotNull();
        assertThat(resp.mobileVerifiedAt()).isNotNull();
    }

    @Test
    @DisplayName("Reject if email not verified")
    void rejectEmailNotVerified() {
        authenticatedMerchant();
        when(emailOtpService.isEmailVerified(EMAIL)).thenReturn(false);
        assertThatThrownBy(() -> service.createApplication(
                new CreateOnboardingRequest(EMAIL, MOBILE), null, MERCHANT_ID))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode()).isEqualTo("EMAIL_NOT_VERIFIED"));
    }

    @Test
    @DisplayName("Reject if mobile not verified")
    void rejectMobileNotVerified() {
        authenticatedMerchant();
        when(emailOtpService.isEmailVerified(EMAIL)).thenReturn(true);
        when(mobileOtpService.isMobileVerified(MOBILE)).thenReturn(false);
        assertThatThrownBy(() -> service.createApplication(
                new CreateOnboardingRequest(EMAIL, MOBILE), null, MERCHANT_ID))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode()).isEqualTo("MOBILE_NOT_VERIFIED"));
        verify(repository, never()).save(any(MerchantOnboarding.class));
    }

    @Test
    @DisplayName("Reject expired email verification")
    void rejectExpiredEmailVerification() {
        authenticatedMerchant();
        when(emailOtpService.isEmailVerified(EMAIL)).thenReturn(true);
        when(mobileOtpService.isMobileVerified(MOBILE)).thenReturn(true);
        when(emailOtpService.emailVerifiedAt(EMAIL)).thenReturn(Instant.parse("2026-01-01T00:00:00Z"));
        when(mobileOtpService.mobileVerifiedAt(MOBILE)).thenReturn(Instant.parse("2026-01-01T00:09:00Z"));

        assertThatThrownBy(() -> service.createApplication(
                new CreateOnboardingRequest(EMAIL, MOBILE), null, MERCHANT_ID))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode())
                        .isEqualTo("EMAIL_VERIFICATION_EXPIRED"));
        verify(repository, never()).save(any(MerchantOnboarding.class));
    }

    @Test
    @DisplayName("Reject expired mobile verification")
    void rejectExpiredMobileVerification() {
        authenticatedMerchant();
        when(emailOtpService.isEmailVerified(EMAIL)).thenReturn(true);
        when(mobileOtpService.isMobileVerified(MOBILE)).thenReturn(true);
        when(emailOtpService.emailVerifiedAt(EMAIL)).thenReturn(Instant.parse("2026-01-01T00:09:00Z"));
        when(mobileOtpService.mobileVerifiedAt(MOBILE)).thenReturn(Instant.parse("2026-01-01T00:00:00Z"));

        assertThatThrownBy(() -> service.createApplication(
                new CreateOnboardingRequest(EMAIL, MOBILE), null, MERCHANT_ID))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode())
                        .isEqualTo("MOBILE_VERIFICATION_EXPIRED"));
        verify(repository, never()).save(any(MerchantOnboarding.class));
    }

    @Test
    @DisplayName("Reject missing email verification timestamp")
    void rejectMissingEmailTimestamp() {
        authenticatedMerchant();
        when(emailOtpService.isEmailVerified(EMAIL)).thenReturn(true);
        when(mobileOtpService.isMobileVerified(MOBILE)).thenReturn(true);
        when(emailOtpService.emailVerifiedAt(EMAIL)).thenReturn(null);

        assertThatThrownBy(() -> service.createApplication(
                new CreateOnboardingRequest(EMAIL, MOBILE), null, MERCHANT_ID))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode())
                        .isEqualTo("EMAIL_NOT_VERIFIED"));
        verify(repository, never()).save(any(MerchantOnboarding.class));
    }

    @Test
    @DisplayName("Reject missing mobile verification timestamp")
    void rejectMissingMobileTimestamp() {
        authenticatedMerchant();
        when(emailOtpService.isEmailVerified(EMAIL)).thenReturn(true);
        when(mobileOtpService.isMobileVerified(MOBILE)).thenReturn(true);
        when(emailOtpService.emailVerifiedAt(EMAIL)).thenReturn(Instant.parse("2026-01-01T00:09:00Z"));
        when(mobileOtpService.mobileVerifiedAt(MOBILE)).thenReturn(null);

        assertThatThrownBy(() -> service.createApplication(
                new CreateOnboardingRequest(EMAIL, MOBILE), null, MERCHANT_ID))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode())
                        .isEqualTo("MOBILE_NOT_VERIFIED"));
        verify(repository, never()).save(any(MerchantOnboarding.class));
    }

    @Test
    @DisplayName("Reject invalid contact value")
    void rejectInvalidContact() {
        authenticatedMerchant();
        assertThatThrownBy(() -> service.createApplication(
                new CreateOnboardingRequest(EMAIL, "12345"), null, MERCHANT_ID))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("Does not trust frontend verified flags; backend re-checks OTP modules")
    void notTrustingFrontend() {
        authenticatedMerchant();
        when(emailOtpService.isEmailVerified(EMAIL)).thenReturn(false);
        assertThatThrownBy(() -> service.createApplication(
                new CreateOnboardingRequest(EMAIL, MOBILE), null, MERCHANT_ID))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("Request body cannot override authenticated merchant email")
    void rejectsMismatchedEmail() {
        authenticatedMerchant();
        assertThatThrownBy(() -> service.createApplication(
                new CreateOnboardingRequest("attacker@example.com", MOBILE), null, MERCHANT_ID))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode())
                        .isEqualTo("MERCHANT_CONTACT_MISMATCH"));
    }

    @Test
    @DisplayName("Request body cannot override authenticated merchant mobile")
    void rejectsMismatchedMobile() {
        authenticatedMerchant();
        assertThatThrownBy(() -> service.createApplication(
                new CreateOnboardingRequest(EMAIL, "919999999999"), null, MERCHANT_ID))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode())
                        .isEqualTo("MERCHANT_CONTACT_MISMATCH"));
    }

    @Test
    @DisplayName("Missing authenticated merchant principal is rejected")
    void rejectsMissingPrincipal() {
        assertThatThrownBy(() -> service.createApplication(
                new CreateOnboardingRequest(EMAIL, MOBILE), null, null))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode()).isEqualTo("UNAUTHORIZED"));
    }

    @Test
    @DisplayName("Unknown authenticated merchant ID is rejected")
    void rejectsUnknownMerchant() {
        when(merchantIdentityService.findById(99L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.createApplication(
                new CreateOnboardingRequest(EMAIL, MOBILE), null, "99"))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode())
                        .isEqualTo("MERCHANT_ACCOUNT_NOT_FOUND"));
    }

    @Test
    @DisplayName("Idempotency-Key returns existing application; no duplicate")
    void idempotency() {
        authenticatedMerchant();
        MerchantOnboarding existing = new MerchantOnboarding();
        existing.setMerchantId(1L);
        existing.setOnboardingReference("RTTMT-ONB-ABCDEF12");
        existing.setStatus(OnboardingStatus.DRAFT);
        existing.setEmail(EMAIL);
        existing.setMobile(MOBILE);
        when(repository.findByIdempotencyKey("key-1")).thenReturn(Optional.of(existing));

        OnboardingApplicationResponse resp = service.createApplication(
                new CreateOnboardingRequest(EMAIL, MOBILE), "key-1", MERCHANT_ID);

        assertThat(resp.onboardingReference()).isEqualTo("RTTMT-ONB-ABCDEF12");
    }

    @Test
    @DisplayName("Idempotency-Key cannot return an application for different contacts")
    void idempotencyRejectsDifferentContacts() {
        authenticatedMerchant();
        MerchantOnboarding existing = new MerchantOnboarding();
        existing.setMerchantId(1L);
        existing.setOnboardingReference("RTTMT-ONB-ABCDEF12");
        existing.setStatus(OnboardingStatus.DRAFT);
        existing.setEmail("other@example.com");
        existing.setMobile(MOBILE);
        when(repository.findByIdempotencyKey("key-1")).thenReturn(Optional.of(existing));

        assertThatThrownBy(() -> service.createApplication(
                new CreateOnboardingRequest(EMAIL, MOBILE), "key-1", MERCHANT_ID))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode())
                        .isEqualTo("MERCHANT_CONTACT_MISMATCH"));
    }

    @Test
    @DisplayName("Idempotency-Key never returns another merchant's application")
    void idempotencyRejectsAnotherMerchant() {
        authenticatedMerchant();
        MerchantOnboarding existing = new MerchantOnboarding();
        existing.setMerchantId(2L);   // owned by a different merchant, same contacts (defensive)
        existing.setOnboardingReference("RTTMT-ONB-OTHER999");
        existing.setStatus(OnboardingStatus.DRAFT);
        existing.setEmail(EMAIL);
        existing.setMobile(MOBILE);
        when(repository.findByIdempotencyKey("key-1")).thenReturn(Optional.of(existing));

        assertThatThrownBy(() -> service.createApplication(
                new CreateOnboardingRequest(EMAIL, MOBILE), "key-1", MERCHANT_ID))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode())
                        .isEqualTo("IDEMPOTENCY_KEY_CONFLICT"));
    }

    @Test
    @DisplayName("Inactive authenticated merchant cannot create an application")
    void rejectsInactiveMerchant() {
        account.setStatus(MerchantAccountStatus.DISABLED);
        authenticatedMerchant();

        assertThatThrownBy(() -> service.createApplication(
                new CreateOnboardingRequest(EMAIL, MOBILE), null, MERCHANT_ID))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode())
                        .isEqualTo("MERCHANT_ACCOUNT_INACTIVE"));
    }
}
