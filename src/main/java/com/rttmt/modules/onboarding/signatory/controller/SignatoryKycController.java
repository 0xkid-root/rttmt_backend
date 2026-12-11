package com.rttmt.modules.onboarding.signatory.controller;

import com.rttmt.modules.onboarding.signatory.dto.request.SignatoryRequest;
import com.rttmt.modules.onboarding.signatory.dto.response.DigiLockerCheckResponse;
import com.rttmt.modules.onboarding.signatory.dto.response.DigiLockerStartResponse;
import com.rttmt.modules.onboarding.signatory.dto.response.SignatoryResponse;
import com.rttmt.modules.onboarding.signatory.service.DigiLockerKycService;
import com.rttmt.modules.onboarding.signatory.service.SignatoryKycService;
import com.rttmt.shared.response.ApiResponse;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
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
    private final DigiLockerKycService digiLockerKycService;

    public SignatoryKycController(SignatoryKycService service, DigiLockerKycService digiLockerKycService) {
        this.service = service;
        this.digiLockerKycService = digiLockerKycService;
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

    /** Start DigiLocker Aadhaar verification for existing authorized signatory; no request body; no result_id trust. */
    @PostMapping("/aadhaar/digilocker/start")
    public ResponseEntity<ApiResponse<DigiLockerStartResponse>> startAadhaarDigiLocker(
            @PathVariable("onboardingReference") String onboardingReference, Authentication authentication) {
        return ResponseEntity.ok(ApiResponse.success(digiLockerKycService.start(onboardingReference, authentication)));
    }

    /** Check/fetch DigiLocker result for stored attempt; pending + verified + name mismatch + failed + unavailable. */
    @PostMapping("/aadhaar/digilocker/check")
    public ResponseEntity<ApiResponse<DigiLockerCheckResponse>> checkAadhaarDigiLocker(
            @PathVariable("onboardingReference") String onboardingReference, Authentication authentication) {
        return ResponseEntity.ok(ApiResponse.success(digiLockerKycService.check(onboardingReference, authentication)));
    }
}
