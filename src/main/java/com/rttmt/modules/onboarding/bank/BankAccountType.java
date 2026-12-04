package com.rttmt.modules.onboarding.bank;

/** Actual frontend account-type options. No invented types. */
public enum BankAccountType {
    CURRENT,   // Current Account (Standard)
    SAVINGS;   // Savings Account (Proprietorship only)

    public static BankAccountType from(String v) {
        if (v == null) return null;
        try { return BankAccountType.valueOf(v.trim().toUpperCase()); } catch (IllegalArgumentException ex) { return null; }
    }
}
