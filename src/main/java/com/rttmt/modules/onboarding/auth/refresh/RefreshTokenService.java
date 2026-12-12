package com.rttmt.modules.onboarding.auth.refresh;

import com.rttmt.modules.onboarding.auth.refresh.entity.OnboardingRefreshSession;
import com.rttmt.modules.onboarding.auth.refresh.entity.OnboardingRefreshToken;
import com.rttmt.modules.onboarding.auth.refresh.repository.OnboardingRefreshSessionRepository;
import com.rttmt.modules.onboarding.auth.refresh.repository.OnboardingRefreshTokenRepository;
import com.rttmt.modules.onboarding.auth.dto.response.OnboardingTokenResponse;
import com.rttmt.modules.onboarding.identity.entity.MerchantAccount;
import com.rttmt.modules.onboarding.identity.enums.MerchantAccountStatus;
import com.rttmt.modules.onboarding.identity.repository.MerchantAccountRepository;
import com.rttmt.shared.exception.BusinessException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;
import java.util.function.Function;

@Service
public class RefreshTokenService {
    public static final String REFRESH_AUTHENTICATION_FAILED = "REFRESH_AUTHENTICATION_FAILED";
    private static final Duration SESSION_LIFETIME = Duration.ofDays(7);
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int TOKEN_BYTES = 32;

    private final OnboardingRefreshSessionRepository sessionRepository;
    private final OnboardingRefreshTokenRepository tokenRepository;
    private final MerchantAccountRepository accountRepository;
    private final Clock clock;
    private final TransactionTemplate transactionTemplate;

    public RefreshTokenService(OnboardingRefreshSessionRepository sessionRepository,
                               OnboardingRefreshTokenRepository tokenRepository,
                               MerchantAccountRepository accountRepository,
                               Clock clock,
                               PlatformTransactionManager transactionManager) {
        this.sessionRepository = sessionRepository;
        this.tokenRepository = tokenRepository;
        this.accountRepository = accountRepository;
        this.clock = clock;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    /** Called inside initial token issuance's outer transaction. */
    public IssuedRefresh createSession(MerchantAccount account, Instant now) {
        String raw = newToken();
        Instant expiresAt = now.plus(SESSION_LIFETIME);
        OnboardingRefreshSession session = new OnboardingRefreshSession();
        session.setMerchantAccountId(account.getId());
        session.setTokenVersion(account.getTokenVersion());
        session.setCreatedAt(now);
        session.setExpiresAt(expiresAt);
        session.setCreatedBy("system");
        session.setUpdatedAt(now);
        session.setUpdatedBy("system");
        session = sessionRepository.saveAndFlush(session);

        // Auditing may supply the persisted creation timestamp; anchor the fixed
        // lifetime to that exact value so it is seven full days in the database.
        expiresAt = session.getCreatedAt().plus(SESSION_LIFETIME);
        session.setExpiresAt(expiresAt);
        session.setUpdatedAt(now);
        sessionRepository.saveAndFlush(session);

        OnboardingRefreshToken token = newTokenEntity(session.getId(), raw, now, expiresAt);
        token = tokenRepository.saveAndFlush(token);
        session.setCurrentTokenId(token.getId());
        session.setUpdatedAt(now);
        sessionRepository.saveAndFlush(session);
        return new IssuedRefresh(raw, expiresAt);
    }

    /** Rotates one token. Replay revocation commits before this method throws. */
    public RotatedRefresh rotate(String rawToken,
                                 Function<MerchantAccount, OnboardingTokenResponse> accessTokenIssuer) {
        RotationOutcome outcome = transactionTemplate.execute(
                status -> rotateInTransaction(rawToken, accessTokenIssuer));
        if (outcome == null || outcome.replayDetected() || outcome.failure()) {
            throw authenticationFailed();
        }
        return outcome.rotated();
    }

    public void logout(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) return;
        transactionTemplate.executeWithoutResult(status -> {
            Optional<OnboardingRefreshToken> found = tokenRepository.findByTokenHash(hash(rawToken));
            if (found.isEmpty()) return;
            OnboardingRefreshToken presented = found.get();
            OnboardingRefreshSession session = sessionRepository.findByIdForUpdate(presented.getRefreshSessionId())
                    .orElse(null);
            if (session != null && session.getRevokedAt() == null) {
                Instant now = clock.instant();
                revoke(session, now, "LOGOUT");
                sessionRepository.saveAndFlush(session);
            }
        });
    }

