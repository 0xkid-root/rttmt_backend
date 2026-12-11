package com.rttmt.modules.onboarding.service.kyb;

import com.rttmt.modules.document.enums.DocumentType;
import com.rttmt.modules.onboarding.enums.BusinessEntityType;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Single authoritative Step 6 KYB document requirement matrix.
 *
 * <p>Derived from the approved onboarding product configuration
 * ({@code rttmt_onboarding_flow/src/features/onboarding/config/kybDocuments.ts}).
 * This is an application requirement matrix, not a claim of universal law.
 *
 * <p>GST registration proof is conditional: required only when the merchant has
 * a GSTIN recorded in Step 3. It remains allowed (optional) otherwise.
 */
public final class KybDocumentRequirements {

    /** A single document requirement for an entity type. */
    public record Requirement(DocumentType type, boolean required, boolean requiredWhenGstRegistered) {
        public boolean isRequired(boolean gstRegistered) {
            return required || (requiredWhenGstRegistered && gstRegistered);
        }
    }

    private static final Map<BusinessEntityType, List<Requirement>> MATRIX = buildMatrix();

    private KybDocumentRequirements() {
    }

    public static List<Requirement> forEntity(BusinessEntityType entityType) {
        if (entityType == null) return List.of();
        return MATRIX.getOrDefault(entityType, List.of());
    }

    /** All document types the entity may upload (required + optional). */
    public static Set<DocumentType> allowedDocuments(BusinessEntityType entityType) {
        List<Requirement> requirements = forEntity(entityType);
        if (requirements.isEmpty()) return Set.of();
        EnumSet<DocumentType> allowed = EnumSet.noneOf(DocumentType.class);
        for (Requirement r : requirements) allowed.add(r.type());
        return Collections.unmodifiableSet(allowed);
    }

    /** Document types that must be UPLOADED for the entity / GST state. */
    public static Set<DocumentType> requiredDocuments(BusinessEntityType entityType, boolean gstRegistered) {
        List<Requirement> requirements = forEntity(entityType);
        if (requirements.isEmpty()) return Set.of();
        EnumSet<DocumentType> required = EnumSet.noneOf(DocumentType.class);
        for (Requirement r : requirements) {
            if (r.isRequired(gstRegistered)) required.add(r.type());
        }
        return Collections.unmodifiableSet(required);
    }

    public static boolean isAllowed(BusinessEntityType entityType, DocumentType documentType) {
        return documentType != null && allowedDocuments(entityType).contains(documentType);
    }

    public static boolean isRequired(BusinessEntityType entityType, DocumentType documentType, boolean gstRegistered) {
        return documentType != null && requiredDocuments(entityType, gstRegistered).contains(documentType);
    }

    /**
     * Whether a document type is a KYB type at all. Used to keep Step 5
     * signatory documents out of entity validation.
     */
    public static boolean isKybDocument(DocumentType documentType) {
        return documentType != null && documentType.isKyb();
    }

