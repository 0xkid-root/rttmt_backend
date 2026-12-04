package com.rttmt.modules.onboarding.controller;

import com.rttmt.modules.onboarding.dto.request.ComplianceRequest;
import com.rttmt.modules.onboarding.dto.response.ComplianceResponse;
import com.rttmt.modules.onboarding.service.ComplianceService;
import com.rttmt.shared.response.ApiResponse;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Step 8 Compliance, Public Policies & Declarations. `/api/v1/onboarding/{ref}/compliance`.
 * `@Valid`; `ApiResponse`; no JPA entity exposure; no sensitive tax data in
 * responses; nothing sensitive logged; no security changes; no new auth. `POST`
 * save, `PUT` update, `GET` retrieve saved (reload). Not separate endpoint per
 * checkbox. No Step9. `onboardingReference` is not an authorization token.
 */
@RestController
@RequestMapping("/api/v1/onboarding/{onboardingReference}/compliance")
public class ComplianceController {

    private final ComplianceService service;

    public ComplianceController(ComplianceService service) { this.service = service; }

    @PostMapping
    public ResponseEntity<ApiResponse<ComplianceResponse>> save(
            @PathVariable("onboardingReference") String onboardingReference, @Valid @RequestBody ComplianceRequest request) {
        return ResponseEntity.ok(ApiResponse.success(service.saveCompliance(onboardingReference, request)));
    }

    @PutMapping
    public ResponseEntity<ApiResponse<ComplianceResponse>> update(
            @PathVariable("onboardingReference") String onboardingReference, @Valid @RequestBody ComplianceRequest request) {
        return ResponseEntity.ok(ApiResponse.success(service.updateCompliance(onboardingReference, request)));
    }

    @GetMapping
    public ResponseEntity<ApiResponse<ComplianceResponse>> get(@PathVariable("onboardingReference") String onboardingReference) {
        return ResponseEntity.ok(ApiResponse.success(service.getCompliance(onboardingReference)));
    }
}
