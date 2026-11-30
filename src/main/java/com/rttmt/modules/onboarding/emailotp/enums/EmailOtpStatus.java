package com.rttmt.modules.onboarding.emailotp.enums;

/**
 * Lifecycle status of an email OTP record.
 */
public enum EmailOtpStatus {

    /** OTP issued, not yet verified, not expired. */
    PENDING,

    /** OTP successfully verified; cannot be reused. */
    VERIFIED,

    /** OTP invalidated (e.g. replaced by a newer OTP or max attempts reached). */
    INVALIDATED,

    /** OTP passed its expiry before successful verification. */
    EXPIRED
}
