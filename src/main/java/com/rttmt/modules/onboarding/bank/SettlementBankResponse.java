package com.rttmt.modules.onboarding.bank;

import com.rttmt.modules.onboarding.entity.BankDetails;

import java.time.Instant;

/**
 * Step 7 response. Account number masked; full never returned. No
 * `confirmAccountNumber`. No plaintext leakage. No credentials.
 * Additive provider-verification fields nullable; nothing invented;
 * `SIMULATED` != `VERIFIED`; name match + account existence not converted.
 */
public record SettlementBankResponse(
        String accountHolderName,
        String accountNumberMasked,
        String ifsc,
        String bankName,
        String branchName,
        String accountType,
        String verificationStatus,   // NOT_STARTED/VERIFIED/FAILED/UNAVAILABLE/SIMULATED...
        String verificationProvider, // CRIMESCAN / SIMULATED...
        String verificationReference,// provider verify_id; nullable
        Instant verifiedAt,          // last successful verification; not advanced on failure
        // ---- CrimeScan Penny Drop additive (no secrets; no full account) ----
        String providerBeneficiaryName,   // data.full_name
        Boolean nameMatch,                // strict match; null if can't compare; NOT false default
        Boolean accountExists,            // data.account_exists; null if missing; NOT false default
        String transactionId,             // provider transaction_id
        Instant providerTimestamp,        // provider response timestamp
        Instant verificationAttemptedAt,  // last attempt
        String providerStatus,            // provider _response_data.status safe
        String failureReason              // safe failure; no raw body/secrets
) {
    /** Backward-compatible mapping helper shape retained internally; `from`. */
    public static SettlementBankResponse from(BankDetails b) {
        return new SettlementBankResponse(
                b.getBankAccountHolderLegalName(),
                BankAccountMasking.mask(b.getBankAccountNumber()),   // masked; full never returned
                b.getBankIfsc(),
                b.getBankName(),
                b.getBankBranchName(),
                b.getBankAccountType(),
                b.getBankVerificationStatus(),
                b.getBankVerificationProvider(),
                b.getBankVerificationReference(),
                b.getBankVerifiedAt(),
                b.getBankProviderBeneficiaryName(),
                b.getBankNameMatch(),
                b.getBankAccountExists(),
                b.getBankTransactionId(),
                b.getBankProviderTimestamp(),
                b.getBankVerificationAttemptedAt(),
                b.getBankProviderStatus(),
                b.getBankVerificationFailureReason()
        );
    }
}
