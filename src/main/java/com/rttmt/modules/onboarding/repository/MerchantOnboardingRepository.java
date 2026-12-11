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

    /**
     * Owner-scoped lookup. Returns empty for an unknown reference, a legacy
     * unowned record, or a record owned by a different merchant so callers can
     * present all three as {@code 404 Not Found} without disclosing existence.
     */
    Optional<MerchantOnboarding> findByOnboardingReferenceAndMerchantId(String onboardingReference, Long merchantId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT m FROM MerchantOnboarding m WHERE m.onboardingReference = :ref AND m.merchantId = :merchantId")
    Optional<MerchantOnboarding> findByOnboardingReferenceAndMerchantIdForUpdate(
            @Param("ref") String onboardingReference,
            @Param("merchantId") Long merchantId);
}
