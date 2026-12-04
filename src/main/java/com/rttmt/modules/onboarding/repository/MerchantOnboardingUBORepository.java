package com.rttmt.modules.onboarding.repository;

import com.rttmt.modules.onboarding.entity.MerchantOnboardingUBO;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface MerchantOnboardingUBORepository extends JpaRepository<MerchantOnboardingUBO, Long> {

    List<MerchantOnboardingUBO> findByOnboarding_Id(Long onboardingId);

    Optional<MerchantOnboardingUBO> findByIdAndOnboarding_Id(Long id, Long onboardingId);

    void deleteByIdAndOnboarding_Id(Long id, Long onboardingId);
}
