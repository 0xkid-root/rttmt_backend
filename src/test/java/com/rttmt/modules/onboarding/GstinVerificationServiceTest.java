package com.rttmt.modules.onboarding;

import com.rttmt.integration.providers.kyc.GstinVerificationProvider;
import com.rttmt.integration.providers.kyc.GstinVerificationResult;
import com.rttmt.modules.onboarding.entity.MerchantOnboarding;
import com.rttmt.modules.onboarding.entity.MerchantOnboardingDetails;
import com.rttmt.modules.onboarding.enums.OnboardingStatus;
import com.rttmt.modules.onboarding.enums.RegistryVerificationStatus;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingDetailsRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingRepository;
import com.rttmt.modules.onboarding.service.companydetails.GstinVerificationService;
import com.rttmt.shared.exception.BusinessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** GSTIN verification service: ownership, editable, validation, safe transactional persistence, separate from CIN/PAN/address. */
@ExtendWith(MockitoExtension.class)
class GstinVerificationServiceTest {

    private static final String REF = "RTTMT-ONB-GSTIN01";
    private static final String GSTIN = "09AAVCA3496N1ZM";
    private static final String EMAIL = "merchant@example.com";

    @Mock private MerchantOnboardingRepository onboardingRepository;
    @Mock private MerchantOnboardingDetailsRepository detailsRepository;
    @Mock private GstinVerificationProvider gstinVerificationProvider;
    @Mock private PlatformTransactionManager transactionManager;

    private GstinVerificationService service;

    @BeforeEach
    void setUp() {
        lenient().when(transactionManager.getTransaction(any())).thenReturn(mock(TransactionStatus.class));
        service = new GstinVerificationService(onboardingRepository, detailsRepository, gstinVerificationProvider,
                transactionManager, new ObjectMapper());
        lenient().when(gstinVerificationProvider.providerName()).thenReturn("CRIMESCAN");
    }

    private MerchantOnboarding app(OnboardingStatus status) {
        MerchantOnboarding a = new MerchantOnboarding();
        a.setId(1L);
        a.setOnboardingReference(REF);
        a.setEmail(EMAIL);
        a.setMobile("919999999999");
        a.setStatus(status);
        a.setStepProgress(new ArrayList<>());
        lenient().when(onboardingRepository.findByOnboardingReference(REF)).thenReturn(Optional.of(a));
        lenient().when(onboardingRepository.findByOnboardingReferenceForUpdate(REF)).thenReturn(Optional.of(a));
        return a;
    }

    private Authentication auth(String name) {
        return new UsernamePasswordAuthenticationToken(name, "n/a", List.of());
    }

    private MerchantOnboardingDetails details(MerchantOnboarding app) {
        MerchantOnboardingDetails d = new MerchantOnboardingDetails();
        d.setOnboarding(app);
        d.setGstin(GSTIN);                                  // merchant-submitted; NOT overwritten
        d.setCinNumber("U74995RJ2018PTC061055");            // CIN NOT touched
        d.setLegalEntityName("Merchant CIN Name");          // CIN-verified NOT overwritten by GSTIN
        d.setCompanyPanEncrypted(new byte[]{1, 2, 3});      // PAN NOT touched
        d.setRegistryVerificationStatus(RegistryVerificationStatus.VERIFIED); // CIN NOT touched
        d.setRegistryVerifiedAt(Instant.parse("2026-01-01T00:00:00Z"));
        d.setRegistryVerificationReference("cin-verify-id");
        lenient().when(detailsRepository.findByOnboarding_Id(1L)).thenReturn(Optional.of(d));
        return d;
    }

