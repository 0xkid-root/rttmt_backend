package com.rttmt.modules.onboarding.signatory.controller;

import com.rttmt.modules.onboarding.signatory.dto.request.SignatoryRequest;
import com.rttmt.modules.onboarding.signatory.dto.response.SignatoryResponse;
import com.rttmt.modules.onboarding.signatory.service.SignatoryKycService;
import com.rttmt.shared.response.ApiResponse;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Step 5 KYC / Authorized Signatory. `/api/v1/onboarding/{ref}/signatory`.
 * `@Valid`, `ApiResponse`, existing security (authenticated; no ownership added).
 */
@RestController
@RequestMapping("/api/v1/onboarding/{onboardingReference}/signatory")
public class SignatoryKycController {

    private final SignatoryKycService service;

    public SignatoryKycController(SignatoryKycService service) {
        this.service = service;
    }

    @PutMapping
    public ResponseEntity<ApiResponse<SignatoryResponse>> saveSignatory(
            @PathVariable("onboardingReference") String onboardingReference,
            @Valid @RequestBody SignatoryRequest request) {
        return ResponseEntity.ok(ApiResponse.success(service.saveSignatory(onboardingReference, request)));
    }

    @GetMapping
    public ResponseEntity<ApiResponse<SignatoryResponse>> getSignatory(
            @PathVariable("onboardingReference") String onboardingReference) {
        return ResponseEntity.ok(ApiResponse.success(service.getSignatory(onboardingReference)));
    }
}
