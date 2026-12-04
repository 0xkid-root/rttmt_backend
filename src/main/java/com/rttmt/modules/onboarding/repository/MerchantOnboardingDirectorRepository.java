package com.rttmt.modules.onboarding.repository;

import com.rttmt.modules.onboarding.entity.MerchantOnboardingDirector;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface MerchantOnboardingDirectorRepository extends JpaRepository<MerchantOnboardingDirector, Long> {

    List<MerchantOnboardingDirector> findByOnboarding_Id(Long onboardingId);

    Optional<MerchantOnboardingDirector> findByOnboarding_IdAndDinNumber(Long onboardingId, String dinNumber);

    void deleteByOnboarding_Id(Long onboardingId);
}
