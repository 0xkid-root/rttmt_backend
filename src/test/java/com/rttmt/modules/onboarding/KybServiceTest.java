package com.rttmt.modules.onboarding;

import com.rttmt.modules.document.entity.MerchantOnboardingDocument;
import com.rttmt.modules.document.enums.DocumentType;
import com.rttmt.modules.document.enums.DocumentUploadStatus;
import com.rttmt.modules.document.repository.MerchantOnboardingDocumentRepository;
import com.rttmt.modules.onboarding.entity.MerchantOnboarding;
import com.rttmt.modules.onboarding.entity.MerchantOnboardingDetails;
import com.rttmt.modules.onboarding.entity.MerchantOnboardingStepProgress;
import com.rttmt.modules.onboarding.entity.MerchantOnboardingUBO;
import com.rttmt.modules.onboarding.enums.OnboardingStatus;
import com.rttmt.modules.onboarding.enums.OnboardingStepStatus;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingDetailsRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingDirectorRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingStepProgressRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingUBORepository;
import com.rttmt.modules.onboarding.service.KybService;
import com.rttmt.modules.onboarding.service.security.PanEncryptionService;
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
        service = new KybService(onboardingRepo, detailsRepo, directorRepo, uboRepo, progressRepo, docRepo,
                panEncryption, Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC));

        app = new MerchantOnboarding();
        app.setId(1L);
        app.setOnboardingReference("RTTMT-ONB-TESTTEST");
        app.setStatus(OnboardingStatus.DRAFT);
        app.setCurrentStep(OnboardingSteps.KYB_STEP);
        app.setCurrentStage(OnboardingSteps.stageForStep(OnboardingSteps.KYB_STEP));
        app.setStepProgress(new ArrayList<>());

        details = new MerchantOnboardingDetails();
        details.setOnboarding(app);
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

    private MerchantOnboardingUBO ubo(BigDecimal pct, String name) {
        MerchantOnboardingUBO u = new MerchantOnboardingUBO();
        u.setOnboarding(app);
        u.setFullName(name);
        u.setPanNumberEncrypted(new byte[]{1});
        u.setOwnershipPercentage(pct);
        return u;
    }
}
