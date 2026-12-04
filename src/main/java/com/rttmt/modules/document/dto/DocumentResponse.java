package com.rttmt.modules.document.dto;

import com.rttmt.modules.document.entity.MerchantOnboardingDocument;
import com.rttmt.modules.document.enums.DocumentUploadStatus;
import com.rttmt.modules.document.enums.DocumentVerificationStatus;

import java.time.Instant;

/** Document metadata. NO storage key/path/URL; no file bytes. */
public record DocumentResponse(
        Long id,
        Long onboardingId,
        Long signatoryId,
        String documentType,
        String documentCategory,
        String originalFilename,
        String contentType,
        Long fileSize,
        DocumentUploadStatus uploadStatus,
        DocumentVerificationStatus verificationStatus,
        Instant uploadedAt
) {
    public static DocumentResponse from(MerchantOnboardingDocument d) {
        return new DocumentResponse(d.getId(), d.getOnboarding() != null ? d.getOnboarding().getId() : null,
                d.getSignatory() != null ? d.getSignatory().getId() : null, d.getDocumentType(), d.getDocumentCategory(),
                d.getOriginalFilename(), d.getMimeType(), d.getFileSize(), d.getUploadStatus(), d.getVerificationStatus(),
                d.getUploadedAt());
    }
}
