package com.rttmt.modules.onboarding.dto.response;

import com.rttmt.modules.onboarding.entity.MerchantOnboardingDetails;
import com.rttmt.modules.onboarding.enums.RegistryVerificationStatus;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Nested GSTIN verification details for the Step 3 company-details response.
 * Built only from already-persisted GSTIN verification fields; never calls an
 * external provider and never invents missing values.
 */
public record GstinDetailsResponse(
        String gstin,
        RegistryVerificationStatus verificationStatus,
        String verifiedGstin,
        String verificationReference,
        Instant verifiedAt,
        String status,
        String legalName,
        String tradeName,
        LocalDate registrationDate,
        String constitutionOfBusiness,
        String natureOfBusinessConstitution,
        String taxpayerType,
        LocalDate cancellationDate,
        List<String> businessActivities,
        String stateJurisdiction,
        String centralJurisdiction,
        String aadhaarVerificationFlag,
        LocalDate aadhaarVerificationDate,
        String ekycVerificationFlag,
        String fieldVisitConducted,
        String eInvoiceStatus,
        String compositionRegistration,
        List<GstinHsnSacDetail> serviceDetails,
        List<GstinHsnSacDetail> goodsDetails
) {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    /**
     * Map persisted GSTIN verification fields. Returns {@code null} when GSTIN
     * has not been verified or when persisted verification data belongs to a
     * different GSTIN than the currently saved merchant GSTIN.
     */
    public static GstinDetailsResponse from(MerchantOnboardingDetails d) {
        if (!canExposeVerifiedDetails(d)) {
            return null;
        }
        return new GstinDetailsResponse(
                d.getGstin(),
                d.getGstinVerificationStatus(),
                d.getGstinVerifiedGstin(),
                d.getGstinVerificationReference(),
                d.getGstinVerifiedAt(),
                d.getGstinStatus(),
                d.getGstinLegalName(),
                d.getGstinTradeName(),
                d.getGstinRegistrationDate(),
                d.getGstinConstitutionOfBusiness(),
                d.getGstinNatureOfBusinessConstitution(),
                d.getGstinTaxpayerType(),
                d.getGstinCancellationDate(),
                splitActivities(d.getGstinBusinessActivities()),
                d.getGstinStateJurisdiction(),
                d.getGstinCentralJurisdiction(),
                d.getGstinAadhaarVerificationFlag(),
                d.getGstinAadhaarVerificationDate(),
                d.getGstinEkycVerificationFlag(),
                d.getGstinFieldVisitConducted(),
                d.getGstinEInvoiceStatus(),
                d.getGstinCompositionRegistration(),
                parseHsn(d.getGstinHsnSacDetails(), "service_details"),
                parseHsn(d.getGstinHsnSacDetails(), "goods_details")
        );
    }

    private static boolean canExposeVerifiedDetails(MerchantOnboardingDetails d) {
        if (d == null || d.getGstinVerificationStatus() != RegistryVerificationStatus.VERIFIED) {
            return false;
        }
        String savedGstin = normalizeGstin(d.getGstin());
        String verifiedGstin = normalizeGstin(d.getGstinVerifiedGstin());
        // Do not expose verification belonging to an older/different GSTIN.
        return savedGstin != null && savedGstin.equals(verifiedGstin);
    }

    private static String normalizeGstin(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim().toUpperCase(Locale.ROOT);
    }

    private static List<String> splitActivities(String joined) {
        if (joined == null || joined.isBlank()) {
            return List.of();
        }
        return Arrays.stream(joined.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();
    }

    private static List<GstinHsnSacDetail> parseHsn(String json, String key) {
        List<GstinHsnSacDetail> out = new ArrayList<>();
        if (json == null || json.isBlank()) {
            return out;
        }
        try {
            JsonNode root = OBJECT_MAPPER.readTree(json);
            JsonNode arr = root.get(key);
            if (arr != null && arr.isArray()) {
                for (JsonNode e : arr) {
                    out.add(new GstinHsnSacDetail(text(e, "service_code"), text(e, "description")));
                }
            }
        } catch (RuntimeException ignored) {
            // Safe: unreadable/absent persisted data maps to an empty list; no invented values.
        }
        return out;
    }

    private static String text(JsonNode node, String field) {
        if (node == null || node.isNull()) {
            return null;
        }
        JsonNode value = node.get(field);
        if (value == null || value.isNull() || value.isMissingNode()) {
            return null;
        }
        String text = value.asString();
        return (text == null || text.isBlank()) ? null : text;
    }

    public record GstinHsnSacDetail(String serviceCode, String description) {
    }
}
