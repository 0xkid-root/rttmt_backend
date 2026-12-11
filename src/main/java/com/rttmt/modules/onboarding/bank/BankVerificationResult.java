package com.rttmt.modules.onboarding.bank;

import com.rttmt.modules.onboarding.enums.VerificationState;

import java.time.Instant;

/**
 * Honest bank verification outcome. `SIMULATED` != genuinely verified.
 * Unique `reference`. No account number echoed back.
 *
 * <p>Additive provider-returned fields (all nullable; NOT invented; missing
 * != false; no raw provider body; no credentials; no full account number):
 * {@code providerBeneficiaryName}, {@code nameMatch}, {@code accountExists},
 * {@code transactionId}, {@code providerTimestamp}, {@code providerBankName},
 * {@code providerBranch}, {@code providerStatus}, {@code failureReason}.
 */
public record BankVerificationResult(
        VerificationState status,
        String provider,
        String reference,   // unique verification reference; provider verify_id when supplied
        Instant verifiedAt,
        String providerBeneficiaryName,   // provider data.full_name
        Boolean nameMatch,                // strict normalized merchant vs provider name; null if can't compare
        Boolean accountExists,            // provider data.account_exists; null if missing (NOT converted to false)
        String transactionId,             // provider transaction_id
        Instant providerTimestamp,        // provider timestamp
        String providerBankName,          // provider ifsc_details.bank; NOT overwriting merchant bankName
        String providerBranch,            // provider ifsc_details.branch
        String providerStatus,            // provider _response_data.status raw; safe
        String failureReason              // safe provider failure message; no secrets
) {
    /** Backward-compatible 4-field constructor (existing shape incl. `Simulated`). */
    public BankVerificationResult(VerificationState status, String provider, String reference, Instant verifiedAt) {
        this(status, provider, reference, verifiedAt, null, null, null, null, null, null, null, null, null);
    }
}
