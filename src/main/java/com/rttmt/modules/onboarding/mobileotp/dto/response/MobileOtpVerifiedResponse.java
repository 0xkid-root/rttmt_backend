package com.rttmt.modules.onboarding.mobileotp.dto.response;

/**
 * Public verify response. Never exposes MSG91 JWT, reqId, or internals.
 */
public record MobileOtpVerifiedResponse(
        boolean verified,
        String message
) {
}
