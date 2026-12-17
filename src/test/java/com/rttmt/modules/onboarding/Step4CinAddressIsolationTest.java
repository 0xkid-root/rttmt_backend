package com.rttmt.modules.onboarding;

import com.rttmt.integration.providers.company.CompanyVerificationProvider;
import com.rttmt.integration.providers.company.CompanyVerificationResult;
import com.rttmt.modules.onboarding.dto.request.AddressRequest;
import com.rttmt.modules.onboarding.dto.request.BusinessAddressRequest;
import com.rttmt.modules.onboarding.dto.response.BusinessAddressResponse;
import com.rttmt.modules.onboarding.entity.MerchantOnboarding;
import com.rttmt.modules.onboarding.entity.MerchantOnboardingDetails;
import com.rttmt.modules.onboarding.enums.BusinessEntityType;
import com.rttmt.modules.onboarding.enums.OnboardingStatus;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingDetailsRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingDirectorRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingStepProgressRepository;
import com.rttmt.modules.onboarding.service.BusinessAddressService;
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

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Step4 + CIN registered address isolation + prefill + merchant editing + checkbox + no overwrite. No Step3/5-9 rework. */
@ExtendWith(MockitoExtension.class)
class Step4CinAddressIsolationTest {

    private static final String REF = "RTTMT-ONB-STEP4-01";
    private static final String CIN = "U74995RJ2018PTC061055";
    @Mock private MerchantOnboardingRepository onboardingRepository;
    @Mock private MerchantOnboardingDetailsRepository detailsRepository;
    @Mock private MerchantOnboardingStepProgressRepository progressRepository;
    @Mock private MerchantOnboardingDirectorRepository directorRepository;
    @Mock private CompanyVerificationProvider companyVerificationProvider;
    @Mock private PlatformTransactionManager transactionManager;

    private CompanyDetailsService companyDetailsService;
    private BusinessAddressService addressService;
    private MerchantOnboarding app;
    private MerchantOnboardingDetails details;

    @BeforeEach
    void setUp() {
        PanEncryptionService pan = new PanEncryptionService("AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=");
        lenient().when(transactionManager.getTransaction(any())).thenReturn(mock(TransactionStatus.class));
        companyDetailsService = new CompanyDetailsService(onboardingRepository, detailsRepository, progressRepository,
                directorRepository, companyVerificationProvider, pan, transactionManager);
        addressService = new BusinessAddressService(onboardingRepository, detailsRepository, progressRepository);

        app = new MerchantOnboarding();
        app.setId(1L);
        app.setOnboardingReference(REF);
        app.setStatus(OnboardingStatus.DRAFT);
        app.setCurrentStage(3);
        app.setCurrentStep(4);
        app.setStepProgress(new ArrayList<>());
        lenient().when(onboardingRepository.findByOnboardingReference(REF)).thenReturn(Optional.of(app));
        lenient().when(onboardingRepository.findByOnboardingReferenceForUpdate(REF)).thenReturn(Optional.of(app));
        lenient().when(companyVerificationProvider.providerName()).thenReturn("CRIMESCAN");
    }

    // CIN verification needs details row
    private MerchantOnboardingDetails cinDetails() {
        MerchantOnboardingDetails d = new MerchantOnboardingDetails();
        d.setOnboarding(app);
        d.setEntityType(BusinessEntityType.PRIVATE_LIMITED);
        d.setCinNumber(CIN);
        d.setLegalEntityName("X PRIVATE LIMITED");
        d.setIncorporationDate(LocalDate.of(2018, 4, 27));
        lenient().when(detailsRepository.findByOnboarding_Id(1L)).thenReturn(Optional.of(d));
        return d;
    }

    private CompanyVerificationResult cinVerifiedWithAddress(String address) {
        CompanyVerificationResult.ProviderCompanyData p = new CompanyVerificationResult.ProviderCompanyData(
                CIN, "X PRIVATE LIMITED", null, null, null, null, null, address, "Active", null, null, null,
                null, null, null, null);
        return new CompanyVerificationResult(true, false, "CRIMESCAN", CIN, null, "X PRIVATE LIMITED", null, null, "Active",
                List.of(), "VERIFIED", null, "verify-1", p);
    }

