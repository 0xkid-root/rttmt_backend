package com.rttmt.modules.onboarding.dto.response;

import com.rttmt.modules.onboarding.enums.OnboardingStatus;
import com.rttmt.modules.onboarding.entity.MerchantOnboarding;

import java.time.Instant;

/** Public response. No internal DB id; no OTP/MSG91 data. */
public record OnboardingApplicationResponse(
        String onboardingReference,
        OnboardingStatus status,
        int currentStage,
        int currentStep,
        String email,
        String mobile,
        Instant emailVerifiedAt,
        Instant mobileVerifiedAt,
        Instant createdAt,
        int businessProfileStep /* current step for frontend */ 
) {
    public static OnboardingApplicationResponse from(MerchantOnboarding m) {
        return new OnboardingApplicationResponse(
                m.getOnboardingReference(), m.getStatus(), m.getCurrentStage(), m.getCurrentStep(),
                m.getEmail(), m.getMobile(), m.getEmailVerifiedAt(), m.getMobileVerifiedAt(),
                m.getCreatedAt(), m.getCurrentStep());
    }
}
