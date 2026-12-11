package com.rttmt.modules.onboarding.entity;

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
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

/**
 * Authorized signatory (Step 5). Reuses existing `merchant_onboarding` +
 * optional `merchant_onboarding_directors` linkage. PAN encrypted; Aadhaar NOT
 * persisted full (masked reference only); no new OTP; no fabricated
 * verification; honest `SIMULATED`/`UNAVAILABLE`. Independent of email/mobile
 * verification. One signatory per onboarding (UNIQUE onboarding_id).
 */
@Entity
@Table(name = "merchant_onboarding_signatories",
        uniqueConstraints = @UniqueConstraint(name = "uk_signatory_onboarding", columnNames = "onboarding_id"))
@Getter
@Setter
public class MerchantOnboardingSignatory extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "onboarding_id", nullable = false, unique = true)
    private MerchantOnboarding onboarding;

    /** Optional link to existing director (same onboarding); not duplicated. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "director_id")
    private MerchantOnboardingDirector director;

    @Column(name = "full_name", nullable = false, length = 255)
    private String fullName;

    @Column(name = "designation", nullable = false, length = 150)
    private String designation;

    @Column(name = "email", nullable = false, length = 254)
    private String email;

    /** Normalized 91XXXXXXXXXX (Aadhaar-linked mobile). */
    @Column(name = "mobile_number", nullable = false, length = 15)
    private String mobileNumber;

    /** PAN encrypted AES-256-GCM; never plaintext; never returned. */
    @Column(name = "pan_number_encrypted", columnDefinition = "VARBINARY(512)")
    private byte[] panNumberEncrypted;

    @Enumerated(EnumType.STRING)
    @Column(name = "pan_verification_status", nullable = false, length = 30)
    private com.rttmt.modules.onboarding.enums.VerificationState panVerificationStatus;

    /** PAN holder name returned by provider; not sensitive PAN. */
    @Column(name = "pan_verified_name", length = 255)
    private String panVerifiedName;

    /** Name discrepancy result vs signatory name. */
    @Column(name = "name_discrepancy", nullable = false)
    private boolean nameDiscrepancy = false;

    /** Bharat Information PAN Details v1 correlation/metadata; no secrets; no raw provider response. */
    @Column(name = "pan_provider_request_id", length = 64)
    private String panProviderRequestId;   // meta.request_id
    @Column(name = "pan_provider_response_id", length = 64)
    private String panProviderResponseId;   // meta.response_id
    @Column(name = "pan_verified_at")
    private Instant panVerifiedAt;          // PAN verification attempt/result timestamp; separate from KYC verified_at
    @Column(name = "pan_provider_type", length = 50)
    private String panProviderType;         // data.pan_type if provided

    /** Bharat DigiLocker result_id. Distinct from provider uniqueId + meta.response_id; no signed URL/raw response. */
    @Column(name = "aadhaar_result_id", length = 255)
    private String aadhaarResultId;

    @Column(name = "aadhaar_provider_request_id", length = 64)
    private String aadhaarProviderRequestId;   // meta.request_id
    @Column(name = "aadhaar_provider_response_id", length = 64)
    private String aadhaarProviderResponseId;   // meta.response_id; NOT result_id / uniqueId
    @Column(name = "aadhaar_verified_at")
    private Instant aadhaarVerifiedAt;          // verification check timestamp; null unless VERIFIED/NAME_MISMATCH

    /** Short-lived encrypted DigiLocker authorization URL for response-loss recovery; NEVER returned raw storage; cleared after check/final + expiry. */
    @Column(name = "aadhaar_digilocker_url_encrypted", columnDefinition = "VARBINARY(2048)")
    private byte[] aadhaarDigilockerUrlEncrypted;
    @Column(name = "aadhaar_digilocker_url_expires_at")
    private Instant aadhaarDigilockerUrlExpiresAt;   // local recovery expiry; provider token expiry may be shorter

    /** Atomic DigiLocker operation reservation; separate from VerificationState; no provider secrets. */
    @Enumerated(EnumType.STRING)
    @Column(name = "aadhaar_operation_state", nullable = false, length = 30)
    private com.rttmt.modules.onboarding.enums.DigiLockerOperationState aadhaarOperationState =
            com.rttmt.modules.onboarding.enums.DigiLockerOperationState.IDLE;
    @Column(name = "aadhaar_operation_id", length = 64)
    private String aadhaarOperationId;      // random reservation token; backend-only; NOT result_id/uniqueId/response_id
    @Column(name = "aadhaar_operation_started_at")
    private Instant aadhaarOperationStartedAt;

    /** Provider-returned; masked. NOT full Aadhaar. */
    @Column(name = "aadhaar_reference", length = 255)
    private String aadhaarReference;

    /** Masked Aadhaar display e.g. XXXX-XXXX-1234. NOT full Aadhaar. */
    @Column(name = "aadhaar_masked", length = 20)
    private String aadhaarMasked;

    @Enumerated(EnumType.STRING)
    @Column(name = "aadhaar_verification_status", nullable = false, length = 30)
    private com.rttmt.modules.onboarding.enums.VerificationState aadhaarVerificationStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "kyc_status", nullable = false, length = 30)
    private com.rttmt.modules.onboarding.enums.VerificationState kycStatus;

    @Column(name = "verified_at")
    private Instant verifiedAt;
}
