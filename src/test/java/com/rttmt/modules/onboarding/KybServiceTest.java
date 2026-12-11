package com.rttmt.modules.onboarding;

import com.rttmt.modules.document.entity.MerchantOnboardingDocument;
import com.rttmt.modules.document.enums.DocumentType;
import com.rttmt.modules.document.enums.DocumentUploadStatus;
import com.rttmt.modules.document.repository.MerchantOnboardingDocumentRepository;
import com.rttmt.modules.onboarding.entity.MerchantOnboarding;
import com.rttmt.modules.onboarding.entity.MerchantOnboardingDetails;
import com.rttmt.modules.onboarding.entity.MerchantOnboardingDirector;
import com.rttmt.modules.onboarding.entity.MerchantOnboardingStepProgress;
import com.rttmt.modules.onboarding.entity.MerchantOnboardingUBO;
import com.rttmt.modules.onboarding.enums.BusinessEntityType;
import com.rttmt.modules.onboarding.enums.OnboardingStatus;
import com.rttmt.modules.onboarding.enums.OnboardingStepStatus;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingDetailsRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingDirectorRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingStepProgressRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingUBORepository;
import com.rttmt.modules.onboarding.service.KybService;
import com.rttmt.modules.onboarding.service.kyb.KybOwnershipPolicy;
import com.rttmt.modules.onboarding.service.security.PanEncryptionService;
import com.rttmt.modules.onboarding.service.security.PanFingerprintService;
import com.rttmt.shared.exception.BusinessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class KybServiceTest {

    private MerchantOnboardingRepository onboardingRepo;
    private MerchantOnboardingDetailsRepository detailsRepo;
    private MerchantOnboardingDirectorRepository directorRepo;
    private MerchantOnboardingUBORepository uboRepo;
    private MerchantOnboardingStepProgressRepository progressRepo;
    private MerchantOnboardingDocumentRepository docRepo;
    private PanEncryptionService panEncryption;
    private PanFingerprintService panFingerprint;
    private KybOwnershipPolicy ownershipPolicy;
    private KybService service;

    private MerchantOnboarding app;
    private MerchantOnboardingDetails details;

    @BeforeEach
    void setUp() {
        onboardingRepo = mock(MerchantOnboardingRepository.class);
        detailsRepo = mock(MerchantOnboardingDetailsRepository.class);
        directorRepo = mock(MerchantOnboardingDirectorRepository.class);
        uboRepo = mock(MerchantOnboardingUBORepository.class);
        progressRepo = mock(MerchantOnboardingStepProgressRepository.class);
        docRepo = mock(MerchantOnboardingDocumentRepository.class);
        panEncryption = mock(PanEncryptionService.class);
        panFingerprint = new PanFingerprintService("", "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=");
        ownershipPolicy = KybOwnershipPolicy.defaults();
        service = new KybService(onboardingRepo, detailsRepo, directorRepo, uboRepo, progressRepo, docRepo,
                panEncryption, panFingerprint, ownershipPolicy,
                Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC));

        app = new MerchantOnboarding();
        app.setId(1L);
        app.setOnboardingReference("RTTMT-ONB-TESTTEST");
        app.setStatus(OnboardingStatus.DRAFT);
        app.setCurrentStep(OnboardingSteps.KYB_STEP);
        app.setCurrentStage(OnboardingSteps.stageForStep(OnboardingSteps.KYB_STEP));
        app.setStepProgress(new ArrayList<>());

        details = new MerchantOnboardingDetails();
        details.setOnboarding(app);
        details.setEntityType(BusinessEntityType.PRIVATE_LIMITED);
        details.setNoSingleIndividualHoldsThreshold(false);

        when(onboardingRepo.findByOnboardingReferenceForUpdate(any())).thenReturn(Optional.of(app));
        when(onboardingRepo.findByOnboardingReference(any())).thenReturn(Optional.of(app));
        when(detailsRepo.findByOnboarding_Id(1L)).thenReturn(Optional.of(details));
        when(uboRepo.findByOnboarding_Id(1L)).thenReturn(List.of());
        when(docRepo.findByOnboarding_Id(1L)).thenReturn(List.of());
        when(panEncryption.encrypt(any())).thenReturn(new byte[]{1, 2, 3});
        when(uboRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));
    }

    @Test
    void uboPanIsEncryptedAndOwnershipValidated() {
        KybService.UboRequest req = new KybService.UboRequest(null, "Aditya Rao", "ABCDE1234F", new BigDecimal("25.50"), true);
        MerchantOnboardingUBO saved = service.addUbo(app.getOnboardingReference(), req);

        assertArrayEquals(new byte[]{1, 2, 3}, saved.getPanNumberEncrypted()); // encrypted; not plaintext
        verify(panEncryption).encrypt("ABCDE1234F");                           // value passed for encryption
        assertEquals(new BigDecimal("25.50"), saved.getOwnershipPercentage());
        assertTrue(saved.isPep());                                             // separate PEP declaration
        assertNull(saved.getDirector());                                       // UBO independent of directors
    }

    @Test
    void invalidPanRejected() {
        KybService.UboRequest req = new KybService.UboRequest(null, "X", "NOTAPAN", BigDecimal.TEN, false);
        BusinessException ex = assertThrows(BusinessException.class, () -> service.addUbo(app.getOnboardingReference(), req));
        assertEquals("INVALID_PAN", ex.getErrorCode());
    }

    @Test
    void ownershipMustBe0To100() {
        KybService.UboRequest neg = new KybService.UboRequest(null, "X", "ABCDE1234F", new BigDecimal("-1"), false);
        assertEquals("OWNERSHIP_INVALID", assertThrows(BusinessException.class,
                () -> service.addUbo(app.getOnboardingReference(), neg)).getErrorCode());
        KybService.UboRequest over = new KybService.UboRequest(null, "X", "ABCDE1234F", new BigDecimal("100.01"), false);
        assertEquals("OWNERSHIP_INVALID", assertThrows(BusinessException.class,
                () -> service.addUbo(app.getOnboardingReference(), over)).getErrorCode());
    }

    @Test
    void totalHoldingBackendCalculated() {
        MerchantOnboardingUBO a = ubo(new BigDecimal("30"), "A");
        MerchantOnboardingUBO b = ubo(new BigDecimal("45.50"), "B");
        when(uboRepo.findByOnboarding_Id(1L)).thenReturn(List.of(a, b));
        assertEquals(new BigDecimal("75.50"), service.totalHolding(app.getOnboardingReference()));
    }

    @Test
    void noSingleIndividualNotAutoAcceptedAndConflictRejected() {
        // a single individual holding >= threshold contradicts no-single declaration
        when(uboRepo.findByOnboarding_Id(1L)).thenReturn(List.of(ubo(new BigDecimal("15"), "A")));
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.setNoSingleIndividualDeclaration(app.getOnboardingReference(), true));
        assertEquals(KybService.DECLARATION_CONFLICT, ex.getErrorCode());
    }

    @Test
    void noSingleIndividualAllowedWhenConsistent() {
        when(uboRepo.findByOnboarding_Id(1L)).thenReturn(List.of(ubo(new BigDecimal("5"), "A"), ubo(new BigDecimal("5"), "B")));
        assertDoesNotThrow(() -> service.setNoSingleIndividualDeclaration(app.getOnboardingReference(), true));
        assertTrue(details.isNoSingleIndividualHoldsThreshold());
    }

    @Test
    void totalHoldingCannotExceed100() {
        MerchantOnboardingUBO a = ubo(new BigDecimal("60"), "A");
        when(uboRepo.findByOnboarding_Id(1L)).thenReturn(List.of(a, ubo(new BigDecimal("50"), "B")));
        assertEquals(KybService.OWNERSHIP_TOTAL_EXCEEDED, assertThrows(BusinessException.class,
                () -> service.validateOwnershipTotal(1L)).getErrorCode());
    }

    @Test
    void step6RequiresAllKybDocsAndUbo() {
        // UBO present but no KYB docs -> not complete; no auto-advance
        when(uboRepo.findByOnboarding_Id(1L)).thenReturn(List.of(ubo(new BigDecimal("100"), "A")));
        when(docRepo.findByOnboarding_Id(1L)).thenReturn(List.of());
        service.reevaluateKybProgress(app.getOnboardingReference());
        MerchantOnboardingStepProgress p = app.getStepProgress().stream()
                .filter(x -> x.getStepNumber() == OnboardingSteps.KYB_STEP).findFirst().orElseThrow();
        assertEquals(OnboardingStepStatus.IN_PROGRESS, p.getStepStatus());
        assertEquals(OnboardingSteps.KYB_STEP, app.getCurrentStep());
    }

    @Test
    void step6CompletesAndAdvancesToStep7() {
        when(uboRepo.findByOnboarding_Id(1L)).thenReturn(List.of(ubo(new BigDecimal("100"), "A")));
        List<MerchantOnboardingDocument> docs = new ArrayList<>();
        for (DocumentType t : DocumentType.KYB_TYPES) {
            MerchantOnboardingDocument d = new MerchantOnboardingDocument();
            d.setDocumentType(t.name());
            d.setUploadStatus(DocumentUploadStatus.UPLOADED);
            docs.add(d);
        }
        when(docRepo.findByOnboarding_Id(1L)).thenReturn(docs);
        service.reevaluateKybProgress(app.getOnboardingReference());

        MerchantOnboardingStepProgress p = app.getStepProgress().stream()
                .filter(x -> x.getStepNumber() == OnboardingSteps.KYB_STEP).findFirst().orElseThrow();
        assertEquals(OnboardingStepStatus.COMPLETED, p.getStepStatus());
        assertEquals(OnboardingSteps.SETTLEMENT_BANK_STEP, app.getCurrentStep()); // Step6 -> Step7
        assertEquals(OnboardingSteps.stageForStep(OnboardingSteps.SETTLEMENT_BANK_STEP), app.getCurrentStage()); // 5
    }

    @Test
    void invalidDirectorRejected() {
        KybService.UboRequest req = new KybService.UboRequest(999L, "X", "ABCDE1234F", BigDecimal.TEN, false);
        when(directorRepo.findById(999L)).thenReturn(Optional.empty());
        assertEquals(KybService.INVALID_DIRECTOR, assertThrows(BusinessException.class,
                () -> service.addUbo(app.getOnboardingReference(), req)).getErrorCode());
    }

    @Test
    void directorFromAnotherOnboardingRejected() {
        MerchantOnboarding other = new MerchantOnboarding();
        other.setId(2L);
        MerchantOnboardingDirector foreign = new MerchantOnboardingDirector();
        foreign.setId(9L);
        foreign.setOnboarding(other);
        when(directorRepo.findById(9L)).thenReturn(Optional.of(foreign));

        KybService.UboRequest req = new KybService.UboRequest(9L, "X", "ABCDE1234F", BigDecimal.TEN, false);
        assertEquals(KybService.INVALID_DIRECTOR, assertThrows(BusinessException.class,
                () -> service.addUbo(app.getOnboardingReference(), req)).getErrorCode());
    }

    @Test
    void persistedDirectorOnSameOnboardingCanBeLinked() {
        MerchantOnboardingDirector director = new MerchantOnboardingDirector();
        director.setId(9L);
        director.setOnboarding(app);
        when(directorRepo.findById(9L)).thenReturn(Optional.of(director));

        KybService.UboRequest req = new KybService.UboRequest(9L, "X", "ABCDE1234F", BigDecimal.TEN, false);
        MerchantOnboardingUBO saved = service.addUbo(app.getOnboardingReference(), req);
        assertEquals(9L, saved.getDirector().getId());   // reused persisted director; never invented
    }

    @Test
    void panIsNormalizedBeforeEncryptionAndFingerprint() {
        KybService.UboRequest req = new KybService.UboRequest(null, "Aditya Rao", "abcde1234f", new BigDecimal("25.50"), false);
        MerchantOnboardingUBO saved = service.addUbo(app.getOnboardingReference(), req);

        verify(panEncryption).encrypt("ABCDE1234F");                         // canonical before encryption
        assertEquals(panFingerprint.fingerprint("ABCDE1234F"), saved.getPanFingerprint());
        assertNotNull(saved.getPanFingerprint());
        assertEquals(64, saved.getPanFingerprint().length());                // HMAC-SHA-256 hex
    }

    @Test
    void duplicatePanWithinSameOnboardingIsRejected() {
        MerchantOnboardingUBO existing = ubo(new BigDecimal("10"), "Existing");
        existing.setPanFingerprint(panFingerprint.fingerprint("ABCDE1234F"));
        when(uboRepo.findByOnboarding_Id(1L)).thenReturn(List.of(existing));

        KybService.UboRequest req = new KybService.UboRequest(null, "Another", "ABCDE1234F", BigDecimal.TEN, false);
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.addUbo(app.getOnboardingReference(), req));
        assertEquals(KybService.DUPLICATE_UBO_PAN, ex.getErrorCode());
        verify(panEncryption, never()).encrypt(any());                        // rejected before storage
    }

    @Test
    void duplicatePanCheckExcludesTheUboBeingUpdated() {
        MerchantOnboardingUBO existing = ubo(new BigDecimal("10"), "Existing");
        existing.setId(5L);
        existing.setPanFingerprint(panFingerprint.fingerprint("ABCDE1234F"));
        when(uboRepo.findByOnboarding_Id(1L)).thenReturn(List.of(existing));
        when(uboRepo.findByIdAndOnboarding_Id(5L, 1L)).thenReturn(Optional.of(existing));

        KybService.UboRequest req = new KybService.UboRequest(null, "Existing", "ABCDE1234F", BigDecimal.TEN, false);
        assertDoesNotThrow(() -> service.updateUbo(app.getOnboardingReference(), 5L, req));
    }

    @Test
    void fullNameLengthIsBounded() {
        String tooLong = "A".repeat(256);
        KybService.UboRequest req = new KybService.UboRequest(null, tooLong, "ABCDE1234F", BigDecimal.TEN, false);
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.addUbo(app.getOnboardingReference(), req));
        assertEquals(KybService.INVALID_FULL_NAME, ex.getErrorCode());
    }

    @Test
    void perEntityThresholdsAreEnforcedAtExactBoundary() {
        // LLP: 15% is the inclusive boundary
        details.setEntityType(BusinessEntityType.LLP);
        when(uboRepo.findByOnboarding_Id(1L)).thenReturn(List.of(ubo(new BigDecimal("15.00"), "A")));
        assertEquals(KybService.DECLARATION_CONFLICT, assertThrows(BusinessException.class,
                () -> service.setNoSingleIndividualDeclaration(app.getOnboardingReference(), true)).getErrorCode());

        // LLP: just below the boundary is consistent
        when(uboRepo.findByOnboarding_Id(1L)).thenReturn(List.of(ubo(new BigDecimal("14.99"), "A")));
        assertDoesNotThrow(() -> service.setNoSingleIndividualDeclaration(app.getOnboardingReference(), true));

        // Private limited: 10% is the inclusive boundary
        details.setEntityType(BusinessEntityType.PRIVATE_LIMITED);
        details.setNoSingleIndividualHoldsThreshold(false);
        when(uboRepo.findByOnboarding_Id(1L)).thenReturn(List.of(ubo(new BigDecimal("10.00"), "A")));
        assertEquals(KybService.DECLARATION_CONFLICT, assertThrows(BusinessException.class,
                () -> service.setNoSingleIndividualDeclaration(app.getOnboardingReference(), true)).getErrorCode());
    }

    @Test
    void soleProprietorshipCompletesWithoutUboAndRejectsUboDeclaration() {
        details.setEntityType(BusinessEntityType.SOLE_PROPRIETORSHIP);
        when(docRepo.findByOnboarding_Id(1L)).thenReturn(List.of(
                doc(DocumentType.PROPRIETORSHIP_REGISTRATION),
                doc(DocumentType.PROPRIETORSHIP_DECLARATION)));

        service.reevaluateKybProgress(app.getOnboardingReference());

        MerchantOnboardingStepProgress p = app.getStepProgress().stream()
                .filter(x -> x.getStepNumber() == OnboardingSteps.KYB_STEP).findFirst().orElseThrow();
        assertEquals(OnboardingStepStatus.COMPLETED, p.getStepStatus());
        assertEquals(OnboardingSteps.SETTLEMENT_BANK_STEP, app.getCurrentStep());

        KybService.UboRequest req = new KybService.UboRequest(null, "Owner", "ABCDE1234F", BigDecimal.TEN, false);
        assertEquals(KybService.UBO_NOT_APPLICABLE, assertThrows(BusinessException.class,
                () -> service.addUbo(app.getOnboardingReference(), req)).getErrorCode());
    }

    @Test
    void llpCompletionUsesLlpDocumentsNotCompanyDocuments() {
        details.setEntityType(BusinessEntityType.LLP);
        when(uboRepo.findByOnboarding_Id(1L)).thenReturn(List.of(ubo(new BigDecimal("100"), "A")));
        when(docRepo.findByOnboarding_Id(1L)).thenReturn(List.of(
                doc(DocumentType.COMPANY_CERTIFICATE_OF_INCORPORATION),
                doc(DocumentType.COMPANY_MOA_AOA),
                doc(DocumentType.BOARD_RESOLUTION_AUTHORIZED_SIGNATORY),
                doc(DocumentType.COMPANY_PAN)));

        service.reevaluateKybProgress(app.getOnboardingReference());
        MerchantOnboardingStepProgress p = app.getStepProgress().stream()
                .filter(x -> x.getStepNumber() == OnboardingSteps.KYB_STEP).findFirst().orElseThrow();
        assertEquals(OnboardingStepStatus.IN_PROGRESS, p.getStepStatus());
        assertEquals(OnboardingSteps.KYB_STEP, app.getCurrentStep());

        when(docRepo.findByOnboarding_Id(1L)).thenReturn(List.of(
                doc(DocumentType.LLP_CERTIFICATE_OF_INCORPORATION),
                doc(DocumentType.LLP_AGREEMENT),
                doc(DocumentType.LLP_AUTHORIZATION),
                doc(DocumentType.LLP_PAN)));

        service.reevaluateKybProgress(app.getOnboardingReference());
        assertEquals(OnboardingStepStatus.COMPLETED, p.getStepStatus());
        assertEquals(OnboardingSteps.SETTLEMENT_BANK_STEP, app.getCurrentStep());
    }

    @Test
    void companyGstDocumentIsRequiredOnlyWhenGstRegisteredAndIncompleteRollsBack() {
        // No GSTIN: four company documents complete Step 6.
        when(uboRepo.findByOnboarding_Id(1L)).thenReturn(List.of(ubo(new BigDecimal("100"), "A")));
        when(docRepo.findByOnboarding_Id(1L)).thenReturn(companyDocsWithoutGst());
        service.reevaluateKybProgress(app.getOnboardingReference());
        assertEquals(OnboardingSteps.SETTLEMENT_BANK_STEP, app.getCurrentStep());

        // GSTIN present: the fifth document becomes mandatory and Step 6 reverts.
        details.setGstin("27ABCDE1234F1Z5");
        service.reevaluateKybProgress(app.getOnboardingReference());
        MerchantOnboardingStepProgress p = app.getStepProgress().stream()
                .filter(x -> x.getStepNumber() == OnboardingSteps.KYB_STEP).findFirst().orElseThrow();
        assertEquals(OnboardingStepStatus.IN_PROGRESS, p.getStepStatus());
        assertEquals(OnboardingSteps.KYB_STEP, app.getCurrentStep());        // no stale currentStep=7
        assertEquals(OnboardingSteps.stageForStep(OnboardingSteps.KYB_STEP), app.getCurrentStage());
    }

    @Test
    void step6RollsBackWhenDataBecomesIncomplete() {
        app.setCurrentStep(OnboardingSteps.SETTLEMENT_BANK_STEP);
        app.setCurrentStage(OnboardingSteps.stageForStep(OnboardingSteps.SETTLEMENT_BANK_STEP));
        when(uboRepo.findByOnboarding_Id(1L)).thenReturn(List.of());
        when(docRepo.findByOnboarding_Id(1L)).thenReturn(List.of());

        service.reevaluateKybProgress(app.getOnboardingReference());

        assertEquals(OnboardingSteps.KYB_STEP, app.getCurrentStep());
        assertEquals(OnboardingSteps.stageForStep(OnboardingSteps.KYB_STEP), app.getCurrentStage());
    }

    private MerchantOnboardingDocument doc(DocumentType type) {
        MerchantOnboardingDocument d = new MerchantOnboardingDocument();
        d.setDocumentType(type.name());
        d.setUploadStatus(DocumentUploadStatus.UPLOADED);
        return d;
    }

    private List<MerchantOnboardingDocument> companyDocsWithoutGst() {
        return List.of(
                doc(DocumentType.COMPANY_CERTIFICATE_OF_INCORPORATION),
                doc(DocumentType.COMPANY_MOA_AOA),
                doc(DocumentType.BOARD_RESOLUTION_AUTHORIZED_SIGNATORY),
                doc(DocumentType.COMPANY_PAN));
    }

    private MerchantOnboardingUBO ubo(BigDecimal pct, String name) {
        MerchantOnboardingUBO u = new MerchantOnboardingUBO();
        u.setOnboarding(app);
        u.setFullName(name);
        u.setPanNumberEncrypted(new byte[]{1});
        u.setOwnershipPercentage(pct);
        return u;
    }
}