    private GstinVerificationResult gstinSuccess() {
        GstinVerificationResult.GstinData d = new GstinVerificationResult.GstinData(
                GSTIN, "AT MOON VENTURES PRIVATE LIMITED", "AT MOON VENTURES PRIVATE LIMITED", "Active",
                LocalDate.of(2024, 3, 11), null, "Private Limited Company", "SPO", "Regular",
                List.of("Supplier of Services"), "State - Uttar Pradesh, Zone - Lucknow II", "State - CBIC, Zone - LUCKNOW",
                "Yes", LocalDate.of(2026, 9, 15), "Not Applicable", "No", "No", "NA",
                List.of(), List.of(new GstinVerificationResult.HsnSacDetail("998314", "IT design services")));
        return new GstinVerificationResult(true, false, "CRIMESCAN", GSTIN, "6b13eaa5bed7acd2659bece8", "VERIFIED", null, d);
    }

    private GstinVerificationResult gstinFailed() {
        return new GstinVerificationResult(false, false, "CRIMESCAN", null, null, "FAILED", "PROVIDER_ERROR", null);
    }

    // ---------------- successful persistence ----------------

    @Test
    @DisplayName("14. Successful verification persisted separately; merchant `gstin`, CIN, PAN, address, CIN-registry NOT overwritten; no duplicate")
    void persistsSuccessfulSeparately() {
        MerchantOnboarding app = app(OnboardingStatus.DRAFT);
        MerchantOnboardingDetails d = details(app);
        when(gstinVerificationProvider.verifyGstin(GSTIN)).thenReturn(gstinSuccess());

        var resp = service.verifyGstin(REF, GSTIN, auth(EMAIL));

        assertThat(resp.gstinVerificationStatus()).isEqualTo(RegistryVerificationStatus.VERIFIED);
        assertThat(resp.gstinVerificationReference()).isEqualTo("6b13eaa5bed7acd2659bece8");
        // persisted on EXISTING details; no duplicate
        assertThat(d.getGstinVerificationStatus()).isEqualTo(RegistryVerificationStatus.VERIFIED);
        assertThat(d.getGstinVerifiedGstin()).isEqualTo(GSTIN);
        assertThat(d.getGstinVerificationReference()).isEqualTo("6b13eaa5bed7acd2659bece8");
        assertThat(d.getGstinVerifiedAt()).isNotNull();
        assertThat(d.getGstinStatus()).isEqualTo("Active");           // raw; NOT converted
        assertThat(d.getGstinLegalName()).isEqualTo("AT MOON VENTURES PRIVATE LIMITED");
        assertThat(d.getGstinTradeName()).isEqualTo("AT MOON VENTURES PRIVATE LIMITED");
        assertThat(d.getGstinRegistrationDate()).isEqualTo(LocalDate.of(2024, 3, 11));
        assertThat(d.getGstinConstitutionOfBusiness()).isEqualTo("Private Limited Company");
        assertThat(d.getGstinNatureOfBusinessConstitution()).isEqualTo("SPO");
        assertThat(d.getGstinTaxpayerType()).isEqualTo("Regular");
        assertThat(d.getGstinBusinessActivities()).isEqualTo("Supplier of Services");
        assertThat(d.getGstinStateJurisdiction()).contains("Uttar Pradesh");
        assertThat(d.getGstinCentralJurisdiction()).contains("LUCKNOW");
        assertThat(d.getGstinAadhaarVerificationFlag()).isEqualTo("Yes");
        assertThat(d.getGstinAadhaarVerificationDate()).isEqualTo(LocalDate.of(2026, 9, 15));
        assertThat(d.getGstinEkycVerificationFlag()).isEqualTo("Not Applicable");
        assertThat(d.getGstinFieldVisitConducted()).isEqualTo("No");
        assertThat(d.getGstinEInvoiceStatus()).isEqualTo("No");
        assertThat(d.getGstinCompositionRegistration()).isEqualTo("NA");
        assertThat(d.getGstinHsnSacDetails()).contains("998314");
        // NOT overwriting merchant/CIN/PAN/CIN-registry/address
        assertThat(d.getGstin()).isEqualTo(GSTIN);                      // `gstin` merchant NOT overwritten
        assertThat(d.getCinNumber()).isEqualTo("U74995RJ2018PTC061055");
        assertThat(d.getLegalEntityName()).isEqualTo("Merchant CIN Name"); // NOT overwritten by GST legal/trade name
        assertThat(d.getCompanyPanEncrypted()).containsExactly(1, 2, 3);  // PAN NOT touched
        assertThat(d.getRegistryVerificationStatus()).isEqualTo(RegistryVerificationStatus.VERIFIED); // CIN registry untouched
        assertThat(d.getRegistryVerificationReference()).isEqualTo("cin-verify-id");
        assertThat(d.getRegistryVerifiedAt()).isEqualTo(Instant.parse("2026-01-01T00:00:00Z"));
        verify(detailsRepository).save(d);
    }

