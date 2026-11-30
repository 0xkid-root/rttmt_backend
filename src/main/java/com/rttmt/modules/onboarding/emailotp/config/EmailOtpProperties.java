package com.rttmt.modules.onboarding.emailotp.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Email OTP policy configuration, bound from {@code rttmt.otp.*}.
 *
 * <p>Defaults match the required production policy; values may be overridden
 * per environment. No secrets are stored here.
 */
@ConfigurationProperties(prefix = "rttmt.otp")
public class EmailOtpProperties {

    /** OTP lifetime. Default 5 minutes. */
    private Duration ttl = Duration.ofMinutes(5);

    /** Minimum time between OTP sends for the same email. Default 60 seconds. */
    private long resendCooldownSeconds = 60;

    /** Maximum verification attempts per issued OTP. Default 5. */
    private int maxAttempts = 5;

    /** Maximum OTP send requests per email within {@link #sendLimitWindow}. */
    private int sendLimitMaxPerWindow = 5;

    /** Rolling window for send rate limiting. Default 1 hour. */
    private Duration sendLimitWindow = Duration.ofHours(1);

    /**
     * Server-side secret pepper for HMAC-SHA-256 OTP hashing. <b>Never hardcoded;</b>
     * set via environment/secret manager ({@code rttmt.otp.hash-secret}). Blank is rejected.
     */
    private String hashSecret = "";

    /** Max OTP send requests per IP per {@link #sendLimitWindow} (per-IP rate limiting). */
    private int ipLimitMaxPerWindow = 20;

    public Duration getTtl() {
        return ttl;
    }

    public void setTtl(Duration ttl) {
        this.ttl = ttl;
    }

    public long getResendCooldownSeconds() {
        return resendCooldownSeconds;
    }

    public void setResendCooldownSeconds(long resendCooldownSeconds) {
        this.resendCooldownSeconds = resendCooldownSeconds;
    }

    public int getMaxAttempts() {
        return maxAttempts;
    }

    public void setMaxAttempts(int maxAttempts) {
        this.maxAttempts = maxAttempts;
    }

    public int getSendLimitMaxPerWindow() {
        return sendLimitMaxPerWindow;
    }

    public void setSendLimitMaxPerWindow(int sendLimitMaxPerWindow) {
        this.sendLimitMaxPerWindow = sendLimitMaxPerWindow;
    }

public String getHashSecret() { return hashSecret; }

    public void setHashSecret(String hashSecret) { this.hashSecret = hashSecret; }

    public int getIpLimitMaxPerWindow() { return ipLimitMaxPerWindow; }

    public void setIpLimitMaxPerWindow(int ipLimitMaxPerWindow) { this.ipLimitMaxPerWindow = ipLimitMaxPerWindow; }

    public Duration getSendLimitWindow() {
        return sendLimitWindow;
    }

    public void setSendLimitWindow(Duration sendLimitWindow) {
        this.sendLimitWindow = sendLimitWindow;
    }
}

