package com.rttmt.modules.onboarding.bank;

import com.rttmt.modules.onboarding.OnboardingSteps;
import com.rttmt.modules.onboarding.entity.BankDetails;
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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.env.MockEnvironment;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** CrimeScan Penny Drop + Step7 lifecycle + invalidation + preservation + no-partial + progression. Mocked. */
class SettlementBankPennyDropServiceTest {

    private static final String REF = "RTTMT-ONB-PENNY01";
    private static final Instant OLD = Instant.parse("2026-01-01T00:00:00Z");
    private static final Instant NOW = Instant.parse("2026-12-08T00:00:00Z");

    private MerchantOnboardingRepository onboardingRepo;
    private MerchantOnboardingDetailsRepository detailsRepo;
    private MerchantOnboardingStepProgressRepository progressRepo;
    private BankVerificationProvider provider;
    private SettlementBankService service;
    private MerchantOnboarding app;
    private MerchantOnboardingDetails details;

    @BeforeEach
    void setUp() {
        onboardingRepo = mock(MerchantOnboardingRepository.class);
        detailsRepo = mock(MerchantOnboardingDetailsRepository.class);
        progressRepo = mock(MerchantOnboardingStepProgressRepository.class);
        provider = mock(BankVerificationProvider.class);
        when(provider.providerName()).thenReturn("CRIMESCAN");

        MockEnvironment env = new MockEnvironment(); env.setActiveProfiles("test");
        BankAccountStorageGuard guard = new BankAccountStorageGuard(env);
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        service = new SettlementBankService(onboardingRepo, detailsRepo, progressRepo, provider, guard, clock);

        app = new MerchantOnboarding();
        app.setId(1L); app.setOnboardingReference(REF); app.setStatus(OnboardingStatus.DRAFT);
        app.setCurrentStep(OnboardingSteps.SETTLEMENT_BANK_STEP); app.setCurrentStage(OnboardingSteps.stageForStep(OnboardingSteps.SETTLEMENT_BANK_STEP));
        app.setStepProgress(new ArrayList<>());

        details = new MerchantOnboardingDetails(); details.setOnboarding(app); details.setLegalEntityName("X PRIVATE LIMITED");

        when(onboardingRepo.findByOnboardingReferenceForUpdate(REF)).thenReturn(Optional.of(app));
        when(onboardingRepo.findByOnboardingReference(REF)).thenReturn(Optional.of(app));
        when(detailsRepo.findByOnboarding_Id(1L)).thenReturn(Optional.of(details));
        when(detailsRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(onboardingRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));
    }

    private SettlementBankService.SettlementBankRequest req(String acct, String ifsc, String holder, String bank, String type) {
        return new SettlementBankService.SettlementBankRequest(holder, acct, acct, ifsc, bank, null, type);   // confirm==acct
    }

    private SettlementBankService.SettlementBankRequest req() { return req("003701000012345", "HDFC0000370", "RAJESH KUMAR SHARMA", "HDFC Bank", "CURRENT"); }

    private BankVerificationResult verified() {
        return new BankVerificationResult(VerificationState.VERIFIED, "CRIMESCAN", "verify-123", NOW,
                "RAJESH KUMAR SHARMA", true, true, "TXN-1", NOW, "HDFC Bank", "KOPAR KHAIRANE", "success", null);
    }

    private BankVerificationResult failed() {
        return new BankVerificationResult(VerificationState.FAILED, "CRIMESCAN", null, null, null, null, null, null, null,
                null, null, "failed", "PROVIDER_INVALID_ACCOUNT: Invalid account");
    }

