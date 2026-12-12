package com.rttmt.modules.onboarding.auth.controller;

import com.rttmt.modules.onboarding.auth.dto.request.OnboardingTokenRequest;
import com.rttmt.modules.onboarding.auth.dto.response.OnboardingTokenResponse;
import com.rttmt.modules.onboarding.auth.refresh.RefreshCookieFactory;
import com.rttmt.modules.onboarding.auth.refresh.RefreshTokenService;
import com.rttmt.modules.onboarding.auth.service.OnboardingTokenService;
import com.rttmt.shared.security.OnboardingRefreshCookieProperties;
import com.rttmt.shared.response.ApiResponse;
import jakarta.validation.Valid;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;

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
    private final RefreshTokenService refreshTokenService;
    private final RefreshCookieFactory cookieFactory;
    private final OnboardingRefreshCookieProperties cookieProperties;
    private final Clock clock;

    public OnboardingTokenController(OnboardingTokenService tokenService,
                                     RefreshTokenService refreshTokenService,
                                     RefreshCookieFactory cookieFactory,
                                     OnboardingRefreshCookieProperties cookieProperties,
                                     Clock clock) {
        this.tokenService = tokenService;
        this.refreshTokenService = refreshTokenService;
        this.cookieFactory = cookieFactory;
        this.cookieProperties = cookieProperties;
        this.clock = clock;
    }

    @PostMapping("/token")
    public ResponseEntity<ApiResponse<OnboardingTokenResponse>> issueToken(
            @Valid @RequestBody OnboardingTokenRequest request) {
        OnboardingTokenService.TokenIssuance issuance = tokenService.issueToken(
                request.email(),
                request.mobileNumber(),
                request.emailVerificationGrant(),
                request.mobileVerificationGrant(),
                request.verificationSession());
        long cookieAge = cookieAge(issuance.refreshExpiresAt());
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, cookieFactory.issue(issuance.refreshToken(),
                        java.time.Duration.ofSeconds(cookieAge)).toString())
                .body(ApiResponse.success("Onboarding access token issued.", issuance.response()));
    }

    @PostMapping("/refresh")
    public ResponseEntity<ApiResponse<OnboardingTokenResponse>> refresh(HttpServletRequest request) {
        RefreshTokenService.RotatedRefresh rotated = refreshTokenService.rotate(cookieValue(request),
                account -> tokenService.issueAccessToken(account, clock.instant()));
        long cookieAge = cookieAge(rotated.expiresAt());
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, cookieFactory.issue(rotated.rawToken(),
                        java.time.Duration.ofSeconds(cookieAge)).toString())
                .body(ApiResponse.success("Onboarding access token refreshed.", rotated.accessResponse()));
    }

    @PostMapping("/logout")
    public ResponseEntity<ApiResponse<Void>> logout(HttpServletRequest request) {
        refreshTokenService.logout(cookieValue(request));
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, cookieFactory.clear().toString())
                .body(ApiResponse.success("Onboarding session logged out.", null));
    }

    private String cookieValue(HttpServletRequest request) {
        if (request.getCookies() == null) return null;
        for (jakarta.servlet.http.Cookie cookie : request.getCookies()) {
            if (cookieProperties.getName().equals(cookie.getName())) return cookie.getValue();
        }
        return null;
    }

    private long cookieAge(java.time.Instant expiresAt) {
        return Math.max(0L, java.time.Duration.between(clock.instant(), expiresAt).minusSeconds(1).toSeconds());
    }
}
