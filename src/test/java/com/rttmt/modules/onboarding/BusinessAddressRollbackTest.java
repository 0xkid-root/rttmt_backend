package com.rttmt.modules.onboarding;

import com.rttmt.modules.onboarding.dto.request.AddressRequest;
import com.rttmt.modules.onboarding.dto.request.BusinessAddressRequest;
import com.rttmt.modules.onboarding.entity.MerchantOnboarding;
import com.rttmt.modules.onboarding.entity.MerchantOnboardingDetails;
import com.rttmt.modules.onboarding.enums.BusinessCategory;
import com.rttmt.modules.onboarding.enums.ExpectedMonthlyVolume;
import com.rttmt.modules.onboarding.enums.OnboardingStatus;
import com.rttmt.modules.onboarding.enums.OnboardingStepStatus;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingDetailsRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingStepProgressRepository;
import com.rttmt.modules.onboarding.service.BusinessAddressService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.math.BigDecimal;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;

/** Transaction rollback on persistence failure. */
@SpringBootTest
class BusinessAddressRollbackTest {

    @Autowired private BusinessAddressService service;
    @Autowired private MerchantOnboardingRepository onboardingRepo;
    @Autowired private MerchantOnboardingStepProgressRepository progressRepo;

    @MockitoSpyBean private MerchantOnboardingDetailsRepository detailsRepo;

    @Test
    @DisplayName("Transaction rollback on persistence failure: no Step4 completion, no progression, no partial save")
    void rollbackOnPersistenceFailure() {
        onboardingRepo.deleteAll();
        Instant now = Instant.now();
        MerchantOnboarding app = new MerchantOnboarding();
        app.setOnboardingReference("RTTMT-ONB-RB0001");
        app.setEmail("m@example.com");
        app.setMobile("916299349073");
        app.setEmailVerifiedAt(now);
        app.setMobileVerifiedAt(now);
        app.setStatus(OnboardingStatus.DRAFT);
        app.setCurrentStage(3);
        app.setCurrentStep(4);
        app = onboardingRepo.save(app);

        MerchantOnboardingDetails d = new MerchantOnboardingDetails();
        d.setOnboarding(app);
        d.setBusinessOperatingName("X");
        d.setBusinessCategory(BusinessCategory.FINANCIAL_SERVICES_FINTECH);
        d.setBusinessSubcategory("Payment Intermediaries & Gateways");
        d.setWebsiteUrl("https://x.com");
        d.setBusinessDescription("d");
        d.setExpectedMonthlyVolume(ExpectedMonthlyVolume.TIER_1);
        d.setAverageTransactionValue(new BigDecimal("1.00"));
        detailsRepo.save(d);
        Long id = app.getId();

        doThrow(new RuntimeException("simulated persistence failure")).when(detailsRepo).save(any(MerchantOnboardingDetails.class));

        AddressRequest addr = new AddressRequest("x", null, null, "Mumbai", "Maharashtra", "400013");
        assertThatThrownBy(() -> service.saveBusinessAddress("RTTMT-ONB-RB0001", new BusinessAddressRequest(addr, addr, false)))
                .isInstanceOf(RuntimeException.class);

        MerchantOnboarding after = onboardingRepo.findById(id).orElseThrow();
        assertThat(after.getCurrentStep()).isEqualTo(4);   // not advanced
        assertThat(after.getCurrentStage()).isEqualTo(3);
        assertThat(progressRepo.findByOnboarding_IdAndStepNumber(id, 4).map(p -> p.getStepStatus()).orElse(OnboardingStepStatus.NOT_STARTED))
                .isNotEqualTo(OnboardingStepStatus.COMPLETED);   // not completed
    }
}


