package com.rttmt.integration.providers.kyc.digilocker;

import java.time.Instant;

/**
 * Normalized Fetch output containing only fields required for verification.
 * Original provider spelling includes {@code maskedAdharNumber}; it is never a
 * full Aadhaar value. DOB, address, gender, photograph, XML, X509, signature,
 * documents, raw responses, and unrelated identity information are discarded.
 */
public record DigiLockerFetchResponse(
        DigiLockerStatus status,
        String resultId,              // provider data.result_id if returned; checked against requested result_id if present
        String uniqueId,              // provider data.uniqueId if returned; DISTINCT from result_id/meta.response_id; not persisted
        String maskedAdharNumber,     // provider data.maskedAdharNumber; masked only; NOT full Aadhaar
        String name,                  // provider data.name; compared in KYC; not persisted by DigiLocker integration
        String providerRequestId,     // meta.request_id
        String providerResponseId,    // meta.response_id; DISTINCT from result_id/uniqueId
        Instant completedAt,          // meta.completed_at if safely parseable
        String safeMessage            // fixed safe diagnostic; never raw provider message/body
) {
}
