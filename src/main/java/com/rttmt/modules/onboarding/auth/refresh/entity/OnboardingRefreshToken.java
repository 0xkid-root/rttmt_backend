package com.rttmt.modules.onboarding.auth.refresh.entity;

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

@Entity
@Table(name = "onboarding_refresh_token", uniqueConstraints =
        @UniqueConstraint(name = "uk_onboarding_refresh_token_hash", columnNames = "token_hash"))
@Getter
@Setter
public class OnboardingRefreshToken extends AuditableEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "refresh_session_id", nullable = false)
    private Long refreshSessionId;

    @Column(name = "token_hash", nullable = false, length = 64, unique = true)
    private String tokenHash;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "used_at")
    private Instant usedAt;

    @Column(name = "replaced_by_token_id")
    private Long replacedByTokenId;
}
