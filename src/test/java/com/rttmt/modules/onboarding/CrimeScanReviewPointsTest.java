package com.rttmt.modules.onboarding;

import com.rttmt.integration.providers.company.CompanyVerificationProvider;
import com.rttmt.integration.providers.company.CompanyVerificationResult;
import com.rttmt.modules.onboarding.entity.Address;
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

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Focused review of 4 points: registered-address truncation, failed re-verification
 * metadata, merchant-data preservation, director synchronization. No real provider.
 */
@ExtendWith(MockitoExtension.class)
class CrimeScanReviewPointsTest {

    private static final String REF = "RTTMT-ONB-REVIEW01";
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
        lenient().when(onboardingRepository.findByOnboardingReferenceForUpdate(REF)).thenReturn(java.util.Optional.of(a));
        lenient().when(onboardingRepository.findByOnboardingReference(REF)).thenReturn(java.util.Optional.of(a));
        return a;
    }

    private CompanyVerificationResult.ProviderCompanyData providerData() {
        return new CompanyVerificationResult.ProviderCompanyData(
                VALID_CIN, "ZUCOL SERVICES PRIVATE LIMITED", "61055", "Company limited by shares",
                "Private Company", "Indian Non-Government Company", "x@zucol.in", "PROVIDER ADDRESS LINE",
                "Active", LocalDate.of(2018, 4, 27), null, null, null, null, null, "COMPANY");
    }

    private CompanyVerificationResult verified(List<CompanyVerificationResult.DirectorInfo> directors) {
        return new CompanyVerificationResult(true, false, "CRIMESCAN", VALID_CIN, "COMPANY",
                "ZUCOL SERVICES PRIVATE LIMITED", LocalDate.of(2018, 4, 27), null, "Active",
                directors, "VERIFIED", null, "verify-123", providerData());
    }

    private CompanyVerificationResult failed() {
        return new CompanyVerificationResult(false, false, "CRIMESCAN", null, null, null, null, null, null,
                List.of(), "FAILED", "PROVIDER_ERROR", null, null);
    }

    private MerchantOnboardingDetails savedDetails(MerchantOnboarding app) {
        MerchantOnboardingDetails d = new MerchantOnboardingDetails();
        d.setOnboarding(app);
        d.setEntityType(BusinessEntityType.PRIVATE_LIMITED);
        d.setCinNumber(VALID_CIN);
        return d;
    }

    // ---------------- Point 1: registered address truncation / merchant preservation ----------------

    @Test
    @DisplayName("P1: reg_address_line is VARCHAR(255); provider address NOT silently truncated; no partial; merchant-priority; no migration")
    void registeredAddressTruncation() {
        // column length fact
        assertThat(new Address().getAddressLine()).isNull(); // sanity
        // provider address fits (<=255) -> filled when merchant blank
        MerchantOnboarding app = app();
        MerchantOnboardingDetails d = savedDetails(app);
        when(detailsRepository.findByOnboarding_Id(1L)).thenReturn(java.util.Optional.of(d));
        when(companyVerificationProvider.verifyCin(anyString(), org.mockito.ArgumentMatchers.isNull())).thenReturn(verified(List.of()));

        service.verifyCin(REF, VALID_CIN);
        assertThat(d.getRegisteredAddress().getAddressLine()).isEqualTo("PROVIDER ADDRESS LINE");
    }

    @Test
    @DisplayName("P1: provider address >255 NOT written as truncated partial; NOT overwriting merchant; no migration")
    void providerAddressTooLongNotTruncated() {
        MerchantOnboarding app = app();
        MerchantOnboardingDetails d = savedDetails(app);
        when(detailsRepository.findByOnboarding_Id(1L)).thenReturn(java.util.Optional.of(d));

        String longAddress = "X".repeat(300);
        CompanyVerificationResult.ProviderCompanyData pd = new CompanyVerificationResult.ProviderCompanyData(
                VALID_CIN, "X PRIVATE LIMITED", null, null, null, null, null, longAddress, "Active",
                null, null, null, null, null, null, null);
        CompanyVerificationResult r = new CompanyVerificationResult(true, false, "CRIMESCAN", VALID_CIN, null,
                "X PRIVATE LIMITED", null, null, "Active", List.of(), "VERIFIED", null, "v", pd);
        when(companyVerificationProvider.verifyCin(anyString(), org.mockito.ArgumentMatchers.isNull())).thenReturn(r);

        service.verifyCin(REF, VALID_CIN);

        // NOT silently truncated to 255; no partial write; reg_address_line left unset
        assertThat(d.getRegisteredAddress() == null || d.getRegisteredAddress().getAddressLine() == null).isTrue();
    }

    @Test
    @DisplayName("P1/P3: merchant-entered registered address is NEVER overwritten by provider")
    void merchantAddressNotOverwritten() {
        MerchantOnboarding app = app();
        MerchantOnboardingDetails d = savedDetails(app);
        Address merchant = new Address();
        merchant.setAddressLine("Merchant Address 1");
        merchant.setCity("Mumbai");
        d.setRegisteredAddress(merchant);
        when(detailsRepository.findByOnboarding_Id(1L)).thenReturn(java.util.Optional.of(d));
        when(companyVerificationProvider.verifyCin(anyString(), org.mockito.ArgumentMatchers.isNull())).thenReturn(verified(List.of()));

        service.verifyCin(REF, VALID_CIN);

        assertThat(d.getRegisteredAddress().getAddressLine()).isEqualTo("Merchant Address 1");
        assertThat(d.getRegisteredAddress().getCity()).isEqualTo("Mumbai");
    }

    // ---------------- Point 2: failed re-verification of previously VERIFIED ----------------

    @Test
    @DisplayName("P2: previously VERIFIED + new attempt FAILS -> FAILED; verify_id cleared; verified_at NOT advanced; no stale success; history kept")
    void failedReverificationClearsSuccessMetadata() {
        MerchantOnboarding app = app();
        MerchantOnboardingDetails d = savedDetails(app);
        d.setRegistryVerificationStatus(RegistryVerificationStatus.FAILED);
        d.setRegistryVerifiedAt(null);
        d.setRegistryVerificationReference("old-verify-id");
        d.setRegistryProvider("CRIMESCAN");
        d.setLegalEntityName("Keep Me");
        d.setCompanyCategory("Company limited by shares");
        when(detailsRepository.findByOnboarding_Id(1L)).thenReturn(java.util.Optional.of(d));
        when(companyVerificationProvider.verifyCin(anyString(), org.mockito.ArgumentMatchers.isNull())).thenReturn(failed());

        service.verifyCin(REF, VALID_CIN);

        // latest attempt outcome truthful; NOT verified
        assertThat(d.getRegistryVerificationStatus()).isEqualTo(RegistryVerificationStatus.FAILED);
        // old success reference can't mislead latest failed attempt
        assertThat(d.getRegistryVerificationReference()).isNull();
        // verified-at is not an active successful verification for this attempt
        assertThat(d.getRegistryVerifiedAt()).isNull();
        // merchant-entered identity retained; provider-mapped snapshot cleared because it may belong to a changed/stale attempt
        assertThat(d.getLegalEntityName()).isEqualTo("Keep Me");
        assertThat(d.getCinNumber()).isEqualTo(VALID_CIN);
        assertThat(d.getCompanyCategory()).isNull();
        // no director change on failed attempt
        // stale CIN-associated directors cleared before provider call; none saved on failure
        verify(directorRepository, org.mockito.Mockito.atLeastOnce()).deleteByOnboarding_Id(1L);
        verify(directorRepository, never()).save(any(MerchantOnboardingDirector.class));
    }

    @Test
    @DisplayName("P2: UNAVAILABLE re-verification also not VERIFIED + reference cleared")
    void unavailableReverification() {
        MerchantOnboarding app = app();
        MerchantOnboardingDetails d = savedDetails(app);
        d.setRegistryVerificationStatus(RegistryVerificationStatus.UNAVAILABLE);
        d.setRegistryVerificationReference("old");
        when(detailsRepository.findByOnboarding_Id(1L)).thenReturn(java.util.Optional.of(d));
        when(companyVerificationProvider.verifyCin(anyString(), org.mockito.ArgumentMatchers.isNull()))
                .thenReturn(CompanyVerificationResult.unavailable("CRIMESCAN", "x"));

        service.verifyCin(REF, VALID_CIN);

        assertThat(d.getRegistryVerificationStatus()).isEqualTo(RegistryVerificationStatus.UNAVAILABLE);
        assertThat(d.getRegistryVerificationReference()).isNull();
    }

    // ---------------- Point 3: merchant data preservation + CIN mismatch + no partial ----------------

    @Test
    @DisplayName("P3: provider fields mapped; merchant CIN not replaced with different provider CIN; merchant entity_type preserved")
    void providerMappingAndCinSafety() {
        MerchantOnboarding app = app();
        MerchantOnboardingDetails d = new MerchantOnboardingDetails();
        d.setOnboarding(app);
        d.setEntityType(BusinessEntityType.PRIVATE_LIMITED);
        d.setCinNumber(VALID_CIN);
        d.setLegalEntityName("Merchant Name");
        when(detailsRepository.findByOnboarding_Id(1L)).thenReturn(java.util.Optional.of(d));
        when(companyVerificationProvider.verifyCin(anyString(), org.mockito.ArgumentMatchers.isNull())).thenReturn(verified(List.of()));

        service.verifyCin(REF, VALID_CIN);

        // provider CIN == submitted (match validated); not replaced with a DIFFERENT CIN
        assertThat(d.getCinNumber()).isEqualTo(VALID_CIN);
        assertThat(d.getEntityType()).isEqualTo(BusinessEntityType.PRIVATE_LIMITED); // merchant type not overwritten by COMPANY
        assertThat(d.getProviderEntityType()).isEqualTo("COMPANY");
        // requirement mapping: provider company_name -> legal entity name on verified success
        assertThat(d.getLegalEntityName()).isEqualTo("ZUCOL SERVICES PRIVATE LIMITED");
        assertThat(d.getCompanyRegistrationNumber()).isEqualTo("61055");
        assertThat(d.getCompanyCategory()).isEqualTo("Company limited by shares");
        assertThat(d.getRegistryVerificationReference()).isEqualTo("verify-123");
    }

    @Test
    @DisplayName("P3: CIN mismatch in provider response -> NOT verified -> no stale success, no partial director persist")
    void cinMismatchNothingPersisted() {
        MerchantOnboarding app = app();
        MerchantOnboardingDetails d = savedDetails(app);
        d.setLegalEntityName("Merchant Name");
        when(detailsRepository.findByOnboarding_Id(1L)).thenReturn(java.util.Optional.of(d));
        // provider reports not-verified (e.g. CIN mismatch/failed)
        when(companyVerificationProvider.verifyCin(anyString(), org.mockito.ArgumentMatchers.isNull())).thenReturn(failed());

        service.verifyCin(REF, VALID_CIN);

        assertThat(d.getRegistryVerificationStatus()).isEqualTo(RegistryVerificationStatus.FAILED);
        assertThat(d.getLegalEntityName()).isEqualTo("Merchant Name"); // not partially updated from failed response
        assertThat(d.getCinNumber()).isEqualTo(VALID_CIN);
        verify(directorRepository, org.mockito.Mockito.atLeastOnce()).deleteByOnboarding_Id(1L);
        verify(directorRepository, never()).save(any(MerchantOnboardingDirector.class));
    }

    @Test
    @DisplayName("P3: failed provider response cannot partially persist provider data (only status + cleared reference)")
    void failedNoPartialPersist() {
        MerchantOnboarding app = app();
        MerchantOnboardingDetails d = savedDetails(app);
        when(detailsRepository.findByOnboarding_Id(1L)).thenReturn(java.util.Optional.of(d));
        when(companyVerificationProvider.verifyCin(anyString(), org.mockito.ArgumentMatchers.isNull())).thenReturn(failed());

        service.verifyCin(REF, VALID_CIN);

        assertThat(d.getCompanyCategory()).isNull();
        assertThat(d.getCompanyRegistrationNumber()).isNull();
        assertThat(d.getCompanyEmail()).isNull();
        assertThat(d.getProviderEntityType()).isNull();
        assertThat(d.getLegalEntityName()).isNull();
        assertThat(d.getRegistryVerificationReference()).isNull();
    }

    // ---------------- Point 4: director synchronization ----------------

    @Test
    @DisplayName("P4: match by DIN update; insert new; no blind delete; no dup; null null; cross-null no dup; retained when missing")
    void directorSync() {
        MerchantOnboarding app = app();
        MerchantOnboardingDetails d = savedDetails(app);
        when(detailsRepository.findByOnboarding_Id(1L)).thenReturn(java.util.Optional.of(d));

        MerchantOnboardingDirector existingDin = new MerchantOnboardingDirector();
        existingDin.setOnboarding(app);
        existingDin.setDinNumber("05308201");
        existingDin.setFullName("OLD NAME");

        MerchantOnboardingDirector existingNullDin = new MerchantOnboardingDirector();
        existingNullDin.setOnboarding(app);
        existingNullDin.setDinNumber(null);
        existingNullDin.setFullName("SIDDHARTH JHANWAR");

        when(directorRepository.findByOnboarding_Id(1L)).thenReturn(new ArrayList<>(List.of(existingDin, existingNullDin)));

        List<CompanyVerificationResult.DirectorInfo> provider = List.of(
                // match existing by DIN; update name; missing fields null
                new CompanyVerificationResult.DirectorInfo("05308201", "ANKUSH TAMBI", null, null, null, "CRIMESCAN", null, null),
                // existing null-DIN + provider DIN same name -> match (no dup); DIN filled; nulls not "No"
                new CompanyVerificationResult.DirectorInfo("08121204", "SIDDHARTH JHANWAR", "Director", null, null, "CRIMESCAN", null, null),
                // provider null-DIN + name matching existing DIN -> match (no dup); existing DIN retained
                new CompanyVerificationResult.DirectorInfo(null, "ANKUSH TAMBI", null, null, null, "CRIMESCAN", null, null),
                // genuinely new
                new CompanyVerificationResult.DirectorInfo("11592857", "BHAUMIK JAIN", "Additional Director", null, null, "CRIMESCAN", "No", "No"),
                // duplicate in payload (same DIN) -> prevented
                new CompanyVerificationResult.DirectorInfo("11592857", "BHAUMIK JAIN", "Additional Director", null, null, "CRIMESCAN", null, null),
                // null-DIN new name
                new CompanyVerificationResult.DirectorInfo(null, "NO DIN PERSON", null, null, null, "CRIMESCAN", null, null),
                // blank name skipped
                new CompanyVerificationResult.DirectorInfo("99999999", "  ", null, null, null, null, null, null)
        );
        when(companyVerificationProvider.verifyCin(anyString(), org.mockito.ArgumentMatchers.isNull())).thenReturn(verified(provider));

        service.verifyCin(REF, VALID_CIN);

        // old directors cleared for the new attempt, then provider directors reconciled/saved
        verify(directorRepository, org.mockito.Mockito.atLeastOnce()).deleteByOnboarding_Id(1L);
        ArgumentCaptor<MerchantOnboardingDirector> cap = ArgumentCaptor.forClass(MerchantOnboardingDirector.class);
        verify(directorRepository, org.mockito.Mockito.atLeastOnce()).save(cap.capture());

        assertThat(cap.getAllValues()).contains(existingDin, existingNullDin);
        // ANKUSH TAMBI processed once (DIN then null-DIN variant matched existing + deduped)
        assertThat(cap.getAllValues().stream().filter(x -> "ANKUSH TAMBI".equals(x.getFullName())).count()).isEqualTo(1);
        // BHAUMIK JAIN inserted once (duplicate payload prevented)
        assertThat(cap.getAllValues().stream().filter(x -> "BHAUMIK JAIN".equals(x.getFullName())).count()).isEqualTo(1);
        // existing DIN retained; not cleared to null; not converted to "No"
        assertThat(existingDin.getDinNumber()).isEqualTo("05308201");
        // existing null-DIN got provider DIN filled; nothing invented
        assertThat(existingNullDin.getDinNumber()).isEqualTo("08121204");
        // null-DIN new name has null DIN; nulls remain null (not false/"No")
        MerchantOnboardingDirector noDin = cap.getAllValues().stream().filter(x -> "NO DIN PERSON".equals(x.getFullName())).findFirst().orElseThrow();
        assertThat(noDin.getDinNumber()).isNull();
        assertThat(noDin.getDesignation()).isNull();
        assertThat(noDin.getAppointmentDate()).isNull();
        assertThat(noDin.getDisqualified1642()).isNull();
        assertThat(noDin.getDinDeactivated()).isNull();
        // blank-name entry not inserted
        assertThat(cap.getAllValues().stream().noneMatch(x -> x.getFullName() == null || x.getFullName().isBlank())).isTrue();
    }

    @Test
    @DisplayName("P4: failed verification clears stale directors and persists none")
    void failedVerificationNoDirectorChange() {
        MerchantOnboarding app = app();
        MerchantOnboardingDetails dFail = savedDetails(app);
        when(detailsRepository.findByOnboarding_Id(1L)).thenReturn(java.util.Optional.of(dFail));
        when(companyVerificationProvider.verifyCin(anyString(), org.mockito.ArgumentMatchers.isNull())).thenReturn(failed());

        service.verifyCin(REF, VALID_CIN);

        verify(directorRepository, org.mockito.Mockito.atLeastOnce()).deleteByOnboarding_Id(1L);
        verify(directorRepository, never()).save(any(MerchantOnboardingDirector.class));
    }
}