    private static Map<BusinessEntityType, List<Requirement>> buildMatrix() {
        Map<BusinessEntityType, List<Requirement>> matrix = new EnumMap<>(BusinessEntityType.class);

        // Private / Public Limited Company — existing five requirements preserved.
        // GST proof is conditional on the Step 3 GSTIN.
        List<Requirement> company = List.of(
                required(DocumentType.COMPANY_CERTIFICATE_OF_INCORPORATION),
                required(DocumentType.COMPANY_MOA_AOA),
                required(DocumentType.BOARD_RESOLUTION_AUTHORIZED_SIGNATORY),
                required(DocumentType.COMPANY_PAN),
                requiredWhenGst(DocumentType.COMPANY_GST_REGISTRATION));
        matrix.put(BusinessEntityType.PRIVATE_LIMITED, company);
        matrix.put(BusinessEntityType.PUBLIC_LIMITED, company);

        // LLP
        matrix.put(BusinessEntityType.LLP, List.of(
                required(DocumentType.LLP_CERTIFICATE_OF_INCORPORATION),
                required(DocumentType.LLP_AGREEMENT),
                required(DocumentType.LLP_AUTHORIZATION),
                required(DocumentType.LLP_PAN),
                requiredWhenGst(DocumentType.COMPANY_GST_REGISTRATION)));

        // Partnership firm
        matrix.put(BusinessEntityType.PARTNERSHIP, List.of(
                required(DocumentType.PARTNERSHIP_REGISTRATION_CERTIFICATE),
                required(DocumentType.PARTNERSHIP_DEED),
                required(DocumentType.PARTNERSHIP_AUTHORIZATION),
                required(DocumentType.PARTNERSHIP_PAN),
                requiredWhenGst(DocumentType.COMPANY_GST_REGISTRATION)));

        // Sole proprietorship — no company PAN / constitutional charter.
        matrix.put(BusinessEntityType.SOLE_PROPRIETORSHIP, List.of(
                required(DocumentType.PROPRIETORSHIP_REGISTRATION),
                required(DocumentType.PROPRIETORSHIP_DECLARATION),
                requiredWhenGst(DocumentType.COMPANY_GST_REGISTRATION)));

        // Trust / Society / Section 8 NGO — tax proof is optional in the approved config.
        matrix.put(BusinessEntityType.TRUST_NGO, List.of(
                required(DocumentType.TRUST_DEED),
                required(DocumentType.TRUST_BYLAWS),
                required(DocumentType.TRUSTEE_RESOLUTION),
                required(DocumentType.TRUST_PAN),
                optional(DocumentType.TRUST_TAX_PROOF)));

        return Collections.unmodifiableMap(matrix);
    }

    private static Requirement required(DocumentType type) {
        return new Requirement(type, true, false);
    }

    private static Requirement requiredWhenGst(DocumentType type) {
        return new Requirement(type, false, true);
    }

    private static Requirement optional(DocumentType type) {
        return new Requirement(type, false, false);
    }

    /** Human-readable missing labels for error reporting (no sensitive data). */
    public static List<String> missingLabels(BusinessEntityType entityType, boolean gstRegistered,
                                             Set<DocumentType> uploadedTypes) {
        List<String> missing = new ArrayList<>();
        for (Requirement r : forEntity(entityType)) {
            if (r.isRequired(gstRegistered) && !uploadedTypes.contains(r.type())) {
                missing.add(label(r.type()));
            }
        }
        return missing;
    }

    public static String label(DocumentType type) {
        if (type == null) return "Document";
        return switch (type) {
            case COMPANY_CERTIFICATE_OF_INCORPORATION -> "Certificate of Incorporation";
            case COMPANY_MOA_AOA -> "Memorandum & Articles of Association";
            case BOARD_RESOLUTION_AUTHORIZED_SIGNATORY -> "Board Resolution for Authorized Signatory";
            case COMPANY_PAN -> "Company PAN";
            case COMPANY_GST_REGISTRATION -> "GST Registration Certificate";
            case LLP_CERTIFICATE_OF_INCORPORATION -> "LLP Incorporation Certificate";
            case LLP_AGREEMENT -> "Registered LLP Agreement";
            case LLP_AUTHORIZATION -> "Designated Partners Authorization Resolution";
            case LLP_PAN -> "LLP PAN";
            case PARTNERSHIP_REGISTRATION_CERTIFICATE -> "Partnership Registration Certificate";
            case PARTNERSHIP_DEED -> "Registered Partnership Deed";
            case PARTNERSHIP_AUTHORIZATION -> "Partners Authority Letter / Power of Attorney";
            case PARTNERSHIP_PAN -> "Partnership Firm PAN";
            case PROPRIETORSHIP_REGISTRATION -> "Proprietorship Registration / Trade License";
            case PROPRIETORSHIP_DECLARATION -> "Proprietor Business Existence Declaration";
            case TRUST_DEED -> "Registered Trust Deed / Society Registration Certificate";
            case TRUST_BYLAWS -> "Trust Bylaws / Society Rules & Regulations";
            case TRUSTEE_RESOLUTION -> "Trustees Resolution for Authorized Signatory";
            case TRUST_PAN -> "Trust / Entity PAN";
            case TRUST_TAX_PROOF -> "12A / 80G or GST Proof";
            default -> type.name();
        };
    }
}