    // ---------------- 12. merchant ownership ----------------

    @Test
    @DisplayName("12. Merchant ownership: authenticated caller must match onboarding; no provider call on mismatch; no auth rework")
    void ownershipValidation() {
        app(OnboardingStatus.DRAFT);
        details(app(OnboardingStatus.DRAFT));
        // caller does NOT own onboarding
        assertThatThrownBy(() -> service.verifyGstin(REF, GSTIN, auth("someone-else@example.com")))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("Access is denied");
        verify(gstinVerificationProvider, never()).verifyGstin(anyString());
        verify(detailsRepository, never()).save(any());
    }

    @Test
    @DisplayName("12b. Unauthenticated / anonymous rejected; no provider call")
    void unauthenticated() {
        app(OnboardingStatus.DRAFT);
        details(app(OnboardingStatus.DRAFT));
        assertThatThrownBy(() -> service.verifyGstin(REF, GSTIN, null)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.verifyGstin(REF, GSTIN, new UsernamePasswordAuthenticationToken("anonymousUser", "n/a")))
                .isInstanceOf(BusinessException.class);
        verify(gstinVerificationProvider, never()).verifyGstin(anyString());
    }

    // ---------------- 13. non-editable onboarding ----------------

    @Test
    @DisplayName("13. Non-editable onboarding (not DRAFT/NEEDS_CORRECTION): no provider call; no persist")
    void nonEditable() {
        app(OnboardingStatus.SUBMITTED);
        assertThatThrownBy(() -> service.verifyGstin(REF, GSTIN, auth(EMAIL)))
                .isInstanceOf(BusinessException.class).hasMessageContaining("not editable");
        verify(gstinVerificationProvider, never()).verifyGstin(anyString());
        verify(detailsRepository, never()).save(any());
    }

    @Test
    @DisplayName("NEEDS_CORRECTION is editable")
    void needsCorrectionEditable() {
        MerchantOnboarding app = app(OnboardingStatus.NEEDS_CORRECTION);
        details(app);
        when(gstinVerificationProvider.verifyGstin(GSTIN)).thenReturn(gstinSuccess());
        service.verifyGstin(REF, GSTIN, auth(EMAIL));
        verify(gstinVerificationProvider).verifyGstin(GSTIN);
    }

    // ---------------- invalid GSTIN (3) ----------------

