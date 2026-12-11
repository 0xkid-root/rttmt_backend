package com.rttmt.integration.providers.kyc.digilocker;

/** Provider-neutral DigiLocker outcomes; KYC maps these to onboarding verification state. */
public enum DigiLockerStatus {
    PENDING,
    PROVIDER_SUCCESS,
    FAILED,
    UNAVAILABLE
}
