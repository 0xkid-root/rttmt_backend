package com.rttmt.modules.onboarding.bank;

import com.rttmt.modules.onboarding.enums.VerificationState;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

/**
 * Dev/test simulated provider. Always reports honest
 * {@link VerificationState#SIMULATED}, NEVER {@code VERIFIED}, because no live
 * bank API is called. Unique verification reference. No account number in
 * result; nothing sensitive logged.
 */
@Component
public class SimulatedBankVerificationProvider implements BankVerificationProvider {

    public static final String PROVIDER_NAME = "SIMULATED";

    private final Clock clock;

    public SimulatedBankVerificationProvider(Clock clock) { this.clock = clock; }

    @Override
    public String providerName() { return PROVIDER_NAME; }

    @Override
    public BankVerificationResult verify(BankVerificationRequest request) {
        // no live bank call; cannot genuinely verify
        String reference = "SIM-" + UUID.randomUUID();   // unique reference
        Instant now = clock.instant();
        return new BankVerificationResult(VerificationState.SIMULATED, PROVIDER_NAME, reference, now);
    }
}
