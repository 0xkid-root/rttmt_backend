package com.rttmt.modules.onboarding;

import com.rttmt.integration.providers.company.CompanyVerificationProvider;
import com.rttmt.integration.providers.company.CompanyVerificationResult;
import com.rttmt.modules.onboarding.dto.request.CompanyDetailsRequest;
import com.rttmt.modules.onboarding.dto.response.CompanyDetailsResponse;
import com.rttmt.modules.onboarding.entity.MerchantOnboarding;
import com.rttmt.modules.onboarding.entity.MerchantOnboardingDetails;
import com.rttmt.modules.onboarding.entity.MerchantOnboardingDirector;
import com.rttmt.modules.onboarding.enums.BusinessEntityType;
import com.rttmt.modules.onboarding.enums.OnboardingStatus;
import com.rttmt.modules.onboarding.enums.OnboardingStepStatus;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingDetailsRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingDirectorRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingStepProgressRepository;
import com.rttmt.modules.onboarding.service.validation.CinValidator;
import com.rttmt.modules.onboarding.service.companydetails.CompanyDetailsService;
import com.rttmt.modules.onboarding.service.security.PanEncryptionService;
import com.rttmt.shared.exception.BusinessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CompanyDetailsServiceTest {

    private static final String REF = "RTTMT-ONB-ABCDEF12";
    private static final String VALID_CIN = "U72900MH2021PTC358912";
    private static final String VALID_PAN = "AAACA7823K";

    @Mock private MerchantOnboardingRepository onboardingRepository;
    @Mock private MerchantOnboardingDetailsRepository detailsRepository;
    @Mock private com.rttmt.modules.onboarding.repository.MerchantOnboardingStepProgressRepository progressRepository;
    @Mock private MerchantOnboardingDirectorRepository directorRepository;
    @Mock private CompanyVerificationProvider companyVerificationProvider;
    @Mock private org.springframework.transaction.PlatformTransactionManager transactionManager;

    private CompanyDetailsService service;

    @BeforeEach
    void setUp() {
        // real encryption with test key
        PanEncryptionService pan = new PanEncryptionService("AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=");
        org.mockito.Mockito.lenient().when(transactionManager.getTransaction(org.mockito.ArgumentMatchers.any())).thenReturn(org.mockito.Mockito.mock(org.springframework.transaction.TransactionStatus.class));
        service = new CompanyDetailsService(onboardingRepository, detailsRepository, progressRepository,
                directorRepository, companyVerificationProvider, pan, transactionManager);
    }

    private MerchantOnboarding app() {
        MerchantOnboarding a = new MerchantOnboarding();
        a.setId(1L);
        a.setOnboardingReference(REF);
        a.setStatus(OnboardingStatus.DRAFT);
        a.setCurrentStage(3);
        a.setCurrentStep(3);
        a.setStepProgress(new ArrayList<>());
        return a;
    }

    private CompanyDetailsRequest req() {
        return new CompanyDetailsRequest(BusinessEntityType.PRIVATE_LIMITED, VALID_CIN, "RTTMT Technologies Private Limited",
                LocalDate.of(2021, 4, 14), VALID_PAN, "27AAACA7823K1Z5");
    }

    @Test
    @DisplayName("Valid company details saved; PAN encrypted at rest + masked; Step3 completed; advance; no duplicate")
    void saveSuccess() {
        MerchantOnboarding app = app();
        when(onboardingRepository.findByOnboardingReferenceForUpdate(REF)).thenReturn(Optional.of(app));
        when(detailsRepository.findByOnboarding_Id(1L)).thenReturn(Optional.empty());

        CompanyDetailsResponse resp = service.saveCompanyDetails(REF, req());

        assertThat(resp.legalEntityName()).isEqualTo("RTTMT Technologies Private Limited");
        assertThat(resp.entityType()).isEqualTo(BusinessEntityType.PRIVATE_LIMITED);
        assertThat(resp.cinNumber()).isEqualTo(VALID_CIN);
        assertThat(resp.companyPanMasked()).isNotEqualTo(VALID_PAN);   // masked
        assertThat(resp.companyPanMasked()).doesNotContain("7823");    // not full PAN
        assertThat(app.getStepProgress().stream().anyMatch(p -> p.getStepNumber() == 3 && p.getStepStatus() == OnboardingStepStatus.COMPLETED)).isTrue();
        assertThat(app.getCurrentStep()).isEqualTo(4);
        assertThat(app.getCurrentStage()).isEqualTo(3); // Step4 is stage 3 per architecture
    }

    @Test
    @DisplayName("PUT preserves pending GSTIN verification when final GSTIN matches")
    void putPreservesMatchingGstinVerification() {
        MerchantOnboarding app = app();
        MerchantOnboardingDetails details = new MerchantOnboardingDetails();
        details.setOnboarding(app);
        details.setCinNumber(VALID_CIN);
        details.setGstin("27AAACA7823K1Z5");
        details.setGstinVerifiedGstin("27AAACA7823K1Z5");
        details.setGstinVerificationStatus(com.rttmt.modules.onboarding.enums.RegistryVerificationStatus.VERIFIED);
        details.setGstinVerificationReference("gst-verify-id");
        details.setRegistryVerificationStatus(com.rttmt.modules.onboarding.enums.RegistryVerificationStatus.VERIFIED);
        details.setRegistryVerificationReference("cin-verify-id");

        when(onboardingRepository.findByOnboardingReferenceForUpdate(REF)).thenReturn(Optional.of(app));
        when(detailsRepository.findByOnboarding_Id(1L)).thenReturn(Optional.of(details));

        CompanyDetailsResponse response = service.saveCompanyDetails(REF, req());

        assertThat(details.getGstinVerificationStatus())
                .isEqualTo(com.rttmt.modules.onboarding.enums.RegistryVerificationStatus.VERIFIED);
        assertThat(details.getGstinVerifiedGstin()).isEqualTo("27AAACA7823K1Z5");
        assertThat(details.getGstinVerificationReference()).isEqualTo("gst-verify-id");
        assertThat(details.getRegistryVerificationStatus())
                .isEqualTo(com.rttmt.modules.onboarding.enums.RegistryVerificationStatus.VERIFIED);
        assertThat(details.getRegistryVerificationReference()).isEqualTo("cin-verify-id");
        assertThat(response.gstinDetails()).isNotNull();
        assertThat(response.gstinDetails().gstin()).isEqualTo("27AAACA7823K1Z5");
        assertThat(response.gstinDetails().verificationStatus()).isEqualTo(com.rttmt.modules.onboarding.enums.RegistryVerificationStatus.VERIFIED);
    }

    @Test
    @DisplayName("PUT invalidates GSTIN verification when final GSTIN changes")
    void putInvalidatesChangedGstinVerification() {
        MerchantOnboarding app = app();
        MerchantOnboardingDetails details = new MerchantOnboardingDetails();
        details.setOnboarding(app);
        details.setCinNumber(VALID_CIN);
        details.setGstin("27AAACA7823K1Z5");
        details.setGstinVerifiedGstin("27AAACA7823K1Z5");
        details.setGstinVerificationStatus(com.rttmt.modules.onboarding.enums.RegistryVerificationStatus.VERIFIED);
        details.setGstinVerificationReference("gst-verify-id");
        details.setGstinVerifiedAt(java.time.Instant.parse("2026-01-01T00:00:00Z"));
        details.setRegistryVerificationStatus(com.rttmt.modules.onboarding.enums.RegistryVerificationStatus.VERIFIED);
        details.setRegistryVerificationReference("cin-verify-id");

        when(onboardingRepository.findByOnboardingReferenceForUpdate(REF)).thenReturn(Optional.of(app));
        when(detailsRepository.findByOnboarding_Id(1L)).thenReturn(Optional.of(details));

        CompanyDetailsRequest changed = new CompanyDetailsRequest(
                BusinessEntityType.PRIVATE_LIMITED,
                VALID_CIN,
                "RTTMT Technologies Private Limited",
                LocalDate.of(2021, 4, 14),
                VALID_PAN,
                "09AAVCA3496N1ZM");

        CompanyDetailsResponse changedResponse = service.saveCompanyDetails(REF, changed);

        assertThat(details.getGstin()).isEqualTo("09AAVCA3496N1ZM");
        assertThat(changedResponse.gstinDetails()).isNull();
        assertThat(details.getGstinVerificationStatus())
                .isEqualTo(com.rttmt.modules.onboarding.enums.RegistryVerificationStatus.NOT_STARTED);
        assertThat(details.getGstinVerifiedGstin()).isNull();
        assertThat(details.getGstinVerificationReference()).isNull();
        assertThat(details.getGstinVerifiedAt()).isNull();
        assertThat(details.getRegistryVerificationReference()).isEqualTo("cin-verify-id");
    }

    @Test
    @DisplayName("Invalid entity type rejected")
    void invalidEntityType() {
        when(onboardingRepository.findByOnboardingReferenceForUpdate(REF)).thenReturn(Optional.of(app()));
        CompanyDetailsRequest bad = new CompanyDetailsRequest(null, VALID_CIN, "X", LocalDate.of(2021, 1, 1), VALID_PAN, null);
        assertThatThrownBy(() -> service.saveCompanyDetails(REF, bad)).isInstanceOf(Exception.class);
    }

    @Test
    @DisplayName("Invalid CIN rejected (corporate 21-char)")
    void invalidCin() {
        when(onboardingRepository.findByOnboardingReferenceForUpdate(REF)).thenReturn(Optional.of(app()));
        CompanyDetailsRequest bad = new CompanyDetailsRequest(BusinessEntityType.PRIVATE_LIMITED, "BADCIN", "X",
                LocalDate.of(2021, 1, 1), VALID_PAN, null);
        assertThatThrownBy(() -> service.saveCompanyDetails(REF, bad)).isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("CIN required for corporate/LLP")
    void cinRequired() {
        assertThatThrownBy(() -> CinValidator.validate(BusinessEntityType.PRIVATE_LIMITED, " ")).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> CinValidator.validate(BusinessEntityType.LLP, null)).isInstanceOf(BusinessException.class);
        // optional otherwise
        CinValidator.validate(BusinessEntityType.SOLE_PROPRIETORSHIP, null);
    }

    @Test
    @DisplayName("Invalid company PAN rejected")
    void invalidPan() {
        when(onboardingRepository.findByOnboardingReferenceForUpdate(REF)).thenReturn(Optional.of(app()));
        CompanyDetailsRequest bad = new CompanyDetailsRequest(BusinessEntityType.PRIVATE_LIMITED, VALID_CIN, "X",
                LocalDate.of(2021, 1, 1), "BADPAN", null);
        assertThatThrownBy(() -> service.saveCompanyDetails(REF, bad)).isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("CIN verify success: provider data + multiple directors persisted transactionally; no dup DIN")
    void verifyCinSuccess() {
        MerchantOnboarding app = app();
        when(onboardingRepository.findByOnboardingReferenceForUpdate(REF)).thenReturn(Optional.of(app));
        org.mockito.Mockito.lenient().when(onboardingRepository.findByOnboardingReference(REF)).thenReturn(Optional.of(app));
        MerchantOnboardingDetails saved = new MerchantOnboardingDetails();
        saved.setOnboarding(app);
        saved.setEntityType(BusinessEntityType.PRIVATE_LIMITED);
        saved.setCinNumber(VALID_CIN);
        when(detailsRepository.findByOnboarding_Id(1L)).thenReturn(Optional.of(saved));
        CompanyVerificationResult provider = new CompanyVerificationResult(true, false, "MCA", VALID_CIN,
                "PRIVATE_LIMITED", "ACME LTD", LocalDate.of(2021, 4, 14), null, "ACTIVE",
                List.of(new CompanyVerificationResult.DirectorInfo("08472910", "Aditya Vikram Rao", "MD", null, "ACTIVE", "MCA"),
                        new CompanyVerificationResult.DirectorInfo("09124855", "Priya S. Sharma", "CFO", null, "ACTIVE", "MCA"),
                        new CompanyVerificationResult.DirectorInfo("08472910", "Aditya Dup", "MD", null, "ACTIVE", "MCA")), // dup DIN
                "VERIFIED", null);
        when(companyVerificationProvider.verifyCin(VALID_CIN, null)).thenReturn(provider);

        service.verifyCin(REF, VALID_CIN);

        // old CIN-associated directors cleared, then provider directors persisted for this verified attempt
        verify(directorRepository, org.mockito.Mockito.atLeastOnce()).deleteByOnboarding_Id(1L);
        verify(directorRepository, org.mockito.Mockito.times(2)).save(any(MerchantOnboardingDirector.class));
    }

    @Test
    @DisplayName("First-time CIN verification calls CrimeScan and persists successful result")
    void firstTimeCinVerificationCallsProvider() {
        MerchantOnboarding app = app();
        when(onboardingRepository.findByOnboardingReferenceForUpdate(REF)).thenReturn(Optional.of(app));
        MerchantOnboardingDetails saved = new MerchantOnboardingDetails();
        saved.setOnboarding(app);
        saved.setEntityType(BusinessEntityType.PRIVATE_LIMITED);
        saved.setCinNumber(VALID_CIN);
        when(detailsRepository.findByOnboarding_Id(1L)).thenReturn(Optional.of(saved));
        when(companyVerificationProvider.verifyCin(VALID_CIN, null)).thenReturn(
                new CompanyVerificationResult(true, false, "MCA", VALID_CIN, "PRIVATE_LIMITED", "ACME LTD",
                        LocalDate.of(2021, 4, 14), null, "ACTIVE", List.of(), "VERIFIED", null, "first-ref", null));

        CompanyDetailsResponse resp = service.verifyCin(REF, VALID_CIN);

        verify(companyVerificationProvider).verifyCin(VALID_CIN, null);
        assertThat(resp.registryVerificationStatus()).isEqualTo(com.rttmt.modules.onboarding.enums.RegistryVerificationStatus.VERIFIED);
        assertThat(resp.registryVerificationReference()).isEqualTo("first-ref");
    }

    @Test
    @DisplayName("Same CIN + VERIFIED: returns persisted result without calling CrimeScan or creating new attempt")
    void sameCinVerifiedReusesPersistedResult() {
        MerchantOnboarding app = app();
        when(onboardingRepository.findByOnboardingReferenceForUpdate(REF)).thenReturn(Optional.of(app));
        MerchantOnboardingDetails saved = new MerchantOnboardingDetails();
        saved.setOnboarding(app);
        saved.setEntityType(BusinessEntityType.PRIVATE_LIMITED);
        saved.setCinNumber(VALID_CIN);
        saved.setLegalEntityName("Persisted Name");
        saved.setRegistryVerificationStatus(com.rttmt.modules.onboarding.enums.RegistryVerificationStatus.VERIFIED);
        saved.setRegistryVerificationReference("persisted-ref");
        saved.setRegistryProvider("CRIMESCAN");
        saved.setCinVerificationAttemptId("attempt-1");
        when(detailsRepository.findByOnboarding_Id(1L)).thenReturn(Optional.of(saved));
        when(directorRepository.findByOnboarding_Id(1L)).thenReturn(List.of());

        CompanyDetailsResponse resp = service.verifyCin(REF, VALID_CIN);

        assertThat(resp.registryVerificationStatus()).isEqualTo(com.rttmt.modules.onboarding.enums.RegistryVerificationStatus.VERIFIED);
        assertThat(resp.registryVerificationReference()).isEqualTo("persisted-ref");
        verify(companyVerificationProvider, org.mockito.Mockito.never()).verifyCin(anyString(), any());
        verify(detailsRepository, org.mockito.Mockito.never()).saveAndFlush(any());
        verify(directorRepository, org.mockito.Mockito.never()).deleteByOnboarding_Id(anyLong());
    }

    @Test
    @DisplayName("Same CIN + FAILED: allows retry and calls CrimeScan")
    void sameCinFailedAllowsRetry() {
        MerchantOnboarding app = app();
        when(onboardingRepository.findByOnboardingReferenceForUpdate(REF)).thenReturn(Optional.of(app));
        MerchantOnboardingDetails saved = new MerchantOnboardingDetails();
        saved.setOnboarding(app);
        saved.setEntityType(BusinessEntityType.PRIVATE_LIMITED);
        saved.setCinNumber(VALID_CIN);
        saved.setRegistryVerificationStatus(com.rttmt.modules.onboarding.enums.RegistryVerificationStatus.FAILED);
        when(detailsRepository.findByOnboarding_Id(1L)).thenReturn(Optional.of(saved));
        when(companyVerificationProvider.verifyCin(VALID_CIN, null)).thenReturn(
                new CompanyVerificationResult(true, false, "MCA", VALID_CIN, "PRIVATE_LIMITED", "ACME LTD",
                        LocalDate.of(2021, 4, 14), null, "ACTIVE", List.of(), "VERIFIED", "new-ref"));

        service.verifyCin(REF, VALID_CIN);

        verify(companyVerificationProvider).verifyCin(VALID_CIN, null);
        assertThat(saved.getRegistryVerificationStatus()).isEqualTo(com.rttmt.modules.onboarding.enums.RegistryVerificationStatus.VERIFIED);
    }

    @Test
    @DisplayName("Same CIN + UNAVAILABLE: allows retry and calls CrimeScan")
    void sameCinUnavailableAllowsRetry() {
        MerchantOnboarding app = app();
        when(onboardingRepository.findByOnboardingReferenceForUpdate(REF)).thenReturn(Optional.of(app));
        MerchantOnboardingDetails saved = new MerchantOnboardingDetails();
        saved.setOnboarding(app);
        saved.setEntityType(BusinessEntityType.PRIVATE_LIMITED);
        saved.setCinNumber(VALID_CIN);
        saved.setRegistryVerificationStatus(com.rttmt.modules.onboarding.enums.RegistryVerificationStatus.UNAVAILABLE);
        when(detailsRepository.findByOnboarding_Id(1L)).thenReturn(Optional.of(saved));
        when(companyVerificationProvider.verifyCin(VALID_CIN, null)).thenReturn(CompanyVerificationResult.unavailable("CRIMESCAN", "timeout"));

        service.verifyCin(REF, VALID_CIN);

        verify(companyVerificationProvider).verifyCin(VALID_CIN, null);
    }

    @Test
    @DisplayName("Same CIN + SIMULATED: does not use VERIFIED shortcut and re-calls CrimeScan")
    void sameCinSimulatedDoesNotReuseShortcut() {
        MerchantOnboarding app = app();
        when(onboardingRepository.findByOnboardingReferenceForUpdate(REF)).thenReturn(Optional.of(app));
        MerchantOnboardingDetails saved = new MerchantOnboardingDetails();
        saved.setOnboarding(app);
        saved.setEntityType(BusinessEntityType.PRIVATE_LIMITED);
        saved.setCinNumber(VALID_CIN);
        saved.setRegistryVerificationStatus(com.rttmt.modules.onboarding.enums.RegistryVerificationStatus.SIMULATED);
        when(detailsRepository.findByOnboarding_Id(1L)).thenReturn(Optional.of(saved));
        when(companyVerificationProvider.verifyCin(VALID_CIN, null)).thenReturn(
                new CompanyVerificationResult(true, false, "MCA", VALID_CIN, "PRIVATE_LIMITED", "ACME LTD",
                        null, null, "ACTIVE", List.of(), "VERIFIED", "real-ref"));

        service.verifyCin(REF, VALID_CIN);

        verify(companyVerificationProvider).verifyCin(VALID_CIN, null);
    }

    @Test
    @DisplayName("Same CIN + active PENDING prevents duplicate provider call")
    void sameCinActivePendingBlocksDuplicate() {
        MerchantOnboarding app = app();
        when(onboardingRepository.findByOnboardingReferenceForUpdate(REF)).thenReturn(Optional.of(app));
        MerchantOnboardingDetails saved = new MerchantOnboardingDetails();
        saved.setOnboarding(app);
        saved.setEntityType(BusinessEntityType.PRIVATE_LIMITED);
        saved.setCinNumber(VALID_CIN);
        saved.setRegistryVerificationStatus(com.rttmt.modules.onboarding.enums.RegistryVerificationStatus.PENDING);
        saved.setCinVerificationAttemptId("attempt-active");
        saved.setUpdatedAt(java.time.Instant.now());
        when(detailsRepository.findByOnboarding_Id(1L)).thenReturn(Optional.of(saved));

        assertThatThrownBy(() -> service.verifyCin(REF, VALID_CIN))
                .isInstanceOf(com.rttmt.shared.exception.BusinessException.class)
                .satisfies(ex -> assertThat(((com.rttmt.shared.exception.BusinessException) ex).getErrorCode()).isEqualTo("CIN_VERIFICATION_IN_PROGRESS"));

        verify(companyVerificationProvider, org.mockito.Mockito.never()).verifyCin(anyString(), any());
    }

    @Test
    @DisplayName("Stale PENDING attempt recovers safely and allows retry")
    void stalePendingAttemptAllowsRecoveryRetry() {
        MerchantOnboarding app = app();
        when(onboardingRepository.findByOnboardingReferenceForUpdate(REF)).thenReturn(Optional.of(app));
        MerchantOnboardingDetails saved = new MerchantOnboardingDetails();
        saved.setOnboarding(app);
        saved.setEntityType(BusinessEntityType.PRIVATE_LIMITED);
        saved.setCinNumber(VALID_CIN);
        saved.setRegistryVerificationStatus(com.rttmt.modules.onboarding.enums.RegistryVerificationStatus.PENDING);
        saved.setCinVerificationAttemptId("stale-attempt");
        saved.setUpdatedAt(java.time.Instant.now().minus(java.time.Duration.ofMinutes(10)));
        when(detailsRepository.findByOnboarding_Id(1L)).thenReturn(Optional.of(saved));
        when(companyVerificationProvider.verifyCin(VALID_CIN, null)).thenReturn(CompanyVerificationResult.unavailable("CRIMESCAN", "timeout"));

        service.verifyCin(REF, VALID_CIN);

        verify(companyVerificationProvider).verifyCin(VALID_CIN, null);
    }


    @Test
    @DisplayName("Directors with null/missing DIN are not duplicated on repeated verification; reconciliation preserves records")
    void nullDinNotDuplicated() {
        MerchantOnboarding app = app();
        when(onboardingRepository.findByOnboardingReferenceForUpdate(REF)).thenReturn(Optional.of(app));
        org.mockito.Mockito.lenient().when(onboardingRepository.findByOnboardingReference(REF)).thenReturn(Optional.of(app));
        MerchantOnboardingDetails saved = new MerchantOnboardingDetails();
        saved.setOnboarding(app);
        saved.setEntityType(BusinessEntityType.PRIVATE_LIMITED);
        saved.setCinNumber(VALID_CIN);
        when(detailsRepository.findByOnboarding_Id(1L)).thenReturn(Optional.of(saved));
        // existing director already saved with null DIN + same name
        com.rttmt.modules.onboarding.entity.MerchantOnboardingDirector existing = new com.rttmt.modules.onboarding.entity.MerchantOnboardingDirector();
        existing.setOnboarding(app);
        existing.setDinNumber(null);
        existing.setFullName("Priya S. Sharma");
        when(directorRepository.findByOnboarding_Id(1L)).thenReturn(java.util.List.of(existing));
        when(companyVerificationProvider.verifyCin(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.isNull()))
                .thenReturn(new CompanyVerificationResult(true, false, "MCA", VALID_CIN, "PRIVATE_LIMITED", "ACME LTD",
                        null, null, "ACTIVE",
                        java.util.List.of(new CompanyVerificationResult.DirectorInfo(null, "Priya S. Sharma", "CFO", null, "ACTIVE", "MCA")),
                        "VERIFIED", null));

        service.verifyCin(REF, VALID_CIN);

        // old CIN-associated directors cleared before call; provider director persisted for this attempt
        verify(directorRepository, org.mockito.Mockito.atLeastOnce()).deleteByOnboarding_Id(1L);
        verify(directorRepository).save(existing);
    }

    @Test
    @DisplayName("Concurrency: older provider response cannot overwrite a newer CIN attempt")
    void concurrentStateChangedRejected() {
        MerchantOnboarding app = app();
        when(onboardingRepository.findByOnboardingReferenceForUpdate(REF)).thenReturn(Optional.of(app));
        org.mockito.Mockito.lenient().when(onboardingRepository.findByOnboardingReference(REF)).thenReturn(Optional.of(app));
        MerchantOnboardingDetails current = new MerchantOnboardingDetails();
        current.setOnboarding(app);
        current.setEntityType(BusinessEntityType.PRIVATE_LIMITED);
        current.setCinNumber(VALID_CIN);
        when(detailsRepository.findByOnboarding_Id(1L)).thenReturn(Optional.of(current));
        // Simulate a newer attempt taking over before persist.
        org.mockito.Mockito.doAnswer(inv -> { current.setCinVerificationAttemptId("newer-attempt"); return null; })
                .when(detailsRepository).saveAndFlush(any(MerchantOnboardingDetails.class));

        when(companyVerificationProvider.verifyCin(anyString(), org.mockito.ArgumentMatchers.isNull()))
                .thenReturn(new CompanyVerificationResult(true, false, "MCA", VALID_CIN, "PRIVATE_LIMITED", "ACME LTD",
                        null, null, "ACTIVE", java.util.List.of(), "VERIFIED", null));

        CompanyDetailsResponse resp = service.verifyCin(REF, VALID_CIN);

        // stale (older) response must not overwrite newer attempt state
        assertThat(current.getRegistryVerificationStatus()).isEqualTo(com.rttmt.modules.onboarding.enums.RegistryVerificationStatus.PENDING);
        assertThat(resp.registryVerificationStatus()).isEqualTo(com.rttmt.modules.onboarding.enums.RegistryVerificationStatus.PENDING);
        verify(directorRepository, org.mockito.Mockito.never()).save(any(MerchantOnboardingDirector.class));
    }

    @Test
    @DisplayName("Older successful response cannot overwrite a newer failed attempt")
    void olderSuccessCannotOverwriteNewerFailedAttempt() {
        MerchantOnboarding app = app();
        when(onboardingRepository.findByOnboardingReferenceForUpdate(REF)).thenReturn(Optional.of(app));
        MerchantOnboardingDetails current = new MerchantOnboardingDetails();
        current.setOnboarding(app);
        current.setEntityType(BusinessEntityType.PRIVATE_LIMITED);
        current.setCinNumber(VALID_CIN);
        when(detailsRepository.findByOnboarding_Id(1L)).thenReturn(Optional.of(current));
        // Simulate newer attempt taking over and finishing as FAILED before older response is persisted.
        org.mockito.Mockito.doAnswer(inv -> {
            current.setCinVerificationAttemptId("newer-attempt");
            current.setRegistryVerificationStatus(com.rttmt.modules.onboarding.enums.RegistryVerificationStatus.FAILED);
            current.setRegistryVerificationReference(null);
            return null;
        }).when(detailsRepository).saveAndFlush(any(MerchantOnboardingDetails.class));

        when(companyVerificationProvider.verifyCin(anyString(), org.mockito.ArgumentMatchers.isNull()))
                .thenReturn(new CompanyVerificationResult(true, false, "MCA", VALID_CIN, "PRIVATE_LIMITED", "ACME LTD",
                        LocalDate.of(2021, 4, 14), null, "ACTIVE", List.of(new CompanyVerificationResult.DirectorInfo("12345678","A","DIR",null,"ACTIVE","MCA")), "VERIFIED", "old-ref"));

        CompanyDetailsResponse resp = service.verifyCin(REF, VALID_CIN);

        assertThat(current.getRegistryVerificationStatus()).isEqualTo(com.rttmt.modules.onboarding.enums.RegistryVerificationStatus.FAILED);
        assertThat(current.getRegistryVerificationReference()).isNull();
        assertThat(resp.registryVerificationStatus()).isEqualTo(com.rttmt.modules.onboarding.enums.RegistryVerificationStatus.FAILED);
        verify(directorRepository, org.mockito.Mockito.never()).save(any(MerchantOnboardingDirector.class));
    }

    @Test
    @DisplayName("Provider failure: not verified, stale state cleared, no directors persisted")
    void providerFailure() {
        MerchantOnboarding app = app();
        when(onboardingRepository.findByOnboardingReferenceForUpdate(REF)).thenReturn(Optional.of(app));
        org.mockito.Mockito.lenient().when(onboardingRepository.findByOnboardingReference(REF)).thenReturn(Optional.of(app));
        MerchantOnboardingDetails saved = new MerchantOnboardingDetails();
        saved.setOnboarding(app);
        saved.setEntityType(BusinessEntityType.PRIVATE_LIMITED);
        saved.setCinNumber(VALID_CIN);
        saved.setRegistryVerificationStatus(com.rttmt.modules.onboarding.enums.RegistryVerificationStatus.FAILED);
        saved.setRegistryVerificationReference("old-ref");
        when(detailsRepository.findByOnboarding_Id(1L)).thenReturn(Optional.of(saved));
        when(companyVerificationProvider.verifyCin(anyString(), org.mockito.ArgumentMatchers.isNull()))
                .thenReturn(CompanyVerificationResult.unavailable("UNAVAILABLE", "no provider"));

        CompanyDetailsResponse resp = service.verifyCin(REF, VALID_CIN);

        assertThat(resp.registryVerificationStatus()).isEqualTo(com.rttmt.modules.onboarding.enums.RegistryVerificationStatus.UNAVAILABLE);
        assertThat(saved.getRegistryVerificationReference()).isNull();
        verify(directorRepository, org.mockito.Mockito.atLeastOnce()).deleteByOnboarding_Id(1L);
        verify(directorRepository, org.mockito.Mockito.never()).save(any(MerchantOnboardingDirector.class));
    }


    @Test
    @DisplayName("Save & Continue with unchanged CIN preserves successful verification metadata and directors")
    void savePreservesCinVerificationWhenCinUnchanged() {
        MerchantOnboarding app = app();
        MerchantOnboardingDetails details = new MerchantOnboardingDetails();
        details.setOnboarding(app);
        details.setCinNumber(VALID_CIN);
        details.setRegistryVerificationStatus(com.rttmt.modules.onboarding.enums.RegistryVerificationStatus.VERIFIED);
        details.setRegistryVerificationReference("cin-ref");
        details.setRegistryProvider("CRIMESCAN");
        details.setRegistryVerifiedAt(java.time.Instant.parse("2026-01-01T00:00:00Z"));
        details.setCinVerificationAttemptId("attempt-1");
        when(onboardingRepository.findByOnboardingReferenceForUpdate(REF)).thenReturn(Optional.of(app));
        when(detailsRepository.findByOnboarding_Id(1L)).thenReturn(Optional.of(details));
        MerchantOnboardingDirector dir = new MerchantOnboardingDirector();
        dir.setOnboarding(app); dir.setDinNumber("12345678"); dir.setFullName("A");
        when(directorRepository.findByOnboarding_Id(1L)).thenReturn(List.of(dir));

        CompanyDetailsResponse resp = service.saveCompanyDetails(REF, req());

        assertThat(details.getRegistryVerificationStatus()).isEqualTo(com.rttmt.modules.onboarding.enums.RegistryVerificationStatus.VERIFIED);
        assertThat(details.getRegistryVerificationReference()).isEqualTo("cin-ref");
        assertThat(details.getCinVerificationAttemptId()).isEqualTo("attempt-1");
        assertThat(resp.directors()).hasSize(1);
        verify(directorRepository, org.mockito.Mockito.never()).deleteByOnboarding_Id(anyLong());
    }

    @Test
    @DisplayName("Save & Continue with changed CIN clears old CIN verification metadata and directors")
    void saveClearsCinVerificationWhenCinChanged() {
        MerchantOnboarding app = app();
        MerchantOnboardingDetails details = new MerchantOnboardingDetails();
        details.setOnboarding(app);
        details.setCinNumber(VALID_CIN);
        details.setRegistryVerificationStatus(com.rttmt.modules.onboarding.enums.RegistryVerificationStatus.VERIFIED);
        details.setRegistryVerificationReference("cin-ref");
        details.setRegistryProvider("CRIMESCAN");
        details.setRegistryVerifiedAt(java.time.Instant.parse("2026-01-01T00:00:00Z"));
        details.setCinVerificationAttemptId("attempt-1");
        details.setCompanyStatus("Active");
        when(onboardingRepository.findByOnboardingReferenceForUpdate(REF)).thenReturn(Optional.of(app));
        when(detailsRepository.findByOnboarding_Id(1L)).thenReturn(Optional.of(details));
        when(directorRepository.findByOnboarding_Id(1L)).thenReturn(List.of());

        CompanyDetailsRequest changedCin = new CompanyDetailsRequest(
                BusinessEntityType.PRIVATE_LIMITED,
                "U72900MH2021PTC999999",
                "RTTMT Technologies Private Limited",
                LocalDate.of(2021, 4, 14),
                VALID_PAN,
                "27AAACA7823K1Z5");

        service.saveCompanyDetails(REF, changedCin);

        assertThat(details.getCinNumber()).isEqualTo("U72900MH2021PTC999999");
        assertThat(details.getRegistryVerificationStatus()).isEqualTo(com.rttmt.modules.onboarding.enums.RegistryVerificationStatus.NOT_STARTED);
        assertThat(details.getRegistryVerificationReference()).isNull();
        assertThat(details.getRegistryProvider()).isNull();
        assertThat(details.getCinVerificationAttemptId()).isNull();
        verify(directorRepository, org.mockito.Mockito.atLeastOnce()).deleteByOnboarding_Id(1L);
    }

    @Test
    @DisplayName("Different CIN is accepted and sent to CrimeScan")
    void differentCinAcceptedAndSentToProvider() {
        MerchantOnboarding app = app();
        when(onboardingRepository.findByOnboardingReferenceForUpdate(REF)).thenReturn(Optional.of(app));
        MerchantOnboardingDetails saved = new MerchantOnboardingDetails();
        saved.setOnboarding(app);
        saved.setEntityType(BusinessEntityType.PRIVATE_LIMITED);
        saved.setCinNumber(VALID_CIN);
        saved.setRegistryVerificationStatus(com.rttmt.modules.onboarding.enums.RegistryVerificationStatus.VERIFIED);
        saved.setRegistryVerificationReference("old-ref");
        when(detailsRepository.findByOnboarding_Id(1L)).thenReturn(Optional.of(saved));
        String newCin = "U72900MH2021PTC999999";
        when(companyVerificationProvider.verifyCin(org.mockito.ArgumentMatchers.eq(newCin), org.mockito.ArgumentMatchers.isNull()))
                .thenReturn(new CompanyVerificationResult(true, false, "MCA", newCin, "PRIVATE_LIMITED", "NEW CO",
                        null, null, "ACTIVE", List.of(), "VERIFIED", "new-ref"));

        service.verifyCin(REF, newCin);

        verify(companyVerificationProvider).verifyCin(newCin, null);
        assertThat(saved.getCinNumber()).isEqualTo(newCin);
        assertThat(saved.getRegistryVerificationStatus()).isEqualTo(com.rttmt.modules.onboarding.enums.RegistryVerificationStatus.VERIFIED);
    }

    @Test
    @DisplayName("Different CIN + failed response does not expose old provider details or directors as verified")
    void differentCinFailedDoesNotExposeOldProviderData() {
        MerchantOnboarding app = app();
        when(onboardingRepository.findByOnboardingReferenceForUpdate(REF)).thenReturn(Optional.of(app));
        MerchantOnboardingDetails saved = new MerchantOnboardingDetails();
        saved.setOnboarding(app);
        saved.setEntityType(BusinessEntityType.PRIVATE_LIMITED);
        saved.setCinNumber(VALID_CIN);
        saved.setLegalEntityName("Old Name");
        saved.setRegistryVerificationStatus(com.rttmt.modules.onboarding.enums.RegistryVerificationStatus.VERIFIED);
        saved.setRegistryVerificationReference("old-ref");
        saved.setCompanyCategory("Old Category");
        when(detailsRepository.findByOnboarding_Id(1L)).thenReturn(Optional.of(saved));
        String newCin = "U72900MH2021PTC999999";
        when(companyVerificationProvider.verifyCin(org.mockito.ArgumentMatchers.eq(newCin), org.mockito.ArgumentMatchers.isNull()))
                .thenReturn(CompanyVerificationResult.unavailable("CRIMESCAN", "timeout"));

        CompanyDetailsResponse resp = service.verifyCin(REF, newCin);

        assertThat(saved.getCinNumber()).isEqualTo(newCin);
        assertThat(saved.getRegistryVerificationStatus()).isEqualTo(com.rttmt.modules.onboarding.enums.RegistryVerificationStatus.UNAVAILABLE);
        assertThat(saved.getRegistryVerificationReference()).isNull();
        assertThat(saved.getCompanyCategory()).isNull();
        assertThat(resp.registryVerificationStatus()).isEqualTo(com.rttmt.modules.onboarding.enums.RegistryVerificationStatus.UNAVAILABLE);
        verify(directorRepository, org.mockito.Mockito.atLeastOnce()).deleteByOnboarding_Id(1L);
        verify(directorRepository, org.mockito.Mockito.never()).save(any(MerchantOnboardingDirector.class));
    }

    @Test
    @DisplayName("GET company-details returns latest persisted verification result")
    void getCompanyDetailsReturnsPersistedVerification() {
        MerchantOnboarding app = app();
        MerchantOnboardingDetails saved = new MerchantOnboardingDetails();
        saved.setOnboarding(app);
        saved.setCinNumber(VALID_CIN);
        saved.setRegistryVerificationStatus(com.rttmt.modules.onboarding.enums.RegistryVerificationStatus.VERIFIED);
        saved.setRegistryVerificationReference("persisted-ref");
        saved.setRegistryProvider("CRIMESCAN");
        saved.setLegalEntityName("Persisted Name");
        when(onboardingRepository.findByOnboardingReference(REF)).thenReturn(Optional.of(app));
        when(detailsRepository.findByOnboarding_Id(1L)).thenReturn(Optional.of(saved));
        MerchantOnboardingDirector dir = new MerchantOnboardingDirector();
        dir.setOnboarding(app); dir.setDinNumber("12345678"); dir.setFullName("A");
        when(directorRepository.findByOnboarding_Id(1L)).thenReturn(List.of(dir));

        CompanyDetailsResponse resp = service.getCompanyDetails(REF);

        assertThat(resp.registryVerificationStatus()).isEqualTo(com.rttmt.modules.onboarding.enums.RegistryVerificationStatus.VERIFIED);
        assertThat(resp.registryVerificationReference()).isEqualTo("persisted-ref");
        assertThat(resp.legalEntityName()).isEqualTo("Persisted Name");
        assertThat(resp.directors()).hasSize(1);
        assertThat(resp.gstinDetails()).isNull();
    }

    @Test
    @DisplayName("GET maps persisted GSTIN verification into nested gstinDetails; root has no duplicate GSTIN fields; no provider call")
    void getCompanyDetailsReturnsNestedGstinDetails() throws Exception {
        MerchantOnboarding app = app();
        app.getStepProgress().add(stepProgress(app, 3, OnboardingStepStatus.COMPLETED));
        MerchantOnboardingDetails saved = new MerchantOnboardingDetails();
        saved.setOnboarding(app);
        saved.setEntityType(BusinessEntityType.PRIVATE_LIMITED);
        saved.setCinNumber(VALID_CIN);
        saved.setLegalEntityName("AT MOON VENTURES PRIVATE LIMITED");
        saved.setIncorporationDate(LocalDate.of(2021, 6, 17));
        saved.setCompanyPanEncrypted(new byte[]{1, 2, 3});
        saved.setRegistryVerificationStatus(com.rttmt.modules.onboarding.enums.RegistryVerificationStatus.VERIFIED);
        saved.setRegistryVerificationReference("cin-verify-ref");
        saved.setGstin("09AAVCA3496N1ZM");
        saved.setGstinVerificationStatus(com.rttmt.modules.onboarding.enums.RegistryVerificationStatus.VERIFIED);
        saved.setGstinVerifiedGstin("09AAVCA3496N1ZM");
        saved.setGstinVerificationReference("6b238ecfdabb12e3fed5cc15");
        saved.setGstinVerifiedAt(java.time.Instant.parse("2026-12-17T07:27:13.155621Z"));
        saved.setGstinStatus("Active");
        saved.setGstinLegalName("AT MOON VENTURES PRIVATE LIMITED");
        saved.setGstinTradeName("AT MOON VENTURES PRIVATE LIMITED");
        saved.setGstinRegistrationDate(LocalDate.of(2024, 3, 11));
        saved.setGstinConstitutionOfBusiness("Private Limited Company");
        saved.setGstinNatureOfBusinessConstitution("SPO");
        saved.setGstinTaxpayerType("Regular");
        saved.setGstinCancellationDate(null);
        saved.setGstinBusinessActivities("Supplier of Services,Manufacturer");
        saved.setGstinStateJurisdiction("State - Uttar Pradesh, Zone - Lucknow II");
        saved.setGstinCentralJurisdiction("State - CBIC, Zone - LUCKNOW");
        saved.setGstinAadhaarVerificationFlag("Yes");
        saved.setGstinAadhaarVerificationDate(LocalDate.of(2026, 9, 15));
        saved.setGstinEkycVerificationFlag("Not Applicable");
        saved.setGstinFieldVisitConducted("No");
        saved.setGstinEInvoiceStatus("No");
        saved.setGstinCompositionRegistration("NA");
        saved.setGstinHsnSacDetails("""
                {"goods_details":[{"service_code":"12345678","description":"Goods description"}],
                 "service_details":[{"service_code":"998314","description":"Information technology design and development services"}]}
                """);
        when(onboardingRepository.findByOnboardingReference(REF)).thenReturn(Optional.of(app));
        when(detailsRepository.findByOnboarding_Id(1L)).thenReturn(Optional.of(saved));
        MerchantOnboardingDirector dir = new MerchantOnboardingDirector();
        dir.setOnboarding(app);
        dir.setDinNumber("12345678");
        dir.setFullName("A Director");
        when(directorRepository.findByOnboarding_Id(1L)).thenReturn(List.of(dir));

        CompanyDetailsResponse resp = service.getCompanyDetails(REF);

        // Root non-GSTIN fields remain unchanged.
        assertThat(resp.onboardingReference()).isEqualTo(REF);
        assertThat(resp.entityType()).isEqualTo(BusinessEntityType.PRIVATE_LIMITED);
        assertThat(resp.cinNumber()).isEqualTo(VALID_CIN);
        assertThat(resp.legalEntityName()).isEqualTo("AT MOON VENTURES PRIVATE LIMITED");
        assertThat(resp.incorporationDate()).isEqualTo(LocalDate.of(2021, 6, 17));
        assertThat(resp.companyPanMasked()).isEqualTo("XXXXXXXXX");
        assertThat(resp.registryVerificationStatus()).isEqualTo(com.rttmt.modules.onboarding.enums.RegistryVerificationStatus.VERIFIED);
        assertThat(resp.registryVerificationReference()).isEqualTo("cin-verify-ref");
        assertThat(resp.directors()).hasSize(1);
        assertThat(resp.completed()).isTrue();

        // Nested GSTIN details mapped completely from persisted state.
        assertThat(resp.gstinDetails()).isNotNull();
        var gd = resp.gstinDetails();
        assertThat(gd.gstin()).isEqualTo("09AAVCA3496N1ZM");
        assertThat(gd.verificationStatus()).isEqualTo(com.rttmt.modules.onboarding.enums.RegistryVerificationStatus.VERIFIED);
        assertThat(gd.verifiedGstin()).isEqualTo("09AAVCA3496N1ZM");
        assertThat(gd.verificationReference()).isEqualTo("6b238ecfdabb12e3fed5cc15");
        assertThat(gd.verifiedAt()).isEqualTo(java.time.Instant.parse("2026-12-17T07:27:13.155621Z"));
        assertThat(gd.status()).isEqualTo("Active");
        assertThat(gd.legalName()).isEqualTo("AT MOON VENTURES PRIVATE LIMITED");
        assertThat(gd.tradeName()).isEqualTo("AT MOON VENTURES PRIVATE LIMITED");
        assertThat(gd.registrationDate()).isEqualTo(LocalDate.of(2024, 3, 11));
        assertThat(gd.constitutionOfBusiness()).isEqualTo("Private Limited Company");
        assertThat(gd.natureOfBusinessConstitution()).isEqualTo("SPO");
        assertThat(gd.taxpayerType()).isEqualTo("Regular");
        assertThat(gd.cancellationDate()).isNull();
        assertThat(gd.businessActivities()).containsExactly("Supplier of Services", "Manufacturer");
        assertThat(gd.stateJurisdiction()).isEqualTo("State - Uttar Pradesh, Zone - Lucknow II");
        assertThat(gd.centralJurisdiction()).isEqualTo("State - CBIC, Zone - LUCKNOW");
        assertThat(gd.aadhaarVerificationFlag()).isEqualTo("Yes");
        assertThat(gd.aadhaarVerificationDate()).isEqualTo(LocalDate.of(2026, 9, 15));
        assertThat(gd.ekycVerificationFlag()).isEqualTo("Not Applicable");
        assertThat(gd.fieldVisitConducted()).isEqualTo("No");
        assertThat(gd.eInvoiceStatus()).isEqualTo("No");
        assertThat(gd.compositionRegistration()).isEqualTo("NA");
        assertThat(gd.serviceDetails()).hasSize(1);
        assertThat(gd.serviceDetails().get(0).serviceCode()).isEqualTo("998314");
        assertThat(gd.serviceDetails().get(0).description()).isEqualTo("Information technology design and development services");
        assertThat(gd.goodsDetails()).hasSize(1);
        assertThat(gd.goodsDetails().get(0).serviceCode()).isEqualTo("12345678");
        assertThat(gd.goodsDetails().get(0).description()).isEqualTo("Goods description");

        // Serialize as the API would: GSTIN data is nested only, never duplicated at root.
        tools.jackson.databind.ObjectMapper mapper = new tools.jackson.databind.ObjectMapper();
        tools.jackson.databind.JsonNode root = mapper.readTree(mapper.writeValueAsString(resp));
        assertThat(root.has("gstinDetails")).isTrue();
        assertThat(root.has("gstin")).isFalse();
        assertThat(root.has("gstinVerificationStatus")).isFalse();
        assertThat(root.has("gstinVerifiedGstin")).isFalse();
        assertThat(root.has("gstinVerificationReference")).isFalse();
        assertThat(root.has("gstinVerifiedAt")).isFalse();
        assertThat(root.has("gstinLegalName")).isFalse();
        assertThat(root.get("gstinDetails").get("verificationStatus").asString()).isEqualTo("VERIFIED");
        assertThat(root.get("gstinDetails").get("status").asString()).isEqualTo("Active");
        assertThat(root.get("gstinDetails").get("stateJurisdiction").asString())
                .isEqualTo("State - Uttar Pradesh, Zone - Lucknow II");
        assertThat(root.get("gstinDetails").get("centralJurisdiction").asString())
                .isEqualTo("State - CBIC, Zone - LUCKNOW");
        assertThat(root.get("gstinDetails").get("serviceDetails").size()).isEqualTo(1);
        assertThat(root.get("gstinDetails").get("goodsDetails").size()).isEqualTo(1);
        assertThat(root.get("gstinDetails").get("serviceDetails").get(0).get("serviceCode").asString())
                .isEqualTo("998314");
        assertThat(root.get("cinNumber").asString()).isEqualTo(VALID_CIN);
        assertThat(root.get("directors").size()).isEqualTo(1);
        tools.jackson.databind.JsonNode cancellation = root.get("gstinDetails").get("cancellationDate");
        assertThat(cancellation == null || cancellation.isNull()).isTrue();

        // GET is persistence-only: no external provider call and no write.
        verify(companyVerificationProvider, org.mockito.Mockito.never()).verifyCin(anyString(), any());
        verify(detailsRepository, org.mockito.Mockito.never()).save(any());
    }

    @Test
    @DisplayName("GET returns null gstinDetails when GSTIN is not verified and handles empty HSN details safely")
    void getCompanyDetailsUnverifiedGstinReturnsNullGstinDetails() {
        MerchantOnboarding app = app();
        MerchantOnboardingDetails saved = new MerchantOnboardingDetails();
        saved.setOnboarding(app);
        saved.setGstin("09AAVCA3496N1ZM");
        saved.setGstinVerificationStatus(com.rttmt.modules.onboarding.enums.RegistryVerificationStatus.NOT_STARTED);
        saved.setGstinVerificationReference("stale-ref");
        when(onboardingRepository.findByOnboardingReference(REF)).thenReturn(Optional.of(app));
        when(detailsRepository.findByOnboarding_Id(1L)).thenReturn(Optional.of(saved));
        when(directorRepository.findByOnboarding_Id(1L)).thenReturn(List.of());

        CompanyDetailsResponse resp = service.getCompanyDetails(REF);

        assertThat(resp.gstinDetails()).isNull();
        assertThat(resp.directors()).isEmpty();
        assertThat(resp.cinNumber()).isNull();
    }

    @Test
    @DisplayName("GET does not expose old GSTIN verification after saved GSTIN changes (mismatch guard)")
    void getCompanyDetailsDoesNotExposeGstinVerificationForDifferentGstin() {
        MerchantOnboarding app = app();
        MerchantOnboardingDetails saved = new MerchantOnboardingDetails();
        saved.setOnboarding(app);
        saved.setGstin("27AAPFU0939F1ZV");
        saved.setGstinVerificationStatus(com.rttmt.modules.onboarding.enums.RegistryVerificationStatus.VERIFIED);
        saved.setGstinVerifiedGstin("09AAVCA3496N1ZM");
        saved.setGstinVerificationReference("old-ref");
        saved.setGstinLegalName("Old Legal Name");
        when(onboardingRepository.findByOnboardingReference(REF)).thenReturn(Optional.of(app));
        when(detailsRepository.findByOnboarding_Id(1L)).thenReturn(Optional.of(saved));
        when(directorRepository.findByOnboarding_Id(1L)).thenReturn(List.of());

        CompanyDetailsResponse resp = service.getCompanyDetails(REF);

        assertThat(resp.gstinDetails()).isNull();
    }

    private static com.rttmt.modules.onboarding.entity.MerchantOnboardingStepProgress stepProgress(
            MerchantOnboarding app, int step, OnboardingStepStatus status) {
        com.rttmt.modules.onboarding.entity.MerchantOnboardingStepProgress p =
                new com.rttmt.modules.onboarding.entity.MerchantOnboardingStepProgress();
        p.setOnboarding(app);
        p.setStepNumber(step);
        p.setStepStatus(status);
        return p;
    }

}
