package com.rttmt.modules.document.service;

import com.rttmt.modules.document.entity.MerchantOnboardingDocument;
import com.rttmt.modules.document.enums.DocumentType;
import com.rttmt.modules.document.enums.DocumentUploadStatus;
import com.rttmt.modules.document.enums.DocumentVerificationStatus;
import com.rttmt.modules.document.repository.MerchantOnboardingDocumentRepository;
import com.rttmt.modules.document.storage.FileStorageService;
import com.rttmt.modules.document.validation.DocumentValidator;
import com.rttmt.modules.onboarding.entity.MerchantOnboarding;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingRepository;
import com.rttmt.shared.exception.BusinessException;
import com.rttmt.shared.exception.ResourceNotFoundException;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.Instant;
import java.util.List;

/**
 * Reusable document upload/storage. Independent of Step5. Private storage;
 * generated keys; no public URLs; no path exposure; backend-controlled
 * download; no file bytes in MySQL. Failed uploads don't leave inconsistent
 * DB records or orphaned files. Replacement safe. No storage key trust.
 */
@Service
public class DocumentService {

    public static final String INVALID_DOCUMENT_TYPE = "INVALID_DOCUMENT_TYPE";

    private final MerchantOnboardingDocumentRepository documentRepository;
    private final MerchantOnboardingRepository onboardingRepository;
    private final FileStorageService storageService;
    private final com.rttmt.modules.onboarding.repository.MerchantOnboardingSignatoryRepository signatoryRepository;
    private com.rttmt.modules.onboarding.signatory.service.SignatoryKycService signatoryKycService;
    private com.rttmt.modules.onboarding.service.KybService kybService;

    public DocumentService(MerchantOnboardingDocumentRepository documentRepository,
                           MerchantOnboardingRepository onboardingRepository,
                           FileStorageService storageService,
                           com.rttmt.modules.onboarding.repository.MerchantOnboardingSignatoryRepository signatoryRepository) {
        this.documentRepository = documentRepository;
        this.onboardingRepository = onboardingRepository;
        this.storageService = storageService;
        this.signatoryRepository = signatoryRepository;
    }

    @Transactional
    public com.rttmt.modules.document.dto.DocumentResponse upload(String onboardingReference, String documentType,
                                                                 String signatoryId, MultipartFile file) {
        MerchantOnboarding app = findApp(onboardingReference);
        if (!app.isEditable()) { throw new BusinessException(com.rttmt.modules.onboarding.OnboardingSteps.ONBOARDING_NOT_EDITABLE, "Application is not editable.", HttpStatus.CONFLICT); }
        DocumentType type = DocumentType.from(documentType);
        if (type == null) {
            throw new BusinessException(INVALID_DOCUMENT_TYPE, "Invalid document type.", HttpStatus.BAD_REQUEST);
        }

        byte[] content;
        try {
            content = file.getBytes();
        } catch (IOException e) {
            throw new BusinessException(DocumentValidator.INVALID_DOCUMENT, "Could not read file.", HttpStatus.BAD_REQUEST);
        }
        DocumentValidator.validate(file, content);   // type/ext/size/empty/MIME/signature/traversal

        String ext = DocumentValidator.normalizedExt(DocumentValidator.extension(file.getOriginalFilename()));
        String storageKey = LocalFileStorageServiceKey.generate(onboardingReference, type.name(), ext);

        // replace existing for (onboarding, type) safely
        List<MerchantOnboardingDocument> existing = documentRepository.findByOnboarding_IdAndDocumentType(app.getId(), type.name());

        String storedKey;
        try {
            storedKey = storageService.store(content, storageKey);
        } catch (RuntimeException e) {
            throw new BusinessException(DocumentValidator.INVALID_DOCUMENT, "Failed to store document.", HttpStatus.INTERNAL_SERVER_ERROR);
        }

        MerchantOnboardingDocument doc = new MerchantOnboardingDocument();
        doc.setOnboarding(app);
        doc.setDocumentType(type.name());
        if (signatoryId != null && !signatoryId.isBlank()) {
            try {
                Long sid = Long.parseLong(signatoryId.trim());
                signatoryRepository.findById(sid)
                        .filter(s -> s.getOnboarding() != null && app.getId().equals(s.getOnboarding().getId()))
                        .ifPresent(doc::setSignatory);
            } catch (NumberFormatException ignored) { }
        }
        doc.setDocumentCategory(type.isKyb() ? "KYB" : "KYC");
        doc.setOriginalFilename(safeName(file.getOriginalFilename()));   // metadata only
        doc.setStorageKey(storedKey);                                    // not exposed
        doc.setMimeType(file.getContentType());
        doc.setFileSize((long) content.length);
        doc.setUploadStatus(DocumentUploadStatus.UPLOADED);
        doc.setVerificationStatus(DocumentVerificationStatus.UNAVAILABLE); // no live doc provider
        doc.setUploadedAt(Instant.now());

        try {
            // remove old replaced entries + their files
            for (MerchantOnboardingDocument old : existing) {
                String oldKey = old.getStorageKey();
                documentRepository.delete(old);
                try { storageService.delete(oldKey); } catch (RuntimeException ignored) { }
            }
            MerchantOnboardingDocument saved = documentRepository.save(doc);
            com.rttmt.modules.document.dto.DocumentResponse response = com.rttmt.modules.document.dto.DocumentResponse.from(saved);
            if (signatoryKycService != null) { signatoryKycService.reevaluate(onboardingReference); }
            if (kybService != null && type.isKyb()) { kybService.reevaluateKybProgress(onboardingReference); }
            return response;
        } catch (RuntimeException e) {
            // DB failed: cleanup orphaned stored file; no inconsistent record
            try { storageService.delete(storedKey); } catch (RuntimeException ignored) { }
            throw e;
        }
    }

