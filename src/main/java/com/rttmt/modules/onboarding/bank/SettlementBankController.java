package com.rttmt.modules.onboarding.bank;

import com.rttmt.shared.response.ApiResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Step 7 Settlement Bank Account. `@Valid`. Account number masked in response;
 * `confirmAccountNumber` server-side checked, not persisted; no account number
 * logged. Step7 needs valid bank + real provider verification (CrimeScan Penny Drop).
 */
@RestController
@RequestMapping("/api/v1/onboarding/{onboardingReference}/settlement-bank")
public class SettlementBankController {

    private final SettlementBankService service;

    public SettlementBankController(SettlementBankService service) { this.service = service; }

    @PostMapping
    public ResponseEntity<ApiResponse<SettlementBankResponse>> create(
            @PathVariable("onboardingReference") String onboardingReference, @Valid @RequestBody SettlementBankRequest request) {
        return ResponseEntity.ok(ApiResponse.success(service.saveSettlementBank(onboardingReference, request.toService())));
    }

    @PutMapping
    public ResponseEntity<ApiResponse<SettlementBankResponse>> update(
            @PathVariable("onboardingReference") String onboardingReference, @Valid @RequestBody SettlementBankRequest request) {
        return ResponseEntity.ok(ApiResponse.success(service.saveSettlementBank(onboardingReference, request.toService())));
    }

    @GetMapping
    public ResponseEntity<ApiResponse<SettlementBankResponse>> get(@PathVariable("onboardingReference") String onboardingReference) {
        return ResponseEntity.ok(ApiResponse.success(service.getSettlementBank(onboardingReference)));
    }

    public record SettlementBankRequest(
            @NotBlank(message = "Account holder name is required")
            @Size(max = 255, message = "Account holder name must not exceed 255 characters") String accountHolderName,
            @NotBlank(message = "Account number is required")
            @Pattern(regexp = "\\d{9,18}", message = "Account number is invalid") String accountNumber,
            @NotBlank(message = "Confirm account number is required") String confirmAccountNumber,   // not persisted
            @NotBlank(message = "IFSC is required")
            @Pattern(regexp = "[A-Za-z]{4}0[A-Za-z0-9]{6}", message = "IFSC is invalid") String ifsc,
            @NotBlank(message = "Bank name is required")
            @Size(max = 255, message = "Bank name must not exceed 255 characters") String bankName,
            String branchName,
            @NotNull(message = "Account type is required")
            @Pattern(regexp = "CURRENT|SAVINGS", message = "Account type must be CURRENT or SAVINGS") String accountType
    ) {
        SettlementBankService.SettlementBankRequest toService() {
            return new SettlementBankService.SettlementBankRequest(
                    accountHolderName, accountNumber, confirmAccountNumber, ifsc, bankName, branchName, accountType);
        }
    }
}
