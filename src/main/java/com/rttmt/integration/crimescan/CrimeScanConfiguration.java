package com.rttmt.integration.crimescan;

import com.rttmt.integration.providers.company.CompanyVerificationProvider;
import com.rttmt.integration.providers.kyc.GstinVerificationProvider;
import com.rttmt.modules.onboarding.bank.BankVerificationProvider;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;

/**
 * CrimeScan-specific configuration. Separated from email/MSG91 configuration
 * ({@code EmailDeliveryConfiguration}) and from common company-verification
 * contracts ({@code com.rttmt.integration.providers.company}).
 *
 * <p>Registers exactly ONE {@link CompanyVerificationProvider} bean
 * ({@link CrimeScanCompanyVerificationProvider}); no duplicate provider beans;
 * no email responsibilities; no security/onboarding change.
 *
 * <p>CrimeScan base URL / endpoint / connect+read timeouts from
 * {@code rttmt.crimescan.*}; production endpoint unchanged; secret token
 * server-side only (env {@code CRIMESCAN_AUTH_TOKEN}); never logged/returned;
 * not required at startup (verification -> UNAVAILABLE when unconfigured); NOT
 * hardcoded; no automatic retry. Reuses existing timeout-configured
 * {@link RestClient} + Jackson conventions. No new business logic; no package
 * restructuring of onboarding.
 */
@Configuration
@EnableConfigurationProperties(CrimeScanProperties.class)
public class CrimeScanConfiguration {

    /** CrimeScan production base URL default (endpoint path unchanged). */
    public static final String DEFAULT_BASE_URL = "https://prod.crimescan.ai";

    /** Separate CrimeScan GSTIN verification provider; NOT mixed into CIN. */
    @Bean
    public GstinVerificationProvider gstinVerificationProvider(CrimeScanProperties crimeScanProperties,
                                                               ObjectMapper objectMapper) {
        RestClient restClient = buildRestClient(crimeScanProperties);
        return new CrimeScanGstinVerificationProvider(restClient, crimeScanProperties, objectMapper);
    }

    /** Separate CrimeScan Penny Drop bank verification provider; NOT mixed into CIN/GSTIN. */
    @Bean
    public BankVerificationProvider bankVerificationProvider(CrimeScanProperties crimeScanProperties,
                                                           ObjectMapper objectMapper) {
        return new CrimeScanBankVerificationProvider(buildRestClient(crimeScanProperties), crimeScanProperties, objectMapper);
    }

    @Bean
    public CompanyVerificationProvider companyVerificationProvider(CrimeScanProperties crimeScanProperties,
                                                                   ObjectMapper objectMapper) {
        return new CrimeScanCompanyVerificationProvider(buildRestClient(crimeScanProperties), crimeScanProperties, objectMapper);
    }

    private static RestClient buildRestClient(CrimeScanProperties crimeScanProperties) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout((int) crimeScanProperties.getConnectTimeout().toMillis());
        requestFactory.setReadTimeout((int) crimeScanProperties.getReadTimeout().toMillis());
        String baseUrl = (crimeScanProperties.getBaseUrl() == null || crimeScanProperties.getBaseUrl().isBlank())
                ? DEFAULT_BASE_URL : crimeScanProperties.getBaseUrl().trim();
        return RestClient.builder().baseUrl(baseUrl).requestFactory(requestFactory).build();
    }
}
