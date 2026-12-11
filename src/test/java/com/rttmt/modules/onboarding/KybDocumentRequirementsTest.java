package com.rttmt.modules.onboarding;

import com.rttmt.modules.document.enums.DocumentType;
import com.rttmt.modules.onboarding.enums.BusinessEntityType;
import com.rttmt.modules.onboarding.service.kyb.KybDocumentRequirements;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Entity-specific Step 6 KYB document matrix (pure unit; no DB/provider). */
class KybDocumentRequirementsTest {

    @Test
    void privateAndPublicLimitedKeepTheExistingCompanyDocuments() {
        Set<DocumentType> required = KybDocumentRequirements.requiredDocuments(BusinessEntityType.PRIVATE_LIMITED, false);
        assertEquals(Set.of(
                DocumentType.COMPANY_CERTIFICATE_OF_INCORPORATION,
                DocumentType.COMPANY_MOA_AOA,
                DocumentType.BOARD_RESOLUTION_AUTHORIZED_SIGNATORY,
                DocumentType.COMPANY_PAN), required);
        assertEquals(required, KybDocumentRequirements.requiredDocuments(BusinessEntityType.PUBLIC_LIMITED, false));
    }

    @Test
    void gstCertificateIsRequiredForGstRegisteredEntities() {
        for (BusinessEntityType type : new BusinessEntityType[]{
                BusinessEntityType.PRIVATE_LIMITED, BusinessEntityType.PUBLIC_LIMITED,
                BusinessEntityType.LLP, BusinessEntityType.PARTNERSHIP, BusinessEntityType.SOLE_PROPRIETORSHIP}) {
            assertFalse(KybDocumentRequirements.requiredDocuments(type, false)
                    .contains(DocumentType.COMPANY_GST_REGISTRATION), type.name());
            assertTrue(KybDocumentRequirements.requiredDocuments(type, true)
                    .contains(DocumentType.COMPANY_GST_REGISTRATION), type.name());
        }
    }

    @Test
    void llpPartnershipSoleAndTrustUseTheirOwnDocuments() {
        assertEquals(Set.of(
                DocumentType.LLP_CERTIFICATE_OF_INCORPORATION, DocumentType.LLP_AGREEMENT,
                DocumentType.LLP_AUTHORIZATION, DocumentType.LLP_PAN),
                KybDocumentRequirements.requiredDocuments(BusinessEntityType.LLP, false));

        assertEquals(Set.of(
                DocumentType.PARTNERSHIP_REGISTRATION_CERTIFICATE, DocumentType.PARTNERSHIP_DEED,
                DocumentType.PARTNERSHIP_AUTHORIZATION, DocumentType.PARTNERSHIP_PAN),
                KybDocumentRequirements.requiredDocuments(BusinessEntityType.PARTNERSHIP, false));

        assertEquals(Set.of(
                DocumentType.PROPRIETORSHIP_REGISTRATION, DocumentType.PROPRIETORSHIP_DECLARATION),
                KybDocumentRequirements.requiredDocuments(BusinessEntityType.SOLE_PROPRIETORSHIP, false));

        assertEquals(Set.of(
                DocumentType.TRUST_DEED, DocumentType.TRUST_BYLAWS,
                DocumentType.TRUSTEE_RESOLUTION, DocumentType.TRUST_PAN),
                KybDocumentRequirements.requiredDocuments(BusinessEntityType.TRUST_NGO, false));
        // 12A/80G is optional, never mandatory.
        assertFalse(KybDocumentRequirements.requiredDocuments(BusinessEntityType.TRUST_NGO, false)
                .contains(DocumentType.TRUST_TAX_PROOF));
    }

    @Test
    void documentTypesAreRejectedForTheWrongEntity() {
        assertFalse(KybDocumentRequirements.isAllowed(BusinessEntityType.LLP, DocumentType.COMPANY_MOA_AOA));
        assertFalse(KybDocumentRequirements.isAllowed(BusinessEntityType.SOLE_PROPRIETORSHIP, DocumentType.COMPANY_PAN));
        assertTrue(KybDocumentRequirements.isAllowed(BusinessEntityType.LLP, DocumentType.LLP_PAN));
        assertTrue(KybDocumentRequirements.isAllowed(BusinessEntityType.TRUST_NGO, DocumentType.TRUST_TAX_PROOF));
    }
}
