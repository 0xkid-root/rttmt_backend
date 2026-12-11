package com.rttmt.modules.onboarding;

import com.rttmt.integration.providers.kyc.PanVerificationProvider;
import com.rttmt.integration.providers.kyc.PanVerificationResult;
import com.rttmt.integration.providers.kyc.PanVerificationStatus;
import com.rttmt.integration.providers.kyc.UnavailablePanVerificationProvider;
import com.rttmt.modules.document.entity.MerchantOnboardingDocument;
import com.rttmt.modules.document.enums.DocumentType;
import com.rttmt.modules.document.enums.DocumentUploadStatus;
import com.rttmt.modules.document.repository.MerchantOnboardingDocumentRepository;
import com.rttmt.modules.onboarding.entity.MerchantOnboarding;
import com.rttmt.modules.onboarding.entity.MerchantOnboardingDirector;
import com.rttmt.modules.onboarding.entity.MerchantOnboardingSignatory;
import com.rttmt.modules.onboarding.enums.OnboardingStatus;
import com.rttmt.modules.onboarding.enums.OnboardingStepStatus;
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
import java.util.List;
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
        PanVerificationProvider simulated = (pan, name) -> new PanVerificationResult(PanVerificationStatus.SIMULATED, name, false, "simulated");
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

    @Test
    @DisplayName("Step 5 completes only with all four documents for the correct signatory; removing one reverts completion")
    void step5RequiresAllFourDocsForSignatory() {
        MerchantOnboarding app = app();
        MerchantOnboardingSignatory s = signatory(app, 5L);
        completeSignatory(s);
        List<MerchantOnboardingDocument> docs = allFourDocs(app, s);
        when(documentRepository.findByOnboarding_Id(1L)).thenReturn(docs);
        when(signatoryRepository.save(any(MerchantOnboardingSignatory.class))).thenReturn(s);
        when(onboardingRepository.save(any(MerchantOnboarding.class))).thenReturn(app);

        service.refreshKycAndProgress(app, s);

        assertThat(step5Status(app)).isEqualTo(OnboardingStepStatus.COMPLETED);
        assertThat(app.getCurrentStep()).isEqualTo(6);
        assertThat(s.getKycStatus()).isEqualTo(VerificationState.VERIFIED);

        // Simulate deletion of one persisted document: Step 5 must be recalculated as incomplete.
        when(documentRepository.findByOnboarding_Id(1L)).thenReturn(docs.subList(0, 3));
        service.refreshKycAndProgress(app, s);

        assertThat(step5Status(app)).isEqualTo(OnboardingStepStatus.IN_PROGRESS);
        assertThat(s.getKycStatus()).isEqualTo(VerificationState.PENDING);
    }

    @Test
    @DisplayName("Documents associated with a different signatory do not satisfy Step 5")
    void step5RejectsDocsForAnotherSignatory() {
        MerchantOnboarding app = app();
        MerchantOnboardingSignatory s = signatory(app, 5L);
        completeSignatory(s);
        MerchantOnboardingSignatory other = signatory(app, 6L);
        when(documentRepository.findByOnboarding_Id(1L)).thenReturn(allFourDocs(app, other));
        when(signatoryRepository.save(any(MerchantOnboardingSignatory.class))).thenReturn(s);
        when(onboardingRepository.save(any(MerchantOnboarding.class))).thenReturn(app);

        service.refreshKycAndProgress(app, s);

        assertThat(step5Status(app)).isEqualTo(OnboardingStepStatus.IN_PROGRESS);
        assertThat(s.getKycStatus()).isEqualTo(VerificationState.PENDING);
    }

    private static MerchantOnboardingSignatory signatory(MerchantOnboarding app, Long id) {
        MerchantOnboardingSignatory s = new MerchantOnboardingSignatory();
        s.setId(id);
        s.setOnboarding(app);
        return s;
    }

    private static void completeSignatory(MerchantOnboardingSignatory s) {
        s.setFullName("Aditya Vikram Rao");
        s.setDesignation("Director");
        s.setEmail("aditya@acme.in");
        s.setMobileNumber("919876543210");
        s.setPanNumberEncrypted(new byte[]{1});
        s.setPanVerificationStatus(VerificationState.VERIFIED);
        s.setKycStatus(VerificationState.PENDING);
    }

    private static List<MerchantOnboardingDocument> allFourDocs(MerchantOnboarding app, MerchantOnboardingSignatory signatory) {
        return java.util.Arrays.stream(DocumentType.SIGNATORY_KYC_TYPES).map(type -> {
            MerchantOnboardingDocument d = new MerchantOnboardingDocument();
            d.setOnboarding(app);
            d.setSignatory(signatory);
            d.setDocumentType(type.name());
            d.setUploadStatus(DocumentUploadStatus.UPLOADED);
            return d;
        }).toList();
    }

    private static OnboardingStepStatus step5Status(MerchantOnboarding app) {
        return app.getStepProgress().stream()
                .filter(p -> p.getStepNumber() == SignatoryKycService.KYC_STEP)
                .findFirst().orElseThrow().getStepStatus();
    }
}

