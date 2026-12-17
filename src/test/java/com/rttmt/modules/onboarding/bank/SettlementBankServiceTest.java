package com.rttmt.modules.onboarding.bank;

import com.rttmt.modules.onboarding.OnboardingSteps;
import com.rttmt.modules.onboarding.entity.MerchantOnboarding;
import com.rttmt.modules.onboarding.entity.MerchantOnboardingDetails;
import com.rttmt.modules.onboarding.entity.MerchantOnboardingStepProgress;
import com.rttmt.modules.onboarding.enums.OnboardingStatus;
import com.rttmt.modules.onboarding.enums.OnboardingStepStatus;
import com.rttmt.modules.onboarding.enums.VerificationState;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingDetailsRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingStepProgressRepository;
import com.rttmt.shared.exception.BusinessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class SettlementBankServiceTest {

    private MerchantOnboardingRepository onboardingRepo;
    private MerchantOnboardingDetailsRepository detailsRepo;
    private MerchantOnboardingStepProgressRepository progressRepo;
    private PlatformTransactionManager transactionManager;
    private SettlementBankService service;
    private MerchantOnboarding app;
    private MerchantOnboardingDetails details;

    @BeforeEach
    void setUp() {
        onboardingRepo = mock(MerchantOnboardingRepository.class);
        detailsRepo = mock(MerchantOnboardingDetailsRepository.class);
        progressRepo = mock(MerchantOnboardingStepProgressRepository.class);
        transactionManager = mock(PlatformTransactionManager.class);
        when(transactionManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());

        BankVerificationProvider provider = mock(BankVerificationProvider.class);
        when(provider.providerName()).thenReturn("CRIMESCAN");
        when(provider.verify(any())).thenAnswer(inv -> {
            BankVerificationRequest r = inv.getArgument(0);
            return new BankVerificationResult(VerificationState.VERIFIED, "CRIMESCAN", "CRIMESCAN-TEST-REF",
                    Instant.parse("2026-01-01T00:00:00Z"), r.accountHolderName(), true, true,
                    "TXN-TEST", Instant.parse("2026-01-01T00:00:00Z"), null, null, "success", null);
        });

        service = new SettlementBankService(onboardingRepo, detailsRepo, progressRepo, provider,
                Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC), transactionManager);

        app = new MerchantOnboarding();
        app.setId(1L);
        app.setOnboardingReference("RTTMT-ONB-TESTTEST");
        app.setStatus(OnboardingStatus.DRAFT);
        app.setCurrentStep(OnboardingSteps.SETTLEMENT_BANK_STEP);
        app.setCurrentStage(OnboardingSteps.stageForStep(OnboardingSteps.SETTLEMENT_BANK_STEP));
        app.setStepProgress(new ArrayList<>());

        details = new MerchantOnboardingDetails();
        details.setOnboarding(app);
        details.setLegalEntityName("Acme Pvt Ltd");

        when(onboardingRepo.findByOnboardingReferenceForUpdate(any())).thenReturn(Optional.of(app));
        when(onboardingRepo.findByOnboardingReference(any())).thenReturn(Optional.of(app));
        when(detailsRepo.findByOnboarding_Id(1L)).thenReturn(Optional.of(details));
        when(detailsRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(onboardingRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));
    }

    private SettlementBankService.SettlementBankRequest req(String acct, String confirm) {
        // holder name need NOT match company; no ownership matching; arbitrary test account
        return new SettlementBankService.SettlementBankRequest(
                "Random Person", acct, confirm, "HDFC0001234", "HDFC Bank", "MG Road", "CURRENT");
    }

    @Test
    void savesBankWithoutProfileConfigurationAfterVerifiedVerification() {
        SettlementBankResponse r = service.saveSettlementBank(app.getOnboardingReference(), req("123456789012", "123456789012"));

        // verified + unique reference
        assertEquals(VerificationState.VERIFIED.name(), r.verificationStatus());
        assertEquals("CRIMESCAN", r.verificationProvider());
        assertNotNull(r.verificationReference());
        // masked account number; full never returned
        assertEquals("****9012", r.accountNumberMasked());
        assertFalse(r.accountNumberMasked().contains("12345678"));
        assertEquals("CURRENT", r.accountType());
        assertEquals("Random Person", r.accountHolderName());   // not matched to company

        // Account number is stored as plaintext; confirmation is NOT stored.
        assertEquals("123456789012", details.getBankDetails().getBankAccountNumber());
        assertEquals(VerificationState.VERIFIED.name(), details.getBankDetails().getBankVerificationStatus());

        MerchantOnboardingStepProgress p = app.getStepProgress().stream()
                .filter(x -> x.getStepNumber() == OnboardingSteps.SETTLEMENT_BANK_STEP).findFirst().orElseThrow();
        assertEquals(OnboardingStepStatus.COMPLETED, p.getStepStatus());
        assertEquals(OnboardingSteps.SETTLEMENT_BANK_STEP + 1, app.getCurrentStep()); // Step7 -> Step8
        assertEquals(OnboardingSteps.stageForStep(OnboardingSteps.SETTLEMENT_BANK_STEP + 1), app.getCurrentStage()); // 6
    }

    @Test
    void confirmAccountNumberMismatchRejectedAndNotPersisted() {
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.saveSettlementBank(app.getOnboardingReference(), req("123456789012", "999999999999")));
        assertEquals(BankAccountValidator.ACCOUNT_CONFIRMATION_MISMATCH, ex.getErrorCode());
        assertNull(details.getBankDetails());   // nothing persisted on confirmation mismatch
    }

    @Test
    void invalidIfscRejected() {
        SettlementBankService.SettlementBankRequest bad = new SettlementBankService.SettlementBankRequest(
                "X", "123456789012", "123456789012", "BADIFSC", "HDFC Bank", null, "CURRENT");
        assertEquals(BankAccountValidator.INVALID_IFSC, assertThrows(BusinessException.class,
                () -> service.saveSettlementBank(app.getOnboardingReference(), bad)).getErrorCode());
    }

    @Test
    void invalidAccountNumberRejected() {
        assertEquals(BankAccountValidator.INVALID_ACCOUNT_NUMBER, assertThrows(BusinessException.class,
                () -> service.saveSettlementBank(app.getOnboardingReference(), req("12345", "12345"))).getErrorCode());
    }

    @Test
    void invalidAccountTypeRejected() {
        SettlementBankService.SettlementBankRequest bad = new SettlementBankService.SettlementBankRequest(
                "X", "123456789012", "123456789012", "HDFC0001234", "HDFC Bank", null, "CHECKING");
        assertEquals(BankAccountValidator.INVALID_ACCOUNT_TYPE, assertThrows(BusinessException.class,
                () -> service.saveSettlementBank(app.getOnboardingReference(), bad)).getErrorCode());
    }

    @Test
    void multipleTestAccountsAccepted() {
        assertDoesNotThrow(() -> service.saveSettlementBank(app.getOnboardingReference(), req("111111111111", "111111111111")));
        assertDoesNotThrow(() -> service.saveSettlementBank(app.getOnboardingReference(), req("222222222222", "222222222222")));
        assertEquals("222222222222", details.getBankDetails().getBankAccountNumber());
    }

    @Test
    void savingsAccountTypeAccepted() {
        SettlementBankService.SettlementBankRequest savings = new SettlementBankService.SettlementBankRequest(
                "X", "123456789012", "123456789012", "HDFC0001234", "HDFC Bank", null, "SAVINGS");
        assertEquals("SAVINGS", service.saveSettlementBank(app.getOnboardingReference(), savings).accountType());
    }

    @Test
    void notEditableRejected() {
        app.setStatus(OnboardingStatus.SUBMITTED);
        assertEquals(OnboardingSteps.ONBOARDING_NOT_EDITABLE, assertThrows(BusinessException.class,
                () -> service.saveSettlementBank(app.getOnboardingReference(), req("123456789012", "123456789012"))).getErrorCode());
    }
}
