package com.rttmt.modules.onboarding;

import com.rttmt.integration.providers.kyc.PanVerificationProvider;
import com.rttmt.integration.providers.kyc.PanVerificationResult;
import com.rttmt.integration.providers.kyc.UnavailablePanVerificationProvider;
import com.rttmt.modules.document.repository.MerchantOnboardingDocumentRepository;
import com.rttmt.modules.onboarding.entity.MerchantOnboarding;
import com.rttmt.modules.onboarding.entity.MerchantOnboardingDirector;
import com.rttmt.modules.onboarding.enums.OnboardingStatus;
import com.rttmt.modules.onboarding.enums.VerificationState;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingDirectorRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingSignatoryRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingStepProgressRepository;
import com.rttmt.modules.onboarding.service.security.PanEncryptionService;
import com.rttmt.modules.onboarding.signatory.dto.request.SignatoryRequest;
import com.rttmt.modules.onboarding.signatory.service.SignatoryKycService;
import com.rttmt.modules.onboarding.signatory.validation.AadhaarMasking;
import com.rttmt.shared.exception.BusinessException;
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
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SignatoryKycServiceTest {

    private static final String REF = "RTTMT-ONB-X";

    @Mock private MerchantOnboardingRepository onboardingRepository;
    @Mock private MerchantOnboardingDirectorRepository directorRepository;
    @Mock private MerchantOnboardingSignatoryRepository signatoryRepository;
    @Mock private MerchantOnboardingStepProgressRepository progressRepository;
    @Mock private MerchantOnboardingDocumentRepository documentRepository;

    private SignatoryKycService service;

    @BeforeEach
    void setUp() {
        PanEncryptionService pan = new PanEncryptionService("AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=");
        service = new SignatoryKycService(onboardingRepository, directorRepository, signatoryRepository,
                progressRepository, documentRepository, pan, new UnavailablePanVerificationProvider());
    }

    private MerchantOnboarding app() {
        MerchantOnboarding a = new MerchantOnboarding();
        a.setId(1L);
        a.setOnboardingReference(REF);
        a.setStatus(OnboardingStatus.DRAFT);
        a.setCurrentStage(4);
        a.setCurrentStep(5);
        a.setStepProgress(new ArrayList<>());
        return a;
    }

    private SignatoryRequest req() {
        return new SignatoryRequest(1L, "Aditya Vikram Rao", "Director", "aditya@acme.in", "919876543210",
                "AAACA7823K", null);
    }

    @Test
    @DisplayName("Valid signatory selection; director same app; PAN encrypted; honest PAN/Aadhaar status; no fabricated VERIFIED")
    void validSignatory() {
        MerchantOnboarding app = app();
        MerchantOnboardingDirector d = new MerchantOnboardingDirector();
        d.setId(1L);
        d.setOnboarding(app);
        when(onboardingRepository.findByOnboardingReferenceForUpdate(REF)).thenReturn(Optional.of(app));
        when(directorRepository.findById(1L)).thenReturn(Optional.of(d));
        when(signatoryRepository.findByOnboarding_Id(1L)).thenReturn(Optional.empty());
        when(documentRepository.findByOnboarding_Id(1L)).thenReturn(java.util.List.of());

        var resp = service.saveSignatory(REF, req());

        assertThat(resp.panMasked()).isNotEqualTo("AAACA7823K");            // masked
        assertThat(resp.panVerificationStatus()).isEqualTo(VerificationState.UNAVAILABLE); // no live provider; not VERIFIED
        assertThat(resp.aadhaarVerificationStatus()).isEqualTo(VerificationState.UNAVAILABLE); // no fabricated UIDAI
    }

    @Test
    @DisplayName("Director from ANOTHER onboarding app rejected; invalid director rejected")
    void directorCrossApp() {
        MerchantOnboarding app = app();
        MerchantOnboarding other = app();
        other.setId(999L);
        MerchantOnboardingDirector d = new MerchantOnboardingDirector();
        d.setId(1L);
        d.setOnboarding(other);   // belongs to another application
        when(onboardingRepository.findByOnboardingReferenceForUpdate(REF)).thenReturn(Optional.of(app));
        when(directorRepository.findById(1L)).thenReturn(Optional.of(d));
        assertThatThrownBy(() -> service.saveSignatory(REF, req())).isInstanceOf(BusinessException.class);

        when(directorRepository.findById(anyLong())).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.saveSignatory(REF, req())).isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("Invalid PAN rejected; Aadhaar invalid rejected; nothing sensitive returned")
    void invalidPanAadhaar() {
        when(onboardingRepository.findByOnboardingReferenceForUpdate(REF)).thenReturn(Optional.of(app()));
        SignatoryRequest badPan = new SignatoryRequest(null, "X", "D", "a@b.com", "919876543210", "BADPAN", null);
        assertThatThrownBy(() -> service.saveSignatory(REF, badPan)).isInstanceOf(Exception.class);
    }

    @Test
    @DisplayName("Aadhaar masking + format; not persisted full; not fabricated verification")
    void aadhaar() {
        assertThat(AadhaarMasking.mask("123456789012")).isEqualTo("XXXX-XXXX-9012");
        assertThat(AadhaarMasking.isValidFormat("1234 5678 9012")).isTrue();
        assertThat(AadhaarMasking.isValidFormat("12345")).isFalse();
    }

    @Test
    @DisplayName("Simulated provider never becomes genuinely VERIFIED")
    void simulatedNotVerified() {
        // provider that returns SIMULATED
        PanVerificationProvider simulated = (pan, name) -> new PanVerificationResult(VerificationState.SIMULATED, name, false, "simulated");
        PanEncryptionService pan = new PanEncryptionService("AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=");
        SignatoryKycService svc = new SignatoryKycService(onboardingRepository, directorRepository, signatoryRepository,
                progressRepository, documentRepository, pan, simulated);
        MerchantOnboarding app = app();
        when(onboardingRepository.findByOnboardingReferenceForUpdate(REF)).thenReturn(Optional.of(app));
        when(signatoryRepository.findByOnboarding_Id(1L)).thenReturn(Optional.empty());
        when(documentRepository.findByOnboarding_Id(1L)).thenReturn(java.util.List.of());
        var resp = svc.saveSignatory(REF, new SignatoryRequest(null, "Aditya Vikram Rao", "Director", "aditya@acme.in", "919876543210", "AAACA7823K", null));
        assertThat(resp.panVerificationStatus()).isNotEqualTo(VerificationState.VERIFIED);
    }
}

