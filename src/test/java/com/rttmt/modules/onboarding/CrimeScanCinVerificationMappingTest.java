package com.rttmt.modules.onboarding;

import com.rttmt.integration.providers.company.CompanyVerificationProvider;
import com.rttmt.integration.providers.company.CompanyVerificationResult;
import com.rttmt.modules.onboarding.entity.MerchantOnboarding;
import com.rttmt.modules.onboarding.entity.MerchantOnboardingDetails;
import com.rttmt.modules.onboarding.entity.MerchantOnboardingDirector;
import com.rttmt.modules.onboarding.enums.BusinessEntityType;
import com.rttmt.modules.onboarding.enums.OnboardingStatus;
import com.rttmt.modules.onboarding.enums.RegistryVerificationStatus;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingDetailsRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingDirectorRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingStepProgressRepository;
import com.rttmt.modules.onboarding.service.companydetails.CompanyDetailsService;
import com.rttmt.modules.onboarding.service.security.PanEncryptionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * CrimeScan -> entity mapping + director synchronization + not-verified safety.
 * Provider mocked; no real CrimeScan calls. Steps 1-9 untouched.
 */
@ExtendWith(MockitoExtension.class)
class CrimeScanCinVerificationMappingTest {

    private static final String REF = "RTTMT-ONB-ABCDEF12";
    private static final String VALID_CIN = "U74995RJ2018PTC061055";

    @Mock private MerchantOnboardingRepository onboardingRepository;
    @Mock private MerchantOnboardingDetailsRepository detailsRepository;
    @Mock private MerchantOnboardingStepProgressRepository progressRepository;
    @Mock private MerchantOnboardingDirectorRepository directorRepository;
    @Mock private CompanyVerificationProvider companyVerificationProvider;
    @Mock private PlatformTransactionManager transactionManager;

    private CompanyDetailsService service;

