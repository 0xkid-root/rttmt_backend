package com.rttmt.modules.onboarding.bank;

/**
 * Bank verification provider. NO live bank provider is invented. Only a
 * {@link SimulatedBankVerificationProvider} exists; it reports honest
 * {@code VerificationState.SIMULATED}, never genuinely verified. A real
 * provider could later implement this without touching callers.
 */
public interface BankVerificationProvider {

    /** Provider name reported back (e.g. {@code SIMULATED}). */
    String providerName();

    /** @return honest result; never claims genuine verification; account number not echoed back. */
    BankVerificationResult verify(BankVerificationRequest request);
}
