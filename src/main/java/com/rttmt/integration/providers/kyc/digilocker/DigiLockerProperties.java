package com.rttmt.integration.providers.kyc.digilocker;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/** Dedicated Bharat Information DigiLocker settings; all credentials server-side/environment. */
@ConfigurationProperties(prefix = "rttmt.bharat-informatics.digilocker")
public class DigiLockerProperties {

    private String baseUrl = "https://api.bharatinformatics.com";
    private String initiatePath = "/prod/digilocker_initiate/v1/";
    private String fetchPath = "/prod/digilocker_fetch/v1/";
    private String customerId = "";
    private String privateApiKey = "";
    private Duration connectTimeout = Duration.ofSeconds(10);
    private Duration readTimeout = Duration.ofSeconds(30);
    /** Local short-lived recovery retention for encrypted authorization URL; provider token expiry may be shorter. */
    private Duration authorizationUrlRecoveryTtl = Duration.ofMinutes(5);
    /** Local stale-reservation recovery threshold; NOT a provider retry interval + NOT a maximum attempts setting. */
    private Duration operationReservationTtl = Duration.ofMinutes(5);

    public String getBaseUrl() { return baseUrl; }
    public void setBaseUrl(String baseUrl) { this.baseUrl = baseUrl; }
    public String getInitiatePath() { return initiatePath; }
    public void setInitiatePath(String initiatePath) { this.initiatePath = initiatePath; }
    public String getFetchPath() { return fetchPath; }
    public void setFetchPath(String fetchPath) { this.fetchPath = fetchPath; }
    public String getCustomerId() { return customerId; }
    public void setCustomerId(String customerId) { this.customerId = customerId; }
    public String getPrivateApiKey() { return privateApiKey; }
    public void setPrivateApiKey(String privateApiKey) { this.privateApiKey = privateApiKey; }
    public Duration getConnectTimeout() { return connectTimeout; }
    public void setConnectTimeout(Duration connectTimeout) { this.connectTimeout = connectTimeout; }
    public Duration getReadTimeout() { return readTimeout; }
    public void setReadTimeout(Duration readTimeout) { this.readTimeout = readTimeout; }
    public Duration getAuthorizationUrlRecoveryTtl() { return authorizationUrlRecoveryTtl; }
    public void setAuthorizationUrlRecoveryTtl(Duration authorizationUrlRecoveryTtl) { this.authorizationUrlRecoveryTtl = authorizationUrlRecoveryTtl; }
    public Duration getOperationReservationTtl() { return operationReservationTtl; }
    public void setOperationReservationTtl(Duration operationReservationTtl) { this.operationReservationTtl = operationReservationTtl; }

    @Override
    public String toString() {
        return "DigiLockerProperties{baseUrl='" + baseUrl + "', initiatePath='" + initiatePath
                + "', fetchPath='" + fetchPath + "', customerId=***, privateApiKey=***, connectTimeout="
                + connectTimeout + ", readTimeout=" + readTimeout + ", authorizationUrlRecoveryTtl=" + authorizationUrlRecoveryTtl + '}';
    }
}