    @Test
    @DisplayName("3. Invalid GSTIN format rejected before provider; no persist")
    void invalidGstin() {
        app(OnboardingStatus.DRAFT);
        details(app(OnboardingStatus.DRAFT));
        assertThatThrownBy(() -> service.verifyGstin(REF, "BADGSTIN", auth(EMAIL)))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.verifyGstin(REF, "", auth(EMAIL))).isInstanceOf(BusinessException.class);
        verify(gstinVerificationProvider, never()).verifyGstin(anyString());
    }

    // ---------------- 15. failed verification does not persist unverified provider data ----------------

    @Test
    @DisplayName("15. Failed verification NOT VERIFIED; no provider data persisted; reference cleared; verified_at not advanced; `gstin`/CIN/PAN untouched")
    void failedVerificationNoUnverifiedData() {
        MerchantOnboarding app = app(OnboardingStatus.DRAFT);
        MerchantOnboardingDetails d = details(app);
        d.setGstinVerificationStatus(RegistryVerificationStatus.VERIFIED);
        d.setGstinVerificationReference("old-verify-id");
        d.setGstinVerifiedAt(Instant.parse("2026-01-01T00:00:00Z"));
        d.setGstinLegalName("Keep Me");
        when(gstinVerificationProvider.verifyGstin(GSTIN)).thenReturn(gstinFailed());

        service.verifyGstin(REF, GSTIN, auth(EMAIL));

        assertThat(d.getGstinVerificationStatus()).isEqualTo(RegistryVerificationStatus.FAILED);
        assertThat(d.getGstinVerificationReference()).isNull();                 // stale success cleared
        assertThat(d.getGstinVerifiedAt()).isEqualTo(Instant.parse("2026-01-01T00:00:00Z")); // not advanced
        assertThat(d.getGstinLegalName()).isEqualTo("Keep Me");               // provider data not partially applied
        assertThat(d.getGstin()).isEqualTo(GSTIN);                            // merchant untouched
        assertThat(d.getCinNumber()).isEqualTo("U74995RJ2018PTC061055");      // CIN untouched
        assertThat(d.getRegistryVerificationStatus()).isEqualTo(RegistryVerificationStatus.VERIFIED); // CIN registry untouched
        verify(detailsRepository).save(d);                                    // only status/reference change
    }

    @Test
    @DisplayName("Unknown onboarding reference -> NOT_FOUND; no provider call")
    void unknownReference() {
        when(onboardingRepository.findByOnboardingReferenceForUpdate(REF)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.verifyGstin(REF, GSTIN, auth(EMAIL))).isInstanceOf(com.rttmt.shared.exception.ResourceNotFoundException.class);
        verify(gstinVerificationProvider, never()).verifyGstin(anyString());
    }

    // ---------------- Direct verification before final PUT ----------------

    @Test
    @DisplayName("Submitted GSTIN may differ before PUT and is persisted as pending verification")
    void submittedGstinVerifiedBeforeSave() {
        MerchantOnboarding app = app(OnboardingStatus.DRAFT);
        MerchantOnboardingDetails d = details(app);              // saved `gstin` = GSTIN
        String other = "27AAVCA3496N1ZO";                        // different (format-valid) GSTIN
        when(gstinVerificationProvider.verifyGstin(other)).thenReturn(
                new GstinVerificationResult(true, false, "CRIMESCAN", other,
                        "pending-gst-verify-id", "VERIFIED", null, null));

        var response = service.verifyGstin(REF, other, auth(EMAIL));

        verify(gstinVerificationProvider).verifyGstin(other);
        verify(detailsRepository).save(d);
        assertThat(d.getGstin()).isEqualTo(other);
        assertThat(d.getGstinVerifiedGstin()).isEqualTo(other);
        assertThat(d.getGstinVerificationStatus()).isEqualTo(RegistryVerificationStatus.VERIFIED);
        assertThat(response.gstin()).isEqualTo(other);
    }

    @Test
    @DisplayName("No existing details row is created/reused as one pending verification record")
    void noExistingDetailsRow() {
        MerchantOnboarding app = app(OnboardingStatus.DRAFT);
        when(detailsRepository.findByOnboarding_Id(1L)).thenReturn(Optional.empty());
        when(gstinVerificationProvider.verifyGstin(GSTIN)).thenReturn(
                new GstinVerificationResult(true, false, "CRIMESCAN", GSTIN,
                        "gst-verify-id", "VERIFIED", null, null));

        var response = service.verifyGstin(REF, GSTIN, auth(EMAIL));

        verify(gstinVerificationProvider).verifyGstin(GSTIN);
        verify(detailsRepository).save(any(MerchantOnboardingDetails.class));
        assertThat(app.getDetails()).isNotNull();
        assertThat(app.getDetails().getGstin()).isEqualTo(GSTIN);
        assertThat(app.getDetails().getGstinVerifiedGstin()).isEqualTo(GSTIN);
        assertThat(response.gstinVerificationStatus()).isEqualTo(RegistryVerificationStatus.VERIFIED);
    }

    @Test
    @DisplayName("1c. Saved `gstin` matches submitted (case-insensitive) -> provider called; `gstin` unchanged; verified stored separately")
    void savedMatchesSubmittedCaseInsensitive() {
        MerchantOnboarding app = app(OnboardingStatus.DRAFT);
        MerchantOnboardingDetails d = details(app);
        d.setGstin(GSTIN.toLowerCase());
        when(gstinVerificationProvider.verifyGstin(GSTIN)).thenReturn(gstinSuccess());
        service.verifyGstin(REF, GSTIN, auth(EMAIL));
        verify(gstinVerificationProvider).verifyGstin(GSTIN);
        assertThat(d.getGstin()).isEqualTo(GSTIN);               // normalized merchant/pending GSTIN
        assertThat(d.getGstinVerifiedGstin()).isEqualTo(GSTIN);  // provider verified stored separately
    }

    // ---------------- Point 2: caller identity from trusted Authentication only ----------------

    @Test
    @DisplayName("2. Caller identity from Authentication only; NOT request-supplied; onboardingReference match removed")
    void ownershipFromTrustedAuthOnly() {
        MerchantOnboarding app = app(OnboardingStatus.DRAFT);
        details(app);
        // caller name equal to `onboardingReference` (request value) is NOT ownership
        assertThatThrownBy(() -> service.verifyGstin(REF, GSTIN, auth(REF))).isInstanceOf(BusinessException.class);
        // caller name equal to someone else's email is NOT ownership
        assertThatThrownBy(() -> service.verifyGstin(REF, GSTIN, auth("attacker@evil.com"))).isInstanceOf(BusinessException.class);
        verify(gstinVerificationProvider, never()).verifyGstin(anyString());
        // own onboarding email (trusted match to DB record) passes ownership
        when(gstinVerificationProvider.verifyGstin(GSTIN)).thenReturn(gstinSuccess());
        service.verifyGstin(REF, GSTIN, auth(EMAIL));
        verify(gstinVerificationProvider).verifyGstin(GSTIN);
    }

    @Test
    @DisplayName("Different onboarding references do not reuse or overwrite each other's GSTIN verification")
    void verificationIsScopedToOnboardingReference() {
        MerchantOnboarding first = app(OnboardingStatus.DRAFT);
        MerchantOnboardingDetails firstDetails = details(first);

        MerchantOnboarding second = new MerchantOnboarding();
        second.setId(2L);
        second.setOnboardingReference("RTTMT-ONB-OTHER");
        second.setEmail(EMAIL);
        second.setMobile("919999999999");
        second.setStatus(OnboardingStatus.DRAFT);
        MerchantOnboardingDetails secondDetails = new MerchantOnboardingDetails();
        secondDetails.setOnboarding(second);

        when(onboardingRepository.findByOnboardingReferenceForUpdate("RTTMT-ONB-OTHER"))
                .thenReturn(Optional.of(second));
        when(detailsRepository.findByOnboarding_Id(2L)).thenReturn(Optional.of(secondDetails));
        when(gstinVerificationProvider.verifyGstin(GSTIN)).thenReturn(gstinSuccess());

        service.verifyGstin(REF, GSTIN, auth(EMAIL));
        service.verifyGstin("RTTMT-ONB-OTHER", GSTIN, auth(EMAIL));

        assertThat(firstDetails.getGstinVerifiedGstin()).isEqualTo(GSTIN);
        assertThat(secondDetails.getGstinVerifiedGstin()).isEqualTo(GSTIN);
        assertThat(firstDetails).isNotSameAs(secondDetails);
        verify(gstinVerificationProvider, times(2)).verifyGstin(GSTIN);
    }

    @Test
    @DisplayName("Repeating the same VERIFIED GSTIN reuses persisted details and does not call CrimeScan again")
    void reusesSameVerifiedGstin() {
        MerchantOnboarding app = app(OnboardingStatus.DRAFT);
        MerchantOnboardingDetails d = details(app);
        d.setGstinVerificationStatus(RegistryVerificationStatus.VERIFIED);
        d.setGstinVerifiedGstin(GSTIN);
        d.setGstinVerificationReference("saved-reference");

        var response = service.verifyGstin(REF, GSTIN, auth(EMAIL));

        assertThat(response.gstinVerificationReference()).isEqualTo("saved-reference");
        verify(gstinVerificationProvider, never()).verifyGstin(anyString());
    }

    @Test
    @DisplayName("A PENDING duplicate request is rejected without another provider call")
    void duplicatePendingRequestIsRejected() {
        MerchantOnboarding app = app(OnboardingStatus.DRAFT);
        MerchantOnboardingDetails d = details(app);
        d.setGstinVerificationStatus(RegistryVerificationStatus.PENDING);
        d.setUpdatedAt(java.time.Instant.now());

        assertThatThrownBy(() -> service.verifyGstin(REF, GSTIN, auth(EMAIL)))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("already in progress");
        verify(gstinVerificationProvider, never()).verifyGstin(anyString());
    }

    @Test
    @DisplayName("Failed verification can be retried")
    void failedVerificationCanBeRetried() {
        MerchantOnboarding app = app(OnboardingStatus.DRAFT);
        MerchantOnboardingDetails d = details(app);
        d.setGstinVerificationStatus(RegistryVerificationStatus.FAILED);
        when(gstinVerificationProvider.verifyGstin(GSTIN))
                .thenReturn(gstinFailed())
                .thenReturn(gstinSuccess());

        service.verifyGstin(REF, GSTIN, auth(EMAIL));
        service.verifyGstin(REF, GSTIN, auth(EMAIL));

        verify(gstinVerificationProvider, times(2)).verifyGstin(GSTIN);
    }

    // ---------------- Point 3: goods_details + service_details incl empty arrays + nullable ----------------

    @Test
    @DisplayName("3. goods_details + service_details preserved in `gstin_hsn_sac_details` incl nullable; no invented")
    void hsnDetailsPreserved() {
        MerchantOnboarding app = app(OnboardingStatus.DRAFT);
        MerchantOnboardingDetails d = details(app);
        GstinVerificationResult.GstinData data = new GstinVerificationResult.GstinData(
                GSTIN, null, null, "Active", null, null, null, null, null, java.util.List.of(), null, null, null, null,
                null, null, null, null,
                java.util.List.of(new GstinVerificationResult.HsnSacDetail(null, "goods desc"),
                        new GstinVerificationResult.HsnSacDetail("12345678", null)),
                java.util.List.of(new GstinVerificationResult.HsnSacDetail("998314", "IT services"),
                        new GstinVerificationResult.HsnSacDetail(null, null)));
        when(gstinVerificationProvider.verifyGstin(GSTIN)).thenReturn(
                new GstinVerificationResult(true, false, "CRIMESCAN", GSTIN, "v", "VERIFIED", null, data));

        service.verifyGstin(REF, GSTIN, auth(EMAIL));

        String json = d.getGstinHsnSacDetails();
        assertThat(json).contains("goods_details").contains("service_details");
        assertThat(json).contains("998314").contains("IT services");   // service_details preserved
        assertThat(json).contains("12345678").contains("goods desc");  // goods_details preserved
        assertThat(json).contains("null");                             // nullable remain null (not invented)
    }

    @Test
    @DisplayName("3b. Empty goods_details + service_details preserved as empty arrays; not invented")
    void hsnEmptyArrays() {
        MerchantOnboarding app = app(OnboardingStatus.DRAFT);
        MerchantOnboardingDetails d = details(app);
        GstinVerificationResult.GstinData data = new GstinVerificationResult.GstinData(
                GSTIN, null, null, "Active", null, null, null, null, null, java.util.List.of(), null, null, null, null,
                null, null, null, null, java.util.List.of(), java.util.List.of());
        when(gstinVerificationProvider.verifyGstin(GSTIN)).thenReturn(
                new GstinVerificationResult(true, false, "CRIMESCAN", GSTIN, "v", "VERIFIED", null, data));

        service.verifyGstin(REF, GSTIN, auth(EMAIL));

        assertThat(d.getGstinHsnSacDetails()).isEqualTo("{\"goods_details\":[],\"service_details\":[]}");
    }
}
