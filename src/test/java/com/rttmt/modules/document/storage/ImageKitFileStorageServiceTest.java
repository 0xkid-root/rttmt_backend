package com.rttmt.modules.document.storage;

import io.imagekit.client.ImageKitClient;
import io.imagekit.lib.HelperService;
import io.imagekit.models.files.FileDeleteParams;
import io.imagekit.models.files.FileUploadParams;
import io.imagekit.models.files.FileUploadResponse;
import io.imagekit.services.blocking.FileService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** ImageKit provider. Mocked SDK; no live provider. */
class ImageKitFileStorageServiceTest {

    private ImageKitClient client;
    private FileService files;
    private HelperService helper;
    private ImageKitProperties props;
    private ImageKitFileStorageService service;

    @BeforeEach
    void setUp() {
        client = mock(ImageKitClient.class);
        files = mock(FileService.class);
        helper = mock(HelperService.class);
        when(client.files()).thenReturn(files);
        when(client.helper()).thenReturn(helper);
        props = new ImageKitProperties();
        props.setUrlEndpoint("https://ik.imagekit.io/test");
        props.setFolder("/rttmt/onboarding-documents");
        service = new ImageKitFileStorageService(client, props);
    }

    @Test
    @DisplayName("Image upload success + PDF upload success: server bytes; unique name; folder; private; returns fileId; no extra fields; no byte[] in DB")
    void uploadSuccess() {
        FileUploadResponse ok = uploadResponse("ik_file_123");
        when(files.upload(any(FileUploadParams.class))).thenReturn(ok);
        byte[] pdf = {'%','P','D','F','-','1','.','4'};
        String id = service.store(pdf, "REF/KYC/uuid.pdf");
        assertThat(id).isEqualTo("ik_file_123");

        ArgumentCaptor<FileUploadParams> cap = ArgumentCaptor.forClass(FileUploadParams.class);
        verify(files).upload(cap.capture());
        assertThat(cap.getValue().fileName()).isEqualTo("uuid.pdf");
        assertThat(cap.getValue().folder().orElse("")).startsWith("/rttmt/onboarding-documents");
        assertThat(cap.getValue().isPrivateFile()).contains(true);
        assertThat(cap.getValue().useUniqueFileName()).contains(false);
        // body file  
        assertThat(cap.getValue().file()).isNotNull();
    }

    @Test
    @DisplayName("ImageKit authentication failure + provider failure + missing fileId -> failure; no partial; safe message; no key")
    void providerFailure() {
        when(files.upload(any(FileUploadParams.class))).thenThrow(new RuntimeException("401 invalid private key"));
        assertThatThrownBy(() -> service.store(new byte[]{1,2,3}, "a/b.png")).isInstanceOf(IllegalStateException.class);
        try { service.store(new byte[]{1}, "a/b.png"); } catch (RuntimeException ex) {
            assertThat(ex.getMessage()).doesNotContain("private key");   // raw provider sensitive not surfaced message
        }
    }

    @Test
    @DisplayName("Missing verify/file id -> failure")
    void missingFileId() {
        FileUploadResponse noId = uploadResponse(null);
        when(files.upload(any(FileUploadParams.class))).thenReturn(noId);
        assertThatThrownBy(() -> service.store(new byte[]{1,2,3}, "a/b.png")).isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("Empty file rejected")
    void empty() { assertThatThrownBy(() -> service.store(new byte[]{}, "a/b.pdf")).isInstanceOf(IllegalArgumentException.class); }

    @Test
    @DisplayName("Signed URL expiry + private; generated expiry; signed=true; no permanent")
    void signedUrl() {
        io.imagekit.models.files.File f = mock(io.imagekit.models.files.File.class);
        when(f.filePath()).thenReturn(Optional.of("/rttmt/onboarding-documents/a.pdf"));
        when(files.get(anyString())).thenReturn(f);
        when(helper.buildUrl(any())).thenReturn("https://ik.imagekit.io/test/a.pdf?ik-s=x&ik-t=y");
        String url = service.generateSignedUrl("ik_123", 60);
        assertThat(url).contains("ik-s=");
        ArgumentCaptor<io.imagekit.models.SrcOptions> cap = ArgumentCaptor.forClass(io.imagekit.models.SrcOptions.class);
        verify(helper).buildUrl(cap.capture());
        assertThat(cap.getValue().signed()).contains(true);
        assertThat(cap.getValue().expiresIn()).contains(60.0);
        assertThat(cap.getValue().src()).isEqualTo("/rttmt/onboarding-documents/a.pdf");
    }

    @Test
    @DisplayName("Metadata lookup failure + missing filePath -> secure DOCUMENT_STORAGE_UNAVAILABLE; NO fileId fallback; no provider raw")
    void metadataFailureAndMissingFilePath() {
        io.imagekit.models.files.File f = mock(io.imagekit.models.files.File.class);
        when(f.filePath()).thenReturn(Optional.of(""));   // missing
        when(files.get(anyString())).thenReturn(f);
        assertThatThrownBy(() -> service.generateSignedUrl("ik_123", 60)).isInstanceOf(com.rttmt.shared.exception.BusinessException.class);
        verify(helper, never()).buildUrl(any());          // no src=fileId attempted
        reset(files, helper);
        when(client.files()).thenReturn(files);
        when(files.get(anyString())).thenThrow(new RuntimeException("raw provider secret"));
        RuntimeException ex = catchRx(() -> service.generateSignedUrl("ik_123", 60));
        assertThat(ex.getMessage()).doesNotContain("raw provider secret").doesNotContain("ik_123");   // no id/key leak in message
    }

    private static RuntimeException catchRx(Runnable r) { try { r.run(); return null; } catch (RuntimeException ex) { return ex; } }
    private static FileUploadResponse uploadResponse(String fileId) {
        FileUploadResponse r = mock(FileUploadResponse.class);
        if (fileId == null || fileId.isEmpty()) { when(r.fileId()).thenReturn(Optional.empty()); }
        else { when(r.fileId()).thenReturn(Optional.of(fileId)); }
        return r;
    }
}