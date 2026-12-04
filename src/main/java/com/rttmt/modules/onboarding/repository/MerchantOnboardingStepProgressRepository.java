package com.rttmt.modules.onboarding.repository;

import com.rttmt.modules.onboarding.entity.MerchantOnboardingStepProgress;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface MerchantOnboardingStepProgressRepository extends JpaRepository<MerchantOnboardingStepProgress, Long> {

    Optional<MerchantOnboardingStepProgress> findByOnboarding_IdAndStepNumber(Long onboardingId, int stepNumber);
}