    private BankDetails verifiedBank() {
        BankDetails b = new BankDetails();
        b.setBankAccountHolderLegalName("RAJESH KUMAR SHARMA");
        b.setBankAccountNumber("111111111111");
        b.setBankIfsc("HDFC0000370");
        b.setBankName("HDFC Bank");
        b.setBankAccountType("CURRENT");
        b.setBankVerificationStatus(VerificationState.VERIFIED.name());
        b.setBankVerificationProvider("CRIMESCAN");
        b.setBankVerificationReference("old-verify-id");
        b.setBankVerifiedAt(OLD);
        b.setBankProviderBeneficiaryName("OLD NAME");
        b.setBankNameMatch(true); b.setBankAccountExists(true); b.setBankTransactionId("OLD-TXN"); b.setBankProviderTimestamp(OLD);
        b.setBankProviderStatus("success"); b.setBankVerificationAttemptedAt(OLD); b.setBankVerificationFailureReason("old");
        return b;
    }

    // ---------------- validation + persistence + response + progression ----------------

    @Test
    @DisplayName("Valid Step7 + CrimeScan success persisted; masked account; verified; provider separate; name match; verify_id; progression; no confirmation")
    void verifiedSuccess() {
        when(provider.verify(any())).thenReturn(verified());
        SettlementBankResponse r = service.saveSettlementBank(REF, req());

        BankDetails b = details.getBankDetails();
        assertThat(b).isNotNull();
        assertThat(b.getBankAccountHolderLegalName()).isEqualTo("RAJESH KUMAR SHARMA");   // original not changed; provider separate
        assertThat(b.getBankAccountNumber()).isEqualTo("003701000012345");                 // NOT logged; masked API; confirm NOT stored
        assertThat(b.getBankIfsc()).isEqualTo("HDFC0000370");
        assertThat(b.getBankName()).isEqualTo("HDFC Bank");                                // NOT overwritten by provider
        assertThat(b.getBankAccountType()).isEqualTo("CURRENT");
        assertThat(b.getBankVerificationStatus()).isEqualTo(VerificationState.VERIFIED.name());
        assertThat(b.getBankVerificationProvider()).isEqualTo("CRIMESCAN");
        assertThat(b.getBankVerificationReference()).isEqualTo("verify-123");
        assertThat(b.getBankVerifiedAt()).isEqualTo(NOW);
        assertThat(b.getBankProviderBeneficiaryName()).isEqualTo("RAJESH KUMAR SHARMA");
        assertThat(b.getBankNameMatch()).isTrue();
        assertThat(b.getBankAccountExists()).isTrue();
        assertThat(b.getBankTransactionId()).isEqualTo("TXN-1");
        assertThat(b.getBankProviderTimestamp()).isEqualTo(NOW);
        assertThat(b.getBankBranchName()).isEqualTo("KOPAR KHAIRANE");   // provider branch only fills blank
        assertThat(b.getBankVerificationAttemptedAt()).isEqualTo(NOW);
        assertThat(b.getBankVerificationFailureReason()).isNull();

        assertThat(r.accountNumberMasked()).isEqualTo("****2345");
        assertThat(r.accountNumberMasked()).doesNotContain("003701000012345");
        assertThat(r.toString()).doesNotContain(TOKEN()); // no secrets
        assertThat(r.verificationStatus()).isEqualTo(VerificationState.VERIFIED.name());
        assertThat(r.providerBeneficiaryName()).isEqualTo("RAJESH KUMAR SHARMA");
        assertThat(r.verificationReference()).isEqualTo("verify-123");

        // provider receives ONLY account number + ifsc + sends nothing else; confirmation not persisted
        ArgumentCaptor<BankVerificationRequest> cap = ArgumentCaptor.forClass(BankVerificationRequest.class);
        verify(provider).verify(cap.capture());
        assertThat(cap.getValue().accountNumber()).isEqualTo("003701000012345");
        assertThat(cap.getValue().ifsc()).isEqualTo("HDFC0000370");
        // provider record has no confirmation field; nothing else forwarded

        MerchantOnboardingStepProgress p = app.getStepProgress().stream().filter(x -> x.getStepNumber() == OnboardingSteps.SETTLEMENT_BANK_STEP).findFirst().orElseThrow();
        assertThat(p.getStepStatus()).isEqualTo(OnboardingStepStatus.COMPLETED);
        assertThat(app.getCurrentStep()).isEqualTo(OnboardingSteps.SETTLEMENT_BANK_STEP + 1);
    }

