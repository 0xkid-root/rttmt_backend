package com.rttmt.modules.onboarding.emailotp;

/**
 * Stable, non-sensitive error codes for email OTP failures.
 *
 * <p>Thrown via the existing {@code BusinessException}; never reveal OTP,
 * hash, internal status, provider data, or whether an email is registered.
 */
public final class EmailOtpErrorCodes {

    /** OTP missing/not-found, incorrect, invalidated, or email mismatch. Generic to reduce enumeration. */
    public static final String OTP_INVALID = "OTP_INVALID";

    /** OTP already used / email already verified; cannot reuse. */
    public static final String OTP_ALREADY_VERIFIED = "OTP_ALREADY_VERIFIED";

    /** OTP passed its expiry. */
    public static final String OTP_EXPIRED = "OTP_EXPIRED";

    /** Maximum verification attempts exceeded. */
    public static final String OTP_MAX_ATTEMPTS_EXCEEDED = "OTP_MAX_ATTEMPTS_EXCEEDED";

    /** Resend cooldown not yet elapsed. */
    public static final String OTP_RESEND_COOLDOWN = "OTP_RESEND_COOLDOWN";

    /** Too many OTP send requests in the window. */
    public static final String OTP_SEND_RATE_LIMIT_EXCEEDED = "OTP_SEND_RATE_LIMIT_EXCEEDED";

    /** Request validation error. */
    public static final String VALIDATION_ERROR = "VALIDATION_ERROR";

    // ---- standardized messages (no sensitive data) ----
    public static final String MSG_OTP_INVALID = "Invalid verification code. Please try again.";
    public static final String MSG_OTP_ALREADY_VERIFIED = "This email has already been verified.";
    public static final String MSG_OTP_EXPIRED = "Verification code has expired. Please request a new code.";
    public static final String MSG_OTP_MAX_ATTEMPTS_EXCEEDED = "Maximum verification attempts exceeded. Please request a new verification code.";
    public static final String MSG_RESEND_COOLDOWN = "Please wait before requesting another verification code.";
    public static final String MSG_SEND_RATE_LIMIT = "Too many verification code requests. Please try again later.";
    public static final String MSG_VALID_EMAIL = "Please enter a valid email address.";
    public static final String MSG_EMAIL_OTP_REQUIRED = "Email and verification code are required.";

    private EmailOtpErrorCodes() {
    }
}
