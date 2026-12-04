package com.rttmt.modules.onboarding.repository;

import com.rttmt.modules.onboarding.entity.MerchantOnboardingDetails;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface MerchantOnboardingDetailsRepository extends JpaRepository<MerchantOnboardingDetails, Long> {

    Optional<MerchantOnboardingDetails> findByOnboarding_Id(Long onboardingId);
}
