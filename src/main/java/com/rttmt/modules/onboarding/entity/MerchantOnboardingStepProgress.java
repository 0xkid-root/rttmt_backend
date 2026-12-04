package com.rttmt.modules.onboarding.entity;

import com.rttmt.modules.onboarding.enums.OnboardingStepStatus;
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
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

/**
 * Per-step progress. One record per (onboarding, stepNumber 1-9).
 * Step completion is server-validated; not trusted from frontend.
 */
@Entity
@Table(
        name = "merchant_onboarding_step_progress",
        uniqueConstraints = @UniqueConstraint(name = "uk_onboarding_step", columnNames = {"onboarding_id", "step_number"})
)
@Getter
@Setter
public class MerchantOnboardingStepProgress extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "onboarding_id", nullable = false)
    private MerchantOnboarding onboarding;

    /** Step number 1-9. */
    @Column(name = "step_number", nullable = false)
    private int stepNumber;

    @Enumerated(EnumType.STRING)
    @Column(name = "step_status", nullable = false, length = 30)
    private OnboardingStepStatus stepStatus = OnboardingStepStatus.NOT_STARTED;

    @Column(name = "completed_at")
    private Instant completedAt;
}
