package com.rttmt.modules.onboarding.controller;

import com.rttmt.modules.onboarding.dto.request.BusinessProfileRequest;
import com.rttmt.modules.onboarding.dto.response.BusinessProfileResponse;
import com.rttmt.modules.onboarding.service.businessprofile.BusinessProfileService;
import com.rttmt.shared.response.ApiResponse;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/onboarding/{onboardingReference}/business-profile")
public class BusinessProfileController {

    private final BusinessProfileService service;

    public BusinessProfileController(BusinessProfileService service) {
        this.service = service;
    }

    @PutMapping
    public ResponseEntity<ApiResponse<BusinessProfileResponse>> saveBusinessProfile(
            @PathVariable("onboardingReference") String onboardingReference,
            @Valid @RequestBody BusinessProfileRequest request) {
        BusinessProfileResponse response = service.saveBusinessProfile(onboardingReference, request);
        return ResponseEntity.ok(ApiResponse.success(response));
    }

    @GetMapping
    public ResponseEntity<ApiResponse<BusinessProfileResponse>> getBusinessProfile(
            @PathVariable("onboardingReference") String onboardingReference) {
        BusinessProfileResponse response = service.getBusinessProfile(onboardingReference);
        return ResponseEntity.ok(ApiResponse.success(response));
    }
}

