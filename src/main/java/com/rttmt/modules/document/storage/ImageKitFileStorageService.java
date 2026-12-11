package com.rttmt.modules.document.storage;

import io.imagekit.client.ImageKitClient;
import io.imagekit.models.SrcOptions;
import io.imagekit.models.files.FileDeleteParams;
import io.imagekit.models.files.FileUploadParams;
import io.imagekit.models.files.FileUploadResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/**
 * ImageKit {@link FileStorageService}. Server-side multipart; private uploads;
 * no client key; no file bytes in MySQL; no unrestricted public URLs; no per-request client.
 */
@Service
public class ImageKitFileStorageService implements FileStorageService {

    public static final String PROVIDER = "imagekit";
    public static final int DEFAULT_SIGNED_EXPIRY_SECONDS = 300;
    public static final String DOCUMENT_STORAGE_UNAVAILABLE = "DOCUMENT_STORAGE_UNAVAILABLE";

    private static final Logger log = LoggerFactory.getLogger(ImageKitFileStorageService.class);

    private final ImageKitClient imageKitClient;
    private final ImageKitProperties properties;
    private final HttpClient httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    public ImageKitFileStorageService(ImageKitClient imageKitClient, ImageKitProperties properties) {
        this.imageKitClient = imageKitClient;
        this.properties = properties;
    }

    @Override
    public String store(byte[] content, String storageKey) {
        if (content == null || content.length == 0) throw new IllegalArgumentException("Empty file");
        String safeKey = safeStorageKey(storageKey);

        FileUploadParams params = FileUploadParams.builder()
                .file(content)
                .fileName(fileName(safeKey))
                .folder(folder(safeKey))
                .isPrivateFile(true)
                .useUniqueFileName(false)
                .build();

        final FileUploadResponse response;
        try { response = imageKitClient.files().upload(params); }
        catch (RuntimeException ex) { throw new IllegalStateException("ImageKit upload failed", ex); }

        return response.fileId().orElseThrow(() -> new IllegalStateException("ImageKit upload failed: missing file ID"));
    }

    @Override
    public Resource load(String storageKey) {
        if (storageKey == null || storageKey.isBlank()) throw new IllegalArgumentException("Invalid storage key");
        String signedUrl = generateSignedUrl(storageKey, properties.getSignedUrlExpirySeconds());   // private, expiring; server-only; no URL to client
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(signedUrl)).timeout(Duration.ofSeconds(15)).GET().build();
            HttpResponse<byte[]> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofByteArray());
            int status = resp.statusCode();
            if (status == 401 || status == 403) throw providerRetrievalFailed();        // no valid signed URL / provider denied; fail securely; no provider body
            if (status == 404) throw providerRetrievalFailed();                         // asset missing; no invented; no provider body
            if (status < 200 || status >= 300) throw providerRetrievalFailed();         // provider error; no raw body/URL leak
            byte[] body = resp.body() == null ? new byte[0] : resp.body();
            return new ByteArrayResource(body);                                         // authenticated backend streaming to caller
        } catch (IOException | InterruptedException ex) {
            if (ex instanceof InterruptedException) Thread.currentThread().interrupt(); // network/timeout/read failure; restore interrupt; no key/URL/secret
            throw providerRetrievalFailed();
        } catch (com.rttmt.shared.exception.BusinessException ex) { throw ex; }
        catch (RuntimeException ex) { throw providerRetrievalFailed(); }                 // no provider raw/secret
    }

    private static com.rttmt.shared.exception.BusinessException providerRetrievalFailed() {
        return new com.rttmt.shared.exception.BusinessException(DOCUMENT_STORAGE_UNAVAILABLE,
                "Document content could not be retrieved. Please try again.", org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE);
    }
    @Override
    public void delete(String storageKey) {
        if (storageKey == null || storageKey.isBlank()) return;
        try { imageKitClient.files().delete(FileDeleteParams.builder().fileId(storageKey).build()); }
        catch (RuntimeException ex) { throw new IllegalStateException("ImageKit delete failed", ex); }
    }

    @Override public String provider() { return PROVIDER; }

    /**
     * Expiring signed private delivery. `src`. `filePath`.
     */
    public String generateSignedUrl(String fileId, int expirySeconds) {
        if (fileId == null || fileId.isBlank()) throw new IllegalArgumentException("Invalid file ID");
        if (properties.getUrlEndpoint() == null || properties.getUrlEndpoint().isBlank()) throw new IllegalStateException("ImageKit URL endpoint is not configured");
        int expiry = expirySeconds > 0 ? expirySeconds : DEFAULT_SIGNED_EXPIRY_SECONDS;

        // `fileId`. Retrieve `filePath`.
        final String filePath;
        try {
            filePath = imageKitClient.files().get(fileId)
                    .filePath().filter(p -> !p.isBlank())
                    .orElseThrow(() -> new IllegalStateException("ImageKit filePath unavailable"));   // no fileId fallback
        } catch (RuntimeException ex) {
            // metadata lookup / missing `filePath`. fail securely; NO `fileId` fallback; no raw provider error/secret.
            throw new com.rttmt.shared.exception.BusinessException(DOCUMENT_STORAGE_UNAVAILABLE,
                    "Document file location could not be retrieved. Please try again.", org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE);
        }

        SrcOptions options = SrcOptions.builder()
                .urlEndpoint(properties.getUrlEndpoint().trim())
                .src(filePath)                                 // actual provider `filePath`.
                .signed(true)
                .expiresIn(expiry)
                .build();
        try { return imageKitClient.helper().buildUrl(options); }
        catch (RuntimeException ex) { throw new IllegalStateException("ImageKit signed URL generation failed", ex); }
    }

    private static String safeStorageKey(String storageKey) {
        if (storageKey == null || storageKey.isBlank()) throw new IllegalArgumentException("Invalid storage key");
        String k = storageKey.replace('\\','/').replaceAll("/+","/");
        if (k.startsWith("/") || k.contains("..")) throw new IllegalArgumentException("Invalid storage key");
        return k;
    }

    private static String fileName(String safeKey) {
        int slash = safeKey.lastIndexOf('/');
        String name = (slash < 0 ? safeKey : safeKey.substring(slash + 1)).replaceAll("[^a-zA-Z0-9._-]", "_");
        return name.isBlank() ? java.util.UUID.randomUUID().toString() : name;
    }

    private String folder(String safeKey) {
        String base = properties.getFolder() == null || properties.getFolder().isBlank() ? "/rttmt/onboarding-documents" : properties.getFolder().trim();
        int slash = safeKey.lastIndexOf('/');
        if (slash <= 0) return base;
        String rel = safeKey.substring(0, slash).replaceAll("[^a-zA-Z0-9/_-]", "_").replaceAll("/+", "/");
        return base.replaceAll("/+$","") + (rel.isBlank() ? "" : "/" + rel);
    }
}
