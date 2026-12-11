package com.rttmt.modules.document.controller;

import com.rttmt.modules.document.dto.DocumentResponse;
import com.rttmt.modules.document.service.DocumentService;
import com.rttmt.shared.response.ApiResponse;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

/**
 * Reusable document API. `/api/v1/onboarding/{ref}/documents`. Backend-controlled
 * private download; no public URLs; no storage paths; no security weakening.
 */
@RestController
@RequestMapping("/api/v1/onboarding/{onboardingReference}/documents")
public class DocumentController {

    private final DocumentService service;

    public DocumentController(DocumentService service) {
        this.service = service;
    }

    /** Upload a document separately. `documentType` validated; max 5MB; PDF/PNG/JPG/JPEG/WEBP. */
    @PostMapping
    public ResponseEntity<ApiResponse<DocumentResponse>> upload(
            @PathVariable("onboardingReference") String onboardingReference,
            @RequestParam("documentType") String documentType,
            @RequestParam(value = "signatoryId", required = false) String signatoryId,
            @RequestParam("file") MultipartFile file) {
        return ResponseEntity.ok(ApiResponse.success(service.upload(onboardingReference, documentType, signatoryId, file)));
    }

    @GetMapping
    public ResponseEntity<ApiResponse<List<DocumentResponse>>> list(@PathVariable("onboardingReference") String onboardingReference) {
        return ResponseEntity.ok(ApiResponse.success(service.list(onboardingReference)));
    }

    @GetMapping("/{documentId}")
    public ResponseEntity<ApiResponse<DocumentResponse>> getMetadata(
            @PathVariable("onboardingReference") String onboardingReference, @PathVariable("documentId") Long documentId) {
        return ResponseEntity.ok(ApiResponse.success(service.getMetadata(onboardingReference, documentId)));
    }

    /**
     * Delete one document belonging to this onboarding. The ImageKit file is removed
     * first and the database row only afterwards; Step 5 completion is recalculated.
     */
    @DeleteMapping("/{documentId}")
    public ResponseEntity<ApiResponse<Void>> delete(
            @PathVariable("onboardingReference") String onboardingReference, @PathVariable("documentId") Long documentId) {
        service.delete(onboardingReference, documentId);
        return ResponseEntity.ok(ApiResponse.<Void>success("Document deleted successfully", null));
    }

    /** Private preview/download through backend (same-app association); not a permanent public URL. */
    @GetMapping("/{documentId}/content")
    public ResponseEntity<Resource> download(
            @PathVariable("onboardingReference") String onboardingReference, @PathVariable("documentId") Long documentId) {
        Resource resource = service.download(onboardingReference, documentId);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"" + safe(resource.getFilename()) + "\"")
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .body(resource);
    }

    private static String safe(String name) {
        return name == null ? "document" : name.replaceAll("[\\r\\n\"]", "_");
    }
}
