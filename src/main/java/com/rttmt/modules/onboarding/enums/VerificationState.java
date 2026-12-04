package com.rttmt.modules.onboarding.enums;

/** Independent verification status; honest about no live provider. */
public enum VerificationState {
    NOT_STARTED,
    PENDING,
    VERIFIED,       // genuinely verified by a real authorized provider only
    FAILED,
    SIMULATED,      // simulated/demo; NOT genuinely verified
    UNAVAILABLE     // no authorized provider configured
}
