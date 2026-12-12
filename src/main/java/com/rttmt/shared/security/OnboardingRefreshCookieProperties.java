package com.rttmt.shared.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.List;

@ConfigurationProperties(prefix = "rttmt.auth.refresh-cookie")
public class OnboardingRefreshCookieProperties {
    private String name = "RTTMT_ONBOARDING_REFRESH";
    private String path = "/api/v1/auth/onboarding";
    private boolean secure;
    private String sameSite = "Lax";
    private List<String> trustedOrigins = new ArrayList<>(List.of("http://localhost:3000"));

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getPath() { return path; }
    public void setPath(String path) { this.path = path; }
    public boolean isSecure() { return secure; }
    public void setSecure(boolean secure) { this.secure = secure; }
    public String getSameSite() { return sameSite; }
    public void setSameSite(String sameSite) { this.sameSite = sameSite; }
    public List<String> getTrustedOrigins() { return trustedOrigins; }
    public void setTrustedOrigins(List<String> trustedOrigins) { this.trustedOrigins = trustedOrigins; }
}
