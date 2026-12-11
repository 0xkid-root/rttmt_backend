package com.rttmt.modules.onboarding;

import com.rttmt.modules.onboarding.dto.request.ComplianceRequest;
import com.rttmt.modules.onboarding.entity.MerchantOnboarding;
import com.rttmt.modules.onboarding.entity.MerchantOnboardingDetails;
import com.rttmt.modules.onboarding.entity.MerchantOnboardingStepProgress;
import com.rttmt.modules.onboarding.enums.FatcaCrsClassification;
import com.rttmt.modules.onboarding.enums.OnboardingStatus;
import com.rttmt.modules.onboarding.enums.OnboardingStepStatus;
import com.rttmt.modules.onboarding.enums.PepStatus;
import com.rttmt.modules.onboarding.enums.TaxResidencyStatus;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingDetailsRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingStepProgressRepository;
import com.rttmt.modules.onboarding.service.ComplianceService;
import com.rttmt.modules.onboarding.service.security.PanEncryptionService;
import com.rttmt.shared.exception.BusinessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class ComplianceServiceTest {

    private MerchantOnboardingRepository onboardingRepo;
    private MerchantOnboardingDetailsRepository detailsRepo;
    private MerchantOnboardingStepProgressRepository progressRepo;
    private PanEncryptionService panEncryption;
    private ComplianceService service;
    private MerchantOnboarding app;
    private MerchantOnboardingDetails details;

    @BeforeEach
    void setUp() {
        onboardingRepo = mock(MerchantOnboardingRepository.class);
        detailsRepo = mock(MerchantOnboardingDetailsRepository.class);
        progressRepo = mock(MerchantOnboardingStepProgressRepository.class);
        panEncryption = mock(PanEncryptionService.class);
        service = new ComplianceService(onboardingRepo, detailsRepo, progressRepo, panEncryption,
                Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC), "2026.1");

        app = new MerchantOnboarding();
        app.setId(1L);
        app.setOnboardingReference("RTTMT-ONB-TESTTEST");
        app.setStatus(OnboardingStatus.DRAFT);
        app.setCurrentStep(OnboardingSteps.COMPLIANCE_STEP);
        app.setCurrentStage(OnboardingSteps.stageForStep(OnboardingSteps.COMPLIANCE_STEP)); // 6
        app.setStepProgress(new ArrayList<>());
        for (int step = 1; step < OnboardingSteps.COMPLIANCE_STEP; step++) {   // normal progression prerequisite
            MerchantOnboardingStepProgress p = new MerchantOnboardingStepProgress();
            p.setOnboarding(app);
            p.setStepNumber(step);
            p.setStepStatus(OnboardingStepStatus.COMPLETED);
            app.getStepProgress().add(p);
        }

        details = new MerchantOnboardingDetails();
        details.setOnboarding(app);

        when(onboardingRepo.findByOnboardingReferenceForUpdate(any())).thenReturn(Optional.of(app));
        when(onboardingRepo.findByOnboardingReference(any())).thenReturn(Optional.of(app));
        when(detailsRepo.findByOnboarding_Id(1L)).thenReturn(Optional.of(details));
        when(detailsRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(onboardingRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(panEncryption.encrypt(anyString())).thenReturn(new byte[]{9, 9});
    }

    private ComplianceRequest valid() {
        return new ComplianceRequest(
                "https://brand.com/refunds", "https://brand.com/terms", "https://brand.com/privacy",
                "grievance@brand.com", "9876543210",
                true, PepStatus.NO, null,
                TaxResidencyStatus.INDIA_ONLY, null, null,
                FatcaCrsClassification.NON_REPORTABLE, null, true,
                true, "v2.4-2026");
    }

    @Test
    void savingValidStep8PersistsAndCompletesStep8ToStep9() {
        var r = service.saveCompliance(app.getOnboardingReference(), valid());

        assertEquals("https://brand.com/refunds", r.refundPolicyUrl());
        assertEquals("grievance@brand.com", r.grievanceEmail());
        assertEquals("9876543210", r.grievancePhone());
        assertTrue(r.restrictedBusinessDeclaration());
        assertEquals(PepStatus.NO, r.pepStatus());
        assertEquals(TaxResidencyStatus.INDIA_ONLY, r.taxResidency());
        assertEquals(FatcaCrsClassification.NON_REPORTABLE, r.fatcaCrsClassification());
        assertTrue(r.fatcaSelfCertificationConfirmed());
        assertTrue(r.transactionMonitoringConsent());
        assertEquals("2026.1", r.complianceVersion());        // backend-configured, not client-supplied
        assertNotNull(r.consentTimestamp());
        assertFalse(r.externallyVerified());                 // no external verification claimed
        assertEquals("COMPLETED", r.step8Status());

        // persisted on details
        assertTrue(details.isRestrictedBusinessDeclaration());
        assertNotNull(details.getRestrictedBusinessDeclarationAt());
        assertNotNull(details.getConsentTimestamp());
        // progress + lifecycle
        MerchantOnboardingStepProgress p = app.getStepProgress().stream()
                .filter(x -> x.getStepNumber() == OnboardingSteps.COMPLIANCE_STEP).findFirst().orElseThrow();
        assertEquals(OnboardingStepStatus.COMPLETED, p.getStepStatus());
        assertEquals(OnboardingSteps.TOTAL_STEPS, app.getCurrentStep());                 // Step8 -> Step9
        assertEquals(OnboardingSteps.stageForStep(OnboardingSteps.TOTAL_STEPS), app.getCurrentStage()); // 6
        assertEquals(OnboardingStatus.DRAFT, app.getStatus());                           // NOT SUBMITTED
    }

    @Test
    void updatingSavedInformation() {
        service.saveCompliance(app.getOnboardingReference(), valid());
        var updated = new ComplianceRequest(
                "https://brand.com/refunds2", "https://brand.com/terms", "https://brand.com/privacy",
                "support@brand.com", "02248921000",
                true, PepStatus.YES, "Name, office, jurisdiction, relationship.",
                TaxResidencyStatus.INDIA_ONLY, null, null,
                FatcaCrsClassification.NON_REPORTABLE, null, true, true, "v2.4-2026");
        var r = service.updateCompliance(app.getOnboardingReference(), updated);
        assertEquals("https://brand.com/refunds2", r.refundPolicyUrl());
        assertEquals("support@brand.com", r.grievanceEmail());
        assertEquals(PepStatus.YES, r.pepStatus());
        assertEquals("Name, office, jurisdiction, relationship.", r.pepDetails());
    }

    @Test
    void retrievingSavedInformation() {
        service.saveCompliance(app.getOnboardingReference(), valid());
        var r = service.getCompliance(app.getOnboardingReference());
        assertEquals("https://brand.com/privacy", r.privacyPolicyUrl());
        assertEquals("2026.1", r.complianceVersion());
        assertEquals("COMPLETED", r.step8Status());
    }

    @Test
    void missingMandatoryFieldsRejected() {
        // missing policy URL
        var bad = new ComplianceRequest(null, "https://brand.com/terms", "https://brand.com/privacy",
                "grievance@brand.com", "9876543210", true, PepStatus.NO, null,
                TaxResidencyStatus.INDIA_ONLY, null, null, FatcaCrsClassification.NON_REPORTABLE, null, true, true, "v2.4-2026");
        assertThrows(BusinessException.class, () -> service.saveCompliance(app.getOnboardingReference(), bad));
    }

    @Test
    void invalidPolicyUrlRejected() {
        var bad = withRefund("http://brand.com/refunds"); // not HTTPS
        assertEquals("INVALID_POLICY_URL", assertThrows(BusinessException.class,
                () -> service.saveCompliance(app.getOnboardingReference(), bad)).getErrorCode());
        var malformed = withRefund("not a url");
        assertEquals("INVALID_POLICY_URL", assertThrows(BusinessException.class,
                () -> service.saveCompliance(app.getOnboardingReference(), malformed)).getErrorCode());
    }

    @Test
    void invalidEmailRejected() {
        var bad = withGrievanceEmail("not-an-email");
        assertThrows(BusinessException.class, () -> service.saveCompliance(app.getOnboardingReference(), bad));
    }

    @Test
    void invalidPhoneRejected() {
        var bad = withGrievancePhone("abc");
        assertThrows(BusinessException.class, () -> service.saveCompliance(app.getOnboardingReference(), bad));
    }

    @Test
    void missingAffirmativeDeclarationsRejected() {
        // restricted false
        var noRestricted = new ComplianceRequest("https://b.com/r", "https://b.com/t", "https://b.com/p",
                "g@b.com", "9876543210", false, PepStatus.NO, null, TaxResidencyStatus.INDIA_ONLY, null, null,
                FatcaCrsClassification.NON_REPORTABLE, null, true, true, "v1");
        assertThrows(BusinessException.class, () -> service.saveCompliance(app.getOnboardingReference(), noRestricted));
        // monitoring false
        var noMonitoring = new ComplianceRequest("https://b.com/r", "https://b.com/t", "https://b.com/p",
                "g@b.com", "9876543210", true, PepStatus.NO, null, TaxResidencyStatus.INDIA_ONLY, null, null,
                FatcaCrsClassification.NON_REPORTABLE, null, true, false, "v1");
        assertThrows(BusinessException.class, () -> service.saveCompliance(app.getOnboardingReference(), noMonitoring));
    }

    @Test
    void pepConditionalValidation() {
        // YES requires pepDetails
        var yesNoDetails = pep(PepStatus.YES, null);
        assertEquals(ComplianceService.CONDITIONAL_FIELD_REQUIRED, assertThrows(BusinessException.class,
                () -> service.saveCompliance(app.getOnboardingReference(), yesNoDetails)).getErrorCode());
        // UNKNOWN requires pepDetails
        var unknownNoDetails = pep(PepStatus.UNKNOWN, "  ");
        assertThrows(BusinessException.class, () -> service.saveCompliance(app.getOnboardingReference(), unknownNoDetails));
        // YES with details ok; not preselected NO
        assertDoesNotThrow(() -> service.saveCompliance(app.getOnboardingReference(), pep(PepStatus.YES, "office; jurisdiction; relationship")));
    }

    @Test
    void taxResidencyConditionalValidation() {
        // OTHER requires country + foreign tax id
        var noCountry = tax(TaxResidencyStatus.OTHER, null, "X123");
        assertThrows(BusinessException.class, () -> service.saveCompliance(app.getOnboardingReference(), noCountry));
        var noTin = tax(TaxResidencyStatus.OTHER, "United States", null);
        assertThrows(BusinessException.class, () -> service.saveCompliance(app.getOnboardingReference(), noTin));
        // OTHER with conditional -> foreign tax id encrypted, not returned full
        var ok = tax(TaxResidencyStatus.OTHER, "United States", "12-3456789");
        var r = service.saveCompliance(app.getOnboardingReference(), ok);
        assertTrue(r.hasForeignTaxId());
        assertEquals("****", r.foreignTaxIdNumberMasked());
        assertNotNull(details.getForeignTaxIdNumberEncrypted());
        verify(panEncryption).encrypt("12-3456789");   // encrypted; sensitive not logged
    }

    @Test
    void fatcaCrsCertificationAndConditional() {
        // certification required
        var noCert = new ComplianceRequest("https://b.com/r", "https://b.com/t", "https://b.com/p", "g@b.com", "9876543210",
                true, PepStatus.NO, null, TaxResidencyStatus.INDIA_ONLY, null, null, FatcaCrsClassification.NON_REPORTABLE, null, false, true, "v1");
        assertThrows(BusinessException.class, () -> service.saveCompliance(app.getOnboardingReference(), noCert));
        // reportable requires GIIN/TIN
        var reportableNoGiin = new ComplianceRequest("https://b.com/r", "https://b.com/t", "https://b.com/p", "g@b.com", "9876543210",
                true, PepStatus.NO, null, TaxResidencyStatus.INDIA_ONLY, null, null, FatcaCrsClassification.REPORTABLE_US, null, true, true, "v1");
        assertEquals(ComplianceService.CONDITIONAL_FIELD_REQUIRED, assertThrows(BusinessException.class,
                () -> service.saveCompliance(app.getOnboardingReference(), reportableNoGiin)).getErrorCode());
        // reportable with GIIN -> encrypted + masked; not externally verified
        var ok = new ComplianceRequest("https://b.com/r", "https://b.com/t", "https://b.com/p", "g@b.com", "9876543210",
                true, PepStatus.NO, null, TaxResidencyStatus.INDIA_ONLY, null, null, FatcaCrsClassification.REPORTABLE_US, "GIIN123456", true, true, "v1");
        var r = service.saveCompliance(app.getOnboardingReference(), ok);
        assertTrue(r.hasFatcaCrsGiinOrTin());
        assertEquals("****", r.fatcaCrsGiinOrTinMasked());
        assertFalse(r.externallyVerified());
        assertNotNull(details.getFatcaCrsGiinOrTinEncrypted());
    }

    @Test
    void monitoringConsentRequired() {
        var no = new ComplianceRequest("https://b.com/r", "https://b.com/t", "https://b.com/p", "g@b.com", "9876543210",
                true, PepStatus.NO, null, TaxResidencyStatus.INDIA_ONLY, null, null, FatcaCrsClassification.NON_REPORTABLE, null, true, false, "v1");
        assertThrows(BusinessException.class, () -> service.saveCompliance(app.getOnboardingReference(), no));
    }

    @Test
    void step8IncompleteSubmissionDoesNotComplete() {
        // valid via validate, but incomplete persisted check can't happen because validate rejects;
        // assert isStep8Complete=false on empty details
        assertFalse(service.isStep8Complete(new MerchantOnboardingDetails()));
    }

    @Test
    void notEditableRejected() {
        app.setStatus(OnboardingStatus.SUBMITTED);
        assertEquals(OnboardingSteps.ONBOARDING_NOT_EDITABLE, assertThrows(BusinessException.class,
                () -> service.saveCompliance(app.getOnboardingReference(), valid())).getErrorCode());
    }

    @Test
    void unknownPepRequiresDetailsAndMarksEnhancedReview() {
        var unknownNoDetails = pep(PepStatus.UNKNOWN, "  ");
        assertEquals(ComplianceService.CONDITIONAL_FIELD_REQUIRED, assertThrows(BusinessException.class,
                () -> service.saveCompliance(app.getOnboardingReference(), unknownNoDetails)).getErrorCode());

        var r = service.saveCompliance(app.getOnboardingReference(), pep(PepStatus.UNKNOWN, "Under inquiry with compliance"));
        assertEquals(PepStatus.UNKNOWN, r.pepStatus());
        assertEquals("Under inquiry with compliance", r.pepDetails());
        assertTrue(r.pepEnhancedReviewRequired());          // enhanced review indicated, not cleared
        assertFalse(r.externallyVerified());                // never represented as verified
        assertEquals("COMPLETED", r.step8Status());         // submission may continue; review required later
    }

    @Test
    void serverPolicyVersionOverridesClientSuppliedValue() {
        var r = service.saveCompliance(app.getOnboardingReference(), valid()); // valid() sends v2.4-2026
        assertEquals("2026.1", r.complianceVersion());
        assertEquals("2026.1", details.getComplianceVersion());
        assertEquals("2026.1", details.getRestrictedBusinessPolicyVersion());
        assertEquals("2026.1", details.getFatcaPolicyVersion());
        assertEquals("2026.1", details.getTransactionMonitoringPolicyVersion());
    }

    @Test
    void outOfOrderCompletionDoesNotAdvanceToStep9() {
        // No prior steps completed; Step 8 itself is complete.
        app.getStepProgress().clear();
        var r = service.saveCompliance(app.getOnboardingReference(), valid());

        assertEquals("COMPLETED", r.step8Status());
        assertEquals(OnboardingSteps.COMPLIANCE_STEP, app.getCurrentStep());               // remains 8
        assertEquals(OnboardingSteps.stageForStep(OnboardingSteps.COMPLIANCE_STEP), app.getCurrentStage());
        assertEquals(OnboardingStatus.DRAFT, app.getStatus());
    }

    @Test
    void incompleteStep8RecalculatesProgressBackToBoundary() {
        app.setCurrentStep(OnboardingSteps.REVIEW_STEP);
        app.setCurrentStage(OnboardingSteps.stageForStep(OnboardingSteps.REVIEW_STEP));
        // details are empty -> Step 8 incomplete
        ReflectionTestUtils.invokeMethod(service, "recomputeStep8Progress", app, details);

        MerchantOnboardingStepProgress p = app.getStepProgress().stream()
                .filter(x -> x.getStepNumber() == OnboardingSteps.COMPLIANCE_STEP).findFirst().orElseThrow();
        assertEquals(OnboardingStepStatus.IN_PROGRESS, p.getStepStatus());
        assertEquals(OnboardingSteps.COMPLIANCE_STEP, app.getCurrentStep());               // 9 -> 8
        assertEquals(OnboardingSteps.stageForStep(OnboardingSteps.COMPLIANCE_STEP), app.getCurrentStage());
    }

    @Test
    void overlongSensitiveIdsRejectedWithoutEcho() {
        String tooLong = "x".repeat(101);
        var badTax = tax(TaxResidencyStatus.OTHER, "United States", tooLong);
        var taxEx = assertThrows(BusinessException.class, () -> service.saveCompliance(app.getOnboardingReference(), badTax));
        assertEquals(ComplianceService.INVALID_FIELD_LENGTH, taxEx.getErrorCode());
        assertFalse(taxEx.getMessage().contains(tooLong));   // no sensitive value in the message

        var badGiin = new ComplianceRequest("https://b.com/r", "https://b.com/t", "https://b.com/p", "g@b.com", "9876543210",
                true, PepStatus.NO, null, TaxResidencyStatus.INDIA_ONLY, null, null,
                FatcaCrsClassification.REPORTABLE_US, tooLong, true, true, "v1");
        var giinEx = assertThrows(BusinessException.class, () -> service.saveCompliance(app.getOnboardingReference(), badGiin));
        assertEquals(ComplianceService.INVALID_FIELD_LENGTH, giinEx.getErrorCode());
        assertFalse(giinEx.getMessage().contains(tooLong));
    }

    // helpers
    private ComplianceRequest withRefund(String url) {
        return new ComplianceRequest(url, "https://brand.com/terms", "https://brand.com/privacy", "grievance@brand.com", "9876543210",
                true, PepStatus.NO, null, TaxResidencyStatus.INDIA_ONLY, null, null, FatcaCrsClassification.NON_REPORTABLE, null, true, true, "v2.4-2026");
    }
    private ComplianceRequest withGrievanceEmail(String email) {
        return new ComplianceRequest("https://brand.com/refunds", "https://brand.com/terms", "https://brand.com/privacy", email, "9876543210",
                true, PepStatus.NO, null, TaxResidencyStatus.INDIA_ONLY, null, null, FatcaCrsClassification.NON_REPORTABLE, null, true, true, "v2.4-2026");
    }
    private ComplianceRequest withGrievancePhone(String phone) {
        return new ComplianceRequest("https://brand.com/refunds", "https://brand.com/terms", "https://brand.com/privacy", "grievance@brand.com", phone,
                true, PepStatus.NO, null, TaxResidencyStatus.INDIA_ONLY, null, null, FatcaCrsClassification.NON_REPORTABLE, null, true, true, "v2.4-2026");
    }
    private ComplianceRequest pep(PepStatus status, String details) {
        return new ComplianceRequest("https://b.com/r", "https://b.com/t", "https://b.com/p", "g@b.com", "9876543210",
                true, status, details, TaxResidencyStatus.INDIA_ONLY, null, null, FatcaCrsClassification.NON_REPORTABLE, null, true, true, "v1");
    }
    private ComplianceRequest tax(TaxResidencyStatus status, String country, String tin) {
        return new ComplianceRequest("https://b.com/r", "https://b.com/t", "https://b.com/p", "g@b.com", "9876543210",
                true, PepStatus.NO, null, status, country, tin, FatcaCrsClassification.NON_REPORTABLE, null, true, true, "v1");
    }
}
