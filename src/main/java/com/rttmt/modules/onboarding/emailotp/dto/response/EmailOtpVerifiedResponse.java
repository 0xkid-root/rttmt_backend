package com.rttmt.modules.onboarding.emailotp.dto.response;

/**
 * Public response for a successful OTP verification.
 *
 * <p>Never exposes OTP, OTP hash, or internal verification details. The
 * {@code verificationGrant} is an opaque single-use proof of this verification,
 * required later when requesting an onboarding access token.
 */
public record EmailOtpVerifiedResponse(
        boolean verified,
        String message,
        String verificationGrant
) {
    public EmailOtpVerifiedResponse(boolean verified, String message) {
        this(verified, message, null);
    }
}
