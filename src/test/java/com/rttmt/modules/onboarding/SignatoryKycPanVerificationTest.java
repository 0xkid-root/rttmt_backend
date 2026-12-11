package com.rttmt.modules.onboarding;

import com.rttmt.integration.providers.kyc.PanVerificationProvider;
import com.rttmt.integration.providers.kyc.PanVerificationResult;
import com.rttmt.integration.providers.kyc.PanVerificationStatus;
import com.rttmt.modules.document.entity.MerchantOnboardingDocument;
import com.rttmt.modules.document.enums.DocumentType;
import com.rttmt.modules.document.enums.DocumentUploadStatus;
import com.rttmt.modules.document.enums.DocumentVerificationStatus;
import com.rttmt.modules.document.repository.MerchantOnboardingDocumentRepository;
import com.rttmt.modules.onboarding.entity.MerchantOnboarding;
import com.rttmt.modules.onboarding.entity.MerchantOnboardingDetails;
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
import com.rttmt.modules.onboarding.signatory.dto.response.SignatoryResponse;
import com.rttmt.modules.onboarding.signatory.service.SignatoryKycService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SignatoryKycPanVerificationTest {

    private static final String REF = "RTTMT-ONB-PAN";
    private static final String PAN = "AAACA7823K";
    private static final String NAME = "Aditya Vikram Rao";
    private static final String TEST_KEY = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=";

    @Mock private MerchantOnboardingRepository onboardingRepository;
    @Mock private MerchantOnboardingDirectorRepository directorRepository;
    @Mock private MerchantOnboardingSignatoryRepository signatoryRepository;
    @Mock private MerchantOnboardingStepProgressRepository progressRepository;
    @Mock private MerchantOnboardingDocumentRepository documentRepository;

    private PanEncryptionService panEncryptionService;

    @BeforeEach
    void setUp() { panEncryptionService = new PanEncryptionService(TEST_KEY); }

    private SignatoryKycService service(PanVerificationProvider provider) {
        return new SignatoryKycService(onboardingRepository, directorRepository, signatoryRepository,
                progressRepository, documentRepository, panEncryptionService, provider);
    }

    private MerchantOnboarding app() {
        MerchantOnboarding app = new MerchantOnboarding();
        app.setId(1L);
        app.setOnboardingReference(REF);
        app.setStatus(OnboardingStatus.DRAFT);
        app.setCurrentStep(5);
        app.setCurrentStage(4);
        app.setStepProgress(new ArrayList<>());
        return app;
    }

    private SignatoryRequest request(Long directorId, String personalPan, String fullName) {
        return new SignatoryRequest(directorId, fullName, "Director", "aditya@example.in", "919876543210", personalPan, null);
    }

    private void basicStubs(MerchantOnboarding app) {
        when(onboardingRepository.findByOnboardingReferenceForUpdate(REF)).thenReturn(Optional.of(app));
        when(signatoryRepository.findByOnboarding_Id(1L)).thenReturn(Optional.empty());
        when(documentRepository.findByOnboarding_Id(1L)).thenReturn(List.of());
    }

    private static PanVerificationResult verified(String providerName) {
        return new PanVerificationResult(PanVerificationStatus.VERIFIED, providerName, false, "safe",
                "provider-request", "provider-response", Instant.parse("2026-12-09T10:00:00Z"), "Individual");
    }

    // VERIFIED + NAME_MISMATCH + FAILED outcomes; provider called only with authorized-signatory PAN/name.
    @Test
    void providerSuccessAndNameMatching() {
        MerchantOnboarding app = app();
        basicStubs(app);
        AtomicReference<String> receivedPan = new AtomicReference<>();
        AtomicReference<String> receivedName = new AtomicReference<>();
        PanVerificationProvider provider = (pan, name) -> {
            receivedPan.set(pan);
            receivedName.set(name);
            return verified(" aditya   vikram rao ");   // case + repeated-whitespace normalization; original name retained separately
        };

        SignatoryResponse response = service(provider).saveSignatory(REF, request(null, PAN.toLowerCase(), NAME));

        assertThat(receivedPan).hasValue(PAN);
        assertThat(receivedName).hasValue(NAME);
        assertThat(response.panVerificationStatus()).isEqualTo(VerificationState.VERIFIED); // service rechecks returned name
        assertThat(response.nameDiscrepancy()).isFalse();
        assertThat(response.panVerifiedName()).isEqualTo(" aditya   vikram rao ".trim());
    }

    @Test
    void providerSuccessNameMismatchIsNotProviderFailureOrVerified() {
        MerchantOnboarding app = app();
        basicStubs(app);
        PanVerificationProvider provider = (pan, name) -> new PanVerificationResult(
                PanVerificationStatus.NAME_MISMATCH, "Aditya Vikram Raj", true, "safe",
                "req", "resp", Instant.now(), "Individual");

        SignatoryResponse response = service(provider).saveSignatory(REF, request(null, PAN, NAME));
        assertThat(response.panVerificationStatus()).isEqualTo(VerificationState.NAME_MISMATCH);
        assertThat(response.panVerificationStatus()).isNotEqualTo(VerificationState.VERIFIED);
        assertThat(response.panVerificationStatus()).isNotEqualTo(VerificationState.FAILED);
        assertThat(response.nameDiscrepancy()).isTrue();
        assertThat(response.panVerifiedName()).isEqualTo("Aditya Vikram Raj");
    }

    @Test
    void providerReturnedFailureIsSafeAndNotVerified() {
        MerchantOnboarding app = app();
        basicStubs(app);
        // Provider contract: expected provider failures are translated inside integration; this case verifies FAILED output.
        PanVerificationProvider provider = (pan, name) -> new PanVerificationResult(
                PanVerificationStatus.FAILED, null, false, "safe provider failure");

        SignatoryResponse response = service(provider).saveSignatory(REF, request(null, PAN, NAME));
        assertThat(response.panVerificationStatus()).isEqualTo(VerificationState.FAILED);
        assertThat(response.panVerifiedName()).isNull();
        assertThat(response.panVerifiedAt()).isNull();
        assertThat(response.toString()).doesNotContain(PAN);
    }

    // 4 director selected from SAME onboarding; name + DIN source is stored MerchantOnboardingDirector; no duplicate.
    @Test
    void selectedDirectorSuppliesNameAndDinWithoutDuplicatingDirector() {
        MerchantOnboarding app = app();
        MerchantOnboardingDirector director = new MerchantOnboardingDirector();
        director.setId(9L);
        director.setOnboarding(app);
        director.setFullName("Stored Legal Name");
        director.setDinNumber("12345678");
        director.setDesignation("Director");
        basicStubs(app);
        when(directorRepository.findById(9L)).thenReturn(Optional.of(director));
        AtomicReference<String> verifiedName = new AtomicReference<>();
        PanVerificationProvider provider = (pan, name) -> {
            verifiedName.set(name);
            return verified(name);
        };

        SignatoryResponse response = service(provider).saveSignatory(REF,
                request(9L, PAN, "A Different Request Name"));

        assertThat(verifiedName).hasValue("Stored Legal Name");
        assertThat(response.fullName()).isEqualTo("Stored Legal Name");
        assertThat(response.directorId()).isEqualTo(9L);
        assertThat(response.dinNumber()).isEqualTo("12345678");
        verify(directorRepository, never()).save(any(MerchantOnboardingDirector.class));
    }

    // 8 PAN replacement resets old verification; 9 encrypted at rest; 10 masked response; 11 company PAN unaffected.
    @Test
    void panReplacementResetsOldVerificationAndEncryptsOnlyPersonalPan() {
        MerchantOnboarding app = app();
        byte[] originalCompanyPan = new byte[]{1, 2, 3, 4, 5};
        MerchantOnboardingDetails details = new MerchantOnboardingDetails();
        details.setOnboarding(app);
        details.setCompanyPanEncrypted(originalCompanyPan.clone());
        app.setDetails(details);

        MerchantOnboardingSignatory existing = new MerchantOnboardingSignatory();
        existing.setOnboarding(app);
        existing.setFullName(NAME);
        existing.setDesignation("Director");
        existing.setEmail("old@example.in");
        existing.setMobileNumber("919876543210");
        existing.setPanNumberEncrypted(panEncryptionService.encrypt("ABCDE1234F"));
        existing.setPanVerificationStatus(VerificationState.VERIFIED);
        existing.setPanVerifiedName("Old Verified Name");
        existing.setNameDiscrepancy(true);
        existing.setPanProviderRequestId("old-request");
        existing.setPanProviderResponseId("old-response");
        existing.setPanVerifiedAt(Instant.parse("2020-01-01T00:00:00Z"));
        existing.setPanProviderType("OldType");
        existing.setVerifiedAt(Instant.parse("2020-01-01T00:00:00Z"));
        byte[] previousEncryptedPan = existing.getPanNumberEncrypted().clone();

        when(onboardingRepository.findByOnboardingReferenceForUpdate(REF)).thenReturn(Optional.of(app));
        when(signatoryRepository.findByOnboarding_Id(1L)).thenReturn(Optional.of(existing));
        when(documentRepository.findByOnboarding_Id(1L)).thenReturn(List.of());
        PanVerificationProvider failedProvider = (pan, name) -> new PanVerificationResult(
                PanVerificationStatus.FAILED, null, false, "provider failed safely");

        byte[] companyPanBefore = app.getDetails().getCompanyPanEncrypted().clone();
        SignatoryResponse response = service(failedProvider).saveSignatory(REF, request(null, PAN, NAME));
        byte[] newEncryptedPan = existing.getPanNumberEncrypted();

        assertThat(newEncryptedPan).isNotNull().isNotEmpty();
        assertThat(newEncryptedPan).isNotEqualTo(previousEncryptedPan);             // old encrypted PAN not retained
        assertThat(panEncryptionService.decrypt(newEncryptedPan)).isEqualTo(PAN);    // replacement plaintext, encrypted at rest
        assertThat(new String(newEncryptedPan, StandardCharsets.UTF_8)).doesNotContain(PAN);
        assertThat(panEncryptionService.decrypt(newEncryptedPan)).isNotEqualTo("ABCDE1234F"); // replacement value
        assertThat(existing.getPanVerificationStatus()).isEqualTo(VerificationState.FAILED);
        assertThat(existing.getPanVerificationStatus()).isNotEqualTo(VerificationState.VERIFIED);
        assertThat(existing.getPanVerifiedName()).isNull();
        assertThat(existing.isNameDiscrepancy()).isFalse();
        assertThat(existing.getPanProviderRequestId()).isNull();
        assertThat(existing.getPanProviderResponseId()).isNull();
        assertThat(existing.getPanVerifiedAt()).isNull();
        assertThat(existing.getPanProviderType()).isNull();
        assertThat(existing.getVerifiedAt()).isNull();
        assertThat(response.panMasked()).isEqualTo("XXXXXXXXX");
        assertThat(response.panMasked()).doesNotContain(PAN);
        assertThat(response.toString()).doesNotContain(PAN);
        assertThat(app.getDetails().getCompanyPanEncrypted()).isEqualTo(companyPanBefore); // company PAN untouched
        assertThat(app.getDetails().getCompanyPanEncrypted()).containsExactly(originalCompanyPan);
    }

    @Test
    void providerVerificationMetadataIsPersistedAndOriginalNameIsNotOverwritten() {
        MerchantOnboarding app = app();
        basicStubs(app);
        Instant verifiedAt = Instant.parse("2026-12-09T11:12:13Z");
        PanVerificationProvider provider = (pan, name) -> new PanVerificationResult(
                PanVerificationStatus.VERIFIED, NAME, false, "safe", "request-id", "response-id", verifiedAt, "Individual");

        SignatoryResponse response = service(provider).saveSignatory(REF, request(null, PAN, NAME));
        // Capture actual saved object passed by service; `basicStubs` initially returns empty but service saves it.
        org.mockito.ArgumentCaptor<MerchantOnboardingSignatory> captor =
                org.mockito.ArgumentCaptor.forClass(MerchantOnboardingSignatory.class);
        verify(signatoryRepository, org.mockito.Mockito.atLeastOnce()).save(captor.capture());
        MerchantOnboardingSignatory saved = captor.getValue();
        assertThat(saved.getPanProviderRequestId()).isEqualTo("request-id");
        assertThat(saved.getPanProviderResponseId()).isEqualTo("response-id");
        assertThat(saved.getPanVerifiedAt()).isEqualTo(verifiedAt);
        assertThat(saved.getPanProviderType()).isEqualTo("Individual");
        assertThat(saved.getFullName()).isEqualTo(NAME);
        assertThat(saved.getPanVerifiedName()).isEqualTo(NAME); // provider name separate; original merchant name not changed
        assertThat(response.panVerificationStatus()).isEqualTo(VerificationState.VERIFIED);
    }

    @Test
    void aggregateKycRequiresVerifiedPanAndCompleteUploadsButNotAadhaarReview() {
        for (VerificationState panStatus : java.util.Arrays.asList(VerificationState.VERIFIED,
                VerificationState.UNAVAILABLE, VerificationState.PENDING, VerificationState.NAME_MISMATCH,
                VerificationState.FAILED, null)) {
            MerchantOnboarding app = app();
            MerchantOnboardingSignatory signatory = completeSignatory(app, panStatus);
            when(documentRepository.findByOnboarding_Id(1L)).thenReturn(requiredDocuments(app, signatory));
            when(signatoryRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

            service((pan, name) -> verified(name)).refreshKycAndProgress(app, signatory);

            assertThat(signatory.getKycStatus()).as("aggregate for PAN %s", panStatus)
                    .isEqualTo(panStatus == VerificationState.VERIFIED ? VerificationState.VERIFIED : VerificationState.PENDING);
            if (panStatus == VerificationState.VERIFIED) {
                assertThat(signatory.getVerifiedAt()).as("aggregate verifiedAt for PAN %s", panStatus).isNotNull();
            } else {
                assertThat(signatory.getVerifiedAt()).as("aggregate verifiedAt for PAN %s", panStatus).isNull();
            }
            // Step 5 form completeness remains separate from provider KYC and manual review.
            assertThat(app.getStepProgress().get(0).getStepStatus())
                    .isEqualTo(panStatus == null || panStatus == VerificationState.FAILED
                            ? OnboardingStepStatus.IN_PROGRESS : OnboardingStepStatus.COMPLETED);
        }
    }

    @Test
    void completeDocumentsWithoutPanAndWithoutManualApprovalAreNotVerifiedKyc() {
        MerchantOnboarding app = app();
        MerchantOnboardingSignatory signatory = completeSignatory(app, VerificationState.UNAVAILABLE);
        signatory.setPanNumberEncrypted(null);
        when(documentRepository.findByOnboarding_Id(1L)).thenReturn(requiredDocuments(app, signatory));
        when(signatoryRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        service((pan, name) -> verified(name)).refreshKycAndProgress(app, signatory);

        assertThat(signatory.getKycStatus()).isEqualTo(VerificationState.PENDING);
        assertThat(signatory.getVerifiedAt()).isNull();
    }

    private MerchantOnboardingSignatory completeSignatory(MerchantOnboarding app, VerificationState panStatus) {
        MerchantOnboardingSignatory signatory = new MerchantOnboardingSignatory();
        signatory.setId(7L);
        signatory.setOnboarding(app);
        signatory.setFullName(NAME);
        signatory.setDesignation("Director");
        signatory.setEmail("aditya@example.in");
        signatory.setMobileNumber("919876543210");
        signatory.setPanNumberEncrypted(new byte[]{1});
        signatory.setPanVerificationStatus(panStatus);
        signatory.setAadhaarVerificationStatus(VerificationState.UNAVAILABLE);
        signatory.setKycStatus(VerificationState.NOT_STARTED);
        return signatory;
    }

    private List<MerchantOnboardingDocument> requiredDocuments(MerchantOnboarding app,
                                                                MerchantOnboardingSignatory signatory) {
        return java.util.Arrays.stream(DocumentType.SIGNATORY_KYC_TYPES).map(type -> {
            MerchantOnboardingDocument doc = new MerchantOnboardingDocument();
            doc.setOnboarding(app);
            doc.setSignatory(signatory);
            doc.setDocumentType(type.name());
            doc.setUploadStatus(DocumentUploadStatus.UPLOADED);
            // Upload completeness is independent from manual review state.
            doc.setVerificationStatus(DocumentVerificationStatus.UNAVAILABLE);
            return doc;
        }).toList();
    }
}
