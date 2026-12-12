package com.rttmt.modules.onboarding.auth.refresh.repository;

import com.rttmt.modules.onboarding.auth.refresh.entity.OnboardingRefreshToken;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface OnboardingRefreshTokenRepository extends JpaRepository<OnboardingRefreshToken, Long> {
    Optional<OnboardingRefreshToken> findByTokenHash(String tokenHash);
    Optional<OnboardingRefreshToken> findByIdAndRefreshSessionId(Long id, Long refreshSessionId);

    @Query("SELECT t.id AS id, t.refreshSessionId AS refreshSessionId FROM OnboardingRefreshToken t WHERE t.tokenHash = :hash")
    Optional<RefreshTokenKey> findKeyByTokenHash(@Param("hash") String hash);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT t FROM OnboardingRefreshToken t WHERE t.id = :id AND t.refreshSessionId = :sessionId")
    Optional<OnboardingRefreshToken> findByIdAndSessionForUpdate(@Param("id") Long id,
                                                                 @Param("sessionId") Long sessionId);

    interface RefreshTokenKey {
        Long getId();
        Long getRefreshSessionId();
    }
}
