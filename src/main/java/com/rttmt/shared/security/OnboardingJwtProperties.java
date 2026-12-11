package com.rttmt.shared.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Onboarding JWT policy, bound from {@code rttmt.auth.jwt.*}.
 *
 * <p>The signing secret is never hardcoded; it must be supplied through the
 * environment (or secret manager) and be at least 32 bytes for HS256.
 */
@ConfigurationProperties(prefix = "rttmt.auth.jwt")
public class OnboardingJwtProperties {

    /** Token issuer; validated on every request. */
    private String issuer = "rttmt-onboarding";

    /** HMAC-SHA-256 signing secret. Must be at least 32 bytes. No default secret. */
    private String secret = "";

    /** Short-lived access token lifetime. Default 15 minutes. */
    private Duration accessTokenTtl = Duration.ofMinutes(15);

    public String getIssuer() {
        return issuer;
    }

    public void setIssuer(String issuer) {
        this.issuer = issuer;
    }

    public String getSecret() {
        return secret;
    }

    public void setSecret(String secret) {
        this.secret = secret;
    }

    public Duration getAccessTokenTtl() {
        return accessTokenTtl;
    }

    public void setAccessTokenTtl(Duration accessTokenTtl) {
        this.accessTokenTtl = accessTokenTtl;
    }
}
