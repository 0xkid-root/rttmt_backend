package com.rttmt.modules.onboarding.dto.request;

import com.rttmt.modules.onboarding.enums.FatcaCrsClassification;
import com.rttmt.modules.onboarding.enums.PepStatus;
import com.rttmt.modules.onboarding.enums.TaxResidencyStatus;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Step 8 Compliance & Policies request. Actual frontend `Step8ComplianceData`.
 * `@Valid`. Affirmative declarations NOT auto-accepted; missing != true.
 * No `consentTimestamp` accepted (server `Clock`); no invented classifications;
 * no fake verification; no Step9. Sensitive tax ids not logged; encrypted;
 * no `NO_PEP` invented (frontend `NO`). Conditional fields validated service-side.
 */
public record ComplianceRequest(

        // A. Customer-Facing Policy URLs (merchant-specific; HTTPS required)
        @NotBlank(message = "Refund policy URL is required")
        @Pattern(regexp = "https://.*", message = "Refund policy URL must be HTTPS") String refundPolicyUrl,
        @NotBlank(message = "Terms of service URL is required")
        @Pattern(regexp = "https://.*", message = "Terms of service URL must be HTTPS") String termsOfServiceUrl,
        @NotBlank(message = "Privacy policy URL is required")
        @Pattern(regexp = "https://.*", message = "Privacy policy URL must be HTTPS") String privacyPolicyUrl,

        // B. Customer Support & Grievance Contact
        @NotBlank(message = "Grievance email is required")
        @Email(message = "Invalid email format") String grievanceEmail,
        @NotBlank(message = "Grievance phone is required") String grievancePhone,

        // C. Prohibited & Restricted Merchant Activity Declaration
        @NotNull(message = "Restricted business declaration is required")
        @AssertTrue(message = "Must actively confirm prohibited & restricted activity declaration") Boolean restrictedBusinessDeclaration,

        // D. PEP (applicant declaration; NOT screening; NOT preselected; reuse Step6 UBO pep, not duplicated records)
        @NotNull(message = "PEP status is required") PepStatus pepStatus,
        String pepDetails,   // required iff pepStatus==YES or UNKNOWN

        // E. Entity Tax Residency (NOT preselected; no external verification)
        @NotNull(message = "Tax residency is required") TaxResidencyStatus taxResidency,
        String taxResidencyCountry,    // required iff taxResidency==OTHER
        String foreignTaxIdNumber,     // required iff taxResidency==OTHER; sensitive; encrypted; not logged

        // F. FATCA/CRS (existing options; NOT preselected; self-certification; NOT externally verified)
        @NotNull(message = "FATCA/CRS classification is required") FatcaCrsClassification fatcaCrsClassification,
        String fatcaCrsGiinOrTin,      // required iff REPORTABLE_US/REPORTABLE_OTHER; sensitive; encrypted; not logged
        @NotNull(message = "FATCA/CRS certification is required")
        @AssertTrue(message = "Must affirm FATCA/CRS certification") Boolean fatcaSelfCertificationConfirmed,

        // G. RTTMT Monitoring Consent (explicit; NOT auto-accepted; not external credit check)
        @NotNull(message = "Transaction monitoring consent is required")
        @AssertTrue(message = "Must explicitly provide transaction monitoring consent") Boolean transactionMonitoringConsent,

        // declaration/policy version (mandatory; actual frontend `complianceVersion`)
        @NotBlank(message = "Compliance policy version is required")
        @Size(max = 50) String complianceVersion
) {}
