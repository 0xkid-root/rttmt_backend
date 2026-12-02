package com.rttmt.modules.onboarding.mobileotp.dto.response;

/**
 * Public send response. Never exposes MSG91 reqId, OTP, credentials, or
 * whether a mobile is registered. 
 */
public record MobileOtpSentResponse(
        String message,
        long expiresInSeconds,
        long resendCooldownSeconds
) {
}
