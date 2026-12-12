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
        assertThat(response.gstin()).isEqualTo("27AAACA7823K1Z5");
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

        service.saveCompanyDetails(REF, changed);

        assertThat(details.getGstin()).isEqualTo("09AAVCA3496N1ZM");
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
        when(onboardingRepository.findByOnboardingReference(REF)).thenReturn(Optional.of(app));
        when(detailsRepository.findByOnboarding_Id(1L)).thenReturn(Optional.empty());
        CompanyVerificationResult provider = new CompanyVerificationResult(true, false, "MCA", VALID_CIN,
                "PRIVATE_LIMITED", "ACME LTD", LocalDate.of(2021, 4, 14), null, "ACTIVE",
                List.of(new CompanyVerificationResult.DirectorInfo("08472910", "Aditya Vikram Rao", "MD", null, "ACTIVE", "MCA"),
                        new CompanyVerificationResult.DirectorInfo("09124855", "Priya S. Sharma", "CFO", null, "ACTIVE", "MCA"),
                        new CompanyVerificationResult.DirectorInfo("08472910", "Aditya Dup", "MD", null, "ACTIVE", "MCA")), // dup DIN
                "VERIFIED", null);
        when(companyVerificationProvider.verifyCin(VALID_CIN, "PRIVATE_LIMITED")).thenReturn(provider);

        service.verifyCin(REF, BusinessEntityType.PRIVATE_LIMITED, VALID_CIN);

        verify(directorRepository, org.mockito.Mockito.never()).deleteByOnboarding_Id(org.mockito.ArgumentMatchers.anyLong());   // no blind delete
        verify(directorRepository, org.mockito.Mockito.times(2)).save(any(MerchantOnboardingDirector.class));   // duplicate DIN removed; reconciliation not delete-all
    }


    @Test
    @DisplayName("Directors with null/missing DIN are not duplicated on repeated verification; reconciliation preserves records")
    void nullDinNotDuplicated() {
        MerchantOnboarding app = app();
        when(onboardingRepository.findByOnboardingReferenceForUpdate(REF)).thenReturn(Optional.of(app));
        when(onboardingRepository.findByOnboardingReference(REF)).thenReturn(Optional.of(app));
        when(detailsRepository.findByOnboarding_Id(1L)).thenReturn(Optional.empty());
        // existing director already saved with null DIN + same name
        com.rttmt.modules.onboarding.entity.MerchantOnboardingDirector existing = new com.rttmt.modules.onboarding.entity.MerchantOnboardingDirector();
        existing.setOnboarding(app);
        existing.setDinNumber(null);
        existing.setFullName("Priya S. Sharma");
        when(directorRepository.findByOnboarding_Id(1L)).thenReturn(java.util.List.of(existing));
        when(companyVerificationProvider.verifyCin(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString()))
                .thenReturn(new CompanyVerificationResult(true, false, "MCA", VALID_CIN, "PRIVATE_LIMITED", "ACME LTD",
                        null, null, "ACTIVE",
                        java.util.List.of(new CompanyVerificationResult.DirectorInfo(null, "Priya S. Sharma", "CFO", null, "ACTIVE", "MCA")),
                        "VERIFIED", null));

        service.verifyCin(REF, BusinessEntityType.PRIVATE_LIMITED, VALID_CIN);

        // no duplicate insert for null-DIN; existing reconciled (not blindly deleted/recreated)
        verify(directorRepository, org.mockito.Mockito.never()).deleteByOnboarding_Id(org.mockito.ArgumentMatchers.anyLong());
        verify(directorRepository).save(existing);
    }

    @Test
    @DisplayName("Concurrency: stale provider response rejected if entityType/CIN changed during provider call")
    void concurrentStateChangedRejected() {
        MerchantOnboarding app = app();
        when(onboardingRepository.findByOnboardingReferenceForUpdate(REF)).thenReturn(Optional.of(app));
        when(onboardingRepository.findByOnboardingReference(REF)).thenReturn(Optional.of(app));
        // current persisted details now differ from original verification request
        com.rttmt.modules.onboarding.entity.MerchantOnboardingDetails current = new com.rttmt.modules.onboarding.entity.MerchantOnboardingDetails();
        current.setOnboarding(app);
        current.setEntityType(BusinessEntityType.LLP);          // changed during provider call
        current.setCinNumber("AAJ-8491");                        // changed
        when(detailsRepository.findByOnboarding_Id(1L)).thenReturn(Optional.of(current));
        when(companyVerificationProvider.verifyCin(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString()))
                .thenReturn(new CompanyVerificationResult(true, false, "MCA", VALID_CIN, "PRIVATE_LIMITED", "ACME LTD",
                        null, null, "ACTIVE", java.util.List.of(), "VERIFIED", null));

        assertThatThrownBy(() -> service.verifyCin(REF, BusinessEntityType.PRIVATE_LIMITED, VALID_CIN))
                .isInstanceOf(com.rttmt.shared.exception.BusinessException.class);
        // provider data NOT persisted over newer details
        verify(detailsRepository, org.mockito.Mockito.never()).save(org.mockito.ArgumentMatchers.any());
    }

    @Test
    @DisplayName("Provider failure: not verified, no invented records, existing directors NOT deleted")
    void providerFailure() {
        MerchantOnboarding app = app();
        when(onboardingRepository.findByOnboardingReferenceForUpdate(REF)).thenReturn(Optional.of(app));
        when(onboardingRepository.findByOnboardingReference(REF)).thenReturn(Optional.of(app));
        when(detailsRepository.findByOnboarding_Id(1L)).thenReturn(Optional.empty());
        when(companyVerificationProvider.verifyCin(anyString(), anyString()))
                .thenReturn(CompanyVerificationResult.unavailable("UNAVAILABLE", "no provider"));

        service.verifyCin(REF, BusinessEntityType.PRIVATE_LIMITED, VALID_CIN);

        verify(directorRepository, org.mockito.Mockito.never()).deleteByOnboarding_Id(anyLong());
        verify(directorRepository, org.mockito.Mockito.never()).saveAll(any());
    }
}







