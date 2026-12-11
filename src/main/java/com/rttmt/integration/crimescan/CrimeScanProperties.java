package com.rttmt.integration.crimescan;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * CrimeScan provider configuration, bound from {@code rttmt.crimescan.*}.
 *
 * <p><b>Secrets are never hardcoded:</b> {@link #authToken} is supplied via
 * environment/secret manager. Suggested env name {@code CRIMESCAN_AUTH_TOKEN}
 * (bound {@code rttmt.crimescan.auth-token}). It is <b>never</b> logged,
 * returned, committed, or exposed; {@link #toString()} masks it.
 *
 * <p>Suggested environment configuration (existing project convention; see
 * {@code Msg91Properties} + {@code rttmt.*} env placeholders):
 * <pre>
 *   CRIMESCAN_BASE_URL=https://prod.crimescan.ai
 *   CRIMESCAN_AUTH_TOKEN=&lt;secret; never in source&gt;
 *   CRIMESCAN_CIN_PATH=/v1/api/cin-verification
 * </pre>
 *
 * <p><b>Authorization header format (confirmed against CrimeScan account
 * documentation):</b> {@code Authorization: <token>} — RAW token value, NOT
 * {@code Bearer}. Header name {@code Authorization}; body
 * {@code Content-Type: application/json}. Token is server-side only.
 *
 * <p>Not required at startup: if no token is configured, CIN verification
 * returns {@code UNAVAILABLE} (never verified); app still starts; token never
 * leaked. No automatic retry (provider may charge per call).
 */
@ConfigurationProperties(prefix = "rttmt.crimescan")
public class CrimeScanProperties {

    /** CrimeScan base URL. Env {@code CRIMESCAN_BASE_URL}. */
    private String baseUrl = "https://prod.crimescan.ai";

    /** CrimeScan auth token. Secret; from environment; never logged/returned. Env {@code CRIMESCAN_AUTH_TOKEN}. */
    private String authToken = "";

    /** CIN verification path. Env {@code CRIMESCAN_CIN_PATH}. */
    private String cinPath = "/v1/api/cin-verification";

    /** GSTIN verification path. Env {@code CRIMESCAN_GSTIN_PATH}. */
    private String gstinPath = "/v1/api/gstin-verification";

    /** Penny Drop bank verification path. Env {@code CRIMESCAN_BANK_VERIFICATION_PATH}. */
    private String bankVerificationPath = "/v1/api/bank_verification_penny_drop";

    /** HTTP connect timeout. */
    private Duration connectTimeout = Duration.ofSeconds(5);

    /** HTTP read/response timeout. */
    private Duration readTimeout = Duration.ofSeconds(10);

    public String getBaseUrl() {
        return baseUrl;
    }

    public void setBaseUrl(String baseUrl) {
        this.baseUrl = baseUrl;
    }

    public String getAuthToken() {
        return authToken;
    }

    public void setAuthToken(String authToken) {
        this.authToken = authToken;
    }

    public String getGstinPath() { return gstinPath; }

    public void setGstinPath(String gstinPath) { this.gstinPath = gstinPath; }

    public String getBankVerificationPath() { return bankVerificationPath; }

    public void setBankVerificationPath(String bankVerificationPath) { this.bankVerificationPath = bankVerificationPath; }

    public String getCinPath() {
        return cinPath;
    }

    public void setCinPath(String cinPath) {
        this.cinPath = cinPath;
    }

    public Duration getConnectTimeout() {
        return connectTimeout;
    }

    public void setConnectTimeout(Duration connectTimeout) {
        this.connectTimeout = connectTimeout;
    }

    public Duration getReadTimeout() {
        return readTimeout;
    }

    public void setReadTimeout(Duration readTimeout) {
        this.readTimeout = readTimeout;
    }

    /** Whether a non-blank token is configured (never reveals value). */
    public boolean isAuthTokenConfigured() {
        return authToken != null && !authToken.isBlank();
    }

    /** Never include secrets in toString. */
    @Override
    public String toString() {
        return "CrimeScanProperties{baseUrl='" + baseUrl + "', cinPath='" + cinPath
                + "', authToken=***, connectTimeout=" + connectTimeout + ", readTimeout=" + readTimeout + '}';
    }
}