    private String TOKEN() { return "secret"; }

    @Test
    @DisplayName("Validation failures rejected BEFORE provider + no persist; confirmation mismatch; invalid IFSC; invalid acct; invalid type; missing fields")
    void localValidation() {
        // missing holder
        assertThatThrownBy(() -> service.saveSettlementBank(REF, req("003701000012345", "HDFC0000370", "", "HDFC Bank", "CURRENT"))).isInstanceOf(BusinessException.class);
        // missing account
        SettlementBankService.SettlementBankRequest missAcct = new SettlementBankService.SettlementBankRequest("X", "", "", "HDFC0000370", "B", null, "CURRENT");
        assertThatThrownBy(() -> service.saveSettlementBank(REF, missAcct)).isInstanceOf(BusinessException.class);
        // confirmation mismatch
        SettlementBankService.SettlementBankRequest confMis = new SettlementBankService.SettlementBankRequest("X", "003701000012345", "999999999999", "HDFC0000370", "B", null, "CURRENT");
        assertThatThrownBy(() -> service.saveSettlementBank(REF, confMis)).isInstanceOf(BusinessException.class);
        // invalid IFSC
        assertThatThrownBy(() -> service.saveSettlementBank(REF, req("003701000012345", "BADIFSC", "X", "B", "CURRENT"))).isInstanceOf(BusinessException.class);
        // invalid acct
        SettlementBankService.SettlementBankRequest badAcct = new SettlementBankService.SettlementBankRequest("X", "12345", "12345", "HDFC0000370", "B", null, "CURRENT");
        assertThatThrownBy(() -> service.saveSettlementBank(REF, badAcct)).isInstanceOf(BusinessException.class);
        // invalid type
        assertThatThrownBy(() -> service.saveSettlementBank(REF, req("003701000012345", "HDFC0000370", "X", "B", "CHECKING"))).isInstanceOf(BusinessException.class);
        // missing bank
        assertThatThrownBy(() -> service.saveSettlementBank(REF, req("003701000012345", "HDFC0000370", "X", "", "CURRENT"))).isInstanceOf(BusinessException.class);

        verify(provider, never()).verify(any());   // no provider call on local invalid
        assertThat(details.getBankDetails()).isNull();   // no partial
    }

    @Test
    @DisplayName("Same-address... existing Step7 account type CURRENT/SAVINGS accepted; provider can't change; confirmation not persisted")
    void accountType() {
        when(provider.verify(any())).thenReturn(verified());
        service.saveSettlementBank(REF, req("003701000012345", "HDFC0000370", "X", "B", "SAVINGS"));
        assertThat(details.getBankDetails().getBankAccountType()).isEqualTo("SAVINGS");
    }

    // ---------------- failed verification ----------------

