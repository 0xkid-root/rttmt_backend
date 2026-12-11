package com.rttmt.modules.onboarding.auth.dto.response;

import java.time.Instant;

/**
 * Public response for a newly created onboarding verification session.
 *
 * <p>The {@code verificationSession} token is opaque and must be supplied to the
 * email/mobile OTP verify calls and to onboarding token issuance. It is returned
 * once and never stored in plaintext server-side.
 */
public record VerificationSessionResponse(
        String verificationSession,
        Instant expiresAt,
        long expiresInSeconds
) {
}
