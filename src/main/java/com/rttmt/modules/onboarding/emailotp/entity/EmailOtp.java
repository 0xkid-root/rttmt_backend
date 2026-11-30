package com.rttmt.modules.onboarding.emailotp.entity;

import com.rttmt.modules.onboarding.emailotp.enums.EmailOtpStatus;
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
 * Persisted email OTP verification record.
 *
 * <p><b>Security:</b> only a secure hash of the OTP is stored ({@link #otpHash}),
 * never plaintext. At most one record exists per normalized email.
 *
 * <p>Single active row per email; issuing a new OTP replaces the previous
 * active OTP (clearly-defined invalidation policy).
 */
@Entity
@Table(
        name = "email_otp",
        uniqueConstraints = @UniqueConstraint(name = "uk_email_otp_email", columnNames = "email")
)
@Getter
@Setter
public class EmailOtp extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    /** Normalized (trimmed, lower-cased) email address. Unique. */
    @Column(name = "email", nullable = false, length = 255, unique = true)
    private String email;

    /** Secure hash (HMAC-SHA-256, keyed) of the OTP. Never plaintext. */
    @Column(name = "otp_hash", nullable = false, length = 255)
    private String otpHash;

    @Enumerated(EnumType.STRING)
    @Column(name = "otp_status", nullable = false, length = 32)
    private EmailOtpStatus otpStatus;

    /** Number of failed verification attempts for the current OTP. */
    @Column(name = "attempts", nullable = false)
    private int attempts;

    /** OTP expiry timestamp. */
    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    /** When email verification succeeded. */
    @Column(name = "verified_at")
    private Instant verifiedAt;

    /** When the current OTP was last sent; used for resend cooldown. */
    @Column(name = "last_sent_at", nullable = false)
    private Instant lastSentAt;

    /** Sends in the current rate-limit window. */
    @Column(name = "send_count", nullable = false)
    private int sendCount;

    /** Start of the current send rate-limit window. */
    @Column(name = "send_window_started_at", nullable = false)
    private Instant sendWindowStartedAt;
}
