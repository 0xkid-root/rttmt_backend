package com.rttmt.modules.onboarding.service.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.HexFormat;

/**
 * Deterministic, keyed PAN fingerprint for duplicate detection.
 *
 * <p>Uses HMAC-SHA-256, <b>not</b> the randomized AES-GCM ciphertext: AES-GCM
 * uses a random IV, so identical PANs produce different ciphertext and cannot be
 * compared. HMAC with a server-held key is deterministic but does not permit
 * recovery of the plaintext without the key, so it is safe to persist for
 * uniqueness checks.
 *
 * <p>The key is read from {@code rttmt.security.pan-fingerprint-key}; if that is
 * not configured, the existing encryption key is used as a fallback so the
 * application remains deployable. A dedicated key is recommended. Keys are never
 * logged or returned.
 */
@Service
public class PanFingerprintService {

    private static final String ALGORITHM = "HmacSHA256";

    private final SecretKeySpec key;

    public PanFingerprintService(
            @Value("${rttmt.security.pan-fingerprint-key:}") String fingerprintKey,
            @Value("${rttmt.security.encryption-key:}") String encryptionKey) {
        String configured = (fingerprintKey == null || fingerprintKey.isBlank())
                ? encryptionKey : fingerprintKey;
        if (configured == null || configured.isBlank()) {
            throw new IllegalStateException(
                    "rttmt.security.pan-fingerprint-key or rttmt.security.encryption-key must be set; refusing to start.");
        }
        this.key = new SecretKeySpec(decodeKey(configured.trim()), ALGORITHM);
    }

    /** Normalized PAN in, lowercase hex HMAC-SHA-256 out. Never logs the PAN. */
    public String fingerprint(String normalizedPan) {
        if (normalizedPan == null || normalizedPan.isBlank()) {
            throw new IllegalArgumentException("PAN is required for fingerprinting.");
        }
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(key);
            byte[] digest = mac.doFinal(normalizedPan.trim().toUpperCase().getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (Exception ex) {
            throw new IllegalStateException("PAN fingerprinting failed.", ex); // no sensitive value
        }
    }

    private static byte[] decodeKey(String configured) {
        try {
            return Base64.getDecoder().decode(configured);
        } catch (IllegalArgumentException ex) {
            throw new IllegalStateException(
                    "PAN fingerprint key must be valid Base64 (independent key recommended).", ex);
        }
    }

    /** Constant-time comparison helper for callers that compare fingerprints. */
    public static boolean matches(String a, String b) {
        if (a == null || b == null) return false;
        return MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
    }
}
