package com.rttmt.modules.document;

import com.rttmt.modules.document.enums.DocumentType;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** Canonical backend names plus approved frontend configuration aliases. */
class DocumentTypeTest {

    @Test
    void canonicalNamesResolveCaseInsensitively() {
        assertEquals(DocumentType.COMPANY_MOA_AOA, DocumentType.from("company_moa_aoa"));
        assertEquals(DocumentType.LLP_PAN, DocumentType.from(" LLP_PAN "));
    }

    @Test
    void approvedFrontendDocumentTypeAliasesResolve() {
        assertEquals(DocumentType.COMPANY_CERTIFICATE_OF_INCORPORATION, DocumentType.from("COI"));
        assertEquals(DocumentType.COMPANY_MOA_AOA, DocumentType.from("MOA_AOA"));
        assertEquals(DocumentType.BOARD_RESOLUTION_AUTHORIZED_SIGNATORY, DocumentType.from("BOARD_RESOLUTION"));
        assertEquals(DocumentType.COMPANY_GST_REGISTRATION, DocumentType.from("GST_CERTIFICATE"));
        assertEquals(DocumentType.LLP_CERTIFICATE_OF_INCORPORATION, DocumentType.from("LLP_COI"));
        assertEquals(DocumentType.PARTNERSHIP_REGISTRATION_CERTIFICATE, DocumentType.from("ROF_CERTIFICATE"));
        assertEquals(DocumentType.PARTNERSHIP_PAN, DocumentType.from("FIRM_PAN"));
        assertEquals(DocumentType.PROPRIETORSHIP_REGISTRATION, DocumentType.from("PROPRIETORSHIP_REG_DOC"));
        assertEquals(DocumentType.PROPRIETORSHIP_DECLARATION, DocumentType.from("PROPRIETOR_DECLARATION"));
        assertEquals(DocumentType.TRUST_DEED, DocumentType.from("TRUST_DEED_OR_REG"));
    }

    @Test
    void unknownTypesAreRejected() {
        assertNull(DocumentType.from("NOT_A_TYPE"));
        assertNull(DocumentType.from(""));
        assertNull(DocumentType.from(null));
    }
}
