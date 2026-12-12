package com.rttmt.modules.onboarding.auth.refresh.repository;

import com.rttmt.modules.onboarding.auth.refresh.entity.OnboardingRefreshSession;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface OnboardingRefreshSessionRepository extends JpaRepository<OnboardingRefreshSession, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM OnboardingRefreshSession s WHERE s.id = :id")
    Optional<OnboardingRefreshSession> findByIdForUpdate(@Param("id") Long id);
}
