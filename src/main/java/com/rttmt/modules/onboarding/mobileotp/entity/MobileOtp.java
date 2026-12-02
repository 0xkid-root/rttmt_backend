package com.rttmt.modules.onboarding.mobileotp.entity;

import com.rttmt.modules.onboarding.mobileotp.enums.MobileOtpStatus;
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
 * Persisted mobile OTP verification record. Independent of email verification.
 *
 * <p><b>Security:</b> <b>no plaintext OTP</b> is stored (MSG91 Widget verifies
 * OTP server-side); MSG91 {@link #reqId} is stored server-side only, never
 * accepted from or returned to the frontend; MSG91 JWT access token is
 * <b>never</b> persisted. Concurrency via {@code @Version}. 
 *
 * <p>Not keyed by mobile; {@code mobile} is unique + not the PK. No merchant /
 * onboarding-session infrastructure is created (none exists yet).
 */
@Entity
@Table(
        name = "mobile_otp",
        uniqueConstraints = @UniqueConstraint(name = "uk_mobile_otp_mobile", columnNames = "mobile")
)
@Getter
@Setter
public class MobileOtp extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    /** Normalized {@code 91XXXXXXXXXX}. Unique; NOT the primary key. */
    @Column(name = "mobile", nullable = false, length = 15, unique = true)
    private String mobile;

    /** Server-side MSG91 reqId. Sensitive; never trusted from client / exposed. Cleared after verification. */
    @Column(name = "req_id", length = 255)
    private String reqId;

    @Enumerated(EnumType.STRING)
    @Column(name = "otp_status", nullable = false, length = 32)
    private MobileOtpStatus otpStatus;

    /** Failed verification attempts for the current request. */
    @Column(name = "attempts", nullable = false)
    private int attempts;

    /** Request expiry timestamp. */
    @Column(name = "expires_at")
    private Instant expiresAt;

    /** When mobile verification succeeded. */
    @Column(name = "verified_at")
    private Instant verifiedAt;

    /** When the current request was last sent; resend cooldown. */
    @Column(name = "last_sent_at")
    private Instant lastSentAt;

    /** Sends in the current rate-limit window. */
    @Column(name = "send_count", nullable = false)
    private int sendCount;

    /** Start of the current send rate-limit window. */
    @Column(name = "send_window_started_at")
    private Instant sendWindowStartedAt;
}
