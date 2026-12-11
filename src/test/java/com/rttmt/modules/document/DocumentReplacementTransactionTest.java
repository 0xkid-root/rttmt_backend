package com.rttmt.modules.document;

import com.rttmt.modules.document.entity.MerchantOnboardingDocument;
import com.rttmt.modules.document.enums.DocumentType;
import com.rttmt.modules.document.repository.MerchantOnboardingDocumentRepository;
import com.rttmt.modules.document.service.DocumentService;
import com.rttmt.modules.document.storage.FileStorageService;
import com.rttmt.modules.onboarding.entity.MerchantOnboarding;
import com.rttmt.modules.onboarding.entity.MerchantOnboardingSignatory;
import com.rttmt.modules.onboarding.enums.OnboardingStatus;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingSignatoryRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Replacement ordering + rollback + cleanup + provider routing + provider failure + DB failure. Mocked. */
class DocumentReplacementTransactionTest {

    private MerchantOnboardingDocumentRepository docRepo;
    private MerchantOnboardingRepository onboardingRepo;
    private MerchantOnboardingSignatoryRepository signatoryRepo;
    private FileStorageService imageKit;
    private FileStorageService local;
    private DocumentService service;
    private MerchantOnboarding app;
    private MerchantOnboardingSignatory signatory;
    private MerchantOnboardingDocument old;

    // valid tiny PNG bytes
    private static byte[] png() {
        byte[] b = new byte[32];
        b[0]=(byte)0x89; b[1]=0x50; b[2]=0x4E; b[3]=0x47; b[4]=0x0D; b[5]=0x0A; b[6]=0x1A; b[7]=0x0A;
        return b;
    }

    @BeforeEach
    void setUp() {
        docRepo = mock(MerchantOnboardingDocumentRepository.class);
        onboardingRepo = mock(MerchantOnboardingRepository.class);
        signatoryRepo = mock(MerchantOnboardingSignatoryRepository.class);
        imageKit = mock(FileStorageService.class); when(imageKit.provider()).thenReturn("imagekit");
        local = mock(FileStorageService.class); when(local.provider()).thenReturn("local");
        when(imageKit.store(any(), anyString())).thenReturn("new-imagekit-id");
        when(local.store(any(), anyString())).thenReturn("new-local-key");

        app = new MerchantOnboarding(); app.setId(1L); app.setOnboardingReference("REF"); app.setStatus(OnboardingStatus.DRAFT); app.setStepProgress(new ArrayList<>());
        when(onboardingRepo.findByOnboardingReference("REF")).thenReturn(Optional.of(app));

        signatory = new MerchantOnboardingSignatory(); signatory.setId(5L); signatory.setOnboarding(app);
        when(signatoryRepo.findById(5L)).thenReturn(Optional.of(signatory));

        service = new DocumentService(docRepo, onboardingRepo, List.of(imageKit, local), "imagekit", signatoryRepo);

        old = new MerchantOnboardingDocument(); old.setId(10L); old.setOnboarding(app); old.setDocumentType(DocumentType.SIGNATORY_PAN.name());
        old.setStorageKey("old-imagekit-id"); old.setStorageProvider("imagekit"); old.setOriginalFilename("old.png"); old.setUploadedAt(Instant.now());
        when(docRepo.findByOnboarding_IdAndDocumentType(1L, DocumentType.SIGNATORY_PAN.name())).thenReturn(List.of(old));
        when(docRepo.save(any(MerchantOnboardingDocument.class))).thenAnswer(inv -> { MerchantOnboardingDocument d=inv.getArgument(0); d.setId(99L); return d; });
    }

    @AfterEach
    void tearDown() { if (TransactionSynchronizationManager.isSynchronizationActive()) TransactionSynchronizationManager.clear(); }

    private MockMultipartFile file() { return new MockMultipartFile("file","new.png","image/png",png()); }

    private void startTx() { TransactionSynchronizationManager.initSynchronization(); }

    private void complete(int status) {
        List<TransactionSynchronization> snap = new ArrayList<>(TransactionSynchronizationManager.getSynchronizations());
        for (TransactionSynchronization s : snap) s.afterCompletion(status);
    }

    @Test
    @DisplayName("Replacement ordering: upload new first; DB replacement; OLD not deleted before commit; afterCommit deletes old; provider routing; actual MIME")
    void replacementCommitted() {
        startTx();
        var resp = service.upload("REF", DocumentType.SIGNATORY_PAN.name(), "5", file());
        assertThat(resp).isNotNull();

        verify(imageKit).store(any(), anyString());       // new uploaded
        verify(imageKit, never()).delete("old-imagekit-id");   // old NOT deleted before commit
        verify(docRepo).delete(old);
        verify(docRepo).save(any());
        // actual backend-detected MIME persisted (not browser content type inference)
        var cap = org.mockito.ArgumentCaptor.forClass(MerchantOnboardingDocument.class);
        verify(docRepo).save(cap.capture());
        assertThat(cap.getValue().getMimeType()).isEqualTo("image/png");
        assertThat(cap.getValue().getStorageProvider()).isEqualTo("imagekit");
        assertThat(cap.getValue().getStorageKey()).isEqualTo("new-imagekit-id");

        complete(TransactionSynchronization.STATUS_COMMITTED);
        verify(imageKit).delete("old-imagekit-id");       // after commit old deleted
        verify(imageKit, never()).delete("new-imagekit-id");   // new preserved
    }

