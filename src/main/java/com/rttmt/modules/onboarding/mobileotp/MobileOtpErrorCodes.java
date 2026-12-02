package com.rttmt.modules.onboarding.mobileotp;

/**
 * Stable, non-sensitive error codes for Mobile OTP failures. Reuses the shared
 * {@code BusinessException}; never reveal OTP, MSG91 reqId/JWT, credentials,
 * provider internals, or whether a mobile is registered.
 */
public final class MobileOtpErrorCodes {

    /** Invalid mobile number. */
    public static final String MOBILE_INVALID = "MOBILE_INVALID";

    /** Invalid / incorrect OTP, or no active request. Generic. */
    public static final String MOBILE_OTP_INVALID = "MOBILE_OTP_INVALID";

    /** OTP request expired. */
    public static final String MOBILE_OTP_EXPIRED = "MOBILE_OTP_EXPIRED";

    /** OTP request not found / missing server verification state. */
    public static final String MOBILE_OTP_NOT_FOUND = "MOBILE_OTP_NOT_FOUND";

    /** Resend cooldown not yet elapsed. */
    public static final String MOBILE_OTP_RESEND_COOLDOWN = "MOBILE_OTP_RESEND_COOLDOWN";

    /** Too many send/verify attempts. */
    public static final String MOBILE_OTP_RATE_LIMITED = "MOBILE_OTP_RATE_LIMITED";

    /** Maximum verification attempts exceeded. */
    public static final String MOBILE_OTP_MAX_ATTEMPTS_EXCEEDED = "MOBILE_OTP_MAX_ATTEMPTS_EXCEEDED";

    /** Already verified mobile. */
    public static final String MOBILE_ALREADY_VERIFIED = "MOBILE_ALREADY_VERIFIED";

    /** MSG91 CAPTCHA rejection. */
    public static final String MOBILE_OTP_CAPTCHA_REJECTED = "MOBILE_OTP_CAPTCHA_REJECTED";

    /** MSG91 provider error. */
    public static final String MSG91_PROVIDER_ERROR = "MSG91_PROVIDER_ERROR";

    /** Verified identifier mismatch. */
    public static final String MOBILE_OTP_IDENTIFIER_MISMATCH = "MOBILE_OTP_IDENTIFIER_MISMATCH";

    /** Request validation error. */
    public static final String VALIDATION_ERROR = "VALIDATION_ERROR";

    public static final String MSG_MOBILE_INVALID = "Please enter a valid mobile number.";
    public static final String MSG_OTP_INVALID = "Invalid verification code. Please try again.";
    public static final String MSG_OTP_EXPIRED = "Verification code has expired. Please request a new code.";
    public static final String MSG_OTP_NOT_FOUND = "No verification request found. Please request a new code.";
    public static final String MSG_RESEND_COOLDOWN = "Please wait before requesting another verification code.";
    public static final String MSG_RATE_LIMITED = "Too many verification code requests. Please try again later.";
    public static final String MSG_MAX_ATTEMPTS_EXCEEDED = "Maximum verification attempts exceeded. Please request a new verification code.";
    public static final String MSG_ALREADY_VERIFIED = "This mobile number has already been verified.";
    public static final String MSG_CAPTCHA_REJECTED = "Verification could not be completed. Please try again.";
    public static final String MSG_PROVIDER_ERROR = "Mobile verification service is unavailable. Please try again later.";
    public static final String MSG_IDENTIFIER_MISMATCH = "Verified mobile number does not match. Please try again.";
    public static final String MSG_MOBILE_REQUIRED = "Mobile number and verification code are required.";

    private MobileOtpErrorCodes() {
    }
}
