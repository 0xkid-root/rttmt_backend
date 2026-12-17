package com.rttmt.modules.onboarding.entity;

import com.rttmt.modules.onboarding.enums.BusinessCategory;
import com.rttmt.modules.onboarding.enums.ExpectedMonthlyVolume;
import com.rttmt.shared.audit.AuditableEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;

/**
 * One-to-one details for a {@link MerchantOnboarding}. Step 2 Business Profile
 * fields implemented; no future Step 3–9 fields added. No duplicate
 * email/mobile/status/step. Details cannot exist without parent.
 */
@Entity
@Table(name = "merchant_onboarding_details")
@Getter
@Setter
public class MerchantOnboardingDetails extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "onboarding_id", nullable = false, unique = true)
    private MerchantOnboarding onboarding;

    // ---- Step 2 Business Profile ----

    @Column(name = "business_operating_name" , length = 255)
    private String businessOperatingName;

    @Enumerated(EnumType.STRING)
    @Column(name = "business_category" , length = 150)
    private BusinessCategory businessCategory;

    @Column(name = "business_subcategory" , length = 150)
    private String businessSubcategory;

    @Column(name = "website_url" , length = 500)
    private String websiteUrl;

    @Column(name = "mobile_app_url", length = 500)
    private String mobileAppUrl;

    @Column(name = "business_description", nullable = false, columnDefinition = "TEXT")
    private String businessDescription;

    @Enumerated(EnumType.STRING)
    @Column(name = "expected_monthly_volume" , length = 50)
    private ExpectedMonthlyVolume expectedMonthlyVolume;

    @Column(name = "average_transaction_value", nullable = false, precision = 19, scale = 2)
    private BigDecimal averageTransactionValue;
    // ---- Step 3 Company Details ----
    @Enumerated(EnumType.STRING)
    @Column(name = "entity_type", length = 50)
    private com.rttmt.modules.onboarding.enums.BusinessEntityType entityType;

    @Column(name = "cin_number", length = 21)
    private String cinNumber;

    @Column(name = "legal_entity_name", length = 255)
    private String legalEntityName;

    @Column(name = "incorporation_date")
    private java.time.LocalDate incorporationDate;

    /** Encrypted (AES-256-GCM); never plaintext; never returned. */
    @Column(name = "company_pan_encrypted", columnDefinition = "VARBINARY(512)")
    private byte[] companyPanEncrypted;

    @Column(name = "gstin", length = 15)
    private String gstin;

    @Enumerated(EnumType.STRING)
    @Column(name = "registry_verification_status", length = 30)
    private com.rttmt.modules.onboarding.enums.RegistryVerificationStatus registryVerificationStatus;

    @Column(name = "company_status", length = 50)
    private String companyStatus;

    @Column(name = "registry_provider", length = 100)
    private String registryProvider;

    @Column(name = "registry_verified_at")
    private java.time.Instant registryVerifiedAt;

    // ---- CrimeScan CIN Verification provider-returned data (additive; NOT duplicates; NOT merchant-submitted) ----
    // verify_id: provider verification reference (CrimeScan). registry_provider = provider name.
    @Column(name = "registry_verification_reference", length = 100)
    private String registryVerificationReference;

    // Latest CIN verification attempt id; prevents stale provider responses from overwriting newer attempts.
    @Column(name = "cin_verification_attempt_id", length = 36)
    private String cinVerificationAttemptId;


    // registration number returned by provider; distinct from cin_number
    @Column(name = "company_registration_number", length = 50)
    private String companyRegistrationNumber;

    @Column(name = "company_category", length = 100)
    private String companyCategory;

    @Column(name = "class_of_company", length = 50)
    private String classOfCompany;

    @Column(name = "company_sub_category", length = 100)
    private String companySubCategory;

    // provider-returned company email (email_id); NOT merchant grievance email; NOT contact-verified
    @Column(name = "company_email", length = 254)
    private String companyEmail;

    @Column(name = "last_balance_sheet_date")
    private java.time.LocalDate lastBalanceSheetDate;

    @Column(name = "last_agm_date")
    private java.time.LocalDate lastAgmDate;

    // raw provider strings (may include symbols/commas); no numeric conversion; no invented values
    @Column(name = "authorised_capital", length = 50)
    private String authorisedCapital;

    @Column(name = "paid_up_capital", length = 50)
    private String paidUpCapital;

    @Column(name = "industry", length = 255)
    private String industry;

    // provider-returned entity type (e.g. COMPANY); distinct from merchant-submitted entity_type
    @Column(name = "provider_entity_type", length = 50)
    private String providerEntityType;

    // raw CrimeScan CIN `registered_address`; provider-original; SEPARATE from merchant-editable Step-4 `reg_*`; NOT truncated; NOT touched by Step-4; NOT GSTIN
    @Column(name = "provider_registered_address", columnDefinition = "TEXT")
    private String providerRegisteredAddress;

    // ---- CrimeScan GSTIN Verification (additive; SEPARATE from CIN; NOT duplicate; NOT merchant `gstin`; NOT PAN; NOT address) ----
    @Enumerated(EnumType.STRING)
    @Column(name = "gstin_verification_status", length = 30)
    private com.rttmt.modules.onboarding.enums.RegistryVerificationStatus gstinVerificationStatus; // verification outcome; NOT gst_status

    @Column(name = "gstin_verified_gstin", length = 15)
    private String gstinVerifiedGstin;              // provider-returned verified GSTIN; NOT overwriting merchant `gstin`

    @Column(name = "gstin_verification_reference", length = 100)
    private String gstinVerificationReference;      // CrimeScan verify_id; nullable; not a credential

    @Column(name = "gstin_verified_at")
    private java.time.Instant gstinVerifiedAt;      // timestamp of last SUCCESSFUL verification; not advanced on failure

    @Column(name = "gstin_status", length = 50)
    private String gstinStatus;                     // provider GST status raw (Active/Cancelled/...); NOT converted

    @Column(name = "gstin_legal_name", length = 255)
    private String gstinLegalName;                  // provider legal_name; NOT overwriting CIN-verified `legal_entity_name`

    @Column(name = "gstin_trade_name", length = 255)
    private String gstinTradeName;                  // provider trade_name; NOT overwriting `legal_entity_name`

    @Column(name = "gstin_registration_date")
    private java.time.LocalDate gstinRegistrationDate; // registration_date dd/MM/yyyy -> null if missing/invalid

    @Column(name = "gstin_constitution_of_business", length = 150)
    private String gstinConstitutionOfBusiness;     // constitution_of_business

    @Column(name = "gstin_nature_of_business_constitution", length = 50)
    private String gstinNatureOfBusinessConstitution; // nature_of_business_constitution

    @Column(name = "gstin_taxpayer_type", length = 50)
    private String gstinTaxpayerType;                // taxpayer_type

    @Column(name = "gstin_cancellation_date")
    private java.time.LocalDate gstinCancellationDate; // cancellation_date dd/MM/yyyy; null if missing/blank/invalid

    @Column(name = "gstin_business_activities", columnDefinition = "TEXT")
    private String gstinBusinessActivities;         // nature_of_business_activities comma-joined; empty -> null; NOT invented

    @Column(name = "gstin_state_jurisdiction", length = 255)
    private String gstinStateJurisdiction;          // state_jurisdiction

    @Column(name = "gstin_central_jurisdiction", length = 255)
    private String gstinCentralJurisdiction;        // central_jurisdiction

    @Column(name = "gstin_aadhaar_verification_flag", length = 50)
    private String gstinAadhaarVerificationFlag;    // aadhaar_verification_flag raw; null if missing

    @Column(name = "gstin_aadhaar_verification_date")
    private java.time.LocalDate gstinAadhaarVerificationDate; // aadhaar_verification_date dd/MM/yyyy; null

    @Column(name = "gstin_ekyc_verification_flag", length = 50)
    private String gstinEkycVerificationFlag;       // ekyc_verification_flag raw; null if missing

    @Column(name = "gstin_field_visit_conducted", length = 50)
    private String gstinFieldVisitConducted;        // field_visit_conducted raw; null if missing

    @Column(name = "gstin_e_invoice_status", length = 50)
    private String gstinEInvoiceStatus;             // e_invoice_status raw; null if missing

    @Column(name = "gstin_composition_registration", length = 50)
    private String gstinCompositionRegistration;    // composition_registration raw; null if missing

    @Column(name = "gstin_hsn_sac_details", columnDefinition = "TEXT")
    private String gstinHsnSacDetails;              // hsn_details goods+service as JSON; one column; no new table; empty arrays; NOT invented

    // ---- Step 4 Business Address (embedded value objects; no separate table; no JSON) ----

    @jakarta.persistence.Embedded
    @jakarta.persistence.AttributeOverrides({
            @jakarta.persistence.AttributeOverride(name = "addressLine", column = @jakarta.persistence.Column(name = "reg_address_line" , length = 255)),
            @jakarta.persistence.AttributeOverride(name = "addressLine2", column = @jakarta.persistence.Column(name = "reg_address_line2", length = 255)),
            @jakarta.persistence.AttributeOverride(name = "landmark", column = @jakarta.persistence.Column(name = "reg_landmark", length = 255)),
            @jakarta.persistence.AttributeOverride(name = "city", column = @jakarta.persistence.Column(name = "reg_city" , length = 150)),
            @jakarta.persistence.AttributeOverride(name = "state", column = @jakarta.persistence.Column(name = "reg_state" , length = 100)),
            @jakarta.persistence.AttributeOverride(name = "pinCode", column = @jakarta.persistence.Column(name = "reg_pin_code" , length = 6))
    })
    private Address registeredAddress;

    @jakarta.persistence.Embedded
    @jakarta.persistence.AttributeOverrides({
            @jakarta.persistence.AttributeOverride(name = "addressLine", column = @jakarta.persistence.Column(name = "opr_address_line" , length = 255)),
            @jakarta.persistence.AttributeOverride(name = "addressLine2", column = @jakarta.persistence.Column(name = "opr_address_line2", length = 255)),
            @jakarta.persistence.AttributeOverride(name = "landmark", column = @jakarta.persistence.Column(name = "opr_landmark", length = 255)),
            @jakarta.persistence.AttributeOverride(name = "city", column = @jakarta.persistence.Column(name = "opr_city" , length = 150)),
            @jakarta.persistence.AttributeOverride(name = "state", column = @jakarta.persistence.Column(name = "opr_state" , length = 100)),
            @jakarta.persistence.AttributeOverride(name = "pinCode", column = @jakarta.persistence.Column(name = "opr_pin_code" , length = 6))
    })
    private Address operatingAddress;

    // Step 6 UBO declaration (not a fabricated legal conclusion; policy-driven).
    @Column(name = "no_single_individual_holds_threshold", nullable = false)
    private boolean noSingleIndividualHoldsThreshold = false;

    // Step 7 Settlement Bank (embedded value object; no separate table; no JSON).
    // TEMPORARY dev-only PLAINTEXT account number; production forbidden; never logged; masked; not encrypted in this task.
    @jakarta.persistence.Embedded
    private BankDetails bankDetails;

    // ---- Step 8 Compliance & Policies (scalar merchant-level; no separate table; no duplicate UBO; no fake verification) ----

    // A. Customer-Facing Policy URLs (merchant-specific; HTTPS; not platform-wide duplicated)
    @Column(name = "refund_policy_url", length = 500)
    private String refundPolicyUrl;
    @Column(name = "terms_of_service_url", length = 500)
    private String termsOfServiceUrl;
    @Column(name = "privacy_policy_url", length = 500)
    private String privacyPolicyUrl;

    // B. Customer Support & Grievance Contact
    @Column(name = "grievance_email", length = 254)
    private String grievanceEmail;
    @Column(name = "grievance_phone", length = 20)
    private String grievancePhone;

    // C. Prohibited & Restricted Merchant Activity Declaration
    @Column(name = "restricted_business_declaration", nullable = false)
    private boolean restrictedBusinessDeclaration = false;   // not auto-accepted; missing != true
    @Column(name = "restricted_business_declaration_at")
    private java.time.Instant restrictedBusinessDeclarationAt;
    @Column(name = "restricted_business_policy_version", length = 50)
    private String restrictedBusinessPolicyVersion;

    // D. PEP applicant DECLARATION (not screening/verification; not duplicate UBO; not preselected)
    @Enumerated(EnumType.STRING)
    @Column(name = "pep_status", length = 30)
    private com.rttmt.modules.onboarding.enums.PepStatus pepStatus;
    @Column(name = "pep_details", columnDefinition = "TEXT")
    private String pepDetails;                               // conditional; not logged
    @Column(name = "pep_declaration_at")
    private java.time.Instant pepDeclarationAt;

    // E. Entity Tax Residency (not preselected; not externally verified)
    @Enumerated(EnumType.STRING)
    @Column(name = "tax_residency", length = 30)
    private com.rttmt.modules.onboarding.enums.TaxResidencyStatus taxResidency;
    @Column(name = "tax_residency_country", length = 100)
    private String taxResidencyCountry;
    /** sensitive foreign tax id; AES-256-GCM encrypted; never plaintext; not returned; not logged. */
    @Column(name = "foreign_tax_id_number_encrypted", columnDefinition = "VARBINARY(512)")
    private byte[] foreignTaxIdNumberEncrypted;

    // F. FATCA / CRS (existing options; not preselected; self-cert; not externally verified)
    @Enumerated(EnumType.STRING)
    @Column(name = "fatca_crs_classification", length = 30)
    private com.rttmt.modules.onboarding.enums.FatcaCrsClassification fatcaCrsClassification;
    /** sensitive GIIN/TIN; AES-256-GCM encrypted; never plaintext; not returned; not logged. */
    @Column(name = "fatca_crs_giin_or_tin_encrypted", columnDefinition = "VARBINARY(512)")
    private byte[] fatcaCrsGiinOrTinEncrypted;
    @Column(name = "fatca_self_certification_confirmed", nullable = false)
    private boolean fatcaSelfCertificationConfirmed = false; // affirmative; not auto; not externally verified
    @Column(name = "fatca_certification_at")
    private java.time.Instant fatcaCertificationAt;
    @Column(name = "fatca_policy_version", length = 50)
    private String fatcaPolicyVersion;

    // G. RTTMT Monitoring Consent (explicit; not auto-accepted; not external credit check; distinguishes actually performed monitoring)
    @Column(name = "transaction_monitoring_consent", nullable = false)
    private boolean transactionMonitoringConsent = false;
    @Column(name = "transaction_monitoring_consent_at")
    private java.time.Instant transactionMonitoringConsentAt;
    @Column(name = "transaction_monitoring_policy_version", length = 50)
    private String transactionMonitoringPolicyVersion;

    // declaration/policy version + timestamp (auditable; server `Clock`)
    @Column(name = "compliance_version", length = 50)
    private String complianceVersion;
    @Column(name = "consent_timestamp")
    private java.time.Instant consentTimestamp;

    /** Frontend `isOperatingAddressSame`; operating == registered when true. */
    @Column(name = "is_operating_address_same", nullable = false)
    private boolean operatingAddressSame = false;

}





