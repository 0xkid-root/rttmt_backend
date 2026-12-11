package com.rttmt.modules.onboarding.auth.verification;

import com.rttmt.modules.onboarding.auth.verification.entity.VerificationGrant;
import com.rttmt.modules.onboarding.auth.verification.entity.VerificationSession;
import com.rttmt.modules.onboarding.auth.verification.repository.VerificationGrantRepository;
import com.rttmt.shared.exception.BusinessException;
import com.rttmt.shared.security.OnboardingIdentityProperties;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Objects;

/**
 * Issues, validates and consumes short-lived single-use verification grants.
 *
 * <p><b>Why this exists:</b> independently stored email/mobile verification
 * timestamps prove that <i>someone</i> verified each contact, but not that the
 * same client controls both. A grant is returned only to the client that
 * completed that specific OTP verification and is bound to the verified contact
 * <em>and</em> to the server-issued {@link VerificationSession} the verification
 * was performed in. Token issuance requires possession of BOTH grants and they
 * must reference the same active session, so two grants obtained in different
 * verification sessions cannot be combined.
 *
 * <p>Grants are opaque, stored only as SHA-256 hashes, bound to one channel,
 * normalized contact and session, single-use, and never outlive the session or
 * the verification freshness window. No OTP, OTP hash, provider token or client
 * "verified" flag is involved.
 */
@Service
public class VerificationGrantService {

    public static final String VERIFICATION_GRANT_REQUIRED = "VERIFICATION_GRANT_REQUIRED";
    public static final String VERIFICATION_GRANT_INVALID = "VERIFICATION_GRANT_INVALID";
    public static final String VERIFICATION_GRANT_EXPIRED = "VERIFICATION_GRANT_EXPIRED";
    public static final String VERIFICATION_GRANT_ALREADY_USED = "VERIFICATION_GRANT_ALREADY_USED";
    public static final String VERIFICATION_GRANT_CONTACT_MISMATCH = "VERIFICATION_GRANT_CONTACT_MISMATCH";

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int GRANT_BYTES = 32;

    private final VerificationGrantRepository repository;
    private final VerificationSessionService verificationSessionService;
    private final OnboardingIdentityProperties identityProperties;
    private final Clock clock;
    private final TransactionTemplate transactionTemplate;

