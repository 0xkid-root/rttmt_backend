package com.rttmt.integration.providers.kyc;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;

import java.net.SocketTimeoutException;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class BharatInformaticsPanVerificationProviderTest {

    private static final String PAN = "AAACA7823K";
    private static final String NAME = "Aditya Vikram Rao";
    private static final String URL = "http://localhost/prod/pan_details/v1/";

    private MockRestServiceServer server;
    private BharatInformaticsPanVerificationProvider provider;

    private void provider() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://localhost/prod");
        server = MockRestServiceServer.bindTo(builder).build();
        RestClient restClient = builder.build();
        BharatInformaticsProperties properties = new BharatInformaticsProperties();
        properties.setBaseUrl("http://localhost/prod");
        properties.setPanDetailsPath("/pan_details/v1/");
        properties.setCustomerId("test-customer-id");       // test fixture, not credentials
        properties.setPrivateApiKey("test-private-key");    // test fixture, not credentials
        provider = new BharatInformaticsPanVerificationProvider(restClient, properties, new ObjectMapper());
    }

    private static String response(String returnedPan, String fullName) {
        return """
                {
                  "status": "success",
                  "code": 200,
                  "message": "success",
                  "data": {
                    "pan": "%s",
                    "pan_type": "Individual",
                    "fullname": "%s",
                    "first_name": "Aditya",
                    "middle_name": "Vikram",
                    "last_name": "Rao",
                    "dob": "01/01/1990",
                    "aadhaar_linked": true,
                    "aadhaar": "123456789012",
                    "address": "must not persist",
                    "email": "provider-extra@example.invalid",
                    "mobile": "9999999999"
                  },
                  "meta": {
                    "request_id": "req-123",
                    "response_id": "resp-456",
                    "completed_at": "2026-12-09T10:15:30Z"
                  }
                }
                """.formatted(returnedPan, fullName);
    }

    // 1 successful provider + matching PAN + matching name; extra personal data ignored
    @Test
    void successfulMatchingPanAndName() {
        provider();
        server.expect(requestTo(URL))
                .andExpect(header("Content-Type", MediaType.APPLICATION_JSON_VALUE))
                .andExpect(header("customer-id", "test-customer-id"))
                .andExpect(header("private-api-key", "test-private-key"))
                .andExpect(jsonPath("$.request_id").exists())
                .andExpect(jsonPath("$.pan").value(PAN))
                .andExpect(jsonPath("$.name").doesNotExist())
                .andExpect(jsonPath("$.fullname").doesNotExist())
                .andRespond(withSuccess(response(PAN, NAME), MediaType.APPLICATION_JSON));

        PanVerificationResult result = provider.verifyPan(PAN.toLowerCase(), NAME);

        assertThat(result.status()).isEqualTo(PanVerificationStatus.VERIFIED);
        assertThat(result.panVerifiedName()).isEqualTo(NAME);
        assertThat(result.nameDiscrepancy()).isFalse();
        assertThat(result.providerRequestId()).isEqualTo("req-123");
        assertThat(result.providerResponseId()).isEqualTo("resp-456");
        assertThat(result.verifiedAt()).isEqualTo(Instant.parse("2026-12-09T10:15:30Z"));
        assertThat(result.panType()).isEqualTo("Individual");
        assertThat(result.toString()).doesNotContain(PAN);
        assertThat(result.message()).doesNotContain(PAN);
        server.verify();
    }

    // 2 provider success + name mismatch
    @Test
    void providerSuccessButNameMismatch() {
        provider();
        server.expect(requestTo(URL)).andRespond(withSuccess(response(PAN, "Aditya Vikram Raj"), MediaType.APPLICATION_JSON));
        PanVerificationResult result = provider.verifyPan(PAN, NAME);
        assertThat(result.status()).isEqualTo(PanVerificationStatus.NAME_MISMATCH);
        assertThat(result.status()).isNotEqualTo(PanVerificationStatus.FAILED);
        assertThat(result.panVerifiedName()).isEqualTo("Aditya Vikram Raj");
        assertThat(result.nameDiscrepancy()).isTrue();
        server.verify();
    }

    // 3 provider returns different PAN
    @Test
    void providerReturnsDifferentPan() {
        provider();
        server.expect(requestTo(URL)).andRespond(withSuccess(response("AAACA7823L", NAME), MediaType.APPLICATION_JSON));
        PanVerificationResult result = provider.verifyPan(PAN, NAME);
        assertThat(result.status()).isEqualTo(PanVerificationStatus.FAILED);
        assertThat(result.status()).isNotEqualTo(PanVerificationStatus.VERIFIED);
        assertThat(result.message()).contains("PAN_MISMATCH").doesNotContain(PAN).doesNotContain("AAACA7823L");
        server.verify();
    }

    // 4 provider failure response
    @Test
    void providerFailureResponse() {
        provider();
        server.expect(requestTo(URL)).andRespond(withSuccess(
                "{\"status\":\"failed\",\"code\":400,\"message\":\"full PAN %s leaked\"}".formatted(PAN),
                MediaType.APPLICATION_JSON));
        PanVerificationResult result = provider.verifyPan(PAN, NAME);
        assertThat(result).isNotNull();
        assertThat(result.status()).isEqualTo(PanVerificationStatus.FAILED);
        assertThat(result.panVerifiedName()).isNull();
        assertThat(result.message()).doesNotContain(PAN).doesNotContain("leaked");
        server.verify();
    }

    // 5 provider timeout
    @Test
    void providerTimeout() {
        provider();
        server.expect(requestTo(URL)).andRespond(request -> { throw new SocketTimeoutException("simulated timeout"); });
        PanVerificationResult result = provider.verifyPan(PAN, NAME);
        assertThat(result).isNotNull();
        assertThat(result.status()).isEqualTo(PanVerificationStatus.UNAVAILABLE);
        assertThat(result.message()).contains("PROVIDER_TIMEOUT").doesNotContain(PAN);
        server.verify();
    }

    @Test
    void http503ProviderOutageReturnsUnavailable() {
        provider();
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        PanVerificationResult result = provider.verifyPan(PAN, NAME);
        assertThat(result).isNotNull();
        assertThat(result.status()).isEqualTo(PanVerificationStatus.UNAVAILABLE);
        assertThat(result.message()).contains("PROVIDER_UNAVAILABLE");
        server.verify();
    }

    @Test
    void http429RateLimitReturnsUnavailable() {
        provider();
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));
        PanVerificationResult result = provider.verifyPan(PAN, NAME);
        assertThat(result).isNotNull();
        assertThat(result.status()).isEqualTo(PanVerificationStatus.UNAVAILABLE);
        assertThat(result.message()).contains("PROVIDER_RATE_LIMITED");
        server.verify();
    }

    @Test
    void missingCredentialsReturnsUnavailableWithoutProviderCall() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://localhost/prod");
        MockRestServiceServer mockServer = MockRestServiceServer.bindTo(builder).build();
        BharatInformaticsProperties properties = new BharatInformaticsProperties();
        properties.setCustomerId("");
        properties.setPrivateApiKey("");
        BharatInformaticsPanVerificationProvider unconfigured =
                new BharatInformaticsPanVerificationProvider(builder.build(), properties, new ObjectMapper());

        PanVerificationResult result = unconfigured.verifyPan(PAN, NAME);

        assertThat(result).isNotNull();
        assertThat(result.status()).isEqualTo(PanVerificationStatus.UNAVAILABLE);
        mockServer.verify();
    }

    // 6 malformed response
    @Test
    void malformedResponse() {
        provider();
        server.expect(requestTo(URL)).andRespond(withSuccess("{not-json", MediaType.APPLICATION_JSON));
        PanVerificationResult result = provider.verifyPan(PAN, NAME);
        assertThat(result.status()).isEqualTo(PanVerificationStatus.FAILED);
        assertThat(result.message()).contains("PROVIDER_MALFORMED_RESPONSE");
        server.verify();
    }

    // 7 invalid PAN format; no provider call
    @Test
    void invalidPanFormat() {
        provider();
        PanVerificationResult result = provider.verifyPan("BADPAN", NAME);
        assertThat(result.status()).isEqualTo(PanVerificationStatus.FAILED);
        assertThat(result.message()).contains("INVALID_PAN");
        server.verify();
    }

    @Test
    void nameNormalizationOnlyCaseAndWhitespace() {
        assertThat(BharatInformaticsPanVerificationProvider.nameMatch(" Aditya   Vikram Rao ", "aditya vikram rao")).isTrue();
        assertThat(BharatInformaticsPanVerificationProvider.nameMatch("Aditya Vikram Rao", "Aditya Vikram Raj")).isFalse();
        assertThat(BharatInformaticsPanVerificationProvider.nameMatch("Aditya Vikram Rao", "Aditya Rao Vikram")).isFalse();
        assertThat(BharatInformaticsPanVerificationProvider.nameMatch("Aditya Vikram Rao", "Aditya V. Rao")).isFalse();
        assertThat(BharatInformaticsPanVerificationProvider.nameMatch("Aditya Vikram Rao", "Aditya Vikram Rao Jr")).isFalse();
    }
}
