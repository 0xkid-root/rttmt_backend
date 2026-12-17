package com.rttmt.modules.onboarding;

import com.rttmt.modules.document.entity.MerchantOnboardingDocument;
import com.rttmt.modules.document.enums.DocumentType;
import com.rttmt.modules.document.enums.DocumentUploadStatus;
import com.rttmt.modules.document.enums.DocumentVerificationStatus;
import com.rttmt.modules.document.repository.MerchantOnboardingDocumentRepository;
import com.rttmt.modules.onboarding.bank.BankVerificationProvider;
import com.rttmt.modules.onboarding.bank.BankVerificationResult;
import com.rttmt.modules.onboarding.bank.SettlementBankService;
import com.rttmt.modules.onboarding.dto.request.SubmitRequest;
import com.rttmt.modules.onboarding.entity.Address;
import com.rttmt.modules.onboarding.entity.MerchantOnboarding;
import com.rttmt.modules.onboarding.entity.MerchantOnboardingDetails;
import com.rttmt.modules.onboarding.entity.MerchantOnboardingSignatory;
import com.rttmt.modules.onboarding.entity.MerchantOnboardingStepProgress;
import com.rttmt.modules.onboarding.entity.MerchantOnboardingUBO;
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
import com.rttmt.shared.exception.BusinessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Real Step 7 (SettlementBankService) -> Step 9 (OnboardingReviewService)
 * integration at the service layer: the bank status actually persisted by
 * penny-drop must determine review/submission completeness. Repositories and
 * the external provider are mocked (existing test architecture); both
 * services are real.
 */
class Step7ToStep9IntegrationTest {

    private static final String REF = "RTTMT-ONB-STEP79";
    private static final Instant NOW = Instant.parse("2026-12-10T00:00:00Z");