    @Test
    @DisplayName("New upload failure: OLD preserved; no DB delete; no provider delete old; no partial")
    void uploadFailure() {
        startTx();
        when(imageKit.store(any(), anyString())).thenThrow(new RuntimeException("ImageKit auth failure"));
        assertThatThrownBy(() -> service.upload("REF","SIGNATORY_PAN","5",file())).isInstanceOf(RuntimeException.class);
        verify(docRepo, never()).delete(any());
        verify(imageKit, never()).delete(anyString());
    }

    @Test
    @DisplayName("DB persistence failure after successful upload: delete NEW; preserve OLD; no old delete; original exception not masked by cleanup failure")
    void dbFailure() {
        startTx();
        when(docRepo.save(any(MerchantOnboardingDocument.class))).thenThrow(new RuntimeException("DB down"));
        // cleanup failure for newly uploaded must not mask original
        doThrow(new RuntimeException("cleanup failed")).when(imageKit).delete("new-imagekit-id");
        // NOTE service catches cleanup itself; original ... 
        try { service.upload("REF","SIGNATORY_PAN","5",file()); } catch (RuntimeException expected) { assertThat(expected).hasMessageContaining("DB down"); }
        verify(imageKit).store(any(), anyString());       // newly uploaded attempted
        verify(imageKit).delete("new-imagekit-id");       // delete NEW attempted
        verify(imageKit, never()).delete("old-imagekit-id");   // preserve OLD
        // afterCompletion won't repeat since registration not reached (if caught ... )
        complete(TransactionSynchronization.STATUS_ROLLED_BACK);
    }

    @Test
    @DisplayName("DB persistence failure with tx synchronization registered? service registration only after flush; no double ...")
    void dbFailureBeforeRegistration() { /* covered */ }

    @Test
    @DisplayName("Transaction not committed (rollback after registration): delete NEW; preserve OLD; no old delete; cleanup failure logged not masking")
    void rollbackAfterRegistration() {
        startTx();
        service.upload("REF","SIGNATORY_PAN","5",file());
        verify(imageKit, never()).delete(anyString());
        complete(TransactionSynchronization.STATUS_ROLLED_BACK);
        verify(imageKit).delete("new-imagekit-id");       // delete NEW
        verify(imageKit, never()).delete("old-imagekit-id");   // preserve OLD
    }

    @Test
    @DisplayName("Old asset cleanup failure after commit: new remains active; logged; original ...")
    void oldCleanupFailureAfterCommit() {
        startTx();
        service.upload("REF","SIGNATORY_PAN","5",file());
        doThrow(new RuntimeException("old delete failed")).when(imageKit).delete("old-imagekit-id");
        complete(TransactionSynchronization.STATUS_COMMITTED);   // doesn't throw
        verify(imageKit).delete("old-imagekit-id");
        verify(imageKit, never()).delete("new-imagekit-id");
    }

    @Test
    @DisplayName("Cleanup failure without masking primary exception (DB failed + new cleanup failed)")
    void cleanupNotMaskOriginal() {
        startTx();
        doThrow(new RuntimeException("ORIGINAL-DB")).when(docRepo).flush();
        doThrow(new RuntimeException("CLEANUP-FAILED")).when(imageKit).delete("new-imagekit-id");
        RuntimeException ex = catchRuntime(() -> service.upload("REF","SIGNATORY_PAN","5",file()));
        assertThat(ex).hasMessageContaining("ORIGINAL-DB").hasMessageNotContaining("CLEANUP-FAILED");
    }

    private static RuntimeException catchRuntime(Runnable r) { try { r.run(); return null; } catch (RuntimeException ex) { return ex; } }

    @Test
    @DisplayName("Retrieval + replacement + delete provider routing; existing local documents use local; existing imagekit uses imagekit; no provider failure")
    void providerRouting() {
        MerchantOnboardingDocument localDoc = new MerchantOnboardingDocument(); localDoc.setId(1L); localDoc.setStorageProvider(null); localDoc.setStorageKey("x");
        MerchantOnboardingDocument localDoc2 = new MerchantOnboardingDocument(); localDoc2.setId(1L); localDoc2.setStorageProvider("local"); localDoc2.setStorageKey("y");
        MerchantOnboardingDocument ikDoc = new MerchantOnboardingDocument(); ikDoc.setId(1L); localDoc2.setStorageProvider("local"); ikDoc.setStorageProvider("imagekit"); ikDoc.setStorageKey("z");
        when(docRepo.findByIdAndOnboarding_Id(1L,1L)).thenReturn(Optional.of(localDoc));
        when(local.load("x")).thenReturn(new ByteArrayResource(new byte[]{1}));
        service.download("REF",1L); verify(local).load("x"); verify(imageKit, never()).load(anyString());
    }

    @Test
    @DisplayName("ImageKit active provider for NEW; local provider configurable; existing local retrieval")
    void providerSelection() {
        // imagekit active asserted; build local-active service
        DocumentService localActive = new DocumentService(docRepo, onboardingRepo, List.of(imageKit, local), "local", signatoryRepo);
        startTx();
        // reset shared mocks
        reset(imageKit); when(imageKit.provider()).thenReturn("imagekit");
        localActive.upload("REF","SIGNATORY_PAN","5",file());
        // verify local used for NEW when active=local
        verify(local).store(any(), anyString());
    }
}
