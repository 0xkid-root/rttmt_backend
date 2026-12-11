package com.rttmt.modules.onboarding.controller;

import com.rttmt.modules.onboarding.dto.request.CreateOnboardingRequest;
import com.rttmt.modules.onboarding.dto.response.OnboardingApplicationResponse;
import com.rttmt.modules.onboarding.service.application.OnboardingApplicationService;
import com.rttmt.shared.response.ApiResponse;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/onboarding/applications")
public class OnboardingApplicationController {

    private final OnboardingApplicationService service;

    public OnboardingApplicationController(OnboardingApplicationService service) {
        this.service = service;
    }

    @PostMapping
    public ResponseEntity<ApiResponse<OnboardingApplicationResponse>> createApplication(
            @Valid @RequestBody CreateOnboardingRequest request,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            Authentication authentication) {
        String merchantId = authentication == null ? null : authentication.getName();
        OnboardingApplicationResponse response =
                service.createApplication(request, idempotencyKey, merchantId);
        return ResponseEntity.ok(ApiResponse.success(response));
    }
}