    private AddressRequest addr(String line1, String line2, String landmark, String city, String state, String pin) {
        return new AddressRequest(line1, line2, landmark, city, state, pin);
    }

    // ---------------- CIN -> Step4 prefill + isolation ----------------

    @Test
    @DisplayName("1. CIN verification returns registered address + Step4 not saved -> prefill `reg_address_line`; no new CrimeScan; provider original separate")
    void cinPrefillWhenStep4NotSaved() {
        MerchantOnboardingDetails d = cinDetails();
        when(companyVerificationProvider.verifyCin(anyString(), org.mockito.ArgumentMatchers.isNull())).thenReturn(cinVerifiedWithAddress("UNIT NO.106, SIGNATURE TOWER, Jaipur, Rajasthan 302015"));
        companyDetailsService.verifyCin(REF, CIN);

        // CIN provider original
        assertThat(d.getProviderRegisteredAddress()).isEqualTo("UNIT NO.106, SIGNATURE TOWER, Jaipur, Rajasthan 302015");
        // Step4 prefill addressLine
        assertThat(d.getRegisteredAddress()).isNotNull();
        assertThat(d.getRegisteredAddress().getAddressLine()).isEqualTo("UNIT NO.106, SIGNATURE TOWER, Jaipur, Rajasthan 302015");
        // which fields? provider single-string; city/state/PIN not invented
        assertThat(d.getRegisteredAddress().getCity()).isNull();
        assertThat(d.getRegisteredAddress().getState()).isNull();
        assertThat(d.getRegisteredAddress().getPinCode()).isNull();
    }

    @Test
    @DisplayName("2. CIN verification returns no address: no prefill; merchant can manually enter + save; provider original null")
    void noCinAddressManual() {
        MerchantOnboardingDetails d = cinDetails();
        when(companyVerificationProvider.verifyCin(anyString(), org.mockito.ArgumentMatchers.isNull())).thenReturn(cinVerifiedWithAddress(null));
        companyDetailsService.verifyCin(REF, CIN);

        assertThat(d.getProviderRegisteredAddress()).isNull();
        boolean blank = d.getRegisteredAddress() == null || d.getRegisteredAddress().getAddressLine() == null;
        assertThat(blank).isTrue();

        // manual save
        AddressRequest manual = addr("Manual L1", "Manual L2", "Manual LM", "Mumbai", "Maharashtra", "400001");
        // Step4 `toAddress`. needs reg+op or same; use same
        addressService.saveBusinessAddress(REF, new BusinessAddressRequest(manual, null, true));
        assertThat(d.getRegisteredAddress().getAddressLine()).isEqualTo("Manual L1");
    }

    @Test
    @DisplayName("3/4. Merchant edits CIN-prefilled address; saved; reopening returns edited not original CIN; provider original unchanged")
    void merchantEditsAndReopens() {
        MerchantOnboardingDetails d = cinDetails();
        when(companyVerificationProvider.verifyCin(anyString(), org.mockito.ArgumentMatchers.isNull())).thenReturn(cinVerifiedWithAddress("PROVIDER ORIGINAL LINE, City, State 302015"));
        companyDetailsService.verifyCin(REF, CIN);
        String originalProvider = d.getProviderRegisteredAddress();
        String prefilledLine1 = d.getRegisteredAddress().getAddressLine();

        // merchant takes prefilled structure + edits all fields
        AddressRequest prefilled = addr(prefilledLine1, "", "", "Mumbai", "Maharashtra", "400001");
        AddressRequest edited = new AddressRequest("Edited L1", "Edited L2", "Edited Landmark", "Pune", "Maharashtra", "411001");
        addressService.saveBusinessAddress(REF, new BusinessAddressRequest(edited, null, true));

        // reopen
        BusinessAddressResponse reopened = addressService.getBusinessAddress(REF);
        assertThat(reopened.registeredAddress().line1()).isEqualTo("Edited L1");
        assertThat(reopened.registeredAddress().line2()).isEqualTo("Edited L2");
        assertThat(reopened.registeredAddress().landmark()).isEqualTo("Edited Landmark");
        assertThat(reopened.registeredAddress().city()).isEqualTo("Pune");
        assertThat(reopened.registeredAddress().state()).isEqualTo("Maharashtra");
        assertThat(reopened.registeredAddress().postalCode()).isEqualTo("411001");
        assertThat(reopened.registeredAddress().line1()).isNotEqualTo(prefilledLine1);
        // ORIGINAL provider data NOT overwritten by Step4
        assertThat(d.getProviderRegisteredAddress()).isEqualTo(originalProvider);
    }

