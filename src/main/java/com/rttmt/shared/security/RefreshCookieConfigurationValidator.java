package com.rttmt.shared.security;

import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.Locale;

@Component
public class RefreshCookieConfigurationValidator {
    public RefreshCookieConfigurationValidator(OnboardingRefreshCookieProperties properties,
                                               Environment environment) {
        if (properties.getTrustedOrigins() == null || properties.getTrustedOrigins().isEmpty()
                || properties.getTrustedOrigins().stream().anyMatch(origin -> origin == null
                || origin.isBlank() || origin.equals("*"))) {
            throw new IllegalStateException("Refresh-cookie trusted origins must be explicit and non-empty.");
        }
        String sameSite = properties.getSameSite() == null ? "" : properties.getSameSite();
        if (!Arrays.asList("lax", "strict", "none").contains(sameSite.toLowerCase(Locale.ROOT))) {
            throw new IllegalStateException("Refresh-cookie SameSite must be Lax, Strict, or None.");
        }
        if (sameSite.equalsIgnoreCase("None") && !properties.isSecure()) {
            throw new IllegalStateException("SameSite=None refresh cookies require Secure=true.");
        }
        boolean production = Arrays.stream(environment.getActiveProfiles())
                .anyMatch(profile -> profile.equalsIgnoreCase("prod") || profile.equalsIgnoreCase("production"));
        if (production && !properties.isSecure()) {
            throw new IllegalStateException("Refresh cookies must be Secure in production.");
        }
        if (production && properties.getTrustedOrigins().stream().anyMatch(origin ->
                !origin.startsWith("https://") || origin.contains("localhost"))) {
            throw new IllegalStateException("Production refresh-cookie origins must be explicit HTTPS origins.");
        }
    }
}
