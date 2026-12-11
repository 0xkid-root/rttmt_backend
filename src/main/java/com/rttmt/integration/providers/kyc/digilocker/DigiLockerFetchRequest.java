package com.rttmt.integration.providers.kyc.digilocker;

/** Fetch API request. `requestId` is fresh per call; `resultId` comes only from stored provider Initiate output. */
public record DigiLockerFetchRequest(String requestId, String resultId) {

    public DigiLockerFetchRequest {
        if (requestId == null || requestId.isBlank()) throw new IllegalArgumentException("request_id is required");
        if (resultId == null || resultId.isBlank()) throw new IllegalArgumentException("result_id is required");
        requestId = requestId.trim();
        resultId = resultId.trim();
    }

    public static DigiLockerFetchRequest fresh(String resultId) {
        return new DigiLockerFetchRequest(java.util.UUID.randomUUID().toString(), resultId);
    }
}
