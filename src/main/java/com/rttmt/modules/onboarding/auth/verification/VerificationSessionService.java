package com.rttmt.modules.onboarding.auth.verification;

import com.rttmt.modules.onboarding.auth.verification.entity.VerificationSession;
import com.rttmt.modules.onboarding.auth.verification.repository.VerificationSessionRepository;
import com.rttmt.shared.exception.BusinessException;
import com.rttmt.shared.security.OnboardingIdentityProperties;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;

/**
 * Creates and validates server-issued onboarding verification sessions.
 *
 * <p>A session is the server-side grouping that proves the email and mobile
 * verifications were performed by the same client registration flow. The first
 * OTP-send request creates a session automatically and returns its opaque token;
 * OTP verify endpoints require an active session token and record its ID on the
 * issued grant; onboarding token issuance requires both grants to reference the
 * same session.
 *
 * <p>Session tokens are opaque (32 random bytes), returned to the client once,
 * stored only as SHA-256 hashes, and expire independently of individual grants.
 */
@Service
public class VerificationSessionService {

    public static final String VERIFICATION_SESSION_REQUIRED = "VERIFICATION_SESSION_REQUIRED";
    public static final String VERIFICATION_SESSION_INVALID = "VERIFICATION_SESSION_INVALID";
    public static final String VERIFICATION_SESSION_EXPIRED = "VERIFICATION_SESSION_EXPIRED";
    public static final String VERIFICATION_SESSION_MISMATCH = "VERIFICATION_SESSION_MISMATCH";

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int SESSION_BYTES = 32;

    private final VerificationSessionRepository repository;
    private final OnboardingIdentityProperties identityProperties;
    private final Clock clock;
    private final TransactionTemplate transactionTemplate;

    public VerificationSessionService(VerificationSessionRepository repository,
                                      OnboardingIdentityProperties identityProperties,
                                      Clock clock,
                                      PlatformTransactionManager transactionManager) {
        this.repository = repository;
        this.identityProperties = identityProperties;
        this.clock = clock;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    /**
     * Create a new verification session.
     *
     * @return the opaque raw session token (returned to the client once, never stored)
     */
    public IssuedSession create() {
        Instant now = clock.instant();
        Instant expiresAt = now.plus(identityProperties.getVerificationSessionTtl());

        String rawToken = newToken();
        VerificationSession session = new VerificationSession();
        session.setSessionHash(VerificationGrantService.hash(rawToken));
        session.setExpiresAt(expiresAt);

        transactionTemplate.executeWithoutResult(status -> {
            repository.deleteExpired(now); // opportunistic, bounded cleanup
            repository.saveAndFlush(session);
        });

        return new IssuedSession(rawToken, expiresAt, Duration.between(now, expiresAt).toSeconds());
    }

    /**
     * Resolve a still-active session and return the client-facing view of it.
     *
     * <p>Used by the OTP-send endpoints when the caller already holds a session
     * (for example the second contact verification, or a resend). The supplied
     * token is validated before any OTP is delivered.
     *
     * @throws BusinessException when the token is missing, unknown or expired
     */
    public IssuedSession requireActiveIssued(String rawToken) {
        VerificationSession session = requireActive(rawToken);
        Instant now = clock.instant();
        long expiresInSeconds = Math.max(0L, Duration.between(now, session.getExpiresAt()).toSeconds());
        return new IssuedSession(rawToken.trim(), session.getExpiresAt(), expiresInSeconds);
    }

    /**
     * Resolve a still-active session from the opaque token presented by the client.
     *
     * @throws BusinessException when the token is missing, unknown or expired
     */
    public VerificationSession requireActive(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            throw new BusinessException(
                    VERIFICATION_SESSION_REQUIRED,
                    "A verification session is required. Please start the verification flow again.",
                    HttpStatus.BAD_REQUEST);
        }

        VerificationSession session = repository.findBySessionHash(
                        VerificationGrantService.hash(rawToken.trim()))
                .orElseThrow(() -> new BusinessException(
                        VERIFICATION_SESSION_INVALID,
                        "The verification session is invalid. Please start the verification flow again.",
                        HttpStatus.BAD_REQUEST));

        if (!session.getExpiresAt().isAfter(clock.instant())) {
            throw new BusinessException(
                    VERIFICATION_SESSION_EXPIRED,
                    "The verification session has expired. Please start the verification flow again.",
                    HttpStatus.BAD_REQUEST);
        }
        return session;
    }

    private static String newToken() {
        byte[] bytes = new byte[SESSION_BYTES];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /** Raw token (client-once) plus server-side expiry metadata. */
    public record IssuedSession(String token, Instant expiresAt, long expiresInSeconds) {
    }
}
