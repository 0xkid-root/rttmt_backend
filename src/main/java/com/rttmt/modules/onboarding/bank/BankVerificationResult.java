package com.rttmt.modules.onboarding.bank;

import com.rttmt.modules.onboarding.enums.VerificationState;

import java.time.Instant;

/**
 * Honest bank verification outcome. `SIMULATED` != genuinely verified.
 * Unique `reference`. No account number echoed back.
 */
public record BankVerificationResult(
        VerificationState status,
        String provider,
        String reference,   // unique verification reference
        Instant verifiedAt
) {}
