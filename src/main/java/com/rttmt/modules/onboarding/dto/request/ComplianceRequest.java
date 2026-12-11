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
 *
 * <p>Maximum lengths mirror the existing MySQL columns so oversized input is a
 * clean 400 instead of a database 500. Sensitive field values are never echoed
 * in validation errors (see `GlobalExceptionHandler`).</p>
 */
public record ComplianceRequest(

        // A. Customer-Facing Policy URLs (merchant-specific; HTTPS required)
        @NotBlank(message = "Refund policy URL is required")
        @Size(max = 500, message = "Refund policy URL must not exceed 500 characters")
        @Pattern(regexp = "https://.*", message = "Refund policy URL must be HTTPS") String refundPolicyUrl,
        @NotBlank(message = "Terms of service URL is required")
        @Size(max = 500, message = "Terms of service URL must not exceed 500 characters")
        @Pattern(regexp = "https://.*", message = "Terms of service URL must be HTTPS") String termsOfServiceUrl,
        @NotBlank(message = "Privacy policy URL is required")
        @Size(max = 500, message = "Privacy policy URL must not exceed 500 characters")
        @Pattern(regexp = "https://.*", message = "Privacy policy URL must be HTTPS") String privacyPolicyUrl,

        // B. Customer Support & Grievance Contact
        @NotBlank(message = "Grievance email is required")
        @Email(message = "Invalid email format")
        @Size(max = 254, message = "Grievance email must not exceed 254 characters") String grievanceEmail,
        @NotBlank(message = "Grievance phone is required")
        @Size(max = 20, message = "Grievance phone must not exceed 20 characters") String grievancePhone,

        // C. Prohibited & Restricted Merchant Activity Declaration
        @NotNull(message = "Restricted business declaration is required")
        @AssertTrue(message = "Must actively confirm prohibited & restricted activity declaration") Boolean restrictedBusinessDeclaration,

        // D. PEP (applicant declaration; NOT screening; NOT preselected; reuse Step6 UBO pep, not duplicated records)
        @NotNull(message = "PEP status is required") PepStatus pepStatus,
        String pepDetails,   // required iff pepStatus==YES or UNKNOWN

        // E. Entity Tax Residency (NOT preselected; no external verification)
        @NotNull(message = "Tax residency is required") TaxResidencyStatus taxResidency,
        @Size(max = 100, message = "Tax residency country must not exceed 100 characters") String taxResidencyCountry,    // required iff taxResidency==OTHER
        // Sensitive; encrypted; not logged; 100 chars keeps AES-GCM ciphertext within VARBINARY(512).
        @Size(max = 100, message = "Foreign tax identifier must not exceed 100 characters") String foreignTaxIdNumber,

        // F. FATCA/CRS (existing options; NOT preselected; self-certification; NOT externally verified)
        @NotNull(message = "FATCA/CRS classification is required") FatcaCrsClassification fatcaCrsClassification,
        // Sensitive; encrypted; not logged; 100 chars keeps AES-GCM ciphertext within VARBINARY(512).
        @Size(max = 100, message = "FATCA/CRS GIIN or TIN must not exceed 100 characters") String fatcaCrsGiinOrTin,
        @NotNull(message = "FATCA/CRS certification is required")
        @AssertTrue(message = "Must affirm FATCA/CRS certification") Boolean fatcaSelfCertificationConfirmed,

        // G. RTTMT Monitoring Consent (explicit; NOT auto-accepted; not external credit check)
        @NotNull(message = "Transaction monitoring consent is required")
        @AssertTrue(message = "Must explicitly provide transaction monitoring consent") Boolean transactionMonitoringConsent,

        // Legacy client field retained for backward compatibility. The backend ignores
        // it and records the configured authoritative policy version; it is no longer
        // mandatory. Existing clients that still send a value remain valid.
        @Size(max = 50, message = "Compliance policy version must not exceed 50 characters") String complianceVersion
) {}
