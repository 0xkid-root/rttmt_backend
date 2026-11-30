package com.rttmt.modules.onboarding.emailotp.service;

import com.rttmt.modules.onboarding.emailotp.config.EmailOtpProperties;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;

/**
 * Hashes OTPs with <b>HMAC-SHA-256</b> using a server-side secret pepper
 * ({@code rttmt.otp.hash-secret}). Only the hash is persisted, never plaintext.
 *
 * <p>Verification uses constant-time comparison ({@link MessageDigest#isEqual}).
 * The pepper is never exposed, logged, or stored with the hash. A blank pepper
 * is rejected (fail safe); set it via environment in real environments.
 */
@Component
public class OtpHasher {

    private static final String HMAC_ALGORITHM = "HmacSHA256";

    private final byte[] secret;

    public OtpHasher(EmailOtpProperties properties) {
        String s = properties.getHashSecret();
        if (s == null || s.isBlank()) {
            throw new IllegalStateException(
                    "rttmt.otp.hash-secret must be set (non-blank); refusing to start. "
                            + "Set a strong secret via environment/secret manager.");
        }
        this.secret = s.getBytes(StandardCharsets.UTF_8);
    }

    /** @return lowercase hex HMAC-SHA-256 of the OTP. */
    public String hash(String otp) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(new SecretKeySpec(secret, HMAC_ALGORITHM));
            byte[] digest = mac.doFinal(otp.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (GeneralSecurityException ex) {
            // Should never happen for HmacSHA256; do not include OTP in message.
            throw new IllegalStateException("Unable to hash OTP", ex);
        }
    }

    /** Constant-time comparison against the stored hash. */
    public boolean matches(String otp, String storedHash) {
        if (otp == null || storedHash == null) {
            return false;
        }
        byte[] computed = hash(otp).getBytes(StandardCharsets.UTF_8);
        byte[] stored = storedHash.getBytes(StandardCharsets.UTF_8);
        return MessageDigest.isEqual(computed, stored);
    }
}