    private RotationOutcome rotateInTransaction(String rawToken,
                                                Function<MerchantAccount, OnboardingTokenResponse> accessTokenIssuer) {
        if (rawToken == null || rawToken.isBlank()) return RotationOutcome.failed();
        OnboardingRefreshTokenRepository.RefreshTokenKey lookup =
                tokenRepository.findKeyByTokenHash(hash(rawToken)).orElse(null);
        if (lookup == null) return RotationOutcome.failed();

        OnboardingRefreshSession session = sessionRepository.findByIdForUpdate(lookup.getRefreshSessionId())
                .orElse(null);
        if (session == null) return RotationOutcome.failed();
        OnboardingRefreshToken presented = tokenRepository
                .findByIdAndSessionForUpdate(lookup.getId(), session.getId()).orElse(null);
        if (presented == null) return RotationOutcome.failed();

        Instant now = clock.instant();
        if (presented.getUsedAt() != null || !presented.getId().equals(session.getCurrentTokenId())) {
            if (session.getRevokedAt() == null) {
                revoke(session, now, "REUSE");
                sessionRepository.saveAndFlush(session);
            }
            return RotationOutcome.detectedReplay();
        }
        if (session.getRevokedAt() != null || !session.getExpiresAt().isAfter(now)
                || !presented.getExpiresAt().isAfter(now)) return RotationOutcome.failed();

        MerchantAccount account = accountRepository.findByIdForUpdate(session.getMerchantAccountId()).orElse(null);
        if (account == null || account.getStatus() != MerchantAccountStatus.ACTIVE
                || account.getTokenVersion() != session.getTokenVersion()) {
            return RotationOutcome.failed();
        }

        String replacementRaw = newToken();
        OnboardingRefreshToken replacement = tokenRepository.saveAndFlush(
                newTokenEntity(session.getId(), replacementRaw, now, session.getExpiresAt()));
        presented.setUsedAt(now);
        presented.setReplacedByTokenId(replacement.getId());
        presented.setUpdatedAt(now);
        presented.setUpdatedBy("system");
        tokenRepository.saveAndFlush(presented);

        session.setCurrentTokenId(replacement.getId());
        session.setLastRotatedAt(now);
        session.setUpdatedAt(now);
        session.setUpdatedBy("system");
        sessionRepository.saveAndFlush(session);
        OnboardingTokenResponse accessResponse = accessTokenIssuer.apply(account);
        return RotationOutcome.success(new RotatedRefresh(accessResponse, replacementRaw, session.getExpiresAt()));
    }

    private OnboardingRefreshToken newTokenEntity(Long sessionId, String raw, Instant now, Instant expiresAt) {
        OnboardingRefreshToken token = new OnboardingRefreshToken();
        token.setRefreshSessionId(sessionId);
        token.setTokenHash(hash(raw));
        token.setCreatedAt(now);
        token.setExpiresAt(expiresAt);
        token.setCreatedBy("system");
        token.setUpdatedAt(now);
        token.setUpdatedBy("system");
        return token;
    }

    private static void revoke(OnboardingRefreshSession session, Instant now, String reason) {
        session.setRevokedAt(now);
        session.setRevocationReason(reason);
        session.setUpdatedAt(now);
        session.setUpdatedBy("system");
    }

    private static BusinessException authenticationFailed() {
        return new BusinessException(REFRESH_AUTHENTICATION_FAILED,
                "The refresh session is invalid or expired. Please authenticate again.", HttpStatus.UNAUTHORIZED);
    }

    private static String newToken() {
        byte[] bytes = new byte[TOKEN_BYTES];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String hash(String raw) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(raw.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 is not available.", ex);
        }
    }

    public record IssuedRefresh(String rawToken, Instant expiresAt) { }
    public record RotatedRefresh(OnboardingTokenResponse accessResponse, String rawToken, Instant expiresAt) { }
    private record RotationOutcome(RotatedRefresh rotated, boolean replayDetected, boolean failure) {
        static RotationOutcome success(RotatedRefresh value) { return new RotationOutcome(value, false, false); }
        static RotationOutcome detectedReplay() { return new RotationOutcome(null, true, false); }
        static RotationOutcome failed() { return new RotationOutcome(null, false, true); }
    }
}
