package com.rttmt.modules.onboarding;

import com.rttmt.integration.providers.company.CompanyVerificationProvider;
import com.rttmt.integration.providers.company.CompanyVerificationResult;
import com.rttmt.modules.onboarding.entity.MerchantOnboarding;
import com.rttmt.modules.onboarding.entity.MerchantOnboardingDetails;
import com.rttmt.modules.onboarding.entity.MerchantOnboardingDirector;
import com.rttmt.modules.onboarding.enums.BusinessCategory;
import com.rttmt.modules.onboarding.enums.BusinessEntityType;
import com.rttmt.modules.onboarding.enums.ExpectedMonthlyVolume;
import com.rttmt.modules.onboarding.enums.OnboardingStatus;
import com.rttmt.modules.onboarding.enums.RegistryVerificationStatus;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingDetailsRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingDirectorRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingRepository;
import com.rttmt.modules.onboarding.service.companydetails.CompanyDetailsService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;

/**
 * Real MySQL persistence; CrimeScan provider MOCKED (no real CrimeScan credits).
 * Verifies Step-3 CIN verification writes company + director + verify_id to DB,
 * additive V13 columns present, NOT VERIFIED on failure, no duplicates. Steps 1-9 untouched.
 */
@SpringBootTest
class CrimeScanCinVerificationIntegrationTest {

    private static final String REF = "RTTMT-ONB-CRIMESCAN01";
    private static final String VALID_CIN = "U74995RJ2018PTC061055";

    @Autowired private CompanyDetailsService service;
    @Autowired private MerchantOnboardingRepository onboardingRepository;
    @Autowired private MerchantOnboardingDetailsRepository detailsRepository;
    @Autowired private MerchantOnboardingDirectorRepository directorRepository;

    @MockitoBean private CompanyVerificationProvider companyVerificationProvider;

    private Long onboardingId;

    @BeforeEach
    void setUp() {
        cleanup();
        reset(companyVerificationProvider);
        when(companyVerificationProvider.providerName()).thenReturn("CRIMESCAN");

        MerchantOnboarding app = new MerchantOnboarding();
        app.setOnboardingReference(REF);
        app.setEmail("merchant@example.com");
        app.setMobile("919999999999");
        app.setEmailVerifiedAt(Instant.now());
        app.setMobileVerifiedAt(Instant.now());
        app.setStatus(OnboardingStatus.DRAFT);
        app.setCurrentStage(3);
        app.setCurrentStep(3);

        MerchantOnboardingDetails d = new MerchantOnboardingDetails();
        d.setOnboarding(app);
        // Step-2 NOT NULL columns
        d.setBusinessOperatingName("Merchant Op Name");
        d.setBusinessCategory(BusinessCategory.SOFTWARE_TECHNOLOGY_SAAS);
        d.setBusinessSubcategory("SaaS");
        d.setWebsiteUrl("https://merchant.example.com");
        d.setBusinessDescription("desc");
        d.setExpectedMonthlyVolume(ExpectedMonthlyVolume.TIER_1);
        d.setAverageTransactionValue(new BigDecimal("1000.00"));
        // Step-3 merchant-submitted
        d.setEntityType(BusinessEntityType.PRIVATE_LIMITED);
        d.setCinNumber(VALID_CIN);
        d.setLegalEntityName("Merchant Typed Name");
        d.setRegistryVerificationStatus(RegistryVerificationStatus.NOT_STARTED);
        app.setDetails(d);

        MerchantOnboarding saved = onboardingRepository.save(app);
        onboardingId = saved.getId();
    }

    @AfterEach
    void tearDown() {
        cleanup();
    }

    private void cleanup() {
        onboardingRepository.findByOnboardingReference(REF).ifPresent(a -> onboardingRepository.delete(a));
    }

