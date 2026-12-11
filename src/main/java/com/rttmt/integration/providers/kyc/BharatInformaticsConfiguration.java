package com.rttmt.integration.providers.kyc;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;

/**
 * Bharat Information PAN Details v1 Spring wiring. Registers exactly one
 * {@link PanVerificationProvider}; Bharat-specific HTTP client + timeouts +
 * server-side properties remain in integration. MSG91/CrimeScan/OTP configuration
 * is unchanged. Missing credentials result in safe {@code UNAVAILABLE}.
 */
@Configuration
@EnableConfigurationProperties(BharatInformaticsProperties.class)
public class BharatInformaticsConfiguration {

    @Bean
    public PanVerificationProvider panVerificationProvider(
            BharatInformaticsProperties panProperties, ObjectMapper objectMapper) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout((int) panProperties.getConnectTimeout().toMillis());
        requestFactory.setReadTimeout((int) panProperties.getReadTimeout().toMillis());

        String baseUrl = panProperties.getBaseUrl() == null || panProperties.getBaseUrl().isBlank()
                ? "https://api.bharatinformatics.com/prod" : panProperties.getBaseUrl().trim();
        while (baseUrl.endsWith("/") && baseUrl.length() > "https://".length()) {
            baseUrl = baseUrl.substring(0, baseUrl.length() - 1);
        }

        RestClient restClient = RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(requestFactory)
                .build();
        return new BharatInformaticsPanVerificationProvider(restClient, panProperties, objectMapper);
    }
}