    private MerchantOnboardingRepository onboardingRepo;
    private MerchantOnboardingDetailsRepository detailsRepo;
    private MerchantOnboardingSignatoryRepository signatoryRepo;
    private MerchantOnboardingUBORepository uboRepo;
    private MerchantOnboardingDocumentRepository docRepo;
    private MerchantOnboardingStepProgressRepository progressRepo;
    private BankVerificationProvider provider;
    private ComplianceService complianceService;
    private SettlementBankService bankService;
    private OnboardingReviewService reviewService;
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
        PlatformTransactionManager transactionManager = mock(PlatformTransactionManager.class);
        when(transactionManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        provider = mock(BankVerificationProvider.class);
        complianceService = mock(ComplianceService.class);

        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        bankService = new SettlementBankService(onboardingRepo, detailsRepo, progressRepo, provider,
                clock, transactionManager);
        reviewService = new OnboardingReviewService(onboardingRepo, detailsRepo, signatoryRepo, uboRepo,
                docRepo, progressRepo, complianceService, clock);

        app = new MerchantOnboarding();
        app.setId(1L);
        app.setOnboardingReference(REF);
        app.setEmail("owner@brand.com");
        app.setMobile("919876543210");
        app.setEmailVerifiedAt(NOW);
        app.setMobileVerifiedAt(NOW);
        app.setStatus(OnboardingStatus.DRAFT);
        app.setCurrentStep(OnboardingSteps.SETTLEMENT_BANK_STEP + 1);   // 8
        app.setCurrentStage(OnboardingSteps.stageForStep(OnboardingSteps.SETTLEMENT_BANK_STEP + 1));
        app.setStepProgress(new ArrayList<>());
        for (int step = 1; step <= OnboardingSteps.TOTAL_STEPS; step++) {
            MerchantOnboardingStepProgress p = new MerchantOnboardingStepProgress();
            p.setOnboarding(app);
            p.setStepNumber(step);
            boolean complete = step <= OnboardingSteps.SETTLEMENT_BANK_STEP - 1 || step == OnboardingSteps.COMPLIANCE_STEP;
            p.setStepStatus(complete ? OnboardingStepStatus.COMPLETED : OnboardingStepStatus.NOT_STARTED);
            p.setCompletedAt(complete ? NOW : null);
            app.getStepProgress().add(p);
        }

        details = new MerchantOnboardingDetails();
        details.setOnboarding(app);
        details.setBusinessOperatingName("Brand");
        details.setBusinessCategory(BusinessCategory.ECOMMERCE_DIGITAL_RETAIL);
        details.setBusinessSubcategory("Retail");
        details.setBusinessDescription("desc");
        details.setExpectedMonthlyVolume(ExpectedMonthlyVolume.TIER_1);
        details.setAverageTransactionValue(new BigDecimal("100"));
        details.setLegalEntityName("Acme Pvt Ltd");
        details.setEntityType(BusinessEntityType.PRIVATE_LIMITED);
        details.setCinNumber("L12345MH2020PLC123456");
        details.setCompanyPanEncrypted(new byte[]{1, 2, 3});
        details.setRegisteredAddress(addr());
        details.setOperatingAddress(addr());
        details.setOperatingAddressSame(true);
        details.setNoSingleIndividualHoldsThreshold(false);
        // Step 8 complete (ComplianceService is isolated for this bank integration test).
        details.setRefundPolicyUrl("https://b.com/r");
        details.setTermsOfServiceUrl("https://b.com/t");
        details.setPrivacyPolicyUrl("https://b.com/p");
        details.setGrievanceEmail("g@b.com");
        details.setGrievancePhone("9876543210");
        details.setRestrictedBusinessDeclaration(true);
        details.setRestrictedBusinessDeclarationAt(NOW);
        details.setRestrictedBusinessPolicyVersion("2026.1");
        details.setPepStatus(PepStatus.NO);
        details.setPepDeclarationAt(NOW);
        details.setTaxResidency(TaxResidencyStatus.INDIA_ONLY);
        details.setFatcaCrsClassification(FatcaCrsClassification.NON_REPORTABLE);
        details.setFatcaSelfCertificationConfirmed(true);
        details.setFatcaCertificationAt(NOW);
        details.setFatcaPolicyVersion("2026.1");
        details.setTransactionMonitoringConsent(true);
        details.setTransactionMonitoringConsentAt(NOW);
        details.setTransactionMonitoringPolicyVersion("2026.1");
        details.setComplianceVersion("2026.1");
        details.setConsentTimestamp(NOW);

        signatory = new MerchantOnboardingSignatory();
        signatory.setId(7L);
        signatory.setOnboarding(app);
        signatory.setFullName("Aditya Sharma");
        signatory.setDesignation("Director");
        signatory.setEmail("aditya@brand.com");
        signatory.setMobileNumber("919876543210");
        signatory.setPanNumberEncrypted(new byte[]{9});
        signatory.setPanVerificationStatus(VerificationState.UNAVAILABLE);
        signatory.setAadhaarVerificationStatus(VerificationState.UNAVAILABLE);
        signatory.setKycStatus(VerificationState.VERIFIED);

        when(onboardingRepo.findByOnboardingReference(REF)).thenReturn(Optional.of(app));
        when(onboardingRepo.findByOnboardingReferenceForUpdate(REF)).thenReturn(Optional.of(app));
        when(detailsRepo.findByOnboarding_Id(1L)).thenReturn(Optional.of(details));
        when(detailsRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(signatoryRepo.findByOnboarding_Id(1L)).thenReturn(Optional.of(signatory));
        when(uboRepo.findByOnboarding_Id(1L)).thenReturn(List.of(ubo()));
        when(docRepo.findByOnboarding_Id(1L)).thenReturn(requiredDocs());
        when(onboardingRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(complianceService.isStep8Complete(any())).thenReturn(true);
    }

    @Test
    @DisplayName("CrimeScan VERIFIED bank completes Step 7 and permits Step 9 submission")
    void crimeScanVerifiedBankAllowsSubmission() {
        when(provider.verify(any()))
                .thenReturn(new BankVerificationResult(VerificationState.VERIFIED, "CRIMESCAN", "verify-123", NOW,
                        "RAJESH KUMAR SHARMA", true, true, "TXN-1", NOW, "HDFC Bank", "Kopar Khairane", "success", null));

        bankService.saveSettlementBank(REF, bankRequest());

        assertEquals(VerificationState.VERIFIED.name(), details.getBankDetails().getBankVerificationStatus());
        assertEquals(OnboardingStepStatus.COMPLETED, progress(7).getStepStatus());

        var review = reviewService.getReview(REF);
        assertTrue(review.completion().canSubmit());
        assertFalse(review.completion().missingItems().stream().anyMatch(m -> m.step() == 7));
        assertEquals(VerificationState.VERIFIED.name(), review.sections().settlementBank().bankVerificationStatus());

        assertEquals(OnboardingStatus.SUBMITTED,
                reviewService.submit(REF, new SubmitRequest(true, true)).lifecycleStatus());
    }

    @Test
    @DisplayName("CrimeScan FAILED bank leaves Step 7 incomplete and blocks Step 9 submission")
    void failedCrimeScanBankBlocksSubmission() {
        when(provider.verify(any()))
                .thenReturn(new BankVerificationResult(VerificationState.FAILED, "CRIMESCAN", null, null));

        assertThrows(BusinessException.class, () -> bankService.saveSettlementBank(REF, bankRequest()));
        assertNull(details.getBankDetails());
        assertEquals(OnboardingStepStatus.NOT_STARTED, progress(7).getStepStatus());

        var review = reviewService.getReview(REF);
        assertFalse(review.completion().canSubmit());
        assertTrue(review.completion().missingItems().stream().anyMatch(m -> m.step() == 7));
        assertEquals(OnboardingReviewService.SUBMISSION_INCOMPLETE, assertThrows(BusinessException.class,
                () -> reviewService.submit(REF, new SubmitRequest(true, true))).getErrorCode());
    }

    // ---------------------------------------------------------------- helpers

    private static Address addr() {
        Address a = new Address();
        a.setAddressLine("1 St");
        a.setCity("Mumbai");
        a.setState("MH");
        a.setPinCode("400001");
        return a;
    }

    private SettlementBankService.SettlementBankRequest bankRequest() {
        return new SettlementBankService.SettlementBankRequest(
                "RAJESH KUMAR SHARMA", "003701000012345", "003701000012345",
                "HDFC0000370", "HDFC Bank", "Kopar Khairane", "CURRENT");
    }

    private MerchantOnboardingStepProgress progress(int step) {
        return app.getStepProgress().stream().filter(p -> p.getStepNumber() == step).findFirst().orElseThrow();
    }

    private MerchantOnboardingUBO ubo() {
        MerchantOnboardingUBO u = new MerchantOnboardingUBO();
        u.setOnboarding(app);
        u.setFullName("Aditya Sharma");
        u.setPanNumberEncrypted(new byte[]{1});
        u.setOwnershipPercentage(new BigDecimal("100"));
        u.setPep(false);
        return u;
    }

    private List<MerchantOnboardingDocument> requiredDocs() {
        List<MerchantOnboardingDocument> docs = new ArrayList<>();
        for (DocumentType t : DocumentType.SIGNATORY_KYC_TYPES) docs.add(doc(t.name()));
        docs.add(doc(DocumentType.COMPANY_CERTIFICATE_OF_INCORPORATION.name()));
        docs.add(doc(DocumentType.COMPANY_MOA_AOA.name()));
        docs.add(doc(DocumentType.BOARD_RESOLUTION_AUTHORIZED_SIGNATORY.name()));
        docs.add(doc(DocumentType.COMPANY_PAN.name()));
        return docs;
    }

    private MerchantOnboardingDocument doc(String type) {
        MerchantOnboardingDocument d = new MerchantOnboardingDocument();
        d.setOnboarding(app);
        d.setDocumentType(type);
        if (type.startsWith("SIGNATORY_")) d.setSignatory(signatory);
        d.setDocumentCategory(type.startsWith("SIGNATORY_") ? "KYC" : "KYB");
        d.setOriginalFilename(type + ".pdf");
        d.setStorageKey("SECRET/storage/" + type);
        d.setMimeType("application/pdf");
        d.setFileSize(10L);
        d.setUploadStatus(DocumentUploadStatus.UPLOADED);
        d.setVerificationStatus(DocumentVerificationStatus.UNAVAILABLE);
        d.setUploadedAt(NOW);
        return d;
    }
}