    @Test
    @DisplayName("Real DB: company + provider fields + verify_id + directors persisted; merchant fields preserved; no dup; VERIFIED")
    void persistsCrimescanMapping() {
        when(companyVerificationProvider.verifyCin(anyString(), anyString())).thenReturn(crimescanSuccess());

        service.verifyCin(REF, BusinessEntityType.PRIVATE_LIMITED, VALID_CIN);

        MerchantOnboardingDetails d = detailsRepository.findByOnboarding_Id(onboardingId).orElseThrow();
        assertThat(d.getRegistryVerificationStatus()).isEqualTo(RegistryVerificationStatus.VERIFIED);
        assertThat(d.getRegistryProvider()).isEqualTo("CRIMESCAN");
        assertThat(d.getRegistryVerifiedAt()).isNotNull();
        assertThat(d.getRegistryVerificationReference()).isEqualTo("6b128f10bed7acd26591bb7d"); // verify_id saved
        assertThat(d.getCinNumber()).isEqualTo(VALID_CIN);
        assertThat(d.getLegalEntityName()).isEqualTo("ZUCOL SERVICES PRIVATE LIMITED");
        assertThat(d.getIncorporationDate()).isEqualTo(LocalDate.of(2018, 4, 27));
        assertThat(d.getCompanyStatus()).isEqualTo("Active");
        assertThat(d.getEntityType()).isEqualTo(BusinessEntityType.PRIVATE_LIMITED); // merchant type untouched
        assertThat(d.getProviderEntityType()).isEqualTo("COMPANY");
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
        assertThat(d.getRegisteredAddress().getAddressLine()).contains("SIGNATURE TOWER");
        // Step-2 merchant data untouched
        assertThat(d.getBusinessOperatingName()).isEqualTo("Merchant Op Name");

        List<MerchantOnboardingDirector> directors = directorRepository.findByOnboarding_Id(onboardingId);
        assertThat(directors).hasSize(2);
        MerchantOnboardingDirector ankush = directors.stream().filter(x -> "05308201".equals(x.getDinNumber())).findFirst().orElseThrow();
        assertThat(ankush.getFullName()).isEqualTo("ANKUSH TAMBI");
        assertThat(ankush.getDesignation()).isEqualTo("Director");
        assertThat(ankush.getAppointmentDate()).isEqualTo(LocalDate.of(2018, 4, 27));
        assertThat(ankush.getDisqualified1642()).isEqualTo("No");
        assertThat(ankush.getDinDeactivated()).isEqualTo("No");
        assertThat(ankush.getSource()).isEqualTo("CRIMESCAN");
    }

    @Test
    @DisplayName("Real DB: re-verify updates existing director by DIN; no duplicate; not blindly deleted")
    void directorSyncNoDuplicate() {
        when(companyVerificationProvider.verifyCin(anyString(), anyString())).thenReturn(crimescanSuccess());
        service.verifyCin(REF, BusinessEntityType.PRIVATE_LIMITED, VALID_CIN);
        int firstCount = directorRepository.findByOnboarding_Id(onboardingId).size();

        service.verifyCin(REF, BusinessEntityType.PRIVATE_LIMITED, VALID_CIN); // re-verify
        List<MerchantOnboardingDirector> after = directorRepository.findByOnboarding_Id(onboardingId);

        assertThat(after).hasSize(firstCount); // no duplicate on repeated verification
        assertThat(after.stream().filter(x -> "05308201".equals(x.getDinNumber())).count()).isEqualTo(1);
    }

    @Test
    @DisplayName("Real DB: failed verification NOT VERIFIED; no directors inserted; no deletion; retry-safe")
    void failedVerificationNotVerified() {
        when(companyVerificationProvider.verifyCin(anyString(), anyString()))
                .thenReturn(new CompanyVerificationResult(false, false, "CRIMESCAN", null, null, null, null, null, null,
                        List.of(), "FAILED", "PROVIDER_AUTHENTICATION_FAILED", null, null));

        service.verifyCin(REF, BusinessEntityType.PRIVATE_LIMITED, VALID_CIN);

        MerchantOnboardingDetails d = detailsRepository.findByOnboarding_Id(onboardingId).orElseThrow();
        assertThat(d.getRegistryVerificationStatus()).isEqualTo(RegistryVerificationStatus.FAILED);
        assertThat(directorRepository.findByOnboarding_Id(onboardingId)).isEmpty();
        // merchant data preserved
        assertThat(d.getLegalEntityName()).isEqualTo("Merchant Typed Name");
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
}
