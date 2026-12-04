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

    @Transactional
    public SettlementBankResponse saveSettlementBank(String onboardingReference, SettlementBankRequest request) {
        MerchantOnboarding app = findEditable(onboardingReference);

        // temporary dev-only plaintext storage guard; production fails safe
        storageGuard.assertPlaintextStorageAllowed();

        String accountNumber = request.accountNumber().trim();          // never logged; masked in API
        String holderName = request.accountHolderName().trim();          // need not match company; no ownership matching
        String ifsc = request.ifsc().trim().toUpperCase();
        BankAccountType accountType = BankAccountType.from(request.accountType());

        // validation + server-side confirmation (not persisted)
        BankAccountValidator.validateAccountNumber(accountNumber);
        BankAccountValidator.validateConfirmation(accountNumber, request.confirmAccountNumber());
        BankAccountValidator.validateIfsc(ifsc);
        BankAccountValidator.validateAccountType(request.accountType());
        if (holderName.isBlank()) {
            throw new BusinessException("INVALID_ACCOUNT_HOLDER", "Account holder name is required.", HttpStatus.BAD_REQUEST);
        }
        String bankName = request.bankName().trim();
        if (bankName.isBlank()) {
            throw new BusinessException("INVALID_BANK_NAME", "Bank name is required.", HttpStatus.BAD_REQUEST);
        }

        // honest SIMULATED verification; no live bank call
        BankVerificationResult verification = bankVerificationProvider.verify(
                new BankVerificationRequest(holderName, accountNumber, ifsc, bankName,
                        request.branchName() == null ? null : request.branchName().trim(), accountType.name()));
        if (verification.status() != VerificationState.SIMULATED) {     // Step7 requires SIMULATED; never fabricated VERIFIED
            throw new BusinessException("BANK_VERIFICATION_FAILED", "Bank verification did not succeed.", HttpStatus.BAD_REQUEST);
        }

        MerchantOnboardingDetails details = detailsRepository.findByOnboarding_Id(app.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Onboarding details", onboardingReference));

        BankDetails bank = new BankDetails();
        bank.setBankAccountHolderLegalName(holderName);
        bank.setBankAccountNumber(accountNumber);   // TEMPORARY dev-only PLAINTEXT; production forbidden; never logged; masked in API; confirmation NOT stored
        bank.setBankIfsc(ifsc);
        bank.setBankName(bankName);
        bank.setBankBranchName(request.branchName() == null ? null : request.branchName().trim());
        bank.setBankAccountType(accountType.name());
        bank.setBankVerificationStatus(verification.status().name());   // SIMULATED
        bank.setBankVerificationProvider(verification.provider());      // SIMULATED
        bank.setBankVerificationReference(verification.reference());    // unique reference
        bank.setBankVerifiedAt(verification.verifiedAt() != null ? verification.verifiedAt() : clock.instant());
        details.setBankDetails(bank);
        detailsRepository.save(details);

        recomputeStep7Progress(app);

        return SettlementBankResponse.from(bank);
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
