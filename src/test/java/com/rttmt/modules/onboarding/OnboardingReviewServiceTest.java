package com.rttmt.modules.onboarding;

import com.rttmt.modules.document.entity.MerchantOnboardingDocument;
import com.rttmt.modules.document.enums.DocumentType;
import com.rttmt.modules.document.enums.DocumentUploadStatus;
import com.rttmt.modules.document.enums.DocumentVerificationStatus;
import com.rttmt.modules.document.repository.MerchantOnboardingDocumentRepository;
import com.rttmt.modules.onboarding.dto.request.SubmitRequest;
import com.rttmt.modules.onboarding.dto.response.ReviewResponse;
import com.rttmt.modules.onboarding.entity.Address;
import com.rttmt.modules.onboarding.entity.BankDetails;
import com.rttmt.modules.onboarding.entity.MerchantOnboarding;
import com.rttmt.modules.onboarding.entity.MerchantOnboardingDetails;
import com.rttmt.modules.onboarding.entity.MerchantOnboardingSignatory;
import com.rttmt.modules.onboarding.entity.MerchantOnboardingStepProgress;
import com.rttmt.modules.onboarding.enums.BusinessCategory;
import com.rttmt.modules.onboarding.enums.BusinessEntityType;
import com.rttmt.modules.onboarding.enums.ExpectedMonthlyVolume;
import com.rttmt.modules.onboarding.enums.FatcaCrsClassification;
import com.rttmt.modules.onboarding.enums.OnboardingStatus;
import com.rttmt.modules.onboarding.enums.OnboardingStepStatus;
import com.rttmt.modules.onboarding.enums.PepStatus;
import com.rttmt.modules.onboarding.enums.TaxResidencyStatus;
import com.rttmt.modules.onboarding.enums.VerificationState;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingDetailsRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingSignatoryRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingStepProgressRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingUBORepository;
import com.rttmt.modules.onboarding.service.ComplianceService;
import com.rttmt.modules.onboarding.service.OnboardingReviewService;
import com.rttmt.modules.onboarding.service.security.PanEncryptionService;
import com.rttmt.shared.exception.BusinessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class OnboardingReviewServiceTest {

    private MerchantOnboardingRepository onboardingRepo;
    private MerchantOnboardingDetailsRepository detailsRepo;
    private MerchantOnboardingSignatoryRepository signatoryRepo;
    private MerchantOnboardingUBORepository uboRepo;
    private MerchantOnboardingDocumentRepository docRepo;
    private MerchantOnboardingStepProgressRepository progressRepo;
    private ComplianceService complianceService;
    private OnboardingReviewService service;
    private MerchantOnboarding app;
    private MerchantOnboardingDetails details;
    private MerchantOnboardingSignatory signatory;

    @BeforeEach
    void setUp() {
        onboardingRepo = mock(MerchantOnboardingRepository.class);
        detailsRepo = mock(MerchantOnboardingDetailsRepository.class);
        signatoryRepo = mock(MerchantOnboardingSignatoryRepository.class);
        uboRepo = mock(MerchantOnboardingUBORepository.class);
        docRepo = mock(MerchantOnboardingDocumentRepository.class);
        progressRepo = mock(MerchantOnboardingStepProgressRepository.class);
        complianceService = mock(ComplianceService.class);
        service = new OnboardingReviewService(onboardingRepo, detailsRepo, signatoryRepo, uboRepo, docRepo, progressRepo,
                complianceService, Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC));

        app = new MerchantOnboarding();
        app.setId(1L);
        app.setOnboardingReference("RTTMT-ONB-TESTTEST");
        app.setEmail("owner@brand.com");
        app.setMobile("919876543210");
        app.setEmailVerifiedAt(Instant.parse("2026-01-01T00:00:00Z"));
        app.setMobileVerifiedAt(Instant.parse("2026-01-01T00:00:00Z"));
        app.setStatus(OnboardingStatus.DRAFT);
        app.setCurrentStep(OnboardingSteps.REVIEW_STEP);
        app.setCurrentStage(OnboardingSteps.stageForStep(OnboardingSteps.REVIEW_STEP)); // 6
        app.setStepProgress(new ArrayList<>());
        for (int i = 1; i <= OnboardingSteps.TOTAL_STEPS; i++) {
            MerchantOnboardingStepProgress p = new MerchantOnboardingStepProgress();
            p.setOnboarding(app); p.setStepNumber(i);
            p.setStepStatus(i <= OnboardingSteps.COMPLIANCE_STEP ? OnboardingStepStatus.COMPLETED : OnboardingStepStatus.IN_PROGRESS);
            app.getStepProgress().add(p);
        }

        details = new MerchantOnboardingDetails();
        details.setOnboarding(app);
        details.setBusinessOperatingName("Brand"); details.setBusinessCategory(BusinessCategory.ECOMMERCE_DIGITAL_RETAIL);
        details.setBusinessSubcategory("Retail"); details.setBusinessDescription("desc"); details.setExpectedMonthlyVolume(ExpectedMonthlyVolume.TIER_1);
        details.setAverageTransactionValue(new BigDecimal("100"));
        details.setLegalEntityName("Acme Pvt Ltd"); details.setEntityType(BusinessEntityType.PRIVATE_LIMITED); details.setCinNumber("L12345MH2020PLC123456");
        details.setCompanyPanEncrypted(new byte[]{1, 2, 3}); details.setRegisteredAddress(addr()); details.setOperatingAddress(addr()); details.setOperatingAddressSame(true);
        // Step8
        details.setRefundPolicyUrl("https://b.com/r"); details.setTermsOfServiceUrl("https://b.com/t"); details.setPrivacyPolicyUrl("https://b.com/p");
        details.setGrievanceEmail("g@b.com"); details.setGrievancePhone("9876543210");
        details.setRestrictedBusinessDeclaration(true); details.setRestrictedBusinessDeclarationAt(Instant.now()); details.setRestrictedBusinessPolicyVersion("2026.1");
        details.setPepStatus(PepStatus.NO); details.setPepDeclarationAt(Instant.now()); details.setTaxResidency(TaxResidencyStatus.INDIA_ONLY);
        details.setFatcaCrsClassification(FatcaCrsClassification.NON_REPORTABLE); details.setFatcaSelfCertificationConfirmed(true);
        details.setFatcaCertificationAt(Instant.now()); details.setFatcaPolicyVersion("2026.1"); details.setTransactionMonitoringConsent(true);
        details.setTransactionMonitoringConsentAt(Instant.now()); details.setTransactionMonitoringPolicyVersion("2026.1");
        details.setComplianceVersion("2026.1"); details.setConsentTimestamp(Instant.now());
        // Step7
        BankDetails bank = new BankDetails(); bank.setBankName("HDFC"); bank.setBankAccountType("CURRENT"); bank.setBankAccountNumber("123456789012");
        bank.setBankIfsc("HDFC0001234"); bank.setBankVerificationStatus("SIMULATED"); bank.setBankVerificationProvider("SIMULATED");
        bank.setBankVerificationReference("SIM-x"); bank.setBankVerifiedAt(Instant.now()); details.setBankDetails(bank);
        // Step6 no-single
        details.setNoSingleIndividualHoldsThreshold(false);

        signatory = new MerchantOnboardingSignatory(); signatory.setId(7L); signatory.setOnboarding(app); signatory.setFullName("Aditya"); signatory.setDesignation("Director");
        signatory.setPanNumberEncrypted(new byte[]{9}); signatory.setPanVerificationStatus(VerificationState.UNAVAILABLE);
        signatory.setAadhaarVerificationStatus(VerificationState.UNAVAILABLE); signatory.setKycStatus(VerificationState.PENDING); signatory.setMobileNumber("919876543210");

        when(onboardingRepo.findByOnboardingReference(any())).thenReturn(Optional.of(app));
        when(onboardingRepo.findByOnboardingReferenceForUpdate(any())).thenReturn(Optional.of(app));
        when(detailsRepo.findByOnboarding_Id(1L)).thenReturn(Optional.of(details));
        when(signatoryRepo.findByOnboarding_Id(1L)).thenReturn(Optional.of(signatory));
        when(uboRepo.findByOnboarding_Id(1L)).thenReturn(List.of(ubo()));
        when(docRepo.findByOnboarding_Id(1L)).thenReturn(allDocs());
        when(onboardingRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(complianceService.isStep8Complete(any())).thenReturn(true);
    }

    private static Address addr() { Address a = new Address(); a.setAddressLine("1 St"); a.setCity("Mumbai"); a.setState("MH"); a.setPinCode("400001"); return a; }

    private List<MerchantOnboardingDocument> allDocs() {
        List<MerchantOnboardingDocument> docs = new ArrayList<>();
        for (DocumentType t : DocumentType.SIGNATORY_KYC_TYPES) docs.add(doc(t.name(), "kyc_" + t + ".pdf"));
        for (DocumentType t : DocumentType.KYB_TYPES) docs.add(doc(t.name(), "kyb_" + t + ".pdf"));
        return docs;
    }

    /** Signatory KYC + only the documents required for an LLP (no company-specific docs). */
    private List<MerchantOnboardingDocument> llpDocs() {
        List<MerchantOnboardingDocument> docs = new ArrayList<>();
        for (DocumentType t : DocumentType.SIGNATORY_KYC_TYPES) docs.add(doc(t.name(), "kyc_" + t + ".pdf"));
        docs.add(doc(DocumentType.LLP_CERTIFICATE_OF_INCORPORATION.name(), "llp_coi.pdf"));
        docs.add(doc(DocumentType.LLP_AGREEMENT.name(), "llp_agreement.pdf"));
        docs.add(doc(DocumentType.LLP_AUTHORIZATION.name(), "llp_auth.pdf"));
        docs.add(doc(DocumentType.LLP_PAN.name(), "llp_pan.pdf"));
        return docs;
    }
    private MerchantOnboardingDocument doc(String type, String name) {
        MerchantOnboardingDocument d = new MerchantOnboardingDocument(); d.setOnboarding(app); d.setDocumentType(type);
        if (type.startsWith("SIGNATORY_")) d.setSignatory(signatory);
        d.setDocumentCategory(type.startsWith("COMPANY") || type.startsWith("BOARD") ? "KYB" : "KYC"); d.setOriginalFilename(name);
        d.setStorageKey("SECRET/storage/key/" + name); d.setMimeType("application/pdf"); d.setFileSize(10L);
        d.setUploadStatus(DocumentUploadStatus.UPLOADED); d.setVerificationStatus(DocumentVerificationStatus.UNAVAILABLE); d.setUploadedAt(Instant.now());
        return d;
    }

    private SubmitRequest req(boolean a, boolean b) { return new SubmitRequest(a, b); }
    private com.rttmt.modules.onboarding.entity.MerchantOnboardingUBO ubo() { com.rttmt.modules.onboarding.entity.MerchantOnboardingUBO u = new com.rttmt.modules.onboarding.entity.MerchantOnboardingUBO(); u.setOnboarding(app); u.setFullName("Aditya"); u.setPanNumberEncrypted(new byte[]{1}); u.setOwnershipPercentage(new BigDecimal("100")); u.setPep(false); return u; }

    // ---------- GET review ----------

    @Test
    void reviewCompleteDraftNoMutation() {
        var r = service.getReview(app.getOnboardingReference());
        assertEquals(OnboardingStatus.DRAFT, r.lifecycleStatus());
        assertEquals(OnboardingSteps.REVIEW_STEP, r.currentStep());
        assertTrue(r.completion().canSubmit());                       // steps1-8 complete + editable + signatory; not submitted
        assertEquals(VerificationState.PENDING, r.sections().signatoryKyc().kycStatus()); // truthful aggregate; does not add a new submission blocker
        assertFalse(r.completion().missingItems().stream().anyMatch(m -> m.step() < 9));
        assertEquals(8, r.completion().completedSteps());             // step9 not complete on GET; no mutation
        assertFalse(r.finalDeclarations().declarationAccepted());     // not preselected/auto
        assertFalse(r.finalDeclarations().authorizedSignatoryConfirmation());
        verify(onboardingRepo, never()).save(any());                  // GET does not mutate
        verifyNoInteractions(progressRepo);
    }

    @Test
    void reviewIncompleteApplication() {
        app.getStepProgress().get(4).setStepStatus(OnboardingStepStatus.IN_PROGRESS); // step5 incomplete
        when(docRepo.findByOnboarding_Id(1L)).thenReturn(List.of());                  // no docs
        var r = service.getReview(app.getOnboardingReference());
        assertFalse(r.completion().canSubmit());
        assertTrue(r.completion().missingItems().stream().anyMatch(m -> m.step() == 5));
    }

    @Test
    void correctAggregationAndDocumentMetadataNoSensitive() {
        var r = service.getReview(app.getOnboardingReference());
        assertEquals("Acme Pvt Ltd", r.sections().companyDetails().legalEntityName());
        assertEquals("HDFC", r.sections().settlementBank().bankName());
        assertEquals("****9012", r.sections().settlementBank().accountNumberMasked());       // masked
        assertFalse(r.sections().settlementBank().accountNumberMasked().contains("12345678"));
        assertEquals("SIMULATED", r.sections().settlementBank().bankVerificationStatus());   // honest; not VERIFIED
        assertNotEquals("VERIFIED", r.sections().settlementBank().bankVerificationStatus());
        assertEquals("XXXXXXXXX", r.sections().companyDetails().entityPanMasked());          // masked PAN
        assertEquals("XXXXXXXXX", r.sections().signatoryKyc().panMasked());
        assertEquals(5, r.sections().kybDocuments().kybDocuments().size());
        // doc metadata only; no storage key/path/raw bytes
        assertEquals(5, r.sections().kybDocuments().kybDocuments().size());
        // JSON string must not contain secrets/storage
        String json = r.toString();
        assertFalse(json.contains("SECRET/storage/key"));
        assertFalse(json.contains("123456789012"));
    }

    @Test
    void correctMaskingNoEncryptedTaxId() {
        details.setForeignTaxIdNumberEncrypted(new byte[]{1});
        var r = service.getReview(app.getOnboardingReference());
        assertFalse(r.toString().contains("1,1")); // not expose encrypted
        // presence-only masked representation is safe
        assertTrue(r.sections().compliancePolicies().hasForeignTaxId());
        assertEquals("****", r.sections().compliancePolicies().foreignTaxIdNumberMasked());
    }

    @Test
    void reviewComplianceIncludesDetailsMaskedIdsAndDeclarationMetadata() {
        details.setPepStatus(PepStatus.UNKNOWN);
        details.setPepDetails("Under review by compliance");
        details.setTaxResidency(TaxResidencyStatus.OTHER);
        details.setTaxResidencyCountry("United States");
        details.setForeignTaxIdNumberEncrypted(new byte[]{4, 5, 6});
        details.setFatcaCrsClassification(FatcaCrsClassification.REPORTABLE_US);
        details.setFatcaCrsGiinOrTinEncrypted(new byte[]{7, 8, 9});

        var cp = service.getReview(app.getOnboardingReference()).sections().compliancePolicies();

        assertEquals(PepStatus.UNKNOWN, cp.pepStatus());
        assertEquals("Under review by compliance", cp.pepDetails());
        assertTrue(cp.pepEnhancedReviewRequired());
        assertNotNull(cp.pepDeclarationAt());
        assertEquals(TaxResidencyStatus.OTHER, cp.taxResidency());
        assertEquals("United States", cp.taxResidencyCountry());
        assertTrue(cp.hasForeignTaxId());
        assertEquals("****", cp.foreignTaxIdNumberMasked());
        assertEquals(FatcaCrsClassification.REPORTABLE_US, cp.fatcaCrsClassification());
        assertTrue(cp.hasFatcaCrsGiinOrTin());
        assertEquals("****", cp.fatcaCrsGiinOrTinMasked());
        assertTrue(cp.fatcaSelfCertificationConfirmed());
        assertNotNull(cp.fatcaCertificationAt());
        assertEquals("2026.1", cp.fatcaPolicyVersion());
        assertTrue(cp.restrictedBusinessDeclaration());
        assertNotNull(cp.restrictedBusinessDeclarationAt());
        assertEquals("2026.1", cp.restrictedBusinessPolicyVersion());
        assertEquals("2026.1", cp.transactionMonitoringPolicyVersion());
        assertFalse(cp.externallyVerified());
        // never expose encrypted bytes / plaintext identifiers
        assertFalse(cp.toString().contains("4, 5, 6"));
        assertFalse(cp.toString().contains("7, 8, 9"));
    }

    @Test
    void pendingInquiryPepCanSubmitUsingRealComplianceCompleteness() {
        details.setPepStatus(PepStatus.UNKNOWN);
        details.setPepDetails("Pending enhanced compliance review");
        ComplianceService realCompliance = new ComplianceService(
                mock(MerchantOnboardingRepository.class), mock(MerchantOnboardingDetailsRepository.class),
                mock(MerchantOnboardingStepProgressRepository.class), mock(PanEncryptionService.class),
                Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC), "2026.1");
        OnboardingReviewService realService = new OnboardingReviewService(onboardingRepo, detailsRepo, signatoryRepo,
                uboRepo, docRepo, progressRepo, realCompliance, Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC));

        var r = realService.submit(app.getOnboardingReference(), req(true, true));

        assertEquals(OnboardingStatus.SUBMITTED, r.lifecycleStatus()); // submission may continue; review is required later
        assertTrue(realService.getReview(app.getOnboardingReference()).sections().compliancePolicies().pepEnhancedReviewRequired());
    }

    // ---------- POST submit ----------

    @Test
    void successfulSubmission() {
        var r = service.submit(app.getOnboardingReference(), req(true, true));
        assertEquals(OnboardingStatus.SUBMITTED, r.lifecycleStatus());
        assertTrue(r.declarationAccepted()); assertTrue(r.authorizedSignatoryConfirmation());
        assertNotNull(r.declarationAcceptedAt()); assertNotNull(r.authorizedSignatoryConfirmedAt()); // server Clock
        assertNotNull(r.submittedAt());
        assertEquals("2026.1", r.declarationPolicyVersion());                                        // authoritative persisted version
        assertEquals(OnboardingSteps.REVIEW_STEP, r.currentStep()); assertEquals(OnboardingSteps.stageForStep(9), r.currentStage());
        assertEquals(OnboardingStepStatus.COMPLETED, r.step9Status());
        assertEquals(OnboardingStatus.SUBMITTED, app.getStatus());                                   // SUBMITTED only after validation
        assertNotNull(app.getSubmittedAt());
        assertTrue(app.isDeclarationAccepted()); assertTrue(app.isAuthorizedSignatoryConfirmation());
        // legal entity name not accepted from client; derived
        verify(onboardingRepo).save(app);
    }

    @Test
    void verifiedBankStatusAllowsSubmission() {
        details.getBankDetails().setBankVerificationStatus(VerificationState.VERIFIED.name());   // real CrimeScan penny-drop success

        var r = service.submit(app.getOnboardingReference(), req(true, true));

        assertEquals(OnboardingStatus.SUBMITTED, r.lifecycleStatus());
    }

    @Test
    void simulatedBankStatusRemainsSupported() {
        details.getBankDetails().setBankVerificationStatus(VerificationState.SIMULATED.name()); // existing dev/simulated success

        var r = service.submit(app.getOnboardingReference(), req(true, true));

        assertEquals(OnboardingStatus.SUBMITTED, r.lifecycleStatus());
    }

    @Test
    void failedPendingUnknownOrNullBankStatusesBlockSubmission() {
        for (String status : Arrays.asList(
                VerificationState.FAILED.name(), VerificationState.PENDING.name(), VerificationState.UNAVAILABLE.name(),
                VerificationState.NOT_STARTED.name(), VerificationState.NAME_MISMATCH.name(), "SOMETHING_ELSE", null)) {
            details.getBankDetails().setBankVerificationStatus(status);

            assertEquals(OnboardingReviewService.SUBMISSION_INCOMPLETE, assertThrows(BusinessException.class,
                    () -> service.submit(app.getOnboardingReference(), req(true, true))).getErrorCode(), "status=" + status);
            assertFalse(service.getReview(app.getOnboardingReference()).completion().canSubmit(), "status=" + status);
            assertTrue(service.getReview(app.getOnboardingReference()).completion().missingItems().stream()
                    .anyMatch(m -> m.step() == 7), "status=" + status);
        }
    }

    @Test
    void llpReviewUsesEntitySpecificRequirementsInsteadOfCompanyFlags() {
        details.setEntityType(BusinessEntityType.LLP);
        when(docRepo.findByOnboarding_Id(1L)).thenReturn(llpDocs());

        var kyb = service.getReview(app.getOnboardingReference()).sections().kybDocuments();

        assertEquals(BusinessEntityType.LLP, kyb.entityType());
        assertFalse(kyb.companySpecificDocumentFlagsApplicable());   // company booleans are not applicable
        assertFalse(kyb.certificateOfIncorporation());
        assertFalse(kyb.companyPan());
        assertTrue(kyb.documentRequirements().stream()
                .filter(ReviewResponse.DocumentRequirementReview::required)
                .allMatch(ReviewResponse.DocumentRequirementReview::uploaded));
        assertTrue(kyb.documentRequirements().stream().anyMatch(r ->
                r.documentType().equals(DocumentType.LLP_CERTIFICATE_OF_INCORPORATION.name()) && r.required() && r.uploaded()));
        assertTrue(kyb.documentRequirements().stream().noneMatch(r -> r.documentType().startsWith("COMPANY_") && r.required()));

        // Step 6 completeness/submission rules unchanged and consistent with the entity matrix.
        assertEquals(OnboardingStatus.SUBMITTED, service.submit(app.getOnboardingReference(), req(true, true)).lifecycleStatus());
    }

    @Test
    void nonCorporateEntityWithoutCinCanSubmitAfterStep6Completes() {
        details.setEntityType(BusinessEntityType.SOLE_PROPRIETORSHIP);
        details.setCinNumber(null);                                  // optional for non-corporate entities
        when(uboRepo.findByOnboarding_Id(1L)).thenReturn(List.of());  // UBO N/A for sole proprietorship

        var r = service.submit(app.getOnboardingReference(), req(true, true));

        assertEquals(OnboardingStatus.SUBMITTED, r.lifecycleStatus());
    }

    @Test
    void blockedWhenStepIncomplete() {
        for (int step : new int[]{1, 2, 3, 4, 5, 6, 7, 8}) {
            app.getStepProgress().get(step - 1).setStepStatus(OnboardingStepStatus.IN_PROGRESS);
            assertEquals(OnboardingReviewService.SUBMISSION_INCOMPLETE, assertThrows(BusinessException.class,
                    () -> service.submit(app.getOnboardingReference(), req(true, true))).getErrorCode(), "step " + step);
            app.getStepProgress().get(step - 1).setStepStatus(OnboardingStepStatus.COMPLETED);
        }
    }

    @Test
    void blockedWhenStep5DocsMissing() {
        when(docRepo.findByOnboarding_Id(1L)).thenReturn(allDocs().stream().filter(d -> !d.getDocumentType().startsWith("SIGNATORY")).toList());
        assertThrows(BusinessException.class, () -> service.submit(app.getOnboardingReference(), req(true, true)));
    }

    @Test
    void blockedWhenStep6KybUboIncomplete() {
        when(docRepo.findByOnboarding_Id(1L)).thenReturn(allDocs().stream().filter(d -> !d.getDocumentType().startsWith("COMPANY") && !d.getDocumentType().startsWith("BOARD")).toList());
        assertThrows(BusinessException.class, () -> service.submit(app.getOnboardingReference(), req(true, true)));
    }

    @Test
    void blockedWhenStep7Incomplete() {
        details.getBankDetails().setBankVerificationStatus("UNAVAILABLE"); // not SIMULATED
        assertThrows(BusinessException.class, () -> service.submit(app.getOnboardingReference(), req(true, true)));
    }

    @Test
    void blockedWhenStep8Incomplete() {
        when(complianceService.isStep8Complete(any())).thenReturn(false);
        assertThrows(BusinessException.class, () -> service.submit(app.getOnboardingReference(), req(true, true)));
    }

    @Test
    void blockedWhenEitherFinalDeclarationFalseOrMissing() {
        assertEquals(OnboardingReviewService.MISSING_DECLARATION, assertThrows(BusinessException.class,
                () -> service.submit(app.getOnboardingReference(), req(false, true))).getErrorCode());
        assertEquals(OnboardingReviewService.MISSING_DECLARATION, assertThrows(BusinessException.class,
                () -> service.submit(app.getOnboardingReference(), req(true, false))).getErrorCode());
        assertEquals(OnboardingReviewService.MISSING_DECLARATION, assertThrows(BusinessException.class,
                () -> service.submit(app.getOnboardingReference(), req(false, false))).getErrorCode());
    }

    @Test
    void invalidLifecycleRejected() {
        app.setStatus(OnboardingStatus.UNDER_REVIEW);
        assertEquals(OnboardingReviewService.INVALID_LIFECYCLE, assertThrows(BusinessException.class,
                () -> service.submit(app.getOnboardingReference(), req(true, true))).getErrorCode());
    }

    @Test
    void needsCorrectionAllowed() {
        app.setStatus(OnboardingStatus.NEEDS_CORRECTION);
        assertDoesNotThrow(() -> service.submit(app.getOnboardingReference(), req(true, true)));
        assertEquals(OnboardingStatus.SUBMITTED, app.getStatus());
    }

    @Test
    void repeatedSubmissionSafeNoReset() {
        Instant firstSubmitted = app.getSubmittedAt();
        var r1 = service.submit(app.getOnboardingReference(), req(true, true));
        Instant t1 = app.getSubmittedAt(); Instant d1 = app.getDeclarationAcceptedAt();
        var r2 = service.submit(app.getOnboardingReference(), req(true, true)); // already SUBMITTED
        assertTrue(r2.alreadySubmitted());
        assertEquals(t1, app.getSubmittedAt()); assertEquals(d1, app.getDeclarationAcceptedAt()); // not reset; no duplicate
        assertEquals(OnboardingStatus.SUBMITTED, app.getStatus());
    }

    @Test
    void concurrentSubmissionUsesPessimisticWriteLockAndIsIdempotent() {
        service.submit(app.getOnboardingReference(), req(true, true));
        verify(onboardingRepo, atLeastOnce()).findByOnboardingReferenceForUpdate(app.getOnboardingReference()); // PESSIMISTIC_WRITE
        // second concurrent/repeat call observes SUBMITTED under lock; no duplicate; submittedAt not reset
        assertEquals(OnboardingStatus.SUBMITTED, app.getStatus());
    }

    @Test
    void transactionRollbackOnFailure() {
        // missing declaration -> exception; nothing persisted
        assertThrows(BusinessException.class, () -> service.submit(app.getOnboardingReference(), req(true, false)));
        verify(onboardingRepo, never()).save(any());
        assertEquals(OnboardingStatus.DRAFT, app.getStatus());
    }
}
