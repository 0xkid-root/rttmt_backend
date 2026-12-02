package com.rttmt.modules.onboarding.mobileotp.enums;

/**
 * Lifecycle status of a mobile OTP verification record. Independent of email
 * verification.
 */
public enum MobileOtpStatus {

    /** OTP requested; not yet verified; not expired. */
    PENDING,

    /** Mobile verified (MSG91 verifyOtp + verifyAccessToken + identifier match). */
    VERIFIED,

    /** Request invalidated (replaced / max attempts / cancelled). */
    INVALIDATED,

    /** Request expired. */
    EXPIRED
}
