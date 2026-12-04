package com.rttmt.modules.onboarding.controller;

import com.rttmt.modules.onboarding.dto.request.BusinessAddressRequest;
import com.rttmt.modules.onboarding.dto.response.BusinessAddressResponse;
import com.rttmt.modules.onboarding.service.BusinessAddressService;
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
 * Step 4 Business Address. `/api/v1/onboarding/{ref}/business-address`.
 * `@Valid`, `ApiResponse`, existing exception handling, authenticated
 * (existing security; no ownership added). No entity exposure. No Step5+.
 */
@RestController
@RequestMapping("/api/v1/onboarding/{onboardingReference}/business-address")
public class BusinessAddressController {

    private final BusinessAddressService service;

    public BusinessAddressController(BusinessAddressService service) {
        this.service = service;
    }

    @PutMapping
    public ResponseEntity<ApiResponse<BusinessAddressResponse>> saveBusinessAddress(
            @PathVariable("onboardingReference") String onboardingReference,
            @Valid @RequestBody BusinessAddressRequest request) {
        return ResponseEntity.ok(ApiResponse.success(service.saveBusinessAddress(onboardingReference, request)));
    }

    @GetMapping
    public ResponseEntity<ApiResponse<BusinessAddressResponse>> getBusinessAddress(
            @PathVariable("onboardingReference") String onboardingReference) {
        return ResponseEntity.ok(ApiResponse.success(service.getBusinessAddress(onboardingReference)));
    }
}
