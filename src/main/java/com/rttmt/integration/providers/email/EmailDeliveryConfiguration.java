package com.rttmt.integration.providers.email;

import com.rttmt.integration.msg91.Msg91EmailProvider;
import com.rttmt.integration.msg91.Msg91Properties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;

import java.util.Arrays;

/**
 * Wires a single {@link EmailProvider} bean, keeping email delivery separate
 * from OTP business logic. Provider switching is configuration-driven via
 * {@code rttmt.mail.provider}.
 *
 * <p><b>Safety rules:</b>
 * <ul>
 *   <li>{@code msg91}: real MSG91 Email API; required fields validated; fails clearly if missing.</li>
 *   <li>{@code development}: registered <i>only</i> when {@code local} profile active;
 *       <b>fails safely</b> if selected outside {@code local}; OTP logged only in {@code local}.</li>
 *   <li>{@code none}/blank: non-sending {@link UnconfiguredEmailProvider}; nothing silently dropped.</li>
 *   <li>unknown provider: startup fails safely.</li>
 *   <li>no global security change; no secrets in source.</li>
 * </ul>
 */
@Configuration
@EnableConfigurationProperties({EmailDeliveryProperties.class, Msg91Properties.class})
public class EmailDeliveryConfiguration {

    public static final String LOCAL_PROFILE = "local";
    public static final String PROVIDER_DEVELOPMENT = "development";
    public static final String PROVIDER_MSG91 = "msg91";
    public static final String PROVIDER_NONE = "none";

    @Bean
    public EmailProvider emailProvider(EmailDeliveryProperties properties,
                                       Msg91Properties msg91Properties,
                                       Environment environment) {
        boolean localProfile = isLocalProfile(environment);
        String provider = properties.getProvider() == null ? "" : properties.getProvider().trim();

        if (provider.isBlank() || PROVIDER_NONE.equalsIgnoreCase(provider)) {
            return new UnconfiguredEmailProvider();
        }

        if (PROVIDER_DEVELOPMENT.equalsIgnoreCase(provider)) {
            if (!localProfile) {
                throw new IllegalStateException(
                        "Email provider 'development' is only allowed in the '" + LOCAL_PROFILE
                                + "' profile. Refusing to start: development email provider "
                                + "must never be selected in a production environment.");
            }
            return new DevelopmentEmailProvider();
        }

        if (PROVIDER_MSG91.equalsIgnoreCase(provider)) {
            msg91Properties.validateRequired(); // fails clearly if required settings missing
            RestClient restClient = buildMsg91RestClient(msg91Properties);
            String fromName = properties.getFromName() != null && !properties.getFromName().isBlank()
                    ? properties.getFromName() : "RTTMT";
            return new Msg91EmailProvider(restClient, msg91Properties, new ObjectMapper(), fromName);
        }

        throw new IllegalStateException("Unknown email provider '" + provider
                + "'. No email provider is configured; refusing to start.");
    }

    private static RestClient buildMsg91RestClient(Msg91Properties props) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout((int) props.getConnectTimeout().toMillis());
        requestFactory.setReadTimeout((int) props.getReadTimeout().toMillis());
        return RestClient.builder()
                .baseUrl(props.getBaseUrl())
                .requestFactory(requestFactory)
                .build();
    }

    /**
     * MSG91 Widget provider (Mobile OTP). Reuses existing {@link Msg91Properties};
     * no separate config class. Not a Spring-managed OTP; merely HTTP communication.
     */
    @Bean
    public com.rttmt.integration.providers.kyc.PanVerificationProvider panVerificationProvider() {
        return new com.rttmt.integration.providers.kyc.UnavailablePanVerificationProvider();
    }

    @Bean
    public com.rttmt.integration.providers.company.CompanyVerificationProvider companyVerificationProvider() {
        return new com.rttmt.integration.providers.company.UnavailableCompanyVerificationProvider();
    }

    @Bean
    public com.rttmt.integration.msg91.Msg91WidgetProvider msg91WidgetProvider(
            Msg91Properties msg91Properties, ObjectMapper objectMapper) {
        return com.rttmt.integration.msg91.Msg91WidgetProvider.create(msg91Properties, objectMapper);
    }

    private static boolean isLocalProfile(Environment environment) {
        return Arrays.stream(environment.getActiveProfiles()).anyMatch(LOCAL_PROFILE::equalsIgnoreCase);
    }
}


