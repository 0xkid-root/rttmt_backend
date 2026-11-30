package com.rttmt.integration.providers.email;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuration for email delivery, bound from {@code rttmt.mail.*}.
 *
 * <p>No secrets are stored in source code. The development provider contains no
 * credentials; a real provider would read credentials from the environment or a
 * secret manager via this binding.
 */
@ConfigurationProperties(prefix = "rttmt.mail")
public class EmailDeliveryProperties {

    /** Selected provider. {@code development} is only allowed in the {@code local} profile. */
    private String provider = "";

    /** Sender address used for outbound mail, when supported by the provider. */
    private String from = "";

    /** Sender display name used for outbound mail, when supported by the provider. */
    private String fromName = "RTTMT";

    public String getProvider() {
        return provider;
    }

    public void setProvider(String provider) {
        this.provider = provider;
    }

    public String getFrom() {
        return from;
    }

    public void setFrom(String from) {
        this.from = from;
    }

    public String getFromName() {
        return fromName;
    }

    public void setFromName(String fromName) {
        this.fromName = fromName;
    }
}
