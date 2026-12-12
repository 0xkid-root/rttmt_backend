package com.rttmt.modules.onboarding.auth.refresh;

import com.rttmt.shared.security.OnboardingRefreshCookieProperties;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

import java.time.Duration;

@Component
public class RefreshCookieFactory {
    private final OnboardingRefreshCookieProperties properties;

    public RefreshCookieFactory(OnboardingRefreshCookieProperties properties) {
        this.properties = properties;
    }

    public ResponseCookie issue(String rawToken, Duration maxAge) {
        return ResponseCookie.from(properties.getName(), rawToken)
                .httpOnly(true)
                .secure(properties.isSecure())
                .path(properties.getPath())
                .sameSite(properties.getSameSite())
                .maxAge(maxAge)
                .build();
    }

    public ResponseCookie clear() {
        return ResponseCookie.from(properties.getName(), "")
                .httpOnly(true)
                .secure(properties.isSecure())
                .path(properties.getPath())
                .sameSite(properties.getSameSite())
                .maxAge(Duration.ZERO)
                .build();
    }
}
