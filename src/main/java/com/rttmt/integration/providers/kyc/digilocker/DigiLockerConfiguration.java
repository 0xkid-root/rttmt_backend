package com.rttmt.integration.providers.kyc.digilocker;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;

/** Separate DigiLocker wiring; one provider-neutral `DigiLockerVerificationProvider`. No MSG91/CrimeScan reuse. */
@Configuration
@EnableConfigurationProperties(DigiLockerProperties.class)
public class DigiLockerConfiguration {

    @Bean
    public DigiLockerVerificationProvider digiLockerVerificationProvider(
            DigiLockerProperties properties, ObjectMapper objectMapper) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout((int) properties.getConnectTimeout().toMillis());
        requestFactory.setReadTimeout((int) properties.getReadTimeout().toMillis());

        String baseUrl = properties.getBaseUrl() == null || properties.getBaseUrl().isBlank()
                ? "https://api.bharatinformatics.com" : properties.getBaseUrl().trim();
        while (baseUrl.endsWith("/") && baseUrl.length() > "https://".length()) {
            baseUrl = baseUrl.substring(0, baseUrl.length() - 1);
        }

        RestClient restClient = RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(requestFactory)
                .build();
        return new BharatInformaticsDigiLockerProvider(restClient, properties, objectMapper);
    }
}
