package com.rttmt.modules.onboarding.emailotp.dto.response;

/**
 * Public response for a successful OTP verification.
 *
 * <p>Never exposes OTP, OTP hash, or internal verification details.
 */
public record EmailOtpVerifiedResponse(
        boolean verified,
        String message
) {
}
