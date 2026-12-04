package com.rttmt.modules.onboarding.service.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * Encrypts sensitive values (e.g. company PAN) at rest using <b>AES-256-GCM</b>.
 * Key from configuration ({@code rttmt.security.encryption-key}, Base64-encoded
 * 32 bytes); <b>never hardcoded</b>, never logged, never stored in DB. Fails
 * safe if no key configured. No plaintext PAN in API responses; masking separate.
 */
@Service
public class PanEncryptionService {

    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int GCM_TAG_BITS = 128;
    private static final int IV_BYTES = 12;
    private static final int KEY_BYTES = 32;

    private final SecretKey key;
    private final SecureRandom random = new SecureRandom();

    public PanEncryptionService(@Value("${rttmt.security.encryption-key:}") String base64Key) {
        if (base64Key == null || base64Key.isBlank()) {
            throw new IllegalStateException(
                    "rttmt.security.encryption-key must be set (Base64 32-byte key); refusing to start. Not hardcoded.");
        }
        byte[] decoded;
        try {
            decoded = Base64.getDecoder().decode(base64Key.trim());
        } catch (IllegalArgumentException ex) {
            throw new IllegalStateException("rttmt.security.encryption-key must be valid Base64.", ex);
        }
        if (decoded.length != KEY_BYTES) {
            throw new IllegalStateException("rttmt.security.encryption-key must decode to 32 bytes (AES-256).");
        }
        this.key = new SecretKeySpec(decoded, "AES");
    }

    /** @return IV(12) || ciphertext+tag; never plaintext. */
    public byte[] encrypt(String plaintext) {
        try {
            byte[] iv = new byte[IV_BYTES];
            random.nextBytes(iv);
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_BITS, iv));
            byte[] ct = cipher.doFinal(plaintext.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return ByteBuffer.allocate(iv.length + ct.length).put(iv).put(ct).array();
        } catch (Exception ex) {
            throw new IllegalStateException("Encryption failed", ex); // no sensitive data in message
        }
    }

    public String decrypt(byte[] data) {
        try {
            ByteBuffer buf = ByteBuffer.wrap(data);
            byte[] iv = new byte[IV_BYTES];
            buf.get(iv);
            byte[] ct = new byte[buf.remaining()];
            buf.get(ct);
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_BITS, iv));
            return new String(cipher.doFinal(ct), java.nio.charset.StandardCharsets.UTF_8);
        } catch (Exception ex) {
            throw new IllegalStateException("Decryption failed", ex);
        }
    }

    /** Never logs key/plaintext. */
    public String masked() {
        return "AES-256-GCM key=***";
    }
}

