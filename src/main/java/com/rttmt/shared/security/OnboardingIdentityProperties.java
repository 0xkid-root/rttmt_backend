package com.rttmt.shared.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Onboarding identity policy, bound from {@code rttmt.auth.onboarding.*}.
 */
@ConfigurationProperties(prefix = "rttmt.auth.onboarding")
public class OnboardingIdentityProperties {

    /**
     * Maximum age of a completed email/mobile verification accepted when issuing
     * a verification grant or onboarding token. Also the point after which a
     * previously verified mobile may be re-verified. Default 15 minutes, aligned
     * with the short-lived access token.
     */
    private Duration verificationTtl = Duration.ofMinutes(15);

    /**
     * Lifetime of a server-issued onboarding verification session. Both the email
     * and mobile verifications for one applicant must be completed within the same
     * session; grants never outlive it. Default 30 minutes, longer than the
     * verification freshness window so re-verification stays possible.
     */
    private Duration verificationSessionTtl = Duration.ofMinutes(30);

    public Duration getVerificationTtl() {
        return verificationTtl;
    }

    public void setVerificationTtl(Duration verificationTtl) {
        this.verificationTtl = verificationTtl;
    }

    public Duration getVerificationSessionTtl() {
        return verificationSessionTtl;
    }

    public void setVerificationSessionTtl(Duration verificationSessionTtl) {
        this.verificationSessionTtl = verificationSessionTtl;
    }
}