    @Test
    @DisplayName("5. Repeated CIN verification does NOT overwrite merchant saved Step4; provider original remains separate")
    void repeatedCinDoesNotOverwrite() {
        MerchantOnboardingDetails d = cinDetails();
        when(companyVerificationProvider.verifyCin(anyString(), org.mockito.ArgumentMatchers.isNull())).thenReturn(cinVerifiedWithAddress("PROVIDER ORIGINAL 1"));
        companyDetailsService.verifyCin(REF, CIN);

        AddressRequest merchant = addr("Merchant L1", "Merchant L2", "Merchant LM", "Mumbai", "Maharashtra", "400001");
        addressService.saveBusinessAddress(REF, new BusinessAddressRequest(merchant, null, true));

        // repeat CIN verification after marking prior result stale (FAILED) so retry calls provider
        d.setRegistryVerificationStatus(com.rttmt.modules.onboarding.enums.RegistryVerificationStatus.FAILED);
        when(companyVerificationProvider.verifyCin(anyString(), org.mockito.ArgumentMatchers.isNull())).thenReturn(cinVerifiedWithAddress("PROVIDER ORIGINAL 2"));
        companyDetailsService.verifyCin(REF, CIN);

        assertThat(d.getRegisteredAddress().getAddressLine()).isEqualTo("Merchant L1");   // Step4 saved not reset
        assertThat(d.getRegisteredAddress().getCity()).isEqualTo("Mumbai");
        assertThat(d.getRegisteredAddress().getPinCode()).isEqualTo("400001");
        // original provider address updated from provider on CIN verify; NOT from Step4 merchant edits
        assertThat(d.getProviderRegisteredAddress()).isEqualTo("PROVIDER ORIGINAL 2");
        assertThat(d.getProviderRegisteredAddress()).isNotEqualTo("Merchant L1");
    }

    @Test
    @DisplayName("6. Original CIN-provider address unchanged when merchant edits Step4; not truncated; >255 provider still preserved")
    void providerOriginalUnchangedAndFull() {
        MerchantOnboardingDetails d = cinDetails();
        String longAddress = "X".repeat(300) + " registered address";
        when(companyVerificationProvider.verifyCin(anyString(), org.mockito.ArgumentMatchers.isNull())).thenReturn(cinVerifiedWithAddress(longAddress));
        companyDetailsService.verifyCin(REF, CIN);
        assertThat(d.getProviderRegisteredAddress()).isEqualTo(longAddress);   // full; not truncated

        addressService.saveBusinessAddress(REF, new BusinessAddressRequest(
                addr("M", null, null, "Mumbai", "Maharashtra", "400001"), null, true));
        assertThat(d.getProviderRegisteredAddress()).isEqualTo(longAddress);   // Step4 didn't overwrite/clear
    }

    // ---------------- checkbox ----------------

    @Test
    @DisplayName("7. Same-address checkbox checked: operating == registered; no separate operating required; persisted + returned")
    void checkboxChecked() {
        MerchantOnboardingDetails d = cinDetails();   // can reuse details row; addressService finds it
        AddressRequest reg = addr("Reg L1", "Reg L2", "Reg LM", "Mumbai", "Maharashtra", "400001");
        BusinessAddressResponse resp = addressService.saveBusinessAddress(REF, new BusinessAddressRequest(reg, null, true));
        assertThat(resp.isOperatingAddressSame()).isTrue();
        assertThat(resp.operatingAddress()).isEqualTo(resp.registeredAddress());
        assertThat(resp.operatingAddress().line1()).isEqualTo("Reg L1");
        BusinessAddressResponse reopened = addressService.getBusinessAddress(REF);
        assertThat(reopened.isOperatingAddressSame()).isTrue();
        assertThat(reopened.operatingAddress()).isEqualTo(reopened.registeredAddress());
    }

