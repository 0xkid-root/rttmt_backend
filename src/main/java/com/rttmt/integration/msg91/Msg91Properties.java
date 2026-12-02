package com.rttmt.integration.msg91;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * MSG91 email configuration, bound from {@code rttmt.mail.msg91.*}.
 *
 * <p><b>Secrets are never hardcoded:</b> {@link #authkey} must be supplied via
 * environment/secret manager (e.g. {@code MSG91_EMAIL_AUTHKEY}); it is never
 * logged, returned, or stored. Use a <b>newly generated</b> MSG91 authkey;
 * previously exposed keys must be rotated.
 */
@ConfigurationProperties(prefix = "rttmt.mail.msg91")
public class Msg91Properties {

    public static final String PROVIDER_MSG91 = "msg91";

    /** MSG91 Email Send API endpoint. */
    private String baseUrl = "https://control.msg91.com/api/v5/email/send";

    /** MSG91 authkey. From environment; never in source control. */
    private String authkey = "";

    /** Verified domain registered with MSG91 (DKIM). */
    private String domain = "";

    /** Verified sender email. */
    private String fromEmail = "";

    /**
     * Actual MSG91 template ID from your account (not the template display name).
     * Must be confirmed against your MSG91 dashboard; never assumed.
     */
    private String templateId = "";

    /**
     * Name of the template variable in your MSG91 template that receives the OTP.
     * Defaults to {@code OTP} (uppercase) to match {@code {{OTP}}}.
     */
    private String templateOtpVariable = "OTP";

    /** HTTP connect timeout. */
    private Duration connectTimeout = Duration.ofSeconds(5);

    /** HTTP read/response timeout. */
    private Duration readTimeout = Duration.ofSeconds(10);

    // ------------------------------ MSG91 Widget (Mobile OTP) ------------------------------

    /** MSG91 Widget API base URL. */
    private String widgetBaseUrl = "https://api.msg91.com/api/v5/widget";

    /** MSG91 Widget ID. Secret; from configuration; never logged/returned. */
    private String widgetId = "";

    /** MSG91 Widget TokenAuth. Secret; from configuration; never logged/returned. */
    private String tokenAuth = "";

    public String getBaseUrl() {
        return baseUrl;
    }

    public void setBaseUrl(String baseUrl) {
        this.baseUrl = baseUrl;
    }

    public String getAuthkey() {
        return authkey;
    }

    public void setAuthkey(String authkey) {
        this.authkey = authkey;
    }

    public String getDomain() {
        return domain;
    }

    public void setDomain(String domain) {
        this.domain = domain;
    }

    public String getFromEmail() {
        return fromEmail;
    }

    public void setFromEmail(String fromEmail) {
        this.fromEmail = fromEmail;
    }

    public String getTemplateId() {
        return templateId;
    }

    public void setTemplateId(String templateId) {
        this.templateId = templateId;
    }

    public String getTemplateOtpVariable() {
        return templateOtpVariable;
    }

    public void setTemplateOtpVariable(String templateOtpVariable) {
        this.templateOtpVariable = templateOtpVariable;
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

    public String getWidgetBaseUrl() {
        return widgetBaseUrl;
    }

    public void setWidgetBaseUrl(String widgetBaseUrl) {
        this.widgetBaseUrl = widgetBaseUrl;
    }

    public String getWidgetId() {
        return widgetId;
    }

    public void setWidgetId(String widgetId) {
        this.widgetId = widgetId;
    }

    public String getTokenAuth() {
        return tokenAuth;
    }

    public void setTokenAuth(String tokenAuth) {
        this.tokenAuth = tokenAuth;
    }

    /** Fail clearly if MSG91 Widget is used but required settings are missing. */
    public void validateWidgetRequired() {
        require(authkey, "rttmt.mail.msg91.authkey");
        require(widgetBaseUrl, "rttmt.mail.msg91.widget-base-url");
        require(widgetId, "rttmt.mail.msg91.widget-id");
        require(tokenAuth, "rttmt.mail.msg91.token-auth");
    }

    /** Never include secrets in toString. */
    @Override
    public String toString() {
        return "Msg91Properties{baseUrl='" + baseUrl + "', domain='" + domain
                + "', fromEmail='" + fromEmail + "', templateId='" + templateId
                + "', templateOtpVariable='" + templateOtpVariable + "', authkey=***, tokenAuth=***, widgetId=***}";
    }

    /** Fail clearly if MSG91 is selected but required settings are missing. */
    public void validateRequired() {
        require(baseUrl, "rttmt.mail.msg91.base-url");
        require(authkey, "rttmt.mail.msg91.authkey (set env MSG91_EMAIL_AUTHKEY)");
        require(domain, "rttmt.mail.msg91.domain");
        require(fromEmail, "rttmt.mail.msg91.from-email");
        require(templateId, "rttmt.mail.msg91.template-id (set env MSG91_EMAIL_TEMPLATE_ID; confirm actual MSG91 template ID)");
    }

    private static void require(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("MSG91 email provider selected but required configuration is missing: " + name);
        }
    }

}


