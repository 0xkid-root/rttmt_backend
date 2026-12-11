package com.rttmt.modules.document.service;

import com.rttmt.modules.document.entity.MerchantOnboardingDocument;
import com.rttmt.modules.document.enums.DocumentType;
import com.rttmt.modules.document.enums.DocumentUploadStatus;
import com.rttmt.modules.document.enums.DocumentVerificationStatus;
import com.rttmt.modules.document.repository.MerchantOnboardingDocumentRepository;
import com.rttmt.modules.document.storage.FileStorageService;
import com.rttmt.modules.document.validation.DocumentValidator;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import com.rttmt.modules.onboarding.entity.MerchantOnboarding;
import com.rttmt.modules.onboarding.entity.MerchantOnboardingSignatory;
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
 *
 * <p>Step 5 documents require a signatory that belongs to the onboarding.
 * Endpoints are authenticated by the shared SecurityConfig, but the platform has
 * no merchant-to-onboarding ownership mapping yet, so caller ownership is not
 * enforced here (onboarding references are not proof of ownership).
 */
@Service
public class DocumentService {

    public static final String INVALID_DOCUMENT_TYPE = "INVALID_DOCUMENT_TYPE";
    public static final String DOCUMENT_NOT_ALLOWED_FOR_ENTITY = "DOCUMENT_NOT_ALLOWED_FOR_ENTITY";
    public static final String SIGNATORY_REQUIRED = "SIGNATORY_REQUIRED";
    public static final String INVALID_SIGNATORY = "INVALID_SIGNATORY";
    public static final String SIGNATORY_NOT_IN_ONBOARDING = "SIGNATORY_NOT_IN_ONBOARDING";
    public static final String DOCUMENT_DELETE_FAILED = "DOCUMENT_DELETE_FAILED";

    private final MerchantOnboardingDocumentRepository documentRepository;
    private final MerchantOnboardingRepository onboardingRepository;
    private final java.util.Map<String, FileStorageService> storageProviders;
    private final String activeStorageProvider;
    private final com.rttmt.modules.onboarding.repository.MerchantOnboardingSignatoryRepository signatoryRepository;
    private com.rttmt.modules.onboarding.signatory.service.SignatoryKycService signatoryKycService;
    private com.rttmt.modules.onboarding.service.KybService kybService;

    /**
     * Spring constructor. `imagekit` + `local`. `rttmt.storage.provider`.
     * New uploads active provider; retrieval/deletion per document `storage_provider`.
     * Existing local documents untouched; no auto migration.
     */
    @org.springframework.beans.factory.annotation.Autowired
    public DocumentService(MerchantOnboardingDocumentRepository documentRepository,
                           MerchantOnboardingRepository onboardingRepository,
                           java.util.List<FileStorageService> storageProviders,
                           @org.springframework.beans.factory.annotation.Value("${rttmt.storage.provider:imagekit}") String activeStorageProvider,
                           com.rttmt.modules.onboarding.repository.MerchantOnboardingSignatoryRepository signatoryRepository) {
        this.documentRepository = documentRepository;
        this.onboardingRepository = onboardingRepository;
        java.util.Map<String, FileStorageService> m = new java.util.HashMap<>();
        if (storageProviders != null) {
            for (FileStorageService p : storageProviders) if (p != null) m.put(p.provider(), p);
        }
        this.storageProviders = m;
        this.activeStorageProvider = activeStorageProvider == null || activeStorageProvider.isBlank()
                ? "imagekit" : activeStorageProvider.trim();
        this.signatoryRepository = signatoryRepository;
    }

    /** Backward-compatible constructor; uses provided provider + active. */
    public DocumentService(MerchantOnboardingDocumentRepository documentRepository,
                           MerchantOnboardingRepository onboardingRepository,
                           FileStorageService storageService,
                           com.rttmt.modules.onboarding.repository.MerchantOnboardingSignatoryRepository signatoryRepository) {
        this.documentRepository = documentRepository;
        this.onboardingRepository = onboardingRepository;
        java.util.Map<String, FileStorageService> m = new java.util.HashMap<>();
        if (storageService != null) m.put(storageService.provider(), storageService);
        this.storageProviders = m;
        this.activeStorageProvider = storageService == null ? "imagekit" : storageService.provider();
        this.signatoryRepository = signatoryRepository;
    }

