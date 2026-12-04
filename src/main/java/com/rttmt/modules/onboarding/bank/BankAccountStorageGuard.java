package com.rttmt.modules.onboarding.bank;

import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.Locale;
import java.util.Set;

/**
 * TEMPORARY explicit dev-only exception (Step 7). Bank account number is
 * currently stored <b>plaintext</b>, but ONLY in a local dev/testing profile.
 * <b>Production fails safe:</b> refuses to store a bank account number in
 * production, and refuses to store it in any non-dev/test profile.
 *
 * <p>This is NOT bank-account encryption; a later task may add encryption.
 * Account number is never logged, never returned, masked in API.
 */
@Component
public class BankAccountStorageGuard {

    /** production profiles always fail safe. */
    private static final Set<String> PRODUCTION = Set.of("prod", "production");
    /** only these local dev/testing profiles permit temporary plaintext storage. */
    private static final Set<String> SAFE = Set.of("dev", "development", "local", "test");

    public static final String STORAGE_NOT_ALLOWED = "BANK_ACCOUNT_PLAINTEXT_NOT_ALLOWED";

    private final Environment environment;

    public BankAccountStorageGuard(Environment environment) { this.environment = environment; }

    /** @throws com.rttmt.shared.exception.BusinessException if plaintext storage not allowed here. */
    public void assertPlaintextStorageAllowed() {
        String[] active = environment.getActiveProfiles();
        boolean production = Arrays.stream(active).map(this::norm).anyMatch(PRODUCTION::contains);
        boolean safe = Arrays.stream(active).map(this::norm).anyMatch(SAFE::contains);

        if (production) {
            throw new com.rttmt.shared.exception.BusinessException(STORAGE_NOT_ALLOWED,
                    "Bank account cannot be stored in production; settlement bank storage unavailable.",
                    org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE);
        }
        if (!safe) {
            throw new com.rttmt.shared.exception.BusinessException(STORAGE_NOT_ALLOWED,
                    "Bank account storage requires a local dev/testing profile.",
                    org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE);
        }
    }

    private String norm(String p) { return p == null ? "" : p.toLowerCase(Locale.ROOT); }

    /** convenience for tests. */
    public boolean isPlaintextStorageAllowed() {
        try { assertPlaintextStorageAllowed(); return true; } catch (RuntimeException ex) { return false; }
    }
}
