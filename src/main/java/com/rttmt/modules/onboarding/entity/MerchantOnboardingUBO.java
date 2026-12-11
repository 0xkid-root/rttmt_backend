package com.rttmt.modules.onboarding.entity;

import com.rttmt.shared.audit.AuditableEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;

/**
 * Ultimate Beneficial Owner (Step 6). Multiple per application. NOT a director
 * unless separately declared; reuses existing director linkage; no duplicate
 * director. PAN encrypted, never plaintext, masked in responses, never logged.
 * `is_pep` = DECLARATION; no independent PEP screening claimed. Ownership
 * percentage DECIMAL; total computed backend; not trusted from frontend.
 */
@Entity
@Table(name = "merchant_onboarding_ubo")
@Getter
@Setter
public class MerchantOnboardingUBO extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "onboarding_id", nullable = false)
    private MerchantOnboarding onboarding;

    /** optional existing director (same app); not auto-UBO. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "director_id")
    private MerchantOnboardingDirector director;

    @Column(name = "full_name", nullable = false, length = 255)
    private String fullName;

    /** PAN encrypted AES-256-GCM; not plaintext; not returned; not logged. */
    @Column(name = "pan_number_encrypted", nullable = false, columnDefinition = "VARBINARY(512)")
    private byte[] panNumberEncrypted;

    /**
     * Deterministic keyed HMAC-SHA-256 fingerprint of the normalized PAN, used
     * only for duplicate detection within an onboarding application. Never the
     * plaintext; never returned; never logged.
     */
    @Column(name = "pan_fingerprint", length = 64)
    private String panFingerprint;

    /** Ownership / holding % DECIMAL; 0..100. */
    @Column(name = "ownership_percentage", nullable = false, precision = 5, scale = 2)
    private BigDecimal ownershipPercentage;

    /** PEP DECLARATION; not independent screening. */
    @Column(name = "is_pep", nullable = false)
    private boolean pep = false;
}