    private FileStorageService activeStorage() {
        FileStorageService p = storageProviders.get(activeStorageProvider);
        if (p == null) p = storageProviders.get("imagekit");
        if (p == null && !storageProviders.isEmpty()) p = storageProviders.values().iterator().next();
        if (p == null) throw new BusinessException("STORAGE_UNAVAILABLE", "Document storage is unavailable.", HttpStatus.SERVICE_UNAVAILABLE);
        return p;
    }

    private FileStorageService storageFor(MerchantOnboardingDocument doc) {
        String provider = (doc.getStorageProvider() == null || doc.getStorageProvider().isBlank()) ? "local" : doc.getStorageProvider();
        FileStorageService p = storageProviders.get(provider);
        if (p == null) throw new BusinessException("STORAGE_UNAVAILABLE", "Required document storage provider is unavailable.", HttpStatus.SERVICE_UNAVAILABLE);
        return p;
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

        // Step 6 document types are entity-specific. Reject a KYB type that does
        // not belong to the persisted entity type. If Step 3 has not recorded an
        // entity yet, the document cannot complete Step 6 anyway, so legacy
        // upload behaviour is preserved for that transitional state.
        if (type.isKyb() && app.getDetails() != null && app.getDetails().getEntityType() != null
                && !com.rttmt.modules.onboarding.service.kyb.KybDocumentRequirements
                .isAllowed(app.getDetails().getEntityType(), type)) {
            throw new BusinessException(DOCUMENT_NOT_ALLOWED_FOR_ENTITY,
                    "Document type is not valid for this business entity type.", HttpStatus.BAD_REQUEST);
        }

        // Step 5 documents must reference the correct signatory of THIS onboarding.
        // Step 6 (KYB) documents keep their existing optional linkage behaviour.
        MerchantOnboardingSignatory signatory = resolveSignatory(signatoryId, app, type);

        byte[] content;
        try {
            content = file.getBytes();
        } catch (IOException e) {
            throw new BusinessException(DocumentValidator.INVALID_DOCUMENT, "Could not read file.", HttpStatus.BAD_REQUEST);
        }
        DocumentValidator.validate(file, content);   // type/ext/size/empty/MIME/signature/traversal

        String ext = DocumentValidator.normalizedExt(DocumentValidator.extension(file.getOriginalFilename()));
        String storageKey = LocalFileStorageServiceKey.generate(onboardingReference, type.name(), ext);

        // replace existing for (onboarding, type) safely. capture OLD assets; do NOT delete before replacement success.
        List<MerchantOnboardingDocument> existing = documentRepository.findByOnboarding_IdAndDocumentType(app.getId(), type.name());
        List<StoredAsset> replacedAssets = new java.util.ArrayList<>();
        for (MerchantOnboardingDocument old : existing) {
            replacedAssets.add(new StoredAsset(oldProvider(old), old.getStorageKey(), old.getId()));
        }

        final FileStorageService newStorage = activeStorage();
        final String newStorageProvider = newStorage.provider();
        String storedKey;
        try {
            storedKey = newStorage.store(content, storageKey);   // replacement upload; OLD still intact
        } catch (RuntimeException e) {
            // new upload failed; OLD preserved; no partial; safe (don't expose provider raw)
            throw new BusinessException(DocumentValidator.INVALID_DOCUMENT, "Failed to store document.", HttpStatus.INTERNAL_SERVER_ERROR);
        }

        final String newlyStoredKey = storedKey;
        boolean cleanupRegistered = false;
        try {
            MerchantOnboardingDocument doc = new MerchantOnboardingDocument();
            doc.setOnboarding(app);
            doc.setDocumentType(type.name());
            doc.setSignatory(signatory);
            doc.setDocumentCategory(type.isKyb() ? "KYB" : "KYC");
            doc.setOriginalFilename(safeName(file.getOriginalFilename()));   // metadata only
            doc.setStorageKey(storedKey);                                    // provider file id/path; not exposed in API
            doc.setStorageProvider(newStorageProvider);                        // additive; local/imagekit; no merchant input
            doc.setMimeType(detectMime(content));                             // backend-actual MIME; not browser Content-Type
            doc.setFileSize((long) content.length);
            doc.setUploadStatus(DocumentUploadStatus.UPLOADED);
            doc.setVerificationStatus(DocumentVerificationStatus.UNAVAILABLE); // no live doc provider
            doc.setUploadedAt(Instant.now());

            // persist NEW + remove old DB references; flush to verify replacement; NO external delete before commit
            for (MerchantOnboardingDocument old : existing) documentRepository.delete(old);
            MerchantOnboardingDocument saved = documentRepository.save(doc);
            documentRepository.flush();   // replacement DB ready; actual commit by outer transaction

            com.rttmt.modules.document.dto.DocumentResponse response = com.rttmt.modules.document.dto.DocumentResponse.from(saved);

            registerAfterCompletion(new StoredAsset(newStorageProvider, newlyStoredKey, saved.getId()), replacedAssets);
            cleanupRegistered = true;

            // onboarding re-evaluation inside transaction (existing); no Step5/6 contract change
            if (signatoryKycService != null) { signatoryKycService.reevaluate(onboardingReference); }
            if (kybService != null && type.isKyb()) { kybService.reevaluateKybProgress(onboardingReference); }
            return response;
        } catch (RuntimeException e) {
            // DB failed before completion registration: delete NEW; preserve OLD; no inconsistent record
            if (!cleanupRegistered) {
                safeDelete(new StoredAsset(newStorageProvider, newlyStoredKey, null), "newly uploaded");
            }
            throw e;   // original exception not masked by cleanup
        }
    }

