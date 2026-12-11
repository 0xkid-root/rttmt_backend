package com.rttmt.modules.document;

import com.rttmt.modules.document.entity.MerchantOnboardingDocument;
import com.rttmt.modules.document.enums.DocumentType;
import com.rttmt.modules.document.enums.DocumentUploadStatus;
import com.rttmt.modules.document.repository.MerchantOnboardingDocumentRepository;
import com.rttmt.modules.document.service.DocumentService;
import com.rttmt.modules.document.storage.FileStorageService;
import com.rttmt.modules.onboarding.entity.MerchantOnboarding;
import com.rttmt.modules.onboarding.entity.MerchantOnboardingDetails;
import com.rttmt.modules.onboarding.entity.MerchantOnboardingSignatory;
import com.rttmt.modules.onboarding.enums.BusinessEntityType;
import com.rttmt.modules.onboarding.enums.OnboardingStatus;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingSignatoryRepository;
import com.rttmt.modules.onboarding.signatory.service.SignatoryKycService;
import com.rttmt.shared.exception.BusinessException;
import com.rttmt.shared.exception.ResourceNotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.mock.web.MockMultipartFile;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * Focused Step 5 document tests: required signatory association, upload of all
 * four types, delete ordering/failure handling, and onboarding scoping. Storage
 * is mocked; no live ImageKit call is made.
 */
class DocumentServiceSignatoryAndDeleteTest {

    private MerchantOnboardingDocumentRepository docRepo;
    private MerchantOnboardingRepository onboardingRepo;
    private MerchantOnboardingSignatoryRepository signatoryRepo;
    private FileStorageService imageKit;
    private SignatoryKycService kycService;
    private DocumentService service;
    private MerchantOnboarding app;
    private MerchantOnboardingSignatory signatory;

    @BeforeEach
    void setUp() {
        docRepo = mock(MerchantOnboardingDocumentRepository.class);
        onboardingRepo = mock(MerchantOnboardingRepository.class);
        signatoryRepo = mock(MerchantOnboardingSignatoryRepository.class);
        imageKit = mock(FileStorageService.class);
        when(imageKit.provider()).thenReturn("imagekit");
        when(imageKit.store(any(), anyString())).thenReturn("new-file-id");
        kycService = mock(SignatoryKycService.class);

        app = new MerchantOnboarding();
        app.setId(1L);
        app.setOnboardingReference("REF");
        app.setStatus(OnboardingStatus.DRAFT);
        app.setStepProgress(new ArrayList<>());
        when(onboardingRepo.findByOnboardingReference("REF")).thenReturn(Optional.of(app));

        signatory = new MerchantOnboardingSignatory();
        signatory.setId(5L);
        signatory.setOnboarding(app);
        when(signatoryRepo.findById(5L)).thenReturn(Optional.of(signatory));

        service = new DocumentService(docRepo, onboardingRepo, List.of(imageKit), "imagekit", signatoryRepo);
        service.setSignatoryKycService(kycService);
        when(docRepo.save(any(MerchantOnboardingDocument.class))).thenAnswer(inv -> {
            MerchantOnboardingDocument d = inv.getArgument(0);
            d.setId(100L);
            return d;
        });
    }

    private MockMultipartFile file() {
        byte[] b = new byte[32];
        b[0] = (byte) 0x89; b[1] = 0x50; b[2] = 0x4E; b[3] = 0x47;
        b[4] = 0x0D; b[5] = 0x0A; b[6] = 0x1A; b[7] = 0x0A;
        return new MockMultipartFile("file", "doc.png", "image/png", b);
    }

    @Test
    @DisplayName("All four Step 5 document types upload successfully with the correct signatory")
    void allFourStep5TypesUploadWithValidSignatory() {
        for (DocumentType type : DocumentType.SIGNATORY_KYC_TYPES) {
            var resp = service.upload("REF", type.name(), "5", file());
            assertThat(resp.documentType()).isEqualTo(type.name());
            assertThat(resp.signatoryId()).isEqualTo(5L);
        }
        verify(imageKit, times(4)).store(any(), anyString());
    }

    @Test
    @DisplayName("Missing signatory id is rejected for Step 5 and nothing is uploaded")
    void missingSignatoryRejectedForStep5() {
        assertThatThrownBy(() -> service.upload("REF", DocumentType.SIGNATORY_PAN.name(), null, file()))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("Signatory is required");
        verify(imageKit, never()).store(any(), anyString());
    }

    @Test
    @DisplayName("Invalid signatory id is rejected for Step 5")
    void invalidSignatoryRejectedForStep5() {
        assertThatThrownBy(() -> service.upload("REF", DocumentType.SIGNATORY_PAN.name(), "not-a-number", file()))
                .isInstanceOf(BusinessException.class);
        verify(imageKit, never()).store(any(), anyString());
    }

