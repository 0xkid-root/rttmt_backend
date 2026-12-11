package com.rttmt.modules.onboarding.enums;

/** Independent verification status; honest about no live provider. */
public enum VerificationState {
    NOT_STARTED,
    PENDING,
    VERIFIED,       // genuinely verified by a real authorized provider only
    NAME_MISMATCH,  // provider verified PAN returned; holder name doesn't match; NOT a provider failure; NOT verified
    FAILED,
    SIMULATED,      // simulated/demo; NOT genuinely verified
    UNAVAILABLE;    // no authorized provider configured

    /**
     * Settlement-bank verification states that count as successful for Step 9.
     * {@link #VERIFIED} is a live-provider success; {@link #SIMULATED} is the
     * existing simulated/dev success. Failed, pending, unavailable, mismatched
     * and unknown values are not successful.
     */
    public boolean isSuccessfulBankVerification() {
        return this == VERIFIED || this == SIMULATED;
    }

    /** Null-safe, case-tolerant guard for the persisted bank status string. */
    public static boolean isSuccessfulBankVerification(String status) {
        if (status == null || status.isBlank()) {
            return false;
        }
        try {
            return valueOf(status.trim().toUpperCase(java.util.Locale.ROOT)).isSuccessfulBankVerification();
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }
}
