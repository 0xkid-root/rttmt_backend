package com.rttmt.integration.providers.kyc;

/**
 * Provider-neutral PAN verification outcome. Values intentionally match existing
 * onboarding verification names so persisted/API status values remain unchanged.
 * No third-party or onboarding type is exposed by integration contracts.
 */
public enum PanVerificationStatus {
    NOT_STARTED,
    PENDING,
    VERIFIED,
    NAME_MISMATCH,
    FAILED,
    SIMULATED,
    UNAVAILABLE
}
