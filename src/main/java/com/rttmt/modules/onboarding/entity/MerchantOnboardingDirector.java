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
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.time.LocalDate;

/**
 * MCA-retrieved director. Multiple per application; no fixed director1/2 cols.
 * `UNIQUE(onboarding_id, din_number)`. Source/retrieval metadata. Not owner
 * unless separately declared (not implemented). No sensitive personal IDs.
 */
@Entity
@Table(
        name = "merchant_onboarding_directors",
        uniqueConstraints = @UniqueConstraint(name = "uk_onboarding_director_din", columnNames = {"onboarding_id", "din_number"})
)
@Getter
@Setter
public class MerchantOnboardingDirector extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "onboarding_id", nullable = false)
    private MerchantOnboarding onboarding;

    @Column(name = "din_number", length = 8)
    private String dinNumber;

    @Column(name = "full_name", nullable = false, length = 255)
    private String fullName;

    @Column(name = "designation", length = 150)
    private String designation;

    @Column(name = "appointment_date")
    private LocalDate appointmentDate;

    @Column(name = "director_status", length = 50)
    private String directorStatus;

    @Column(name = "source", length = 50)
    private String source;

    @Column(name = "retrieved_at")
    private Instant retrievedAt;

    // provider-returned disqualification (e.g. CrimeScan disqualified_164_2); raw; null if missing; NOT defaulted to false/"No"
    @Column(name = "disqualified_164_2", length = 50)
    private String disqualified1642;

    // provider-returned DIN deactivation (e.g. CrimeScan din_deactivated); raw; null if missing; NOT defaulted to false/"No"
    @Column(name = "din_deactivated", length = 50)
    private String dinDeactivated;
}