    @Transactional(readOnly = true)
    public List<com.rttmt.modules.document.dto.DocumentResponse> list(String onboardingReference) {
        MerchantOnboarding app = findApp(onboardingReference);
        return documentRepository.findByOnboarding_Id(app.getId()).stream()
                .map(com.rttmt.modules.document.dto.DocumentResponse::from).toList();
    }

    @Transactional(readOnly = true)
    public com.rttmt.modules.document.dto.DocumentResponse getMetadata(String onboardingReference, Long documentId) {
        MerchantOnboarding app = findApp(onboardingReference);
        MerchantOnboardingDocument doc = documentRepository.findByIdAndOnboarding_Id(documentId, app.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Document", String.valueOf(documentId)));
        return com.rttmt.modules.document.dto.DocumentResponse.from(doc);
    }

    @Transactional(readOnly = true)
    public Resource download(String onboardingReference, Long documentId) {
        MerchantOnboarding app = findApp(onboardingReference);
        MerchantOnboardingDocument doc = documentRepository.findByIdAndOnboarding_Id(documentId, app.getId()) // same-app association
                .orElseThrow(() -> new ResourceNotFoundException("Document", String.valueOf(documentId)));
        return storageService.load(doc.getStorageKey());   // backend-controlled; no public URL; no path exposure
    }

    @org.springframework.beans.factory.annotation.Autowired
    public void setSignatoryKycService(@org.springframework.context.annotation.Lazy com.rttmt.modules.onboarding.signatory.service.SignatoryKycService s) { this.signatoryKycService = s; }
    @org.springframework.beans.factory.annotation.Autowired
    public void setKybService(@org.springframework.context.annotation.Lazy com.rttmt.modules.onboarding.service.KybService s) { this.kybService = s; }

    private MerchantOnboarding findApp(String onboardingReference) {
        return onboardingRepository.findByOnboardingReference(onboardingReference)
                .orElseThrow(() -> new ResourceNotFoundException("Onboarding application", onboardingReference));
    }

    private static String safeName(String name) {
        if (name == null) return null;
        // strip path components + dangerous chars; metadata only
        String n = name.replaceAll("[\\\\/]", "_").replace("..", "_");
        return n.length() > 255 ? n.substring(0, 255) : n;
    }

    /** small helper to generate keys via storage impl. */
    static final class LocalFileStorageServiceKey {
        private LocalFileStorageServiceKey() { }
        static String generate(String onboardingReference, String documentType, String ext) {
            return com.rttmt.modules.document.storage.LocalFileStorageService.newKey(onboardingReference, documentType, ext);
        }
    }
}