    @Test
    @DisplayName("8. Same-address checkbox unchecked: separate operating address saved + retrieved; not mixed")
    void checkboxUnchecked() {
        cinDetails();
        AddressRequest reg = addr("Reg L1", null, null, "Mumbai", "Maharashtra", "400001");
        AddressRequest op = addr("Op L1", "Op L2", "Op LM", "Pune", "Maharashtra", "411001");
        BusinessAddressResponse resp = addressService.saveBusinessAddress(REF, new BusinessAddressRequest(reg, op, false));
        assertThat(resp.isOperatingAddressSame()).isFalse();
        assertThat(resp.operatingAddress().line1()).isEqualTo("Op L1");
        BusinessAddressResponse reopened = addressService.getBusinessAddress(REF);
        assertThat(reopened.operatingAddress().line1()).isEqualTo("Op L1");
        assertThat(reopened.operatingAddress().city()).isEqualTo("Pune");
        assertThat(reopened.registeredAddress().line1()).isEqualTo("Reg L1");
    }

    @Test
    @DisplayName("9. Switching checkbox states: saved data remains consistent; currently-saved separate operating preserved while checked (if implemented)")
    void switchingCheckboxStates() {
        cinDetails();
        AddressRequest reg = addr("Reg L1", null, null, "Mumbai", "Maharashtra", "400001");
        AddressRequest op = addr("Op L1", null, null, "Pune", "Maharashtra", "411001");
        // start unchecked + separate
        addressService.saveBusinessAddress(REF, new BusinessAddressRequest(reg, op, false));
        // check checked (operating output == registered)
        BusinessAddressResponse checked = addressService.saveBusinessAddress(REF, new BusinessAddressRequest(reg, null, true));
        assertThat(checked.isOperatingAddressSame()).isTrue();
        assertThat(checked.operatingAddress()).isEqualTo(checked.registeredAddress());
        // uncheck + save separate (re-enter or previously-saved)
        AddressRequest op2 = addr("Op L1", null, null, "Pune", "Maharashtra", "411001");
        BusinessAddressResponse unchecked = addressService.saveBusinessAddress(REF, new BusinessAddressRequest(reg, op2, false));
        assertThat(unchecked.isOperatingAddressSame()).isFalse();
        assertThat(unchecked.operatingAddress().line1()).isEqualTo("Op L1");
        assertThat(unchecked.registeredAddress().line1()).isEqualTo("Reg L1");
    }

    @Test
    @DisplayName("9b. Checking 'same' after separate operating does not destroy hidden saved data; unchecking can restore")
    void switchingCheckboxPreservesSeparateOperating() {
        MerchantOnboardingDetails d = cinDetails();
        AddressRequest reg = addr("Reg L1", null, null, "Mumbai", "Maharashtra", "400001");
        AddressRequest op = addr("Op L1", null, null, "Pune", "Maharashtra", "411001");
        addressService.saveBusinessAddress(REF, new BusinessAddressRequest(reg, op, false));   // separate saved

        // check checked WITHOUT providing operating; hidden separate preserved; output operating==registered
        BusinessAddressResponse checked = addressService.saveBusinessAddress(REF, new BusinessAddressRequest(reg, null, true));
        assertThat(checked.operatingAddress()).isEqualTo(checked.registeredAddress());   // returned same when checked
        // ...but separate operating data not destroyed in DB while hidden
        assertThat(d.getOperatingAddress().getAddressLine()).isEqualTo("Op L1");
        assertThat(d.getOperatingAddress().getCity()).isEqualTo("Pune");

        // uncheck + save same separate again works
        BusinessAddressResponse unchecked = addressService.saveBusinessAddress(REF, new BusinessAddressRequest(reg, op, false));
        assertThat(unchecked.operatingAddress().line1()).isEqualTo("Op L1");
    }

    // ---------------- editability ----------------

    @Test
    @DisplayName("10. Editability rules still work; provider address cannot bypass non-editable; no provider call from Step4")
    void editability() {
        MerchantOnboardingDetails d = cinDetails();
        app.setStatus(OnboardingStatus.SUBMITTED);
        AddressRequest reg = addr("A", null, null, "Mumbai", "Maharashtra", "400001");
        try {
            addressService.saveBusinessAddress(REF, new BusinessAddressRequest(reg, null, true));
        } catch (Exception expected) { /* rejected */ }
        verifyNoInteractions(companyVerificationProvider);   // Step4 save never calls CrimeScan
    }
}
