package com.rttmt.modules.document.validation;

import com.rttmt.modules.document.entity.MerchantOnboardingDocument;
import com.rttmt.modules.document.enums.DocumentType;
import com.rttmt.modules.document.enums.DocumentUploadStatus;

import java.util.Arrays;
import java.util.Collection;
import java.util.Objects;

/**
 * Single source of truth for Step 5 signatory document completeness. Both the
 * signatory KYC service and the final review/submit validation use this rule so
 * they cannot drift. A document only counts when it is uploaded, is one of the
 * four Step 5 types, and is associated with the specified signatory.
 */
public final class SignatoryDocumentPolicy {

    private SignatoryDocumentPolicy() {
    }

    public static boolean hasAllRequiredSignatoryDocuments(Collection<MerchantOnboardingDocument> docs, Long signatoryId) {
        if (docs == null || signatoryId == null) {
            return false;
        }
        return Arrays.stream(DocumentType.SIGNATORY_KYC_TYPES).allMatch(type ->
                docs.stream().anyMatch(doc -> doc != null
                        && doc.getUploadStatus() == DocumentUploadStatus.UPLOADED
                        && type.name().equals(doc.getDocumentType())
                        && doc.getSignatory() != null
                        && Objects.equals(signatoryId, doc.getSignatory().getId())));
    }
}
