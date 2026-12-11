package com.rttmt.modules.onboarding.auth.verification.entity;

import com.rttmt.shared.audit.AuditableEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

/**
 * Server-issued onboarding verification session.
 *
 * <p>A session groups the email and mobile verifications performed by one client
 * applicant-registration flow. Both {@link VerificationGrant}s record the session
 * they were issued in; onboarding token issuance requires both grants to belong to
 * the same, still-active session presented by the caller.
 *
 * <p>Only the SHA-256 hash of the opaque session token is persisted. The raw token
 * is returned to the client once and never stored. This is proof of contact control
 * grouping, not merchant approval.
 */
@Entity
@Table(
        name = "onboarding_verification_session",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_onboarding_verification_session_hash", columnNames = "session_hash")
)
@Getter
@Setter
public class VerificationSession extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    /** SHA-256 hex digest of the opaque session token. Never the raw token. */
    @Column(name = "session_hash", nullable = false, length = 64, unique = true)
    private String sessionHash;

    /** Sessions and the grants issued in them are unusable after this instant. */
    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;
}
