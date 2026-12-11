package com.rttmt.modules.onboarding.mobileotp.dto.response;

import java.time.Instant;

/**
 * Public send response. Never exposes MSG91 reqId, OTP, credentials, or
 * whether a mobile is registered.
 *
 * <p>{@code verificationSession} is the opaque server-issued session token the
 * client must send to the mobile/email OTP verify calls and to onboarding token
 * issuance. It is created automatically when the first OTP send did not supply a
 * session (including mobile-first), and is echoed back unchanged when an existing
 * session was reused. Only its SHA-256 hash is stored server-side.
 *
 * @param expiresInSeconds OTP lifetime (unchanged policy)
 * @param resendCooldownSeconds minimum delay before another send (unchanged policy)
 * @param verificationSession opaque session token (client must persist it)
 * @param sessionExpiresAt absolute session expiry
 * @param sessionExpiresInSeconds remaining session lifetime
 */
public record MobileOtpSentResponse(
        String message,
        long expiresInSeconds,
        long resendCooldownSeconds,
        String verificationSession,
        Instant sessionExpiresAt,
        long sessionExpiresInSeconds
) {
    /** Backwards-compatible constructor for callers that only have OTP policy data. */
    public MobileOtpSentResponse(String message, long expiresInSeconds, long resendCooldownSeconds) {
        this(message, expiresInSeconds, resendCooldownSeconds, null, null, 0L);
    }
}