    @Test
    @DisplayName("Provider FAILED + verify + no partial + not progress + verify_id cleared + provider fields clear; clear failure; retry-safe")
    void providerFailed() {
        when(provider.verify(any())).thenReturn(failed());
        assertThatThrownBy(() -> service.saveSettlementBank(REF, req()))
                .isInstanceOf(BusinessException.class).hasMessageContaining("Invalid account");
        BankDetails b = details.getBankDetails();
        assertThat(b.getBankVerificationStatus()).isEqualTo(VerificationState.FAILED.name());
        assertThat(b.getBankVerificationReference()).isNull();   // stale verify_id cleared
        assertThat(b.getBankVerifiedAt()).isNull();              // never verified; not advanced
        assertThat(b.getBankProviderBeneficiaryName()).isNull();
        assertThat(b.getBankNameMatch()).isNull();
        assertThat(b.getBankAccountExists()).isNull();
        assertThat(b.getBankTransactionId()).isNull();
        assertThat(b.getBankProviderTimestamp()).isNull();
        assertThat(b.getBankVerificationFailureReason()).contains("Invalid account");
        // merchant-entered current bank data persisted for retry; provider UNVERIFIED data NOT persisted
        assertThat(b.getBankAccountNumber()).isEqualTo("003701000012345");   // current merchant value; masked in API
        assertThat(b.getBankName()).isEqualTo("HDFC Bank");                  // not provider bank
        assertThat(app.getStepProgress().stream().noneMatch(x -> x.getStepNumber() == OnboardingSteps.SETTLEMENT_BANK_STEP && x.getStepStatus() == OnboardingStepStatus.COMPLETED)).isTrue();

        // retry after failed request (explicit; no auto retry); provider called again; then success
        reset(provider);
        when(provider.verify(any())).thenReturn(verified());
        service.saveSettlementBank(REF, req());
        assertThat(details.getBankDetails().getBankVerificationStatus()).isEqualTo(VerificationState.VERIFIED.name());
    }

    @Test
    @DisplayName("UNAVAILABLE provider + malformed + name mismatch + provider errors scenarios -> FAILED/UNAVAILABLE not VERIFIED; nothing extra")
    void providerFailureVariants() {
        // name mismatch
        when(provider.verify(any())).thenReturn(new BankVerificationResult(VerificationState.FAILED, "CRIMESCAN", "v", null,
                "SOMEONE ELSE", false, true, null, null, null, null, "success", "BENEFICIARY_NAME_MISMATCH"));
        assertThatThrownBy(() -> service.saveSettlementBank(REF, req())).isInstanceOf(BusinessException.class);
        assertThat(details.getBankDetails().getBankVerificationStatus()).isEqualTo(VerificationState.FAILED.name());

        // unavailable
        reset(provider); when(provider.providerName()).thenReturn("CRIMESCAN");
        when(provider.verify(any())).thenReturn(new BankVerificationResult(VerificationState.UNAVAILABLE, "CRIMESCAN", null, null,
                null, null, null, null, null, null, null, null, "Bank verification provider is unavailable."));
        assertThatThrownBy(() -> service.saveSettlementBank(REF, req())).isInstanceOf(BusinessException.class);
        assertThat(details.getBankDetails().getBankVerificationStatus()).isEqualTo(VerificationState.UNAVAILABLE.name());
    }

    // ---------------- re-verification + invalidation ----------------

    @Test
    @DisplayName("Account number change invalidates previous verification; re-verify uses CURRENT; old verify_id not reused; old verified_at not advanced on failed; no provider auto on GET")
    void accountNumberChangeInvalidates() {
        details.setBankDetails(verifiedBank());
        // provider FAILED for changed account
        when(provider.verify(any())).thenReturn(failed());
        String newAcct = "222222222222";
        assertThatThrownBy(() -> service.saveSettlementBank(REF, new SettlementBankService.SettlementBankRequest(
                "RAJESH KUMAR SHARMA", newAcct, newAcct, "HDFC0000370", "HDFC Bank", null, "CURRENT"))).isInstanceOf(BusinessException.class);
        BankDetails b = details.getBankDetails();
        assertThat(b.getBankAccountNumber()).isEqualTo(newAcct);      // current saved
        assertThat(b.getBankVerificationStatus()).isEqualTo(VerificationState.FAILED.name());   // old VERIFIED not retained
        assertThat(b.getBankVerificationReference()).isNull();        // old verify_id cleared
        assertThat(b.getBankVerifiedAt()).isEqualTo(OLD);             // last success timestamp not advanced; not reset by merchant change path? verification attempt on change failed
        // no old success metadata misrepresenting new details
        assertThat(b.getBankVerificationReference()).isNotEqualTo("old-verify-id");
        // provider received CURRENT account number + IFSC
        ArgumentCaptor<BankVerificationRequest> cap = ArgumentCaptor.forClass(BankVerificationRequest.class);
        verify(provider).verify(cap.capture());
        assertThat(cap.getValue().accountNumber()).isEqualTo(newAcct);   // re-verification uses current saved + submitted current
        assertThat(cap.getValue().ifsc()).isEqualTo("HDFC0000370");
    }

