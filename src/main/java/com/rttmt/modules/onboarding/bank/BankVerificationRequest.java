package com.rttmt.modules.onboarding.bank;

/**
 * Inputs for bank verification. Confirmation account number is NOT part of
 * verification and is NOT persisted. Account number never logged/returned.
 */
public record BankVerificationRequest(
        String accountHolderName,
        String accountNumber,   // never logged/returned; not persisted in verification metadata
        String ifsc,
        String bankName,
        String branchName,
        String accountType
) {}
