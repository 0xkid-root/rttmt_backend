package com.rttmt.modules.onboarding.auth.verification.entity;

import com.rttmt.modules.onboarding.auth.verification.VerificationChannel;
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
 * Short-lived, single-use proof that a client completed a contact verification.
 *
 * <p>Only the SHA-256 hash of the opaque grant token is persisted. The raw token
 * is returned to the client once, immediately after the OTP verify succeeds, and
 * must be presented at onboarding token issuance. A grant is bound to exactly one
 * channel and normalized contact, and can be consumed only once.
 *
 * <p>This is proof of contact control, not merchant approval.
 */
@Entity
@Table(
        name = "onboarding_verification_grant",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_onboarding_verification_grant_hash", columnNames = "grant_hash")
)
@Getter
@Setter
public class VerificationGrant extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    /** SHA-256 hex digest of the opaque single-use grant token. Never the raw token. */
    @Column(name = "grant_hash", nullable = false, length = 64, unique = true)
    private String grantHash;

    @Enumerated(EnumType.STRING)
    @Column(name = "channel", nullable = false, length = 16)
    private VerificationChannel channel;

    /** Normalized email or {@code 91XXXXXXXXXX} mobile. */
    @Column(name = "contact", nullable = false, length = 255)
    private String contact;

    /**
     * Server-side verification session this grant was issued in. Both grants used
     * for one onboarding token must reference the same session.
     */
    @Column(name = "verification_session_id")
    private Long verificationSessionId;

    /** Timestamp of the underlying OTP verification. */
    @Column(name = "verified_at", nullable = false)
    private Instant verifiedAt;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    /** When consumed by token issuance; {@code null} while still usable. */
    @Column(name = "consumed_at")
    private Instant consumedAt;
}
