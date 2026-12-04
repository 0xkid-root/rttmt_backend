package com.rttmt.modules.onboarding.enums;

/** Provider/verification status; kept distinct from applicant-entered data. */
public enum RegistryVerificationStatus {
    NOT_STARTED,
    PENDING,
    VERIFIED,
    FAILED,
    SIMULATED,      // simulated provider; NOT real MCA verification
    UNAVAILABLE     // no live provider configured
}
