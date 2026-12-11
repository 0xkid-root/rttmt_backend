package com.rttmt.modules.onboarding.bank;

import com.rttmt.modules.onboarding.OnboardingSteps;
import com.rttmt.modules.onboarding.entity.BankDetails;
import com.rttmt.modules.onboarding.entity.MerchantOnboarding;
import com.rttmt.modules.onboarding.entity.MerchantOnboardingDetails;
import com.rttmt.modules.onboarding.entity.MerchantOnboardingStepProgress;
import com.rttmt.modules.onboarding.enums.OnboardingStepStatus;
import com.rttmt.modules.onboarding.enums.VerificationState;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingDetailsRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingStepProgressRepository;
import com.rttmt.shared.exception.BusinessException;
import com.rttmt.shared.exception.ResourceNotFoundException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;

/**
 * Step 7 Settlement Bank Account. Reuses `merchant_onboarding_details`
 * (embedded {@link BankDetails}; no separate table; no duplicate storage).
 *
 * <p>Account number: confirmed server-side against `confirmAccountNumber`
 * (NOT persisted); holder name NOT matched to company; NO ownership matching;
 * multiple test accounts accepted. IFSC format; accountType CURRENT/SAVINGS.
 * Verification honest {@link VerificationState#SIMULATED} (no live bank
 * provider); unique reference. Step7 needs valid bank + SIMULATED verification.
 *
 * <p>TEMPORARY dev-only exception: bank account number stored <b>plaintext</b>
 * ONLY in local dev/testing profile; production fails safe
 * ({@link BankAccountStorageGuard}); never logged; masked in API; NOT
 * encrypted in this task. `confirmAccountNumber` never stored.
 *
 * <p>Concurrency `@Transactional` + `PESSIMISTIC_WRITE` + `@Version`. `Clock`.
 * No Step8 implementation; progresses to Step8. No PAN/Aadhaar here. No new auth.
 */
@Service
public class SettlementBankService {

    public static final int SETTLEMENT_BANK_STEP = OnboardingSteps.SETTLEMENT_BANK_STEP;

    private final MerchantOnboardingRepository onboardingRepository;
    private final MerchantOnboardingDetailsRepository detailsRepository;
    private final MerchantOnboardingStepProgressRepository progressRepository;
    private final BankVerificationProvider bankVerificationProvider;
    private final BankAccountStorageGuard storageGuard;
    private final Clock clock;

    public SettlementBankService(MerchantOnboardingRepository onboardingRepository,
                                 MerchantOnboardingDetailsRepository detailsRepository,
                                 MerchantOnboardingStepProgressRepository progressRepository,
                                 BankVerificationProvider bankVerificationProvider,
                                 BankAccountStorageGuard storageGuard,
                                 Clock clock) {
        this.onboardingRepository = onboardingRepository;
        this.detailsRepository = detailsRepository;
        this.progressRepository = progressRepository;
        this.bankVerificationProvider = bankVerificationProvider;
        this.storageGuard = storageGuard;
        this.clock = clock;
    }

