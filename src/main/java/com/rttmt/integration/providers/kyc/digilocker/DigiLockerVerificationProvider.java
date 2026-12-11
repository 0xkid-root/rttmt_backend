package com.rttmt.integration.providers.kyc.digilocker;

/**
 * Bharat Information DigiLocker v1 communication boundary. Implementations own
 * HTTP, headers, URLs, JSON, provider error translation, response normalization,
 * and sensitive-data filtering. Implementations return valid non-null results
 * for expected provider failures and do not rethrow provider exceptions.
 */
public interface DigiLockerVerificationProvider {

    DigiLockerInitiateResponse initiate(DigiLockerInitiateRequest request);

    DigiLockerFetchResponse fetch(DigiLockerFetchRequest request);
}
