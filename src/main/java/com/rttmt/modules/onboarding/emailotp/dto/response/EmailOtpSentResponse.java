package com.rttmt.modules.onboarding.emailotp.dto.response;

import java.time.Instant;

/**
 * Public response for a send/request OTP call.
 *
 * <p>Deliberately generic (does not reveal whether the email is registered) and
 * <b>never</b> contains the OTP, its hash, or internal verification details.
 *
 * <p>{@code verificationSession} is the opaque server-issued session token the
 * client must send to the email/mobile OTP verify calls and to onboarding token
 * issuance. It is created automatically when the first OTP send did not supply a
 * session, and is echoed back unchanged when an existing session was reused.
 * Only its SHA-256 hash is stored server-side.
 *
 * @param expiresInSeconds OTP lifetime (unchanged policy)
 * @param resendCooldownSeconds minimum delay before another send (unchanged policy)
 * @param verificationSession opaque session token (client must persist it)
 * @param sessionExpiresAt absolute session expiry
 * @param sessionExpiresInSeconds remaining session lifetime
 */
public record EmailOtpSentResponse(
        String message,
        long expiresInSeconds,
        long resendCooldownSeconds,
        String verificationSession,
        Instant sessionExpiresAt,
        long sessionExpiresInSeconds
) {
    /** Backwards-compatible constructor for callers that only have OTP policy data. */
    public EmailOtpSentResponse(String message, long expiresInSeconds, long resendCooldownSeconds) {
        this(message, expiresInSeconds, resendCooldownSeconds, null, null, 0L);
    }
}