    /**
     * Step-7 save/update + verification. Validate locally + confirmation; NO provider call on local invalid.
     * CrimeScan Penny Drop called once explicitly per save/re-verify (no auto retry); no provider call from GET.
     * Provider request receives ONLY account number + IFSC; holder name compared server-side vs returned `full_name`;
     * confirmation NOT persisted/sent; bank name + account type retained; bank name NOT overwritten; branch prefilled
     * only if currently blank from provider `ifsc_details.branch` when verified.
     *
     * <p>Verification result stored in `bank_*`; original provider address? none. Provider + merchant data separated.
     */
    @Transactional(noRollbackFor = BusinessException.class)
    public SettlementBankResponse saveSettlementBank(String onboardingReference, SettlementBankRequest request) {
        MerchantOnboarding app = findEditable(onboardingReference);

        // temporary dev-only plaintext storage guard; production fails safe (pre-existing; no encryption added)
        storageGuard.assertPlaintextStorageAllowed();

        String accountNumber = request.accountNumber().trim();          // never logged; masked in API
        String holderName = request.accountHolderName().trim();          // NOT changed; compared vs provider name; no company matching
        String ifsc = request.ifsc().trim().toUpperCase();
        BankAccountType accountType = BankAccountType.from(request.accountType());

        // validation + server-side confirmation (not persisted); NO provider call if invalid
        BankAccountValidator.validateAccountNumber(accountNumber);
        BankAccountValidator.validateConfirmation(accountNumber, request.confirmAccountNumber());
        BankAccountValidator.validateIfsc(ifsc);
        BankAccountValidator.validateAccountType(request.accountType());
        if (holderName.isBlank()) {
            throw new BusinessException("INVALID_ACCOUNT_HOLDER", "Account holder name is required.", HttpStatus.BAD_REQUEST);
        }
        if (holderName.length() > 255) {
            throw new BusinessException("INVALID_ACCOUNT_HOLDER", "Account holder name must not exceed 255 characters.", HttpStatus.BAD_REQUEST);
        }
        String bankName = request.bankName().trim();
        if (bankName.isBlank()) {
            throw new BusinessException("INVALID_BANK_NAME", "Bank name is required.", HttpStatus.BAD_REQUEST);
        }
        if (bankName.length() > 255) {
            throw new BusinessException("INVALID_BANK_NAME", "Bank name must not exceed 255 characters.", HttpStatus.BAD_REQUEST);
        }
        String requestedBranchName = request.branchName() == null ? null : request.branchName().trim();

        // provider verification (real CrimeScan Penny Drop injected); local validation passed
        BankVerificationResult verification = bankVerificationProvider.verify(
                new BankVerificationRequest(holderName, accountNumber, ifsc, bankName, requestedBranchName, accountType.name()));

        MerchantOnboardingDetails details = detailsRepository.findByOnboarding_Id(app.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Onboarding details", onboardingReference));

        BankDetails bank = details.getBankDetails() != null ? details.getBankDetails() : new BankDetails();   // no duplicate record

        // ---- current merchant-submitted Step-7 data saved; not unexpectedly overwritten; NOT confirmation ----
        bank.setBankAccountHolderLegalName(holderName);   // preserve original submitted name; provider name separate
        bank.setBankAccountNumber(accountNumber);   // TEMPORARY dev-only PLAINTEXT; production forbidden; never logged; masked in API; confirmation NOT stored
        bank.setBankIfsc(ifsc);
        bank.setBankName(bankName);                 // NOT overwritten by provider `ifsc_details.bank`
        bank.setBankBranchName(requestedBranchName); // merchant value preserved; provider branch fills only if blank when verified
        bank.setBankAccountType(accountType.name()); // CURRENT | SAVINGS; provider can't change
        bank.setBankVerificationAttemptedAt(clock.instant());   // RTTMT attempt timestamp (success + failure)

        boolean verified = verification.status() == VerificationState.VERIFIED;   // SIMULATED != VERIFIED; FAILED != VERIFIED
        bank.setBankVerificationStatus(verification.status() == VerificationState.UNAVAILABLE
                ? VerificationState.UNAVAILABLE.name() : verified ? VerificationState.VERIFIED.name() : VerificationState.FAILED.name());
        bank.setBankVerificationProvider(verification.provider() != null ? verification.provider() : "CRIMESCAN");

        if (verified) {
            // ---- verification SUCCESS metadata; only provider-returned + validated; not invented ----
            bank.setBankVerificationReference(verification.reference());   // verify_id
            bank.setBankVerifiedAt(verification.verifiedAt() != null ? verification.verifiedAt() : clock.instant()); // last SUCCESS; not advanced on failure
            bank.setBankProviderBeneficiaryName(verification.providerBeneficiaryName());   // data.full_name; separate
            bank.setBankNameMatch(verification.nameMatch());          // strict match; not converted
            bank.setBankAccountExists(verification.accountExists());  // true (required); raw
            bank.setBankTransactionId(verification.transactionId());
            bank.setBankProviderTimestamp(verification.providerTimestamp());
            bank.setBankProviderStatus(verification.providerStatus());
            bank.setBankVerificationFailureReason(null);
            // provider branch only fills blank; merchant value NOT overwritten
            if ((bank.getBankBranchName() == null || bank.getBankBranchName().isBlank())
                    && verification.providerBranch() != null && !verification.providerBranch().isBlank()) {
                bank.setBankBranchName(verification.providerBranch().trim());
            }
        } else {
            // ---- FAILED re-verification + provider failure + unavailable: no stale success + no unverified provider data ----
            bank.setBankVerificationReference(null);   // clear stale verify_id
            // `bank_verified_at` NOT advanced; remains timestamp of last SUCCESSFUL verification
            bank.setBankProviderBeneficiaryName(null);
            bank.setBankNameMatch(null);              // NOT converted to false; null
            bank.setBankAccountExists(null);          // NOT converted to false; null (provider explicit false on failure not persisted as verified data)
            bank.setBankTransactionId(null);
            bank.setBankProviderTimestamp(null);
            bank.setBankProviderStatus(verification.providerStatus());   // safe raw status if provided; NOT verified
            String reason = verification.failureReason() != null ? verification.failureReason()
                    : verification.status() == VerificationState.UNAVAILABLE ? "Bank verification provider is unavailable."
                    : "Bank verification did not succeed.";
            if (reason.length() > 500) reason = reason.substring(0, 500);
            bank.setBankVerificationFailureReason(reason);   // safe; no secrets; no raw provider body
        }

        details.setBankDetails(bank);
        detailsRepository.save(details);

        if (verified) {
            recomputeStep7Progress(app);   // only on verified; failed verification not marked complete
            return SettlementBankResponse.from(bank);
        }

        // persisted FAILED + verify_id attempt info WITHOUT rollback; return clear safe failure; not Step progression
        String failureMessage = bank.getBankVerificationFailureReason() != null
                ? bank.getBankVerificationFailureReason() : "Bank verification did not succeed.";
        throw new BusinessException("BANK_VERIFICATION_FAILED", failureMessage, HttpStatus.BAD_REQUEST);
    }

    @Transactional(readOnly = true)
    public SettlementBankResponse getSettlementBank(String onboardingReference) {
        MerchantOnboarding app = onboardingRepository.findByOnboardingReference(onboardingReference)
                .orElseThrow(() -> new ResourceNotFoundException("Onboarding application", onboardingReference));
        MerchantOnboardingDetails details = detailsRepository.findByOnboarding_Id(app.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Onboarding details", onboardingReference));
        BankDetails bank = details.getBankDetails();
        if (bank == null || bank.getBankAccountNumber() == null) {
            throw new ResourceNotFoundException("Settlement bank", onboardingReference);
        }
        return SettlementBankResponse.from(bank);
    }

    private void recomputeStep7Progress(MerchantOnboarding app) {
        MerchantOnboardingStepProgress progress = app.getStepProgress().stream()
                .filter(p -> p.getStepNumber() == SETTLEMENT_BANK_STEP).findFirst()
                .orElseGet(() -> {
                    MerchantOnboardingStepProgress p = new MerchantOnboardingStepProgress();
                    p.setOnboarding(app);
                    p.setStepNumber(SETTLEMENT_BANK_STEP);
                    app.getStepProgress().add(p);
                    return p;
                });
        progress.setStepStatus(OnboardingStepStatus.COMPLETED);
        progress.setCompletedAt(clock.instant());
        if (app.getCurrentStep() <= SETTLEMENT_BANK_STEP) {             // progress to Step8 (not implemented)
            app.setCurrentStep(OnboardingSteps.SETTLEMENT_BANK_STEP + 1); // 8
            app.setCurrentStage(OnboardingSteps.stageForStep(OnboardingSteps.SETTLEMENT_BANK_STEP + 1)); // 6
        }
        onboardingRepository.save(app);
    }

    private MerchantOnboarding findEditable(String onboardingReference) {
        MerchantOnboarding app = onboardingRepository.findByOnboardingReferenceForUpdate(onboardingReference) // PESSIMISTIC_WRITE
                .orElseThrow(() -> new ResourceNotFoundException("Onboarding application", onboardingReference));
        if (!app.isEditable()) {
            throw new BusinessException(OnboardingSteps.ONBOARDING_NOT_EDITABLE, "Application is not editable.", HttpStatus.CONFLICT);
        }
        return app;
    }

    /** Step 7 request. `confirmAccountNumber` server-side checked, NOT persisted. account number never logged. */
    public record SettlementBankRequest(
            String accountHolderName,
            String accountNumber,
            String confirmAccountNumber,   // not stored
            String ifsc,
            String bankName,
            String branchName,
            String accountType             // CURRENT | SAVINGS
    ) {}
}
