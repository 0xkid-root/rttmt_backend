package com.rttmt.integration.providers.kyc;

import java.time.Instant;

public record PanVerificationResult(
        PanVerificationStatus status, // provider-neutral; NOT onboarding VerificationState
        String panVerifiedName,       // provider-returned holder name; no PAN value
        boolean nameDiscrepancy,      // true only provider-successful PAN + holder-name mismatch
        String message,               // safe internal diagnostic; not exposed in SignatoryResponse; no raw provider body/PAN
        String providerRequestId,     // meta.request_id or generated request id; safe correlation; no secret
        String providerResponseId,    // meta.response_id; safe correlation; no secret
        Instant verifiedAt,           // provider/local verification timestamp; never invented PAN-active status
        String panType                // data.pan_type if provided; no invented value
) {
    /** Backward-compatible original four-field shape, with provider-neutral status. */
    public PanVerificationResult(PanVerificationStatus status, String panVerifiedName, boolean nameDiscrepancy, String message) {
        this(status, panVerifiedName, nameDiscrepancy, message, null, null, null, null);
    }
}
