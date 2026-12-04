package com.rttmt.modules.onboarding.bank;

/**
 * Bank account number masking. Full number never returned/logged. Reveals
 * last 4 only. (Stored plaintext only in dev/test per
 * {@link BankAccountStorageGuard}; masking independent.)
 */
public final class BankAccountMasking {

    private BankAccountMasking() {
    }

    /** `****1234`; null-safe; short values fully masked. */
    public static String mask(String accountNumber) {
        if (accountNumber == null || accountNumber.isBlank()) return null;
        String digits = accountNumber.trim();
        if (digits.length() <= 4) return "****";
        return "****" + digits.substring(digits.length() - 4);
    }
}
