package com.rttmt.modules.onboarding.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Embedded settlement bank value object. NOT a separate table. `@Embedded`.
 *
 * <p><b>TEMPORARY development-only exception:</b> `bank_account_number` stored
 * PLAINTEXT only in dev/test profile; NOT logged; NOT returned; production
 * must not use plaintext storage (see `BankAccountStorageGuard`).
 * `confirmation account number` NOT stored.
 */
@Embeddable
@Data
@NoArgsConstructor
@AllArgsConstructor
public class BankDetails {

    @Column(name = "bank_account_holder_legal_name", length = 255)
    private String bankAccountHolderLegalName;

    /** TEMPORARY dev-only plaintext; not logged; not returned; production forbidden. */
    @Column(name = "bank_account_number", length = 32)
    private String bankAccountNumber;

    @Column(name = "bank_ifsc", length = 11)
    private String bankIfsc;

    @Column(name = "bank_name", length = 255)
    private String bankName;

    @Column(name = "bank_branch_name", length = 255)
    private String bankBranchName;

    @Column(name = "bank_account_type", length = 20)
    private String bankAccountType;   // CURRENT / SAVINGS

    @Column(name = "bank_verification_status", length = 30)
    private String bankVerificationStatus;

    @Column(name = "bank_verification_provider", length = 50)
    private String bankVerificationProvider;

    @Column(name = "bank_verification_reference", length = 255)
    private String bankVerificationReference;

    @Column(name = "bank_verified_at")
    private java.time.Instant bankVerifiedAt;
}
