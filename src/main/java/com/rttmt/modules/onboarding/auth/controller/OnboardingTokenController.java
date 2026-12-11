package com.rttmt.modules.onboarding.auth.controller;

import com.rttmt.modules.onboarding.auth.dto.request.OnboardingTokenRequest;
import com.rttmt.modules.onboarding.auth.dto.response.OnboardingTokenResponse;
import com.rttmt.modules.onboarding.auth.service.OnboardingTokenService;
import com.rttmt.shared.response.ApiResponse;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Public onboarding authentication endpoint. Mounted under the existing
 * {@code /api/v1/auth/onboarding/**} security area because it runs before
 * authentication.
 *
 * <p>{@code POST /api/v1/auth/onboarding/token}
 */
@RestController
@RequestMapping("/api/v1/auth/onboarding")
public class OnboardingTokenController {

    private final OnboardingTokenService tokenService;

    public OnboardingTokenController(OnboardingTokenService tokenService) {
        this.tokenService = tokenService;
    }

    @PostMapping("/token")
    public ResponseEntity<ApiResponse<OnboardingTokenResponse>> issueToken(
            @Valid @RequestBody OnboardingTokenRequest request) {
        OnboardingTokenResponse response = tokenService.issueToken(
                request.email(),
                request.mobileNumber(),
                request.emailVerificationGrant(),
                request.mobileVerificationGrant(),
                request.verificationSession());
        return ResponseEntity.ok(ApiResponse.success("Onboarding access token issued.", response));
    }
}
