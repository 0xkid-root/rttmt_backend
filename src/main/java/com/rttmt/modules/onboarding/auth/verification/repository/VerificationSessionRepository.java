package com.rttmt.modules.onboarding.auth.verification.repository;

import com.rttmt.modules.onboarding.auth.verification.entity.VerificationSession;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;

public interface VerificationSessionRepository extends JpaRepository<VerificationSession, Long> {

    Optional<VerificationSession> findBySessionHash(String sessionHash);

    /**
     * Opportunistic cleanup of expired sessions. Bounds table growth without a
     * scheduler (no Redis/Kafka in Phase 1). Grants referencing pruned sessions are
     * already expired because a grant never outlives its session.
     */
    @Modifying
    @Query("DELETE FROM VerificationSession s WHERE s.expiresAt <= :now")
    int deleteExpired(@Param("now") Instant now);
}
