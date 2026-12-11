package com.rttmt.integration.providers.kyc;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Bharat Information provider configuration. `@ConfigurationProperties`. Secrets
 * server-side only; never logged/returned; no hardcoded credentials. 
 */
@ConfigurationProperties(prefix = "rttmt.bharat-informatics")
public class BharatInformaticsProperties {

    private String baseUrl = "https://api.bharatinformatics.com/prod";
    private String panDetailsPath = "/pan_details/v1/";
    private String customerId = "";
    private String privateApiKey = "";       // sent only as `private-api-key`; never logged/returned
    private Duration connectTimeout = Duration.ofSeconds(5);
    private Duration readTimeout = Duration.ofSeconds(10);

    public String getBaseUrl() { return baseUrl; }
    public void setBaseUrl(String baseUrl) { this.baseUrl = baseUrl; }
    public String getPanDetailsPath() { return panDetailsPath; }
    public void setPanDetailsPath(String panDetailsPath) { this.panDetailsPath = panDetailsPath; }
    public String getCustomerId() { return customerId; }
    public void setCustomerId(String customerId) { this.customerId = customerId; }
    public String getPrivateApiKey() { return privateApiKey; }
    public void setPrivateApiKey(String privateApiKey) { this.privateApiKey = privateApiKey; }
    public Duration getConnectTimeout() { return connectTimeout; }
    public void setConnectTimeout(Duration connectTimeout) { this.connectTimeout = connectTimeout; }
    public Duration getReadTimeout() { return readTimeout; }
    public void setReadTimeout(Duration readTimeout) { this.readTimeout = readTimeout; }

    @Override public String toString() {
        return "BharatInformaticsProperties{baseUrl='" + baseUrl + "', panDetailsPath='" + panDetailsPath
                + "', customerId=***, privateApiKey=***, connectTimeout=" + connectTimeout + ", readTimeout=" + readTimeout + '}';
    }
}
