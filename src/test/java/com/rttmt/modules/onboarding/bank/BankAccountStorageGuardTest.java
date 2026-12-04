package com.rttmt.modules.onboarding.bank;

import com.rttmt.shared.exception.BusinessException;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.junit.jupiter.api.Assertions.*;

class BankAccountStorageGuardTest {

    @Test
    void allowedInLocalDevTestingProfile() {
        for (String profile : new String[]{"dev", "local", "test", "development"}) {
            MockEnvironment env = new MockEnvironment();
            env.setActiveProfiles(profile);
            assertDoesNotThrow(() -> new BankAccountStorageGuard(env).assertPlaintextStorageAllowed(), profile);
        }
    }

    @Test
    void productionFailsSafe() {
        for (String profile : new String[]{"prod", "production"}) {
            MockEnvironment env = new MockEnvironment();
            env.setActiveProfiles(profile);
            BusinessException ex = assertThrows(BusinessException.class,
                    () -> new BankAccountStorageGuard(env).assertPlaintextStorageAllowed(), profile);
            assertEquals(BankAccountStorageGuard.STORAGE_NOT_ALLOWED, ex.getErrorCode());
        }
    }

    @Test
    void productionDominatesEvenIfSafeProfileAlsoActive() {
        MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles("dev", "prod");
        assertThrows(BusinessException.class, () -> new BankAccountStorageGuard(env).assertPlaintextStorageAllowed());
    }

    @Test
    void notAllowedWithoutSafeProfile() {
        MockEnvironment env = new MockEnvironment();   // no active profile
        assertThrows(BusinessException.class, () -> new BankAccountStorageGuard(env).assertPlaintextStorageAllowed());
    }
}
