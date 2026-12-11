package com.rttmt.modules.onboarding.identity.entity;

import com.rttmt.modules.onboarding.identity.enums.MerchantAccountStatus;
import com.rttmt.shared.audit.AuditableEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

/**
 * Stable merchant authentication identity established after both the email and
 * mobile contact methods have been verified through the existing OTP modules.
 *
 * <p><b>Boundaries:</b> this is not an onboarding application, not an
 * {@code onboardingReference}, not company/KYB verification and not merchant
 * approval. It stores only the verified contacts needed to issue onboarding
 * access tokens. OTP values, OTP hashes, provider reqIds and provider tokens
 * are never stored here.
 */
@Entity
@Table(
        name = "merchant_account",
        uniqueConstraints = {
                @UniqueConstraint(name = "uk_merchant_account_email", columnNames = "email"),
                @UniqueConstraint(name = "uk_merchant_account_mobile", columnNames = "mobile")
        }
)
@Getter
@Setter
public class MerchantAccount extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    /** Verified, normalized (trimmed, lower-cased) email. Unique. */
    @Column(name = "email", nullable = false, length = 254, unique = true)
    private String email;

    /** When email verification succeeded. */
    @Column(name = "email_verified_at", nullable = false)
    private Instant emailVerifiedAt;

    /** Verified, normalized {@code 91XXXXXXXXXX} mobile. Unique. */
    @Column(name = "mobile", nullable = false, length = 15, unique = true)
    private String mobile;

    /** When mobile verification succeeded. */
    @Column(name = "mobile_verified_at", nullable = false)
    private Instant mobileVerifiedAt;

    /**
     * Authentication account status. Defaults to {@code ACTIVE} only because
     * identities are created after both required verifications succeed.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    private MerchantAccountStatus status = MerchantAccountStatus.ACTIVE;

    /**
     * Revocation counter embedded in issued tokens. Incrementing it invalidates
     * all previously issued onboarding tokens for this merchant.
     */
    @Column(name = "token_version", nullable = false)
    private long tokenVersion = 0L;
}
