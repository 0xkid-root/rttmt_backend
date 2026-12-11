package com.rttmt.modules.document.enums;

/**
 * Reusable document type. Step 5 KYC + Step 6 KYB. `SIGNATORY_*` (stage4) vs
 * `COMPANY_*`/KYB distinct. `SIGNATORY_PAN` (personal, Step5) != `COMPANY_PAN`
 * (entity, Step6).
 *
 * <p>The Step 6 enum values mirror the approved entity configuration used by
 * the onboarding product (see {@code rttmt_onboarding_flow}
 * {@code config/kybDocuments.ts}). Existing company values are preserved; the
 * additional entity-specific values are additive.
 */
public enum DocumentType {

    // Step 5 KYC
    SIGNATORY_AADHAAR_FRONT,
    SIGNATORY_AADHAAR_BACK,
    SIGNATORY_PAN,
    SIGNATORY_ADDRESS_PROOF,

    // Step 6 KYB — Private / Public Limited Company (existing; not removed)
    COMPANY_CERTIFICATE_OF_INCORPORATION,
    COMPANY_MOA_AOA,
    BOARD_RESOLUTION_AUTHORIZED_SIGNATORY,
    COMPANY_PAN,
    COMPANY_GST_REGISTRATION,

    // Step 6 KYB — LLP
    LLP_CERTIFICATE_OF_INCORPORATION,
    LLP_AGREEMENT,
    LLP_AUTHORIZATION,
    LLP_PAN,

    // Step 6 KYB — Partnership firm
    PARTNERSHIP_REGISTRATION_CERTIFICATE,
    PARTNERSHIP_DEED,
    PARTNERSHIP_AUTHORIZATION,
    PARTNERSHIP_PAN,

    // Step 6 KYB — Sole proprietorship (no separate company PAN / constitutional charter)
    PROPRIETORSHIP_REGISTRATION,
    PROPRIETORSHIP_DECLARATION,

    // Step 6 KYB — Trust / Society / Section 8 NGO
    TRUST_DEED,
    TRUST_BYLAWS,
    TRUSTEE_RESOLUTION,
    TRUST_PAN,
    TRUST_TAX_PROOF;

    /** Step 5 required document types. */
    public static final DocumentType[] SIGNATORY_KYC_TYPES = {
            SIGNATORY_AADHAAR_FRONT, SIGNATORY_AADHAAR_BACK, SIGNATORY_PAN, SIGNATORY_ADDRESS_PROOF};

    /**
     * Every Step 6 document type. Entity-specific completion is decided by
     * {@code KybDocumentRequirements}; this array is for filtering/reporting.
     */
    public static final DocumentType[] KYB_TYPES = {
            COMPANY_CERTIFICATE_OF_INCORPORATION, COMPANY_MOA_AOA, BOARD_RESOLUTION_AUTHORIZED_SIGNATORY,
            COMPANY_PAN, COMPANY_GST_REGISTRATION,
            LLP_CERTIFICATE_OF_INCORPORATION, LLP_AGREEMENT, LLP_AUTHORIZATION, LLP_PAN,
            PARTNERSHIP_REGISTRATION_CERTIFICATE, PARTNERSHIP_DEED, PARTNERSHIP_AUTHORIZATION, PARTNERSHIP_PAN,
            PROPRIETORSHIP_REGISTRATION, PROPRIETORSHIP_DECLARATION,
            TRUST_DEED, TRUST_BYLAWS, TRUSTEE_RESOLUTION, TRUST_PAN, TRUST_TAX_PROOF};

    /**
     * Resolve a client-supplied document type. Canonical enum names are accepted,
     * and the approved onboarding-product {@code documentType} strings are mapped
     * to their canonical backend values so the existing frontend configuration
     * remains compatible. Stored values are always canonical enum names.
     */
    public static DocumentType from(String value) {
        if (value == null) return null;
        String v = value.trim().toUpperCase(java.util.Locale.ROOT);
        if (v.isEmpty()) return null;
        try {
            return DocumentType.valueOf(v);
        } catch (IllegalArgumentException ex) {
            return switch (v) {
                case "COI" -> COMPANY_CERTIFICATE_OF_INCORPORATION;
                case "MOA_AOA" -> COMPANY_MOA_AOA;
                case "BOARD_RESOLUTION" -> BOARD_RESOLUTION_AUTHORIZED_SIGNATORY;
                case "GST_CERTIFICATE" -> COMPANY_GST_REGISTRATION;
                case "LLP_COI" -> LLP_CERTIFICATE_OF_INCORPORATION;
                case "ROF_CERTIFICATE" -> PARTNERSHIP_REGISTRATION_CERTIFICATE;
                case "FIRM_PAN" -> PARTNERSHIP_PAN;
                case "PROPRIETORSHIP_REG_DOC" -> PROPRIETORSHIP_REGISTRATION;
                case "PROPRIETOR_DECLARATION" -> PROPRIETORSHIP_DECLARATION;
                case "TRUST_DEED_OR_REG" -> TRUST_DEED;
                default -> null;
            };
        }
    }

    public boolean isSignatoryKyc() { return name().startsWith("SIGNATORY_"); }
    public boolean isKyb() { return !isSignatoryKyc(); }
}
