package com.rttmt.modules.onboarding.entity;

import com.rttmt.modules.onboarding.enums.OnboardingStatus;
import com.rttmt.shared.audit.AuditableEntity;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Parent merchant onboarding application. Independent from an approved
 * merchant. NOT keyed by email/mobile; unique non-sequential public reference.
 *
 * <p>No OTP values, OTP hashes, MSG91 tokens or reqIds are stored here.
 * Email/mobile verification is read from the existing independent OTP modules.
 * Application {@link OnboardingStatus} is independent of step progress.
 */
@Entity
@Table(
        name = "merchant_onboarding",
        uniqueConstraints = @UniqueConstraint(name = "uk_merchant_onboarding_reference", columnNames = "onboarding_reference")
)
@Getter
@Setter
public class MerchantOnboarding extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    /**
     * Owning authenticated merchant ({@code merchant_account.id}). Assigned only
     * from the validated JWT principal at creation. Nullable for legacy rows
     * whose ownership cannot be proven; such rows are never exposed through the
     * merchant APIs (the ownership guard returns 404).
     */
    @Column(name = "merchant_id")
    private Long merchantId;

    /** Unique public application reference (e.g. RTTMT-ONB-XXXXXXXX). Not the DB PK. */
    @Column(name = "onboarding_reference", nullable = false, length = 40, unique = true)
    private String onboardingReference;

    @Column(name = "email", nullable = false, length = 254)
    private String email;

    /** Normalized 91XXXXXXXXXX. */
    @Column(name = "mobile", nullable = false, length = 15)
    private String mobile;

    @Column(name = "email_verified_at", nullable = false)
    private Instant emailVerifiedAt;

    @Column(name = "mobile_verified_at", nullable = false)
    private Instant mobileVerifiedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private OnboardingStatus status = OnboardingStatus.DRAFT;

    /** Current UI stage 1-6. */
    @Column(name = "current_stage", nullable = false)
    private int currentStage = 1;

    /** Current individual step 1-9. */
    @Column(name = "current_step", nullable = false)
    private int currentStep = 1;

    @Column(name = "submitted_at")
    private Instant submittedAt;

    // ---- Step 9 Review & Submit (final declarations; separate from Step9 progress + lifecycle) ----
    // affirmative; not preselected; not auto-accepted; server timestamps; no client values
    @Column(name = "declaration_accepted", nullable = false)
    private boolean declarationAccepted = false;
    @Column(name = "authorized_signatory_confirmation", nullable = false)
    private boolean authorizedSignatoryConfirmation = false;
    @Column(name = "declaration_accepted_at")
    private Instant declarationAcceptedAt;
    @Column(name = "authorized_signatory_confirmed_at")
    private Instant authorizedSignatoryConfirmedAt;
    @Column(name = "declaration_policy_version", length = 50)
    private String declarationPolicyVersion;

    /** Optional idempotency key for duplicate-request protection (unique, nullable). */
    @Column(name = "idempotency_key", length = 255, unique = true)
    private String idempotencyKey;

    /** One-to-one details. Parent owns. */
    @OneToOne(mappedBy = "onboarding", cascade = CascadeType.ALL, orphanRemoval = true)
    private MerchantOnboardingDetails details;

    /** One progress record per step. */
    @OneToMany(mappedBy = "onboarding", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<MerchantOnboardingStepProgress> stepProgress = new ArrayList<>();

    /** Application is editable. */
    public boolean isEditable() {
        return status == OnboardingStatus.DRAFT || status == OnboardingStatus.NEEDS_CORRECTION;
    }
}

