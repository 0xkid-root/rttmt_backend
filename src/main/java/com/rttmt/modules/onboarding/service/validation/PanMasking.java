package com.rttmt.modules.onboarding.service.validation;

/**
 * PAN masking. Full PAN is never returned/logged; masked form only. Reuses
 * codebase convention {@code XXXXXXXXX}. Masking is independent of encryption
 * (PAN encrypted at rest via {@code PanEncryptionService}).
 */
public final class PanMasking {

    /** Fixed masked token; reveals nothing about the value. */
    public static final String MASKED = "XXXXXXXXX";

    private PanMasking() {
    }

    public static String mask(String pan) {
        return pan == null || pan.isBlank() ? null : MASKED;
    }
}
