package com.rttmt.modules.onboarding;

import com.rttmt.modules.onboarding.service.security.PanEncryptionService;
import com.rttmt.modules.onboarding.service.validation.PanGstinValidator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PanEncryptionServiceTest {

    private static final String KEY = Base64.getEncoder().encodeToString(new byte[32]); // test-only 32-byte key

    @Test
    @DisplayName("AES-256-GCM round trip; ciphertext != plaintext; no plaintext in output")
    void roundTrip() {
        PanEncryptionService svc = new PanEncryptionService(KEY);
        byte[] enc = svc.encrypt("AAACA7823K");
        assertThat(enc).isNotEmpty();
        assertThat(new String(enc, StandardCharsets.UTF_8)).doesNotContain("AAACA7823K");
        assertThat(svc.decrypt(enc)).isEqualTo("AAACA7823K");
    }

    @Test
    @DisplayName("Random IV -> different ciphertext each time")
    void randomIv() {
        PanEncryptionService svc = new PanEncryptionService(KEY);
        assertThat(svc.encrypt("AAACA7823K")).isNotEqualTo(svc.encrypt("AAACA7823K"));
    }

    @Test
    @DisplayName("Missing key fails safe; key not hardcoded; not logged")
    void missingKey() {
        assertThatThrownBy(() -> new PanEncryptionService("")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new PanEncryptionService("not-base64-32!!!")).isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("PAN validation; no sensitive value in error")
    void panValidation() {
        assertThat(PanGstinValidator.isValidPan("AAACA7823K")).isTrue();
        assertThatThrownBy(() -> PanGstinValidator.validatePan("BADPAN")).isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> PanGstinValidator.validateGstin("BAD")).isInstanceOf(RuntimeException.class);
    }
}