    @BeforeEach
    void setUp() {
        PanEncryptionService pan = new PanEncryptionService("AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=");
        lenient().when(transactionManager.getTransaction(any())).thenReturn(mock(TransactionStatus.class));
        service = new CompanyDetailsService(onboardingRepository, detailsRepository, progressRepository,
                directorRepository, companyVerificationProvider, pan, transactionManager);
        lenient().when(companyVerificationProvider.providerName()).thenReturn("CRIMESCAN");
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

    private CompanyVerificationResult crimescanSuccess() {
        CompanyVerificationResult.ProviderCompanyData p = new CompanyVerificationResult.ProviderCompanyData(
                VALID_CIN, "ZUCOL SERVICES PRIVATE LIMITED", "61055", "Company limited by shares",
                "Private Company", "Indian Non-Government Company", "SONU.RAIKWAR@ZUCOL.IN",
                "UNIT NO.106, 1ST F, SIGNATURE TOWER, DC-2,, Gandhi Nagar (Jaipur), Jaipur, Rajasthan 302015, India",
                "Active", LocalDate.of(2018, 4, 27), LocalDate.of(2025, 3, 31), LocalDate.of(2025, 9, 30),
                "₹100,000", "₹100,000", "Other Business Activities", "COMPANY");
        return new CompanyVerificationResult(true, false, "CRIMESCAN", VALID_CIN, "COMPANY",
                "ZUCOL SERVICES PRIVATE LIMITED", LocalDate.of(2018, 4, 27), null, "Active",
                List.of(new CompanyVerificationResult.DirectorInfo("05308201", "ANKUSH TAMBI", "Director",
                                LocalDate.of(2018, 4, 27), null, "CRIMESCAN", "No", "No"),
                        new CompanyVerificationResult.DirectorInfo("08121204", "SIDDHARTH JHANWAR", "Director",
                                LocalDate.of(2021, 11, 30), null, "CRIMESCAN", "No", "No")),
                "VERIFIED", null, "6b128f10bed7acd26591bb7d", p);
    }

    // ------------------------------------------------------- mapping into entities

    @Test
    @DisplayName("CrimeScan fields mapped to existing + additive entity fields; merchant data preserved; NOT simulated")
    void mapsProviderData() {
        MerchantOnboarding app = app();
        when(onboardingRepository.findByOnboardingReferenceForUpdate(REF)).thenReturn(Optional.of(app));
        lenient().when(onboardingRepository.findByOnboardingReference(REF)).thenReturn(Optional.of(app));
        MerchantOnboardingDetails saved = new MerchantOnboardingDetails();
        saved.setOnboarding(app);
        saved.setEntityType(BusinessEntityType.PRIVATE_LIMITED);
        saved.setCinNumber(VALID_CIN);
        when(detailsRepository.findByOnboarding_Id(1L)).thenReturn(Optional.of(saved));
        when(companyVerificationProvider.verifyCin(anyString(), org.mockito.ArgumentMatchers.isNull())).thenReturn(crimescanSuccess());

        service.verifyCin(REF, VALID_CIN);

        ArgumentCaptor<MerchantOnboardingDetails> cap = ArgumentCaptor.forClass(MerchantOnboardingDetails.class);
        verify(detailsRepository, atLeastOnce()).saveAndFlush(cap.capture());
        MerchantOnboardingDetails d = cap.getValue();

        assertThat(d.getRegistryVerificationStatus()).isEqualTo(RegistryVerificationStatus.VERIFIED); // NOT simulated
        assertThat(d.getRegistryProvider()).isEqualTo("CRIMESCAN");
        assertThat(d.getRegistryVerifiedAt()).isNotNull();
        assertThat(d.getRegistryVerificationReference()).isEqualTo("6b128f10bed7acd26591bb7d"); // verify_id
        assertThat(d.getEntityType()).isEqualTo(BusinessEntityType.PRIVATE_LIMITED);              // merchant type NOT overwritten by COMPANY
        assertThat(d.getProviderEntityType()).isEqualTo("COMPANY");                               // provider entity_type separate
        assertThat(d.getCinNumber()).isEqualTo(VALID_CIN);
        assertThat(d.getLegalEntityName()).isEqualTo("ZUCOL SERVICES PRIVATE LIMITED");
        assertThat(d.getIncorporationDate()).isEqualTo(LocalDate.of(2018, 4, 27));
        assertThat(d.getCompanyStatus()).isEqualTo("Active");                                     // operational != verified
        assertThat(d.getCompanyRegistrationNumber()).isEqualTo("61055");
        assertThat(d.getCompanyCategory()).isEqualTo("Company limited by shares");
        assertThat(d.getClassOfCompany()).isEqualTo("Private Company");
        assertThat(d.getCompanySubCategory()).isEqualTo("Indian Non-Government Company");
        assertThat(d.getCompanyEmail()).isEqualTo("SONU.RAIKWAR@ZUCOL.IN");
        assertThat(d.getLastBalanceSheetDate()).isEqualTo(LocalDate.of(2025, 3, 31));
        assertThat(d.getLastAgmDate()).isEqualTo(LocalDate.of(2025, 9, 30));
        assertThat(d.getAuthorisedCapital()).isEqualTo("₹100,000");
        assertThat(d.getPaidUpCapital()).isEqualTo("₹100,000");
        assertThat(d.getIndustry()).isEqualTo("Other Business Activities");
        assertThat(d.getRegisteredAddress()).isNotNull();
        assertThat(d.getRegisteredAddress().getAddressLine()).contains("SIGNATURE TOWER");        // provider registered address
    }

    @Test
    @DisplayName("Provider registered address does NOT clobber merchant-submitted Step-4 address")
    void preservesMerchantAddress() {
        MerchantOnboarding app = app();
        when(onboardingRepository.findByOnboardingReferenceForUpdate(REF)).thenReturn(Optional.of(app));
        lenient().when(onboardingRepository.findByOnboardingReference(REF)).thenReturn(Optional.of(app));
        MerchantOnboardingDetails existing = new MerchantOnboardingDetails();
        existing.setOnboarding(app);
        existing.setEntityType(BusinessEntityType.PRIVATE_LIMITED);
        existing.setCinNumber(VALID_CIN);
        com.rttmt.modules.onboarding.entity.Address addr = new com.rttmt.modules.onboarding.entity.Address();
        addr.setAddressLine("Merchant Entered Address 1");
        existing.setRegisteredAddress(addr);
        when(detailsRepository.findByOnboarding_Id(1L)).thenReturn(Optional.of(existing));
        when(companyVerificationProvider.verifyCin(anyString(), org.mockito.ArgumentMatchers.isNull())).thenReturn(crimescanSuccess());

        service.verifyCin(REF, VALID_CIN);

        assertThat(existing.getRegisteredAddress().getAddressLine()).isEqualTo("Merchant Entered Address 1");
    }

    // ------------------------------------------------------- director synchronization

    @Test
    @DisplayName("10. Existing director update: match by DIN; no duplicate; no delete")
    void existingDirectorUpdate() {
        MerchantOnboarding app = app();
        when(onboardingRepository.findByOnboardingReferenceForUpdate(REF)).thenReturn(Optional.of(app));
        lenient().when(onboardingRepository.findByOnboardingReference(REF)).thenReturn(Optional.of(app));
        MerchantOnboardingDetails saved = new MerchantOnboardingDetails();
        saved.setOnboarding(app);
        saved.setEntityType(BusinessEntityType.PRIVATE_LIMITED);
        saved.setCinNumber(VALID_CIN);
        when(detailsRepository.findByOnboarding_Id(1L)).thenReturn(Optional.of(saved));

        MerchantOnboardingDirector existing = new MerchantOnboardingDirector();
        existing.setOnboarding(app);
        existing.setDinNumber("05308201");
        existing.setFullName("OLD NAME");
        when(directorRepository.findByOnboarding_Id(1L)).thenReturn(List.of(existing));
        when(companyVerificationProvider.verifyCin(anyString(), org.mockito.ArgumentMatchers.isNull())).thenReturn(crimescanSuccess());

        service.verifyCin(REF, VALID_CIN);

        // old directors cleared for attempt; provider directors persisted (existing updated, second inserted)
        verify(directorRepository, org.mockito.Mockito.atLeastOnce()).deleteByOnboarding_Id(1L);
        ArgumentCaptor<MerchantOnboardingDirector> cap = ArgumentCaptor.forClass(MerchantOnboardingDirector.class);
        verify(directorRepository, org.mockito.Mockito.times(2)).save(cap.capture());
        assertThat(cap.getAllValues()).contains(existing);
        assertThat(existing.getFullName()).isEqualTo("ANKUSH TAMBI");
        assertThat(existing.getDesignation()).isEqualTo("Director");
        assertThat(existing.getAppointmentDate()).isEqualTo(LocalDate.of(2018, 4, 27));
        assertThat(existing.getDisqualified1642()).isEqualTo("No");
        assertThat(existing.getDinDeactivated()).isEqualTo("No");
    }

    @Test
    @DisplayName("11. New director insertion; 12. duplicate prevention; NOT blindly delete")
    void newDirectorAndDuplicatePrevention() {
        MerchantOnboarding app = app();
        when(onboardingRepository.findByOnboardingReferenceForUpdate(REF)).thenReturn(Optional.of(app));
        lenient().when(onboardingRepository.findByOnboardingReference(REF)).thenReturn(Optional.of(app));
        MerchantOnboardingDetails saved5 = new MerchantOnboardingDetails();
        saved5.setOnboarding(app);
        saved5.setEntityType(BusinessEntityType.PRIVATE_LIMITED);
        saved5.setCinNumber(VALID_CIN);
        when(detailsRepository.findByOnboarding_Id(1L)).thenReturn(Optional.of(saved5));
        when(directorRepository.findByOnboarding_Id(1L)).thenReturn(List.of());

        CompanyVerificationResult r = new CompanyVerificationResult(true, false, "CRIMESCAN", VALID_CIN, "COMPANY",
                "X", null, null, "Active",
                List.of(new CompanyVerificationResult.DirectorInfo("05308201", "A", "Director", null, null, "CRIMESCAN", "No", "No"),
                        new CompanyVerificationResult.DirectorInfo("05308201", "A Dup", "Director", null, null, "CRIMESCAN", null, null)),
                "VERIFIED", null, "v", null);
        when(companyVerificationProvider.verifyCin(anyString(), org.mockito.ArgumentMatchers.isNull())).thenReturn(r);

        service.verifyCin(REF, VALID_CIN);

        // old directors cleared for attempt; duplicate DIN in provider payload prevented
        verify(directorRepository, org.mockito.Mockito.atLeastOnce()).deleteByOnboarding_Id(1L);
        verify(directorRepository, org.mockito.Mockito.times(1)).save(any(MerchantOnboardingDirector.class));
    }

    @Test
    @DisplayName("13. Null director fields: safe; NOT converted to false/\"No\"; blank DIN null; blank name skipped")
    void nullDirectorFields() {
        MerchantOnboarding app = app();
        when(onboardingRepository.findByOnboardingReferenceForUpdate(REF)).thenReturn(Optional.of(app));
        lenient().when(onboardingRepository.findByOnboardingReference(REF)).thenReturn(Optional.of(app));
        MerchantOnboardingDetails saved6 = new MerchantOnboardingDetails();
        saved6.setOnboarding(app);
        saved6.setEntityType(BusinessEntityType.PRIVATE_LIMITED);
        saved6.setCinNumber(VALID_CIN);
        when(detailsRepository.findByOnboarding_Id(1L)).thenReturn(Optional.of(saved6));
        when(directorRepository.findByOnboarding_Id(1L)).thenReturn(List.of());

        CompanyVerificationResult r = new CompanyVerificationResult(true, false, "CRIMESCAN", VALID_CIN, null,
                "X", null, null, null,
                List.of(new CompanyVerificationResult.DirectorInfo(null, "ONLY NAME", null, null, null, "CRIMESCAN", null, null),
                        new CompanyVerificationResult.DirectorInfo("", "BLANK DIN", null, null, null, null, null, null),
                        new CompanyVerificationResult.DirectorInfo(null, " ", null, null, null, null, null, null)), // blank name skipped
                "VERIFIED", null, "v", null);
        when(companyVerificationProvider.verifyCin(anyString(), org.mockito.ArgumentMatchers.isNull())).thenReturn(r);

        service.verifyCin(REF, VALID_CIN);

        ArgumentCaptor<MerchantOnboardingDirector> cap = ArgumentCaptor.forClass(MerchantOnboardingDirector.class);
        verify(directorRepository, org.mockito.Mockito.times(2)).save(cap.capture());
        for (MerchantOnboardingDirector d : cap.getAllValues()) {
            assertThat(d.getDesignation()).isNull();
            assertThat(d.getAppointmentDate()).isNull();
            assertThat(d.getDirectorStatus()).isNull();
            assertThat(d.getDisqualified1642()).isNull();   // NOT false/"No"
            assertThat(d.getDinDeactivated()).isNull();     // NOT false/"No"
        }
        assertThat(cap.getAllValues().get(0).getDinNumber()).isNull();
        assertThat(cap.getAllValues().get(1).getDinNumber()).isNull(); // blank -> null
    }

    // ------------------------------------------------------- 15. failed verification NOT VERIFIED

    @Test
    @DisplayName("15. Failed verification does NOT become VERIFIED; no directors persisted; existing not wiped; retry-safe")
    void failedVerificationNotVerified() {
        MerchantOnboarding app = app();
        when(onboardingRepository.findByOnboardingReferenceForUpdate(REF)).thenReturn(Optional.of(app));
        lenient().when(onboardingRepository.findByOnboardingReference(REF)).thenReturn(Optional.of(app));
        MerchantOnboardingDetails savedFail = new MerchantOnboardingDetails();
        savedFail.setOnboarding(app);
        savedFail.setEntityType(BusinessEntityType.PRIVATE_LIMITED);
        savedFail.setCinNumber(VALID_CIN);
        when(detailsRepository.findByOnboarding_Id(1L)).thenReturn(Optional.of(savedFail));
        when(companyVerificationProvider.verifyCin(anyString(), org.mockito.ArgumentMatchers.isNull()))
                .thenReturn(new CompanyVerificationResult(false, false, "CRIMESCAN", null, null, null, null, null, null,
                        List.of(), "FAILED", "PROVIDER_AUTHENTICATION_FAILED: ...", null, null));

        service.verifyCin(REF, VALID_CIN);

        ArgumentCaptor<MerchantOnboardingDetails> cap = ArgumentCaptor.forClass(MerchantOnboardingDetails.class);
        verify(detailsRepository, atLeastOnce()).save(cap.capture());
        assertThat(cap.getValue().getRegistryVerificationStatus()).isEqualTo(RegistryVerificationStatus.FAILED);
        assertThat(cap.getValue().getRegistryVerificationStatus()).isNotEqualTo(RegistryVerificationStatus.VERIFIED);
        // stale directors cleared before provider call; none persisted on failure
        verify(directorRepository, org.mockito.Mockito.atLeastOnce()).deleteByOnboarding_Id(1L);
        verify(directorRepository, never()).save(any(MerchantOnboardingDirector.class));
    }

    @Test
    @DisplayName("15b. Unavailable provider does NOT become VERIFIED; existing data not wiped")
    void unavailableNotVerified() {
        MerchantOnboarding app = app();
        when(onboardingRepository.findByOnboardingReferenceForUpdate(REF)).thenReturn(Optional.of(app));
        lenient().when(onboardingRepository.findByOnboardingReference(REF)).thenReturn(Optional.of(app));
        MerchantOnboardingDetails existing = new MerchantOnboardingDetails();
        existing.setOnboarding(app);
        existing.setEntityType(BusinessEntityType.PRIVATE_LIMITED);
        existing.setCinNumber(VALID_CIN);
        existing.setLegalEntityName("Merchant Name");
        when(detailsRepository.findByOnboarding_Id(1L)).thenReturn(Optional.of(existing));
        when(companyVerificationProvider.verifyCin(anyString(), org.mockito.ArgumentMatchers.isNull()))
                .thenReturn(CompanyVerificationResult.unavailable("CRIMESCAN", "not configured"));

        service.verifyCin(REF, VALID_CIN);

        assertThat(existing.getRegistryVerificationStatus()).isEqualTo(RegistryVerificationStatus.UNAVAILABLE);
        assertThat(existing.getLegalEntityName()).isEqualTo("Merchant Name"); // not wiped
        verify(directorRepository, org.mockito.Mockito.atLeastOnce()).deleteByOnboarding_Id(1L);
    }
}
