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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.util.Locale;
import java.util.Objects;

/**
 * Step 7 Settlement Bank Account. The provider verifies before a short
 * persistence transaction replaces the active settlement account.
 */
@Service
public class SettlementBankService {

    public static final int SETTLEMENT_BANK_STEP = OnboardingSteps.SETTLEMENT_BANK_STEP;

    private final MerchantOnboardingRepository onboardingRepository;
    private final MerchantOnboardingDetailsRepository detailsRepository;
    private final MerchantOnboardingStepProgressRepository progressRepository;
    private final BankVerificationProvider bankVerificationProvider;
    private final Clock clock;
    private final TransactionTemplate transactionTemplate;

    public SettlementBankService(MerchantOnboardingRepository onboardingRepository,
                                 MerchantOnboardingDetailsRepository detailsRepository,
                                 MerchantOnboardingStepProgressRepository progressRepository,
                                 BankVerificationProvider bankVerificationProvider,
                                 Clock clock,
                                 PlatformTransactionManager transactionManager) {
        this.onboardingRepository = onboardingRepository;
        this.detailsRepository = detailsRepository;
        this.progressRepository = progressRepository;
        this.bankVerificationProvider = bankVerificationProvider;
        this.clock = clock;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    public SettlementBankResponse saveSettlementBank(String onboardingReference, SettlementBankRequest request) {
        if (request == null) {
            throw new BusinessException("INVALID_SETTLEMENT_BANK", "Settlement bank details are required.", HttpStatus.BAD_REQUEST);
        }

        String holderName = requiredText(request.accountHolderName(), "INVALID_ACCOUNT_HOLDER", "Account holder name is required.");
        String accountNumber = request.accountNumber() == null ? "" : request.accountNumber().trim();
        String ifsc = request.ifsc() == null ? "" : request.ifsc().trim().toUpperCase(Locale.ROOT);
        String bankName = requiredText(request.bankName(), "INVALID_BANK_NAME", "Bank name is required.");
        String branchName = request.branchName() == null ? null : request.branchName().trim();

        BankAccountValidator.validateAccountNumber(accountNumber);
        BankAccountValidator.validateConfirmation(accountNumber, request.confirmAccountNumber());
        BankAccountValidator.validateIfsc(ifsc);
        BankAccountValidator.validateAccountType(request.accountType());
        BankAccountType accountType = BankAccountType.from(request.accountType());

        if (holderName.length() > 255) {
            throw new BusinessException("INVALID_ACCOUNT_HOLDER", "Account holder name must not exceed 255 characters.", HttpStatus.BAD_REQUEST);
        }
        if (bankName.length() > 255) {
            throw new BusinessException("INVALID_BANK_NAME", "Bank name must not exceed 255 characters.", HttpStatus.BAD_REQUEST);
        }

        MerchantOnboarding preflightApp = findEditable(onboardingReference);
        MerchantOnboardingDetails preflightDetails = detailsRepository.findByOnboarding_Id(preflightApp.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Onboarding details", onboardingReference));
        Long onboardingVersion = preflightApp.getVersion();
        Long detailsVersion = preflightDetails.getVersion();

        BankVerificationResult verification = bankVerificationProvider.verify(
                new BankVerificationRequest(holderName, accountNumber, ifsc, bankName, branchName, accountType.name()));
        assertSuccessfulVerification(verification);

        return transactionTemplate.execute(status -> persistVerified(
                onboardingReference, holderName, accountNumber, ifsc, bankName, branchName, accountType, verification,
                onboardingVersion, detailsVersion));
    }

    private SettlementBankResponse persistVerified(String onboardingReference, String holderName, String accountNumber,
                                                    String ifsc, String bankName, String branchName,
                                                    BankAccountType accountType, BankVerificationResult verification,
                                                    Long expectedOnboardingVersion, Long expectedDetailsVersion) {
        MerchantOnboarding app = findEditableForUpdate(onboardingReference);
        if (!Objects.equals(expectedOnboardingVersion, app.getVersion())) {
            throw changedDuringVerification();
        }

        MerchantOnboardingDetails details = detailsRepository.findByOnboarding_Id(app.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Onboarding details", onboardingReference));
        if (!Objects.equals(expectedDetailsVersion, details.getVersion())) {
            throw changedDuringVerification();
        }

        BankDetails bank = new BankDetails();
        bank.setBankAccountHolderLegalName(holderName);
        bank.setBankAccountNumber(accountNumber);
        bank.setBankIfsc(ifsc);
        bank.setBankName(bankName);
        bank.setBankBranchName(branchName);
        if ((bank.getBankBranchName() == null || bank.getBankBranchName().isBlank())
                && verification.providerBranch() != null && !verification.providerBranch().isBlank()) {
            bank.setBankBranchName(verification.providerBranch().trim());
        }
        bank.setBankAccountType(accountType.name());
        bank.setBankVerificationStatus(VerificationState.VERIFIED.name());
        bank.setBankVerificationProvider(verification.provider() != null ? verification.provider() : "CRIMESCAN");
        bank.setBankVerificationReference(verification.reference());
        bank.setBankVerifiedAt(verification.verifiedAt() != null ? verification.verifiedAt() : clock.instant());
        bank.setBankProviderBeneficiaryName(verification.providerBeneficiaryName().trim());
        bank.setBankNameMatch(true);
        bank.setBankAccountExists(true);
        bank.setBankTransactionId(verification.transactionId());
        bank.setBankProviderTimestamp(verification.providerTimestamp());
        bank.setBankProviderStatus(verification.providerStatus());
        bank.setBankVerificationAttemptedAt(clock.instant());
        bank.setBankVerificationFailureReason(null);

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
        if (app.getCurrentStep() <= SETTLEMENT_BANK_STEP) {
            app.setCurrentStep(OnboardingSteps.SETTLEMENT_BANK_STEP + 1);
            app.setCurrentStage(OnboardingSteps.stageForStep(OnboardingSteps.SETTLEMENT_BANK_STEP + 1));
        }
        onboardingRepository.save(app);
    }

    private MerchantOnboarding findEditable(String onboardingReference) {
        MerchantOnboarding app = onboardingRepository.findByOnboardingReference(onboardingReference)
                .orElseThrow(() -> new ResourceNotFoundException("Onboarding application", onboardingReference));
        assertEditable(app);
        return app;
    }

    private MerchantOnboarding findEditableForUpdate(String onboardingReference) {
        MerchantOnboarding app = onboardingRepository.findByOnboardingReferenceForUpdate(onboardingReference)
                .orElseThrow(() -> new ResourceNotFoundException("Onboarding application", onboardingReference));
        assertEditable(app);
        return app;
    }

    private static void assertEditable(MerchantOnboarding app) {
        if (!app.isEditable()) {
            throw new BusinessException(OnboardingSteps.ONBOARDING_NOT_EDITABLE, "Application is not editable.", HttpStatus.CONFLICT);
        }
    }

    private static String requiredText(String value, String code, String message) {
        if (value == null || value.isBlank()) {
            throw new BusinessException(code, message, HttpStatus.BAD_REQUEST);
        }
        return value.trim();
    }

    private static void assertSuccessfulVerification(BankVerificationResult verification) {
        if (verification != null
                && verification.status() == VerificationState.VERIFIED
                && Boolean.TRUE.equals(verification.accountExists())
                && Boolean.TRUE.equals(verification.nameMatch())
                && verification.providerBeneficiaryName() != null
                && !verification.providerBeneficiaryName().isBlank()
                && verification.reference() != null
                && !verification.reference().isBlank()) {
            return;
        }
        String reason = verification == null || verification.failureReason() == null || verification.failureReason().isBlank()
                ? "Bank verification provider did not return a complete successful verification."
                : verification.failureReason();
        throw new BusinessException("BANK_VERIFICATION_FAILED", reason, HttpStatus.BAD_REQUEST);
    }

    private static BusinessException changedDuringVerification() {
        return new BusinessException("SETTLEMENT_BANK_CHANGED_DURING_VERIFICATION",
                "Onboarding data changed during bank verification. Please submit the request again.",
                HttpStatus.CONFLICT);
    }

    public record SettlementBankRequest(
            String accountHolderName,
            String accountNumber,
            String confirmAccountNumber,
            String ifsc,
            String bankName,
            String branchName,
            String accountType
    ) {}
}
