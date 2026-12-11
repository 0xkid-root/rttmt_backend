package com.rttmt.integration.providers.kyc.digilocker;

/** Initiate API request. `requestId` is a fresh UUID for this API call. */
public record DigiLockerInitiateRequest(String requestId) {

    public DigiLockerInitiateRequest {
        if (requestId == null || requestId.isBlank()) {
            throw new IllegalArgumentException("request_id is required");
        }
        requestId = requestId.trim();
    }

    public static DigiLockerInitiateRequest fresh() {
        return new DigiLockerInitiateRequest(java.util.UUID.randomUUID().toString());
    }
}