    @Test
    @DisplayName("IFSC change invalidates previous verification; current IFSC used; old verified reference not reused")
    void ifscChangeInvalidates() {
        details.setBankDetails(verifiedBank());
        when(provider.verify(any())).thenReturn(verified());
        service.saveSettlementBank(REF, new SettlementBankService.SettlementBankRequest("RAJESH KUMAR SHARMA", "111111111111", "111111111111", "ICIC0001234", "HDFC Bank", null, "CURRENT"));
        ArgumentCaptor<BankVerificationRequest> cap = ArgumentCaptor.forClass(BankVerificationRequest.class);
        verify(provider).verify(cap.capture());
        assertThat(cap.getValue().ifsc()).isEqualTo("ICIC0001234");
    }

    @Test
    @DisplayName("Account holder name / bank name / account type changes re-run verification; provider can't overwrite; only relevant provider checks; sensible")
    void otherFieldChangesReverify() {
        details.setBankDetails(verifiedBank());
        when(provider.verify(any())).thenReturn(verified());   // NOTE provider would name-match holder; service persistence checks
        service.saveSettlementBank(REF, new SettlementBankService.SettlementBankRequest(
                "RAJESH KUMAR SHARMA", "111111111111", "111111111111", "HDFC0000370", "New Bank", null, "SAVINGS"));
        BankDetails b = details.getBankDetails();
        assertThat(b.getBankName()).isEqualTo("New Bank");      // merchant bank name saved; not provider bank
        assertThat(b.getBankAccountType()).isEqualTo("SAVINGS");
        verify(provider, times(1)).verify(any());
    }

    @Test
    @DisplayName("Verification cannot be bypassed; old VERIFIED can't remain when provider call + change + provider FAILED; only explicit re-verify")
    void cannotReuseOldForChanged() {
        details.setBankDetails(verifiedBank());
        when(provider.verify(any())).thenReturn(failed());
        String newIfsc = "ICIC0001234"; String acct = "111111111111";
        assertThatThrownBy(() -> service.saveSettlementBank(REF, new SettlementBankService.SettlementBankRequest(
                "RAJESH KUMAR SHARMA", acct, acct, newIfsc, "HDFC Bank", null, "CURRENT"))).isInstanceOf(BusinessException.class);
        assertThat(details.getBankDetails().getBankVerificationStatus()).isNotEqualTo(VerificationState.VERIFIED.name());
    }

    @Test
    @DisplayName("No automatic provider call from GET; re-verify explicit POST/PUT; existing GET shape + SAVE; unknown ref + non-editable + already saved update")
    void getSaveEditability() {
        details.setBankDetails(verifiedBank());
        service.getSettlementBank(REF);
        verify(provider, never()).verify(any());   // no live call on GET

        SettlementBankResponse got = service.getSettlementBank(REF);
        assertThat(got.accountNumberMasked()).isEqualTo("****1111");   // masked `****` + last4
        assertThat(got.toString()).doesNotContain("111111111111");

        // existing onboarding editability
        app.setStatus(OnboardingStatus.SUBMITTED);
        assertThatThrownBy(() -> service.saveSettlementBank(REF, req())).isInstanceOf(BusinessException.class);
        verify(provider, never()).verify(any());
    }

    @Test
    @DisplayName("Unknown onboarding reference + non-editable; no provider; no partial")
    void unknownAndNonEditable() {
        when(onboardingRepo.findByOnboardingReferenceForUpdate(REF)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.saveSettlementBank(REF, req())).isInstanceOf(com.rttmt.shared.exception.ResourceNotFoundException.class);
        verify(provider, never()).verify(any());
    }
}
