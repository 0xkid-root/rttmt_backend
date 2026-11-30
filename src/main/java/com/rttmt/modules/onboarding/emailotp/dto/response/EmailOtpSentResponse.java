package com.rttmt.modules.onboarding.emailotp.dto.response;

/**
 * Public response for a send/request OTP call.
 *
 * <p>Deliberately generic (does not reveal whether the email is registered) and
 * <b>never</b> contains the OTP, its hash, or internal verification details.
 */
public record EmailOtpSentResponse(
        String message,
        long expiresInSeconds,
        long resendCooldownSeconds
) {
}