    /**
     * Delete one document that belongs to the given onboarding. The provider file is
     * removed first; the database row is only removed after storage deletion succeeds,
     * so a storage failure never silently drops the only reference to a file that still
     * needs cleanup. Step 5 completion is recalculated afterwards.
     *
     * <p><b>Ownership limitation:</b> this platform has no authenticated
     * merchant-to-onboarding ownership mapping. This method enforces onboarding and
     * signatory scoping, but onboarding references are not proof of ownership.
     */
    @Transactional
    public void delete(String onboardingReference, Long documentId) {
        MerchantOnboarding app = findApp(onboardingReference);
        if (!app.isEditable()) {
            throw new BusinessException(com.rttmt.modules.onboarding.OnboardingSteps.ONBOARDING_NOT_EDITABLE,
                    "Application is not editable.", HttpStatus.CONFLICT);
        }
        MerchantOnboardingDocument doc = documentRepository.findByIdAndOnboarding_Id(documentId, app.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Document", String.valueOf(documentId)));

        DocumentType type = DocumentType.from(doc.getDocumentType());
        if (type != null && type.isSignatoryKyc()) {
            MerchantOnboardingSignatory signatory = doc.getSignatory();
            if (signatory == null || signatory.getOnboarding() == null
                    || !app.getId().equals(signatory.getOnboarding().getId())) {
                throw new BusinessException(SIGNATORY_NOT_IN_ONBOARDING,
                        "Document is not associated with this onboarding's signatory.", HttpStatus.BAD_REQUEST);
            }
        }

        FileStorageService storage = storageFor(doc);
        try {
            storage.delete(doc.getStorageKey());   // external cleanup first
        } catch (RuntimeException e) {
            // Keep the DB row: it is the only reference to a file that still needs cleanup.
            throw new BusinessException(DOCUMENT_DELETE_FAILED,
                    "Document could not be deleted from storage. Please try again.", HttpStatus.SERVICE_UNAVAILABLE);
        }

        documentRepository.delete(doc);
        documentRepository.flush();

        // recalculate Step 5 (or Step 6) completion from persisted records
        if (signatoryKycService != null) { signatoryKycService.reevaluate(onboardingReference); }
        if (kybService != null && type != null && type.isKyb()) { kybService.reevaluateKybProgress(onboardingReference); }
    }

    /**
     * Resolve the signatory for an upload. Step 5 types require a valid signatory that
     * belongs to this onboarding; missing/invalid/foreign ids are rejected. KYB types
     * keep the legacy optional linkage (invalid ids are ignored, never attached).
     */
    private MerchantOnboardingSignatory resolveSignatory(String signatoryId, MerchantOnboarding app, DocumentType type) {
        boolean signatoryKyc = type.isSignatoryKyc();
        if (signatoryId == null || signatoryId.isBlank()) {
            if (signatoryKyc) {
                throw new BusinessException(SIGNATORY_REQUIRED,
                        "Signatory is required for Step 5 documents.", HttpStatus.BAD_REQUEST);
            }
            return null;
        }
        final Long sid;
        try {
            sid = Long.parseLong(signatoryId.trim());
        } catch (NumberFormatException e) {
            if (signatoryKyc) {
                throw new BusinessException(INVALID_SIGNATORY, "Invalid signatory id.", HttpStatus.BAD_REQUEST);
            }
            return null;   // Step 6 optional linkage preserved
        }
        MerchantOnboardingSignatory signatory = signatoryRepository.findById(sid).orElse(null);
        if (signatory == null || signatory.getOnboarding() == null
                || !app.getId().equals(signatory.getOnboarding().getId())) {
            if (signatoryKyc) {
                throw new BusinessException(SIGNATORY_NOT_IN_ONBOARDING,
                        "Signatory does not belong to this onboarding application.", HttpStatus.BAD_REQUEST);
            }
            return null;   // Step 6 optional linkage preserved
        }
        return signatory;
    }

    private void registerAfterCompletion(StoredAsset newlyUploaded, List<StoredAsset> replacedAssets) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            // No active tx (defensive; service is @Transactional): only delete old after new persisted attempt; no auto
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override public void afterCompletion(int status) {
                if (status == TransactionSynchronization.STATUS_COMMITTED) {
                    for (StoredAsset old : replacedAssets) safeDelete(old, "old replaced");
                    // old asset cleanup failure cannot affect committed new document; logged safe; no key logged
                } else {
                    safeDelete(newlyUploaded, "newly uploaded");   // transaction failed; attempt remove NEW; preserve OLD
                }
            }
        });
    }

    private void safeDelete(StoredAsset asset, String what) {
        if (asset == null || asset.key() == null || asset.key().isBlank()) return;
        try {
            FileStorageService p = storageProviders.get(asset.provider() == null ? "local" : asset.provider());
            if (p == null) p = storageProviders.get("local");   // hmm
            if (p == null) throw new IllegalStateException("storage provider unavailable");
            p.delete(asset.key());                              // external delete only per safe order; no key logged
        } catch (RuntimeException ex) {
            // cleanup failure logged safely; NEVER mask original exception; no file id/key/credentials in logs
            logSafeCleanupFailure(asset, what);                 // name
        }
    }

    private static void logSafeCleanupFailure(StoredAsset asset, String what) {
        // SLF4J logger not present in original class; minimal safe static log
        try {
            org.slf4j.LoggerFactory.getLogger(DocumentService.class)
                    .warn("Could not cleanup {} asset for document id={} provider={}", what, asset.id(), safeProvider(asset.provider()));
        } catch (RuntimeException ignored) { }
    }

    private static String safeProvider(String provider) { return provider == null ? "unknown" : provider; }

    private static String oldProvider(MerchantOnboardingDocument old) {
        return (old.getStorageProvider() == null || old.getStorageProvider().isBlank()) ? "local" : old.getStorageProvider();
    }

    /** backend-detected MIME (not browser Content-Type); null-safe fallback. */
    private static String detectMime(byte[] content) {
        // `DocumentValidator`. + extension checked.
        String ext = null;

        return sniffMime(content);
    }

    private static String sniffMime(byte[] b) {
        if (b == null || b.length == 0) return null;
        if (b.length >= 5 && b[0] == 0x25 && b[1] == 0x50 && b[2] == 0x44 && b[3] == 0x46 && b[4] == 0x2D) return "application/pdf";
        if (b.length >= 8 && (b[0]&0xFF)==0x89 && b[1]==0x50 && b[2]==0x4E && b[3]==0x47) return "image/png";
        if (b.length >= 3 && (b[0]&0xFF)==0xFF && (b[1]&0xFF)==0xD8 && (b[2]&0xFF)==0xFF) return "image/jpeg";
        if (b.length >= 12 && b[0]==0x52 && b[1]==0x49 && b[2]==0x46 && b[3]==0x46 && b[8]==0x57 && b[9]==0x45 && b[10]==0x42 && b[11]==0x50) return "image/webp";
        return null;
    }

    private record StoredAsset(String provider, String key, Long id) { }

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
        return storageFor(doc).load(doc.getStorageKey());   // per-provider; backend-controlled; no public URL; no path exposure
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






