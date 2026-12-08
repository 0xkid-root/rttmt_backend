package com.rttmt.modules.onboarding;

import com.rttmt.integration.providers.company.CompanyVerificationProvider;
import com.rttmt.modules.onboarding.dto.request.CompanyDetailsRequest;
import com.rttmt.modules.onboarding.entity.MerchantOnboarding;
import com.rttmt.modules.onboarding.entity.MerchantOnboardingDetails;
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
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Verification-staleness on identifier change. CIN reset independent of GSTIN; merchant/PAN/address/incorporation/
 * entity preserved; no CrimeScan call; no Step4; no Steps1-9 rework. No CIN/GSTIN provider contract change.
 */
@ExtendWith(MockitoExtension.class)
class Step3IdentifierChangeStalenessTest {

    private static final String REF = "RTTMT-ONB-STALE01";
    private static final String CIN = "U74995RJ2018PTC061055";
    private static final String CIN2 = "U72900MH2021PTC358912";
    private static final String GSTIN = "09AAVCA3496N1ZM";
    private static final String GSTIN2 = "27AAVCA3496N1ZO";
    private static final String VALID_PAN = "AAACA7823K";
    private static final Instant OLD = Instant.parse("2026-01-01T00:00:00Z");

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
    }

    // ---------------- helpers ----------------

    private MerchantOnboarding app() {
        MerchantOnboarding a = new MerchantOnboarding();
        a.setId(1L);
        a.setOnboardingReference(REF);
        a.setStatus(OnboardingStatus.DRAFT);
        a.setCurrentStage(3);
        a.setCurrentStep(3);
        a.setStepProgress(new ArrayList<>());
        when(onboardingRepository.findByOnboardingReferenceForUpdate(REF)).thenReturn(Optional.of(a));
        return a;
    }

    private MerchantOnboardingDetails existingDetails(MerchantOnboarding app, String cin, String gstin) {
        MerchantOnboardingDetails d = new MerchantOnboardingDetails();
        d.setOnboarding(app);
        d.setEntityType(BusinessEntityType.PRIVATE_LIMITED);
        d.setCinNumber(cin);
        d.setGstin(gstin);
        d.setLegalEntityName("Merchant Legal Name");
        d.setIncorporationDate(LocalDate.of(2018, 4, 27));
        d.setCompanyPanEncrypted(new byte[]{9, 9, 9});
        com.rttmt.modules.onboarding.entity.Address addr = new com.rttmt.modules.onboarding.entity.Address();
        addr.setAddressLine("Merchant Step4/Reg Address");
        d.setRegisteredAddress(addr);
        // CIN verified
        d.setRegistryVerificationStatus(RegistryVerificationStatus.VERIFIED);
        d.setRegistryVerificationReference("cin-verify-id");
        d.setRegistryVerifiedAt(OLD);
        d.setRegistryProvider("CRIMESCAN");
        d.setCompanyStatus("Active");
        d.setCompanyRegistrationNumber("61055");
        d.setCompanyCategory("Company limited by shares");
        d.setClassOfCompany("Private Company");
        d.setCompanySubCategory("Indian Non-Government Company");
        d.setCompanyEmail("x@zucol.in");
        d.setLastBalanceSheetDate(LocalDate.of(2025, 3, 31));
        d.setLastAgmDate(LocalDate.of(2025, 9, 30));
        d.setAuthorisedCapital("₹100,000");
        d.setPaidUpCapital("₹100,000");
        d.setIndustry("Other Business Activities");
        d.setProviderEntityType("COMPANY");
        // GSTIN verified
        d.setGstinVerificationStatus(RegistryVerificationStatus.VERIFIED);
        d.setGstinVerificationReference("gstin-verify-id");
        d.setGstinVerifiedAt(OLD);
        d.setGstinVerifiedGstin(gstin);
        d.setGstinStatus("Active");
        d.setGstinLegalName("GST Legal");
        d.setGstinTradeName("GST Trade");
        d.setGstinRegistrationDate(LocalDate.of(2024, 3, 11));
        d.setGstinConstitutionOfBusiness("Private Limited Company");
        d.setGstinNatureOfBusinessConstitution("SPO");
        d.setGstinTaxpayerType("Regular");
        d.setGstinCancellationDate(LocalDate.of(2024, 4, 1));
        d.setGstinBusinessActivities("Supplier of Services");
        d.setGstinStateJurisdiction("State - Uttar Pradesh");
        d.setGstinCentralJurisdiction("State - CBIC");
        d.setGstinAadhaarVerificationFlag("Yes");
        d.setGstinAadhaarVerificationDate(LocalDate.of(2026, 9, 15));
        d.setGstinEkycVerificationFlag("Not Applicable");
        d.setGstinFieldVisitConducted("No");
        d.setGstinEInvoiceStatus("No");
        d.setGstinCompositionRegistration("NA");
        d.setGstinHsnSacDetails("{\"goods_details\":[],\"service_details\":[]}");
        when(detailsRepository.findByOnboarding_Id(1L)).thenReturn(Optional.of(d));
        return d;
    }

    private CompanyDetailsRequest req(String cin, String gstin) {
        return req(BusinessEntityType.PRIVATE_LIMITED, cin, gstin);
    }

    private CompanyDetailsRequest req(BusinessEntityType type, String cin, String gstin) {
        return new CompanyDetailsRequest(type, cin, "Merchant Legal Name", LocalDate.of(2018, 4, 27), VALID_PAN, gstin);
    }

    private void assertCinCleared(MerchantOnboardingDetails d) {
        assertThat(d.getRegistryVerificationStatus()).isEqualTo(RegistryVerificationStatus.NOT_STARTED);
        assertThat(d.getRegistryVerificationReference()).isNull();
        assertThat(d.getRegistryVerifiedAt()).isNull();
        assertThat(d.getRegistryProvider()).isNull();
        assertThat(d.getCompanyStatus()).isNull();
        assertThat(d.getCompanyRegistrationNumber()).isNull();
        assertThat(d.getCompanyCategory()).isNull();
        assertThat(d.getClassOfCompany()).isNull();
        assertThat(d.getCompanySubCategory()).isNull();
        assertThat(d.getCompanyEmail()).isNull();
        assertThat(d.getLastBalanceSheetDate()).isNull();
        assertThat(d.getLastAgmDate()).isNull();
        assertThat(d.getAuthorisedCapital()).isNull();
        assertThat(d.getPaidUpCapital()).isNull();
        assertThat(d.getIndustry()).isNull();
        assertThat(d.getProviderEntityType()).isNull();
    }

    private void assertCinPreserved(MerchantOnboardingDetails d) {
        assertThat(d.getRegistryVerificationStatus()).isEqualTo(RegistryVerificationStatus.VERIFIED);
        assertThat(d.getRegistryVerificationReference()).isEqualTo("cin-verify-id");
        assertThat(d.getRegistryVerifiedAt()).isEqualTo(OLD);
        assertThat(d.getRegistryProvider()).isEqualTo("CRIMESCAN");
        assertThat(d.getCompanyStatus()).isEqualTo("Active");
        assertThat(d.getCompanyRegistrationNumber()).isEqualTo("61055");
        assertThat(d.getCompanyCategory()).isEqualTo("Company limited by shares");
        assertThat(d.getClassOfCompany()).isEqualTo("Private Company");
        assertThat(d.getCompanySubCategory()).isEqualTo("Indian Non-Government Company");
        assertThat(d.getCompanyEmail()).isEqualTo("x@zucol.in");
        assertThat(d.getLastBalanceSheetDate()).isEqualTo(LocalDate.of(2025, 3, 31));
        assertThat(d.getLastAgmDate()).isEqualTo(LocalDate.of(2025, 9, 30));
        assertThat(d.getAuthorisedCapital()).isEqualTo("₹100,000");
        assertThat(d.getPaidUpCapital()).isEqualTo("₹100,000");
        assertThat(d.getIndustry()).isEqualTo("Other Business Activities");
        assertThat(d.getProviderEntityType()).isEqualTo("COMPANY");
    }

    private void assertGstinCleared(MerchantOnboardingDetails d) {
        assertThat(d.getGstinVerificationStatus()).isEqualTo(RegistryVerificationStatus.NOT_STARTED);
        assertThat(d.getGstinVerificationReference()).isNull();
        assertThat(d.getGstinVerifiedAt()).isNull();
        assertThat(d.getGstinVerifiedGstin()).isNull();
        assertThat(d.getGstinStatus()).isNull();
        assertThat(d.getGstinLegalName()).isNull();
        assertThat(d.getGstinTradeName()).isNull();
        assertThat(d.getGstinRegistrationDate()).isNull();
        assertThat(d.getGstinConstitutionOfBusiness()).isNull();
        assertThat(d.getGstinNatureOfBusinessConstitution()).isNull();
        assertThat(d.getGstinTaxpayerType()).isNull();
        assertThat(d.getGstinCancellationDate()).isNull();
        assertThat(d.getGstinBusinessActivities()).isNull();
        assertThat(d.getGstinStateJurisdiction()).isNull();
        assertThat(d.getGstinCentralJurisdiction()).isNull();
        assertThat(d.getGstinAadhaarVerificationFlag()).isNull();
        assertThat(d.getGstinAadhaarVerificationDate()).isNull();
        assertThat(d.getGstinEkycVerificationFlag()).isNull();
        assertThat(d.getGstinFieldVisitConducted()).isNull();
        assertThat(d.getGstinEInvoiceStatus()).isNull();
        assertThat(d.getGstinCompositionRegistration()).isNull();
        assertThat(d.getGstinHsnSacDetails()).isNull();
    }

    private void assertGstinPreserved(MerchantOnboardingDetails d, String savedGstin) {
        assertThat(d.getGstinVerificationStatus()).isEqualTo(RegistryVerificationStatus.VERIFIED);
        assertThat(d.getGstinVerificationReference()).isEqualTo("gstin-verify-id");
        assertThat(d.getGstinVerifiedAt()).isEqualTo(OLD);
        assertThat(d.getGstinVerifiedGstin()).isEqualTo(savedGstin);
        assertThat(d.getGstinStatus()).isEqualTo("Active");
        assertThat(d.getGstinLegalName()).isEqualTo("GST Legal");
        assertThat(d.getGstinTradeName()).isEqualTo("GST Trade");
        assertThat(d.getGstinRegistrationDate()).isEqualTo(LocalDate.of(2024, 3, 11));
        assertThat(d.getGstinConstitutionOfBusiness()).isEqualTo("Private Limited Company");
        assertThat(d.getGstinNatureOfBusinessConstitution()).isEqualTo("SPO");
        assertThat(d.getGstinTaxpayerType()).isEqualTo("Regular");
        assertThat(d.getGstinCancellationDate()).isEqualTo(LocalDate.of(2024, 4, 1));
        assertThat(d.getGstinBusinessActivities()).isEqualTo("Supplier of Services");
        assertThat(d.getGstinStateJurisdiction()).isEqualTo("State - Uttar Pradesh");
        assertThat(d.getGstinCentralJurisdiction()).isEqualTo("State - CBIC");
        assertThat(d.getGstinAadhaarVerificationFlag()).isEqualTo("Yes");
        assertThat(d.getGstinAadhaarVerificationDate()).isEqualTo(LocalDate.of(2026, 9, 15));
        assertThat(d.getGstinEkycVerificationFlag()).isEqualTo("Not Applicable");
        assertThat(d.getGstinFieldVisitConducted()).isEqualTo("No");
        assertThat(d.getGstinEInvoiceStatus()).isEqualTo("No");
        assertThat(d.getGstinCompositionRegistration()).isEqualTo("NA");
        assertThat(d.getGstinHsnSacDetails()).isNotBlank();
    }

    private void assertMerchantUntouched(MerchantOnboardingDetails d) {
        assertThat(d.getLegalEntityName()).isEqualTo("Merchant Legal Name");
        assertThat(d.getIncorporationDate()).isEqualTo(LocalDate.of(2018, 4, 27));
        assertThat(d.getEntityType()).isEqualTo(BusinessEntityType.PRIVATE_LIMITED);
        assertThat(d.getCompanyPanEncrypted()).isNotNull();      // PAN still encrypted; not cleared/changed by reset
        assertThat(d.getRegisteredAddress().getAddressLine()).isEqualTo("Merchant Step4/Reg Address"); // address untouched
    }

    // ---------------- tests ----------------

    @Test
    @DisplayName("1/4. CIN changes after successful CIN verification; GSTIN unchanged -> CIN reset; GSTIN preserved; merchant preserved")
    void cinChangesOnly() {
        MerchantOnboarding app = app();
        MerchantOnboardingDetails d = existingDetails(app, CIN, GSTIN);
        service.saveCompanyDetails(REF, req(CIN2, GSTIN));
        assertThat(d.getCinNumber()).isEqualTo(CIN2);
        assertCinCleared(d);
        assertGstinPreserved(d, GSTIN);                 // only CIN changes; GSTIN untouched
        assertMerchantUntouched(d);
    }

    @Test
    @DisplayName("2/4. GSTIN changes after successful GSTIN verification; CIN unchanged -> GSTIN reset; CIN preserved; merchant preserved")
    void gstinChangesOnly() {
        MerchantOnboarding app = app();
        MerchantOnboardingDetails d = existingDetails(app, CIN, GSTIN);
        service.saveCompanyDetails(REF, req(CIN, GSTIN2));
        assertThat(d.getGstin()).isEqualTo(GSTIN2);
        assertGstinCleared(d);
        assertCinPreserved(d);                          // only GSTIN changes; CIN untouched
        assertMerchantUntouched(d);
    }

    @Test
    @DisplayName("5. Both identifiers change -> CIN + GSTIN reset; merchant preserved")
    void bothChange() {
        MerchantOnboarding app = app();
        MerchantOnboardingDetails d = existingDetails(app, CIN, GSTIN);
        service.saveCompanyDetails(REF, req(CIN2, GSTIN2));
        assertThat(d.getCinNumber()).isEqualTo(CIN2);
        assertThat(d.getGstin()).isEqualTo(GSTIN2);
        assertCinCleared(d);
        assertGstinCleared(d);
        assertMerchantUntouched(d);
    }

    @Test
    @DisplayName("6. Neither identifier changes -> preserve existing verification result; nothing reset; merchant preserved")
    void neitherChanges() {
        MerchantOnboarding app = app();
        MerchantOnboardingDetails d = existingDetails(app, CIN, GSTIN);
        service.saveCompanyDetails(REF, req(CIN, GSTIN));
        assertCinPreserved(d);
        assertGstinPreserved(d, GSTIN);
        assertMerchantUntouched(d);
    }

    @Test
    @DisplayName("Unchanged identifiers normalized consistently (case/whitespace) -> preserved; not treated as changed")
    void unchangedAfterNormalization() {
        MerchantOnboarding app = app();
        MerchantOnboardingDetails d = existingDetails(app, CIN, GSTIN);
        service.saveCompanyDetails(REF, req("  " + CIN.toLowerCase() + "  ", "  " + GSTIN.toLowerCase() + "  "));
        assertCinPreserved(d);                          // normalized equal -> not changed
        assertGstinPreserved(d, GSTIN);
    }

    @Test
    @DisplayName("7. Null-to-value changes (CIN + GSTIN): reset; CIN requires matching type; GSTIN; nothing stale")
    void nullToValue() {
        // CIN null -> value (SOLE_PROPRIETORSHIP CIN optional); GSTIN null -> value; saved GSTIN initially null
        MerchantOnboarding app = app();
        MerchantOnboardingDetails d = existingDetails(app, null, null);
        d.setEntityType(BusinessEntityType.SOLE_PROPRIETORSHIP);   // CIN optional for non-corporate
        // make verified metadata reflect old null-identifier state
        d.setRegistryVerificationStatus(RegistryVerificationStatus.VERIFIED);
        d.setRegistryVerificationReference("cin-verify-id");
        d.setRegistryVerifiedAt(OLD);
        d.setGstinVerificationStatus(RegistryVerificationStatus.VERIFIED);
        d.setGstinVerificationReference("gstin-verify-id");
        d.setGstinVerifiedAt(OLD);
        d.setGstinVerifiedGstin(null);

        // request uses SOLE_PROPRIETORSHIP + CIN + GSTIN; but assertMerchantUntouched checks PRIVATE; check fields manually
        var request = req(BusinessEntityType.SOLE_PROPRIETORSHIP, CIN, GSTIN);
        service.saveCompanyDetails(REF, request);

        assertThat(d.getCinNumber()).isEqualTo(CIN);
        assertThat(d.getGstin()).isEqualTo(GSTIN);
        // CIN changed null->value
        assertThat(d.getRegistryVerificationStatus()).isEqualTo(RegistryVerificationStatus.NOT_STARTED);
        assertThat(d.getRegistryVerificationReference()).isNull();
        assertThat(d.getRegistryVerifiedAt()).isNull();
        // GSTIN changed null->value
        assertThat(d.getGstinVerificationStatus()).isEqualTo(RegistryVerificationStatus.NOT_STARTED);
        assertThat(d.getGstinVerificationReference()).isNull();
        assertThat(d.getGstinVerifiedAt()).isNull();
        assertThat(d.getGstinVerifiedGstin()).isNull();
    }

    @Test
    @DisplayName("8. Value-to-null changes (CIN + GSTIN where validation permits): reset; verified metadata cleared")
    void valueToNull() {
        // CIN value->null (non-corporate); GSTIN value->null
        MerchantOnboarding app = app();
        MerchantOnboardingDetails d = existingDetails(app, CIN, GSTIN);
        d.setEntityType(BusinessEntityType.SOLE_PROPRIETORSHIP);

        var request = req(BusinessEntityType.SOLE_PROPRIETORSHIP, null, null);
        service.saveCompanyDetails(REF, request);

        assertThat(d.getCinNumber()).isNull();
        assertThat(d.getGstin()).isNull();
        // CIN changed value->null
        assertCinCleared(d);
        // GSTIN changed value->null
        assertGstinCleared(d);
        assertThat(d.getRegisteredAddress().getAddressLine()).isEqualTo("Merchant Step4/Reg Address");
        assertThat(d.getLegalEntityName()).isEqualTo("Merchant Legal Name");
        assertThat(d.getIncorporationDate()).isEqualTo(LocalDate.of(2018, 4, 27));
        assertThat(d.getCompanyPanEncrypted()).isNotNull();
    }

    @Test
    @DisplayName("9. Previous verification references + timestamps cleared correctly; only relevant identifier's; NOT persisted provider requiring re-verify")
    void referencesAndTimestamps() {
        MerchantOnboarding app = app();
        MerchantOnboardingDetails d = existingDetails(app, CIN, GSTIN);
        service.saveCompanyDetails(REF, req(CIN2, GSTIN));
        assertThat(d.getRegistryVerificationReference()).isNull();
        assertThat(d.getRegistryVerifiedAt()).isNull();
        assertThat(d.getGstinVerificationReference()).isEqualTo("gstin-verify-id");   // unchanged GSTIN preserved
        assertThat(d.getGstinVerifiedAt()).isEqualTo(OLD);
    }

    @Test
    @DisplayName("10. No automatic CrimeScan request occurs on Step-3 save/update regardless of identifier change")
    void noAutomaticProviderCall() {
        MerchantOnboarding app = app();
        existingDetails(app, CIN, GSTIN);
        service.saveCompanyDetails(REF, req(CIN2, GSTIN2));
        verifyNoInteractions(companyVerificationProvider);   // no CIN + no GSTIN provider; no retry; explicit re-verify
    }
}
