package com.rttmt.modules.document.entity;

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
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

/**
 * Uploaded document metadata. Reusable (Step5 KYC now; Step6 KYB later).
 * `merchant_onboarding_documents`. NO file bytes in MySQL; `storage_key`;
 * no public URL; private storage. NOT one table per type. `onboarding_id`
 * validated. `signatory_id` nullable.
 */
@Entity
@Table(name = "merchant_onboarding_documents")
@Getter
@Setter
public class MerchantOnboardingDocument extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    /** Parent application FK; association validated. */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "onboarding_id", nullable = false)
    private com.rttmt.modules.onboarding.entity.MerchantOnboarding onboarding;

    /** Related signatory FK (nullable). */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "signatory_id")
    private com.rttmt.modules.onboarding.entity.MerchantOnboardingSignatory signatory;

    @Column(name = "document_type", nullable = false, length = 100)
    private String documentType;            // SIGNATORY_AADHAAR_FRONT etc.

    @Column(name = "document_category", length = 50)
    private String documentCategory;        // KYC / KYB / ownership

    /** Original filename metadata only; never used as storage path. */
    @Column(name = "original_filename", length = 255)
    private String originalFilename;

    /** Generated storage key; not exposed; no absolute path; no public URL. */
    @Column(name = "storage_key", nullable = false, length = 500)
    private String storageKey;

    /** Storage provider (`local`, `imagekit`); additive; existing local docs null -> local; no migration of existing. */
    @Column(name = "storage_provider", length = 50)
    private String storageProvider;

    @Column(name = "mime_type", length = 100)
    private String mimeType;

    @Column(name = "file_size")
    private Long fileSize;

    @Enumerated(EnumType.STRING)
    @Column(name = "upload_status", nullable = false, length = 30)
    private com.rttmt.modules.document.enums.DocumentUploadStatus uploadStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "verification_status", nullable = false, length = 30)
    private com.rttmt.modules.document.enums.DocumentVerificationStatus verificationStatus;

    @Column(name = "uploaded_at")
    private Instant uploadedAt;
}
