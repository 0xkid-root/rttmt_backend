package com.rttmt.modules.onboarding.dto.response;

import com.rttmt.modules.onboarding.enums.RegistryVerificationStatus;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * GSTIN verification result. Separate from CIN verification + merchant
 * `gstin`. NOT a secret; no PAN; no address; no token. No invented values.
 */
public record GstinVerificationResponse(
        String onboardingReference,
        String gstin,                       // merchant-submitted GSTIN (unchanged)
        RegistryVerificationStatus gstinVerificationStatus, // verification outcome; NOT gst_status
        String gstinVerifiedGstin,          // provider-returned verified GSTIN
        String gstinVerificationReference,  // CrimeScan verify_id; nullable
        Instant gstinVerifiedAt,            // timestamp of last SUCCESSFUL verification
        String gstinStatus,                 // provider GST status raw (Active/Cancelled/...); NOT converted
        String gstinLegalName,
        String gstinTradeName,
        LocalDate gstinRegistrationDate,
        String gstinConstitutionOfBusiness,
        String gstinNatureOfBusinessConstitution,
        String gstinTaxpayerType,
        LocalDate gstinCancellationDate,
        List<String> gstinBusinessActivities,
        String gstinStateJurisdiction,
        String gstinCentralJurisdiction,
        String gstinAadhaarVerificationFlag,
        LocalDate gstinAadhaarVerificationDate,
        String gstinEkycVerificationFlag,
        String gstinFieldVisitConducted,
        String gstinEInvoiceStatus,
        String gstinCompositionRegistration,
        List<GstinHsnSacDetail> gstinServiceDetails,
        List<GstinHsnSacDetail> gstinGoodsDetails
) {
    public record GstinHsnSacDetail(String serviceCode, String description) {
    }
}
