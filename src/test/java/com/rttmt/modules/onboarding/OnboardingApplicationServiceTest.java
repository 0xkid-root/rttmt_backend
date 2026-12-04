package com.rttmt.modules.onboarding;

import com.rttmt.modules.onboarding.dto.request.CreateOnboardingRequest;
import com.rttmt.modules.onboarding.dto.response.OnboardingApplicationResponse;
import com.rttmt.modules.onboarding.emailotp.service.EmailOtpService;
import com.rttmt.modules.onboarding.entity.MerchantOnboarding;
import com.rttmt.modules.onboarding.enums.OnboardingStatus;
import com.rttmt.modules.onboarding.mobileotp.service.MobileOtpService;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingRepository;
import com.rttmt.modules.onboarding.service.application.OnboardingApplicationService;
import com.rttmt.shared.exception.BusinessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OnboardingApplicationServiceTest {

    private static final String EMAIL = "merchant@example.com";
    private static final String MOBILE = "916299349073";

    @Mock private MerchantOnboardingRepository repository;
    @Mock private EmailOtpService emailOtpService;
    @Mock private MobileOtpService mobileOtpService;

    private OnboardingApplicationService service;

    @BeforeEach
    void setUp() {
        service = new OnboardingApplicationService(repository, emailOtpService, mobileOtpService);
    }

    @Test
    @DisplayName("Create app after BOTH OTP verified; normalized contacts; verified timestamps; DRAFT; ref; step1 completed; step2 ready")
    void createAfterBothVerified() {
        when(emailOtpService.isEmailVerified(EMAIL)).thenReturn(true);
        when(mobileOtpService.isMobileVerified(MOBILE)).thenReturn(true);
        when(emailOtpService.emailVerifiedAt(EMAIL)).thenReturn(Instant.parse("2026-01-01T00:00:00Z"));
        when(mobileOtpService.mobileVerifiedAt(MOBILE)).thenReturn(Instant.parse("2026-01-01T00:01:00Z"));
        when(repository.findByOnboardingReference(anyString())).thenReturn(Optional.empty());
        when(repository.save(any(MerchantOnboarding.class))).thenAnswer(inv -> inv.getArgument(0));

        OnboardingApplicationResponse resp = service.createApplication(
                new CreateOnboardingRequest("  Merchant@Example.COM ", "+916299349073"), null);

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
        when(emailOtpService.isEmailVerified(EMAIL)).thenReturn(false);
        assertThatThrownBy(() -> service.createApplication(new CreateOnboardingRequest(EMAIL, MOBILE), null))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode()).isEqualTo("EMAIL_NOT_VERIFIED"));
    }

    @Test
    @DisplayName("Reject if mobile not verified")
    void rejectMobileNotVerified() {
        when(emailOtpService.isEmailVerified(EMAIL)).thenReturn(true);
        when(mobileOtpService.isMobileVerified(MOBILE)).thenReturn(false);
        assertThatThrownBy(() -> service.createApplication(new CreateOnboardingRequest(EMAIL, MOBILE), null))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode()).isEqualTo("MOBILE_NOT_VERIFIED"));
    }

    @Test
    @DisplayName("Reject invalid contact value")
    void rejectInvalidContact() {
        assertThatThrownBy(() -> service.createApplication(new CreateOnboardingRequest(EMAIL, "12345"), null))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("Does not trust frontend verified flags; backend re-checks OTP modules")
    void notTrustingFrontend() {
        // even though caller could send anything, backend checks OTP state
        when(emailOtpService.isEmailVerified(EMAIL)).thenReturn(false);
        assertThatThrownBy(() -> service.createApplication(new CreateOnboardingRequest(EMAIL, MOBILE), null))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("Idempotency-Key returns existing application; no duplicate")
    void idempotency() {
        MerchantOnboarding existing = new MerchantOnboarding();
        existing.setOnboardingReference("RTTMT-ONB-ABCDEF12");
        existing.setStatus(OnboardingStatus.DRAFT);
        when(repository.findByIdempotencyKey("key-1")).thenReturn(Optional.of(existing));

        OnboardingApplicationResponse resp = service.createApplication(
                new CreateOnboardingRequest(EMAIL, MOBILE), "key-1");

        assertThat(resp.onboardingReference()).isEqualTo("RTTMT-ONB-ABCDEF12");
    }
}


