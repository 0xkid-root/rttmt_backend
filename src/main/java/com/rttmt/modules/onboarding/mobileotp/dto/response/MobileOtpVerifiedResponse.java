package com.rttmt.modules.onboarding.mobileotp.dto.response;

/**
 * Public verify response. Never exposes MSG91 JWT, reqId, or internals.
 *
 * <p>The {@code verificationGrant} is an opaque single-use proof of this
 * verification, required later when requesting an onboarding access token.
 */
public record MobileOtpVerifiedResponse(
        boolean verified,
        String message,
        String verificationGrant
) {
    public MobileOtpVerifiedResponse(boolean verified, String message) {
        this(verified, message, null);
    }
}