    @Test
    @DisplayName("Foreign signatory id (other onboarding) is rejected for Step 5")
    void foreignSignatoryRejectedForStep5() {
        MerchantOnboarding other = new MerchantOnboarding();
        other.setId(2L);
        MerchantOnboardingSignatory foreign = new MerchantOnboardingSignatory();
        foreign.setId(6L);
        foreign.setOnboarding(other);
        when(signatoryRepo.findById(6L)).thenReturn(Optional.of(foreign));

        assertThatThrownBy(() -> service.upload("REF", DocumentType.SIGNATORY_PAN.name(), "6", file()))
                .isInstanceOf(BusinessException.class);
        verify(imageKit, never()).store(any(), anyString());
    }

    @Test
    @DisplayName("A KYB document type from a different entity type is rejected before storage")
    void kybDocumentTypeNotAllowedForEntityIsRejected() {
        MerchantOnboardingDetails details = new MerchantOnboardingDetails();
        details.setOnboarding(app);
        details.setEntityType(BusinessEntityType.SOLE_PROPRIETORSHIP);
        app.setDetails(details);

        assertThatThrownBy(() -> service.upload("REF", DocumentType.COMPANY_MOA_AOA.name(), null, file()))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("not valid for this business entity type");
        verify(imageKit, never()).store(any(), anyString());
    }

    @Test
    @DisplayName("A KYB document type valid for the entity is allowed")
    void kybDocumentTypeAllowedForEntityIsAccepted() {
        MerchantOnboardingDetails details = new MerchantOnboardingDetails();
        details.setOnboarding(app);
        details.setEntityType(BusinessEntityType.LLP);
        app.setDetails(details);

        var resp = service.upload("REF", DocumentType.LLP_PAN.name(), null, file());
        assertThat(resp.documentType()).isEqualTo(DocumentType.LLP_PAN.name());
    }

    @Test
    @DisplayName("Delete removes the storage file first, then the DB row, and recalculates Step 5")
    void deleteRemovesStorageFileThenDbRecordAndReevaluates() {
        MerchantOnboardingDocument doc = signatoryDoc(10L, "file-id");
        when(docRepo.findByIdAndOnboarding_Id(10L, 1L)).thenReturn(Optional.of(doc));

        service.delete("REF", 10L);

        InOrder order = inOrder(imageKit, docRepo);
        order.verify(imageKit).delete("file-id");
        order.verify(docRepo).delete(doc);
        verify(docRepo).flush();
        verify(kycService).reevaluate("REF");
    }

    @Test
    @DisplayName("Storage deletion failure keeps the DB record (no silent DB delete)")
    void deleteStorageFailureKeepsDatabaseRecord() {
        MerchantOnboardingDocument doc = signatoryDoc(10L, "file-id");
        when(docRepo.findByIdAndOnboarding_Id(10L, 1L)).thenReturn(Optional.of(doc));
        doThrow(new RuntimeException("imagekit down")).when(imageKit).delete("file-id");

        assertThatThrownBy(() -> service.delete("REF", 10L))
                .isInstanceOf(BusinessException.class);
        verify(docRepo, never()).delete(any());
        verify(docRepo, never()).flush();
        verifyNoInteractions(kycService);
    }

    @Test
    @DisplayName("Database deletion failure is propagated, not swallowed")
    void deleteDbFailureIsNotSwallowed() {
        MerchantOnboardingDocument doc = signatoryDoc(10L, "file-id");
        when(docRepo.findByIdAndOnboarding_Id(10L, 1L)).thenReturn(Optional.of(doc));
        doThrow(new RuntimeException("DB down")).when(docRepo).flush();

        assertThatThrownBy(() -> service.delete("REF", 10L))
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("DB down");
        verify(imageKit).delete("file-id");
    }

    @Test
    @DisplayName("A document id from another onboarding cannot be read, downloaded or deleted")
    void crossOnboardingDocumentAccessIsScopedAndRejected() {
        when(docRepo.findByIdAndOnboarding_Id(10L, 1L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.getMetadata("REF", 10L)).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> service.download("REF", 10L)).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> service.delete("REF", 10L)).isInstanceOf(ResourceNotFoundException.class);
        verify(imageKit, never()).delete(anyString());
        verify(imageKit, never()).load(anyString());
    }

    private MerchantOnboardingDocument signatoryDoc(Long id, String storageKey) {
        MerchantOnboardingDocument doc = new MerchantOnboardingDocument();
        doc.setId(id);
        doc.setOnboarding(app);
        doc.setSignatory(signatory);
        doc.setDocumentType(DocumentType.SIGNATORY_PAN.name());
        doc.setStorageKey(storageKey);
        doc.setStorageProvider("imagekit");
        doc.setUploadStatus(DocumentUploadStatus.UPLOADED);
        return doc;
    }
}
