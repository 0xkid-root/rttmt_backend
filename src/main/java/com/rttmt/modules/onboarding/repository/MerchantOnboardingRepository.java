package com.rttmt.modules.onboarding.repository;

import com.rttmt.modules.onboarding.entity.MerchantOnboarding;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface MerchantOnboardingRepository extends JpaRepository<MerchantOnboarding, Long> {

    Optional<MerchantOnboarding> findByOnboardingReference(String onboardingReference);

    Optional<MerchantOnboarding> findByIdempotencyKey(String idempotencyKey);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT m FROM MerchantOnboarding m WHERE m.onboardingReference = :ref")
    Optional<MerchantOnboarding> findByOnboardingReferenceForUpdate(@Param("ref") String onboardingReference);
}

