package com.rttmt.modules.document.enums;

/**
 * Reusable document type. Step 5 KYC + Step 6 KYB. `SIGNATORY_*` (stage4) vs
 * `COMPANY_*`/KYB distinct. `SIGNATORY_PAN` (personal, Step5) != `COMPANY_PAN`
 * (entity, Step6).
 */
public enum DocumentType {

    // Step 5 KYC
    SIGNATORY_AADHAAR_FRONT,
    SIGNATORY_AADHAAR_BACK,
    SIGNATORY_PAN,
    SIGNATORY_ADDRESS_PROOF,

    // Step 6 KYB
    COMPANY_CERTIFICATE_OF_INCORPORATION,
    COMPANY_MOA_AOA,
    BOARD_RESOLUTION_AUTHORIZED_SIGNATORY,
    COMPANY_PAN,
    COMPANY_GST_REGISTRATION;

    /** Step 5 required document types. */
    public static final DocumentType[] SIGNATORY_KYC_TYPES = {
            SIGNATORY_AADHAAR_FRONT, SIGNATORY_AADHAAR_BACK, SIGNATORY_PAN, SIGNATORY_ADDRESS_PROOF};

    /** Step 6 required document types. */
    public static final DocumentType[] KYB_TYPES = {
            COMPANY_CERTIFICATE_OF_INCORPORATION, COMPANY_MOA_AOA, BOARD_RESOLUTION_AUTHORIZED_SIGNATORY,
            COMPANY_PAN, COMPANY_GST_REGISTRATION};

    public static DocumentType from(String value) {
        if (value == null) return null;
        try { return DocumentType.valueOf(value.trim().toUpperCase()); } catch (IllegalArgumentException ex) { return null; }
    }

    public boolean isSignatoryKyc() { return name().startsWith("SIGNATORY_"); }
    public boolean isKyb() { return !isSignatoryKyc(); }
}
