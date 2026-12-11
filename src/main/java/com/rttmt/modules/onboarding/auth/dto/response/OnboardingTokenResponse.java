package com.rttmt.modules.onboarding.auth.dto.response;

import java.time.Instant;

/**
 * Onboarding access token response. Contains no OTP, OTP hash, signing secret,
 * provider token or other internal security material.
 *
 * @param merchantId stable internal merchant identity ID (JWT subject)
 * @param accessToken signed onboarding access JWT
 * @param tokenType always {@code Bearer}
 * @param expiresAt absolute token expiry
 * @param expiresInSeconds remaining token lifetime
 * @param authority the single authority granted by this token
 */
public record OnboardingTokenResponse(
        Long merchantId,
        String accessToken,
        String tokenType,
        Instant expiresAt,
        long expiresInSeconds,
        String authority
) {
}
