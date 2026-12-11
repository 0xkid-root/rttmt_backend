package com.rttmt.modules.onboarding;

import com.rttmt.modules.onboarding.service.security.PanFingerprintService;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Keyed PAN fingerprint: deterministic for duplicates, not a randomized ciphertext. */
class PanFingerprintServiceTest {

    private final PanFingerprintService service =
            new PanFingerprintService("", "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=");

    @Test
    void sameNormalizedPanProducesTheSameFingerprint() {
        String a = service.fingerprint("ABCDE1234F");
        String b = service.fingerprint("abcde1234f");
        assertEquals(a, b);
        assertEquals(64, a.length());
        assertTrue(a.matches("[0-9a-f]{64}"));
    }

    @Test
    void differentPanProducesDifferentFingerprint() {
        assertNotEquals(service.fingerprint("ABCDE1234F"), service.fingerprint("ABCDE1234G"));
    }

    @Test
    void fingerprintDoesNotContainPlaintextPan() {
        String fingerprint = service.fingerprint("ABCDE1234F");
        assertNotEquals("ABCDE1234F", fingerprint);
        assertTrue(!fingerprint.contains("ABCDE"));
    }
}