    public VerificationGrantService(VerificationGrantRepository repository,
                                    VerificationSessionService verificationSessionService,
                                    OnboardingIdentityProperties identityProperties,
                                    Clock clock,
                                    PlatformTransactionManager transactionManager) {
        this.repository = repository;
        this.verificationSessionService = verificationSessionService;
        this.identityProperties = identityProperties;
        this.clock = clock;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    /**
     * Resolve a still-active verification session. Controllers call this before
     * verifying an OTP so an invalid/expired session cannot burn the challenge.
     */
    public VerificationSession requireActiveSession(String rawSessionToken) {
        return verificationSessionService.requireActive(rawSessionToken);
    }

    /**
     * Issue a grant for a contact that has just been verified server-side.
     *
     * @param rawSessionToken the session the client is verifying within
     * @return the opaque raw grant token (returned to the client once, never stored)
     */
    public String issue(VerificationChannel channel,
                        String contact,
                        Instant verifiedAt,
                        String rawSessionToken) {
        if (verifiedAt == null) {
            throw new BusinessException(
                    VERIFICATION_GRANT_INVALID,
                    "A completed verification is required to issue an onboarding grant.",
                    HttpStatus.BAD_REQUEST);
        }

        VerificationSession session = verificationSessionService.requireActive(rawSessionToken);

        Instant now = clock.instant();
        Instant expiresAt = verifiedAt.plus(identityProperties.getVerificationTtl());
        // A grant never outlives the session it was issued in.
        if (session.getExpiresAt().isBefore(expiresAt)) {
            expiresAt = session.getExpiresAt();
        }
        if (!expiresAt.isAfter(now)) {
            throw new BusinessException(
                    VERIFICATION_GRANT_EXPIRED,
                    "The verification has expired. Please verify the contact again.",
                    HttpStatus.BAD_REQUEST);
        }

        String rawToken = newToken();
        VerificationGrant grant = new VerificationGrant();
        grant.setGrantHash(hash(rawToken));
        grant.setChannel(channel);
        grant.setContact(contact);
        grant.setVerificationSessionId(session.getId());
        grant.setVerifiedAt(verifiedAt);
        grant.setExpiresAt(expiresAt);

        transactionTemplate.executeWithoutResult(status -> {
            // A fresh verification replaces any older unused proof for this contact,
            // including one issued in another session. A contact can only ever have
            // one live grant, in its latest session.
            repository.deleteUnconsumedByContact(channel, contact);
            repository.saveAndFlush(grant);
        });
        return rawToken;
    }

    /**
     * Validate a grant without consuming it. Token issuance validates both grants
     * first so a swapped/mismatched contact or an already-used/expired proof is
     * rejected before any identity work happens. Consumption then occurs before
     * identity resolution/creation (fail-closed): a proof can never be used to
     * establish an identity unless a token is actually being issued.
     */
    public ValidatedGrant validate(String rawToken,
                                   VerificationChannel expectedChannel,
                                   String expectedContact) {
        if (rawToken == null || rawToken.isBlank()) {
            throw new BusinessException(
                    VERIFICATION_GRANT_REQUIRED,
                    "A verification grant is required for each verified contact.",
                    HttpStatus.BAD_REQUEST);
        }

        VerificationGrant grant = repository.findByGrantHash(hash(rawToken.trim()))
                .orElseThrow(() -> new BusinessException(
                        VERIFICATION_GRANT_INVALID,
                        "The verification grant is invalid.",
                        HttpStatus.BAD_REQUEST));

        if (grant.getConsumedAt() != null) {
            throw new BusinessException(
                    VERIFICATION_GRANT_ALREADY_USED,
                    "The verification grant has already been used. Please verify the contact again.",
                    HttpStatus.CONFLICT);
        }
        if (!grant.getExpiresAt().isAfter(clock.instant())) {
            throw new BusinessException(
                    VERIFICATION_GRANT_EXPIRED,
                    "The verification grant has expired. Please verify the contact again.",
                    HttpStatus.BAD_REQUEST);
        }
        if (grant.getChannel() != expectedChannel
                || !grant.getContact().equals(expectedContact)) {
            throw new BusinessException(
                    VERIFICATION_GRANT_CONTACT_MISMATCH,
                    "The verification grant does not match the submitted contact.",
                    HttpStatus.BAD_REQUEST);
        }

        return new ValidatedGrant(grant.getId(), grant.getChannel(), grant.getContact(),
                grant.getVerificationSessionId(), grant.getVerifiedAt(), grant.getExpiresAt());
    }

    /**
     * Consume both grants atomically. Locks rows in ascending ID order to avoid
     * deadlocks. Re-validates usage, expiry and session membership under lock so a
     * concurrent token request cannot reuse the same proof or mix sessions.
     */
    public void consume(ValidatedGrant first, ValidatedGrant second, Long expectedSessionId) {
        if (expectedSessionId == null) {
            throw sessionMismatch();
        }
        Long firstId = Math.min(first.id(), second.id());
        Long secondId = Math.max(first.id(), second.id());

        transactionTemplate.executeWithoutResult(status -> {
            VerificationGrant a = repository.findByIdForUpdate(firstId)
                    .orElseThrow(VerificationGrantService::invalidDuringConsume);
            VerificationGrant b = repository.findByIdForUpdate(secondId)
                    .orElseThrow(VerificationGrantService::invalidDuringConsume);

            Instant now = clock.instant();
            requireUsable(a, now);
            requireUsable(b, now);
            if (!expectedSessionId.equals(a.getVerificationSessionId())
                    || !expectedSessionId.equals(b.getVerificationSessionId())) {
                throw sessionMismatch();
            }

            a.setConsumedAt(now);
            b.setConsumedAt(now);
            repository.saveAndFlush(a);
            repository.saveAndFlush(b);
        });
    }

    /** Invalidate any unused grants for a contact (e.g. a new OTP was sent). */
    public void invalidate(VerificationChannel channel, String contact) {
        transactionTemplate.executeWithoutResult(status ->
                repository.deleteUnconsumedByContact(channel, contact));
    }

    private static void requireUsable(VerificationGrant grant, Instant now) {
        if (grant.getConsumedAt() != null) {
            throw new BusinessException(
                    VERIFICATION_GRANT_ALREADY_USED,
                    "The verification grant has already been used. Please verify the contact again.",
                    HttpStatus.CONFLICT);
        }
        if (!grant.getExpiresAt().isAfter(now)) {
            throw new BusinessException(
                    VERIFICATION_GRANT_EXPIRED,
                    "The verification grant has expired. Please verify the contact again.",
                    HttpStatus.BAD_REQUEST);
        }
    }

    private static BusinessException invalidDuringConsume() {
        return new BusinessException(
                VERIFICATION_GRANT_INVALID,
                "The verification grant is invalid.",
                HttpStatus.BAD_REQUEST);
    }

    private static BusinessException sessionMismatch() {
        return new BusinessException(
                VerificationSessionService.VERIFICATION_SESSION_MISMATCH,
                "The email and mobile verifications do not belong to the same verification session.",
                HttpStatus.BAD_REQUEST);
    }

    private static String newToken() {
        byte[] bytes = new byte[GRANT_BYTES];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static String hash(String rawToken) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hashed = digest.digest(rawToken.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hashed);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 is not available.", ex);
        }
    }

    /** Server-side view of a validated (not yet consumed) grant. */
    public record ValidatedGrant(Long id,
                                 VerificationChannel channel,
                                 String contact,
                                 Long verificationSessionId,
                                 Instant verifiedAt,
                                 Instant expiresAt) {

        public boolean belongsTo(Long sessionId) {
            return sessionId != null && Objects.equals(verificationSessionId, sessionId);
        }
    }
}
