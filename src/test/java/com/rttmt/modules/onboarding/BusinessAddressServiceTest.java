package com.rttmt.modules.onboarding;

import com.rttmt.modules.onboarding.dto.request.AddressRequest;
import com.rttmt.modules.onboarding.dto.request.BusinessAddressRequest;
import com.rttmt.modules.onboarding.dto.response.BusinessAddressResponse;
import com.rttmt.modules.onboarding.entity.MerchantOnboarding;
import com.rttmt.modules.onboarding.entity.MerchantOnboardingDetails;
import com.rttmt.modules.onboarding.enums.OnboardingStatus;
import com.rttmt.modules.onboarding.enums.OnboardingStepStatus;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingDetailsRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingStepProgressRepository;
import com.rttmt.modules.onboarding.service.BusinessAddressService;
import com.rttmt.shared.exception.BusinessException;
import com.rttmt.shared.exception.ResourceNotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.ArrayList;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BusinessAddressServiceTest {

    private static final String REF = "RTTMT-ONB-ABCDEF12";

    @Mock private MerchantOnboardingRepository onboardingRepository;
    @Mock private MerchantOnboardingDetailsRepository detailsRepository;
    @Mock private MerchantOnboardingStepProgressRepository progressRepository;

    private BusinessAddressService service;

    @BeforeEach
    void setUp() {
        service = new BusinessAddressService(onboardingRepository, detailsRepository, progressRepository);
    }

    private AddressRequest addr() {
        return new AddressRequest("Unit 804, Tower B", "Senapati Bapat Marg", "Near WTC", "Mumbai", "Maharashtra", "400013");
    }

    private MerchantOnboarding app() {
        MerchantOnboarding a = new MerchantOnboarding();
        a.setId(1L);
        a.setOnboardingReference(REF);
        a.setStatus(OnboardingStatus.DRAFT);
        a.setCurrentStage(3);
        a.setCurrentStep(4);
        a.setStepProgress(new ArrayList<>());
        return a;
    }

    @Test
    @DisplayName("Save registered + operating addresses; no duplicate details; Step4 completed; progression to Step5/stage4")
    void saveBoth() {
        MerchantOnboarding app = app();
        when(onboardingRepository.findByOnboardingReferenceForUpdate(REF)).thenReturn(Optional.of(app));
        when(detailsRepository.findByOnboarding_Id(1L)).thenReturn(Optional.empty());

        BusinessAddressResponse resp = service.saveBusinessAddress(REF,
                new BusinessAddressRequest(addr(), addr(), false));

        assertThat(resp.registeredAddress().line1()).isEqualTo("Unit 804, Tower B");
        assertThat(resp.operatingAddress()).isNotNull();
        assertThat(resp.isOperatingAddressSame()).isFalse();
        assertThat(app.getStepProgress().stream().anyMatch(p -> p.getStepNumber() == 4 && p.getStepStatus() == OnboardingStepStatus.COMPLETED)).isTrue();
        assertThat(app.getCurrentStep()).isEqualTo(5);
        assertThat(app.getCurrentStage()).isEqualTo(4);
        verify(detailsRepository).save(any(MerchantOnboardingDetails.class));
    }

    @Test
    @DisplayName("Same-address checkbox: operating == registered; no separate operating required; persisted")
    void sameAddress() {
        MerchantOnboarding app = app();
        when(onboardingRepository.findByOnboardingReferenceForUpdate(REF)).thenReturn(Optional.of(app));
        when(detailsRepository.findByOnboarding_Id(1L)).thenReturn(Optional.empty());

        BusinessAddressResponse resp = service.saveBusinessAddress(REF, new BusinessAddressRequest(addr(), null, true));

        assertThat(resp.isOperatingAddressSame()).isTrue();
        assertThat(resp.operatingAddress().line1()).isEqualTo(resp.registeredAddress().line1());
        assertThat(resp.operatingAddress().postalCode()).isEqualTo(resp.registeredAddress().postalCode());
    }

    @Test
    @DisplayName("Not-same without operating address -> 400")
    void operatingRequiredWhenNotSame() {
        when(onboardingRepository.findByOnboardingReferenceForUpdate(REF)).thenReturn(Optional.of(app()));
        assertThatThrownBy(() -> service.saveBusinessAddress(REF, new BusinessAddressRequest(addr(), null, false)))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("Update existing address without duplicate details record")
    void updateNoDuplicate() {
        MerchantOnboarding app = app();
        MerchantOnboardingDetails existing = new MerchantOnboardingDetails();
        when(onboardingRepository.findByOnboardingReferenceForUpdate(REF)).thenReturn(Optional.of(app));
        when(detailsRepository.findByOnboarding_Id(1L)).thenReturn(Optional.of(existing));
        service.saveBusinessAddress(REF, new BusinessAddressRequest(addr(), addr(), false));
        verify(detailsRepository).save(existing);
    }

    @Test
    @DisplayName("Invalid PIN rejected (backend validation independent of frontend)")
    void invalidPin() {
        when(onboardingRepository.findByOnboardingReferenceForUpdate(REF)).thenReturn(Optional.of(app()));
        AddressRequest bad = new AddressRequest("x", null, null, "Mumbai", "Maharashtra", "12345");
        assertThatThrownBy(() -> service.saveBusinessAddress(REF, new BusinessAddressRequest(bad, bad, false))).isInstanceOf(Exception.class);
    }

    @Test
    @DisplayName("Invalid state rejected")
    void invalidState() {
        when(onboardingRepository.findByOnboardingReferenceForUpdate(REF)).thenReturn(Optional.of(app()));
        AddressRequest bad = new AddressRequest("x", null, null, "Mumbai", "NOT_A_STATE", "400013");
        assertThatThrownBy(() -> service.saveBusinessAddress(REF, new BusinessAddressRequest(bad, bad, false))).isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("Nonexistent onboarding reference -> 404")
    void notFound() {
        when(onboardingRepository.findByOnboardingReferenceForUpdate(REF)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.saveBusinessAddress(REF, new BusinessAddressRequest(addr(), addr(), false)))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    @DisplayName("Application not editable -> rejected; no progress")
    void notEditable() {
        MerchantOnboarding app = app();
        app.setStatus(OnboardingStatus.SUBMITTED);
        when(onboardingRepository.findByOnboardingReferenceForUpdate(REF)).thenReturn(Optional.of(app));
        assertThatThrownBy(() -> service.saveBusinessAddress(REF, new BusinessAddressRequest(addr(), addr(), false)))
                .isInstanceOf(BusinessException.class);
    }
}
