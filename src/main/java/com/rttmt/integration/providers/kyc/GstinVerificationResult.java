package com.rttmt.integration.providers.kyc;

import java.time.LocalDate;
import java.util.List;

/**
 * Vendor-neutral GSTIN verification result. NOT raw provider response.
 * NOTHING invented; missing -> null; empty lists -> empty; no false/"No"
 * defaults. Verification outcome ({@code verified}/{@code status}) SEPARATE
 * from GST registration status ({@code gstinStatus} e.g. Active/Cancelled).
 * No PAN; no address; no token.
 */
public record GstinVerificationResult(
        boolean verified,
        boolean isSimulated,
        String provider,
        String gstin,                       // submitted (normalized); match validated against returned
        String verificationReference,       // provider verify_id; nullable
        String status,                      // VERIFIED/UNAVAILABLE/FAILED/SIMULATED
        String message,                     // safe code + safe message; no provider raw body/secrets
        GstinData gstinData                 // optional provider-returned data; nullable
) {
    public GstinVerificationResult {
        // no normalization hacks; caller builds null-safe
    }

    public static GstinVerificationResult unavailable(String provider, String message) {
        return new GstinVerificationResult(false, false, provider, null, null, "UNAVAILABLE", message, null);
    }

    /** Provider GST registration data. All nullable; lists never null (empty). NOT fabricated. */
    public record GstinData(
            String gstin,                           // returned gstin; validated match
            String legalName,                       // legal_name
            String tradeName,                       // trade_name
            String gstStatus,                       // gst_status Active/Cancelled/...; NOT converted
            LocalDate registrationDate,             // registration_date dd/MM/yyyy; null if missing/invalid
            LocalDate cancellationDate,             // cancellation_date dd/MM/yyyy; null if missing/blank/invalid
            String constitutionOfBusiness,          // constitution_of_business
            String natureOfBusinessConstitution,    // nature_of_business_constitution
            String taxpayerType,                    // taxpayer_type
            List<String> natureOfBusinessActivities,// nature_of_business_activities; empty if none
            String stateJurisdiction,               // state_jurisdiction
            String centralJurisdiction,             // central_jurisdiction
            String aadhaarVerificationFlag,         // aadhaar_verification_flag raw; null if missing
            LocalDate aadhaarVerificationDate,      // aadhaar_verification_date dd/MM/yyyy; null
            String ekycVerificationFlag,            // ekyc_verification_flag raw; null if missing
            String fieldVisitConducted,             // field_visit_conducted raw; null if missing
            String eInvoiceStatus,                  // e_invoice_status raw; null if missing
            String compositionRegistration,         // composition_registration raw; null if missing
            List<HsnSacDetail> goodsDetails,        // hsn_details.goods_details; empty if none
            List<HsnSacDetail> serviceDetails       // hsn_details.service_details; empty if none
    ) {
        public GstinData {
            natureOfBusinessActivities = natureOfBusinessActivities == null ? List.of() : natureOfBusinessActivities;
            goodsDetails = goodsDetails == null ? List.of() : goodsDetails;
            serviceDetails = serviceDetails == null ? List.of() : serviceDetails;
        }
    }

    /** HSN/SAC entry. NOT fabricated; only fields present in contract; no invented extras. */
    public record HsnSacDetail(
            String serviceCode,   // service_code; null if missing
            String description    // description; null if missing
    ) {
    }
}
