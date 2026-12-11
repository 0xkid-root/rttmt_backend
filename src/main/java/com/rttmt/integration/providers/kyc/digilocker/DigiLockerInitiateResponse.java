package com.rttmt.integration.providers.kyc.digilocker;

import java.time.Instant;

/**
 * Normalized Initiate output. No raw provider response, secrets, Aadhaar, DOB,
 * address, image, XML, documents, or unrelated personal information.
 */
public record DigiLockerInitiateResponse(
        DigiLockerStatus status,
        String resultId,              // provider data.result_id
        String digilockerUrl,         // temporary merchant authorization URL; returned, not persisted
        String providerRequestId,     // meta.request_id
        String providerResponseId,    // meta.response_id; provider pending may call it response_id
        Instant completedAt,          // meta.completed_at if safely parseable
        String safeMessage            // fixed safe diagnostic; never raw provider message/body
) {
}
