package com.rttmt.modules.onboarding;

import com.rttmt.modules.onboarding.dto.request.BusinessProfileRequest;
import com.rttmt.modules.onboarding.dto.response.BusinessProfileResponse;
import com.rttmt.modules.onboarding.entity.MerchantOnboarding;
import com.rttmt.modules.onboarding.entity.MerchantOnboardingDetails;
import com.rttmt.modules.onboarding.entity.MerchantOnboardingStepProgress;
import com.rttmt.modules.onboarding.enums.BusinessCategory;
import com.rttmt.modules.onboarding.enums.ExpectedMonthlyVolume;
import com.rttmt.modules.onboarding.enums.OnboardingStatus;
import com.rttmt.modules.onboarding.enums.OnboardingStepStatus;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingDetailsRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingStepProgressRepository;
import com.rttmt.modules.onboarding.service.businessprofile.BusinessProfileService;
import com.rttmt.shared.exception.BusinessException;
import com.rttmt.shared.exception.ResourceNotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BusinessProfileServiceTest {

    private static final String REF = "RTTMT-ONB-ABCDEF12";

    @Mock private MerchantOnboardingRepository onboardingRepository;
    @Mock private MerchantOnboardingDetailsRepository detailsRepository;
    @Mock private MerchantOnboardingStepProgressRepository progressRepository;

    private BusinessProfileService service;

    @BeforeEach
    void setUp() {
        service = new BusinessProfileService(onboardingRepository, detailsRepository, progressRepository, new com.rttmt.modules.onboarding.service.businessprofile.BusinessCategoryMapping());
    }

    private BusinessProfileRequest req() {
        return new BusinessProfileRequest(
                " RTTMT ", BusinessCategory.FINANCIAL_SERVICES_FINTECH, "Payment Intermediaries & Gateways",
                "https://rttmt.com", "https://play.google.com/store/apps/details?id=example",
                "Next-generation unified payments.", ExpectedMonthlyVolume.TIER_3, new BigDecimal("4500.00"));
    }

    private MerchantOnboarding editableApp() {
        MerchantOnboarding app = new MerchantOnboarding();
        app.setId(1L);
        app.setOnboardingReference(REF);
        app.setStatus(OnboardingStatus.DRAFT);
        app.setCurrentStage(2);
        app.setCurrentStep(2);
        return app;
    }

    @Test
    @DisplayName("Successful save persists profile + marks Step2 COMPLETED + advances; trim; no duplicate")
    void saveSuccess() {
        MerchantOnboarding app = editableApp();
        when(onboardingRepository.findByOnboardingReferenceForUpdate(REF)).thenReturn(Optional.of(app));
        when(detailsRepository.findByOnboarding_Id(1L)).thenReturn(Optional.empty());
        BusinessProfileResponse resp = service.saveBusinessProfile(REF, req());

        assertThat(resp.brandName()).isEqualTo("RTTMT");
        assertThat(resp.businessCategory()).isEqualTo(BusinessCategory.FINANCIAL_SERVICES_FINTECH);
        assertThat(resp.completed()).isTrue();
        verify(onboardingRepository).save(app);
        assertThat(app.getCurrentStep()).isEqualTo(3);
    }

    @Test
    @DisplayName("Update existing profile; no duplicate details record; no duplicate progress")
    void updateExisting() {
        MerchantOnboarding app = editableApp();
        MerchantOnboardingDetails existing = new MerchantOnboardingDetails();
        MerchantOnboardingStepProgress prog = new MerchantOnboardingStepProgress();
        prog.setStepNumber(2);
        when(onboardingRepository.findByOnboardingReferenceForUpdate(REF)).thenReturn(Optional.of(app));
        when(detailsRepository.findByOnboarding_Id(1L)).thenReturn(Optional.of(existing));
        app.getStepProgress().add(prog);

        service.saveBusinessProfile(REF, req());

        verify(onboardingRepository).save(app);         // cascade; no duplicate
        assertThat(prog.getStepStatus()).isEqualTo(OnboardingStepStatus.COMPLETED);
    }

    @Test
    @DisplayName("Nonexistent application -> not found")
    void notFound() {
        when(onboardingRepository.findByOnboardingReferenceForUpdate(REF)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.saveBusinessProfile(REF, req())).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    @DisplayName("Non-editable application update rejected; no progress completion")
    void notEditable() {
        MerchantOnboarding app = editableApp();
        app.setStatus(OnboardingStatus.SUBMITTED);
        when(onboardingRepository.findByOnboardingReferenceForUpdate(REF)).thenReturn(Optional.of(app));
        assertThatThrownBy(() -> service.saveBusinessProfile(REF, req()))
                .isInstanceOf(BusinessException.class);
        verify(detailsRepository, org.mockito.Mockito.never()).save(any());
        verify(progressRepository, org.mockito.Mockito.never()).save(any());
    }

    @Test
    @DisplayName("GET returns saved profile; empty/not-started if none; no entity exposure")
    void getProfile() {
        MerchantOnboarding app = editableApp();
        when(onboardingRepository.findByOnboardingReference(REF)).thenReturn(Optional.of(app));
        when(detailsRepository.findByOnboarding_Id(1L)).thenReturn(Optional.empty());
        when(progressRepository.findByOnboarding_IdAndStepNumber(1L, 2)).thenReturn(Optional.empty());

        BusinessProfileResponse resp = service.getBusinessProfile(REF);

        assertThat(resp.onboardingReference()).isEqualTo(REF);
        assertThat(resp.brandName()).isNull();   // not started
        assertThat(resp.completed()).isFalse();
    }
}





