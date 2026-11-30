package com.rttmt.modules.onboarding.emailotp.service;

import org.springframework.stereotype.Component;

import java.security.SecureRandom;

/**
 * Generates numeric one-time passwords using a cryptographically secure RNG.
 *
 * <p>Uses {@link SecureRandom} (never {@code java.util.Random}). Produces a
 * uniformly distributed, zero-padded 6-digit code in the range {@code 000000}
 * to {@code 999999}. {@link SecureRandom} is thread-safe.
 */
@Component
public class OtpGenerator {

    public static final int OTP_LENGTH = 6;
    private static final int OTP_BOUND = 1_000_000; // 10^6

    private final SecureRandom secureRandom = new SecureRandom();

    /**
     * @return a cryptographically secure random 6-digit OTP (zero-padded)
     */
    public String generate() {
        int value = secureRandom.nextInt(OTP_BOUND);
        return String.format("%0" + OTP_LENGTH + "d", value);
    }
}
