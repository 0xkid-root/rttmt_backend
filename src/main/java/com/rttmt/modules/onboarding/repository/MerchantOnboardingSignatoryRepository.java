package com.rttmt.modules.onboarding.repository;

import com.rttmt.modules.onboarding.entity.MerchantOnboardingSignatory;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface MerchantOnboardingSignatoryRepository extends JpaRepository<MerchantOnboardingSignatory, Long> {

    Optional<MerchantOnboardingSignatory> findByOnboarding_Id(Long onboardingId);
}
