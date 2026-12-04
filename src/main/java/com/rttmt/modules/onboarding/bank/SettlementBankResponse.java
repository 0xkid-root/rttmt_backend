package com.rttmt.modules.onboarding.bank;

import com.rttmt.modules.onboarding.entity.BankDetails;

import java.time.Instant;

/**
 * Step 7 response. Account number masked; full never returned. No
 * `confirmAccountNumber`. No plaintext leakage.
 */
public record SettlementBankResponse(
        String accountHolderName,
        String accountNumberMasked,
        String ifsc,
        String bankName,
        String branchName,
        String accountType,
        String verificationStatus,   // SIMULATED
        String verificationProvider, // SIMULATED
        String verificationReference,
        Instant verifiedAt
) {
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
                b.getBankVerifiedAt()
        );
    }
}
