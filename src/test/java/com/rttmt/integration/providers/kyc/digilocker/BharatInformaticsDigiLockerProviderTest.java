package com.rttmt.integration.providers.kyc.digilocker;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;

import java.net.SocketTimeoutException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class BharatInformaticsDigiLockerProviderTest {

    private static final String INITIATE_URL = "http://localhost/prod/digilocker_initiate/v1/";
    private static final String FETCH_URL = "http://localhost/prod/digilocker_fetch/v1/";
    private static final String RESULT_ID = "actual-result-id-123";
    private static final String NAME = "Aditya Vikram Rao";

    private MockRestServiceServer server;
    private BharatInformaticsDigiLockerProvider provider;

    private void provider() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://localhost");
        server = MockRestServiceServer.bindTo(builder).build();
        DigiLockerProperties properties = new DigiLockerProperties();
        properties.setBaseUrl("http://localhost");
        properties.setCustomerId("test-customer");       // test fixture, not real credentials
        properties.setPrivateApiKey("test-key");         // test fixture, not real credentials
        provider = new BharatInformaticsDigiLockerProvider(builder.build(), properties, new ObjectMapper());
    }

    private void headers(org.springframework.test.web.client.ResponseActions actions) {
        actions.andExpect(header("Content-Type", MediaType.APPLICATION_JSON_VALUE))
                .andExpect(header("customer-id", "test-customer"))
                .andExpect(header("private-api-key", "test-key"));
    }

    // 1 successful Initiate
    @Test
    void successfulInitiate() {
        provider();
        var actions = server.expect(requestTo(INITIATE_URL));
        headers(actions);
        actions.andExpect(jsonPath("$.request_id").exists())
                .andExpect(jsonPath("$.result_id").doesNotExist())
                .andRespond(withSuccess("""
                        {
                          "status":"success",
                          "code":200,
                          "message":"success",
                          "data":{
                            "result_id":"actual-result-id-123",
                            "digilocker_url":"https://digilocker.example/authorize"
                          },
                          "meta":{
                            "request_id":"provider-request",
                            "response_id":"provider-response",
                            "completed_at":"2026-12-09T10:15:30Z"
                          }
                        }
                        """, MediaType.APPLICATION_JSON));

        DigiLockerInitiateResponse result = provider.initiate(DigiLockerInitiateRequest.fresh());

        assertThat(result).isNotNull();
        assertThat(result.status()).isEqualTo(DigiLockerStatus.PROVIDER_SUCCESS);
        assertThat(result.resultId()).isEqualTo(RESULT_ID);
        assertThat(result.digilockerUrl()).isEqualTo("https://digilocker.example/authorize");
        assertThat(result.providerRequestId()).isEqualTo("provider-request");
        assertThat(result.providerResponseId()).isEqualTo("provider-response");
        assertThat(result.safeMessage()).doesNotContain("success\"");   // no raw provider body
        server.verify();
    }

    // 2 Initiate HTTP error
    @Test
    void initiateHttpError() {
        provider();
        server.expect(requestTo(INITIATE_URL)).andRespond(withStatus(HttpStatus.BAD_REQUEST));
        DigiLockerInitiateResponse result = provider.initiate(DigiLockerInitiateRequest.fresh());
        assertThat(result).isNotNull();
        assertThat(result.status()).isEqualTo(DigiLockerStatus.FAILED);
        assertThat(result.status()).isNotEqualTo(DigiLockerStatus.PROVIDER_SUCCESS);
        server.verify();
    }

    @Test
    void initiateHttp503ReturnsUnavailable() {
        provider();
        server.expect(requestTo(INITIATE_URL)).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        DigiLockerInitiateResponse result = provider.initiate(DigiLockerInitiateRequest.fresh());
        assertThat(result.status()).isEqualTo(DigiLockerStatus.UNAVAILABLE);
        assertThat(result.status()).isNotEqualTo(DigiLockerStatus.PROVIDER_SUCCESS);
        server.verify();
    }

    @Test
    void initiateHttp429ReturnsUnavailable() {
        provider();
        server.expect(requestTo(INITIATE_URL)).andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));
        DigiLockerInitiateResponse result = provider.initiate(DigiLockerInitiateRequest.fresh());
        assertThat(result.status()).isEqualTo(DigiLockerStatus.UNAVAILABLE);
        server.verify();
    }

    // 3 Initiate timeout
    @Test
    void initiateTimeout() {
        provider();
        server.expect(requestTo(INITIATE_URL)).andRespond(request -> { throw new SocketTimeoutException("simulated timeout"); });
        DigiLockerInitiateResponse result = provider.initiate(DigiLockerInitiateRequest.fresh());
        assertThat(result).isNotNull();
        assertThat(result.status()).isEqualTo(DigiLockerStatus.UNAVAILABLE);
        server.verify();
    }

    // 4 malformed Initiate
    @Test
    void malformedInitiate() {
        provider();
        server.expect(requestTo(INITIATE_URL)).andRespond(withSuccess("{not-json", MediaType.APPLICATION_JSON));
        DigiLockerInitiateResponse result = provider.initiate(DigiLockerInitiateRequest.fresh());
        assertThat(result).isNotNull();
        assertThat(result.status()).isEqualTo(DigiLockerStatus.FAILED);
        server.verify();
    }

    // 5 successful Fetch
    @Test
    void successfulFetch() {
        provider();
        var actions = server.expect(requestTo(FETCH_URL));
        headers(actions);
        actions.andExpect(jsonPath("$.request_id").exists())
                .andExpect(jsonPath("$.result_id").value(RESULT_ID))
                .andRespond(withSuccess("""
                        {
                          "status":"success",
                          "code":200,
                          "message":"success",
                          "data":{
                            "result_id":"actual-result-id-123",
                            "uniqueId":"provider-unique-id",
                            "maskedAdharNumber":"XXXXXXXX9012",
                            "name":"Aditya Vikram Rao",
                            "gender":"M",
                            "dob":"01/01/1990",
                            "careOf":"C/O example",
                            "address":"must not escape",
                            "image":"base64-photo-must-not-escape",
                            "xmlResponse":"<Aadhaar>must not escape</Aadhaar>",
                            "digilockerFiles":["signed-url-must-not-escape"]
                          },
                          "meta":{
                            "request_id":"provider-request",
                            "response_id":"provider-response",
                            "completed_at":"2026-12-09T10:15:30Z"
                          }
                        }
                        """, MediaType.APPLICATION_JSON));

        DigiLockerFetchResponse result = provider.fetch(DigiLockerFetchRequest.fresh(RESULT_ID));

        assertThat(result).isNotNull();
        assertThat(result.status()).isEqualTo(DigiLockerStatus.PROVIDER_SUCCESS); // provider success != name match/verified
        assertThat(result.resultId()).isEqualTo(RESULT_ID);
        assertThat(result.uniqueId()).isEqualTo("provider-unique-id");
        assertThat(result.maskedAdharNumber()).isEqualTo("XXXXXXXX9012");
        assertThat(result.name()).isEqualTo(NAME);
        assertThat(result.providerRequestId()).isEqualTo("provider-request");
        assertThat(result.providerResponseId()).isEqualTo("provider-response");
        assertThat(result.resultId()).isNotEqualTo(result.uniqueId()).isNotEqualTo(result.providerResponseId());
        String safeOutput = result.toString();
        assertThat(safeOutput).doesNotContain("must not escape", "base64-photo", "<Aadhaar>", "signed-url");
        assertThat(safeOutput).doesNotContain("01/01/1990", "C/O example");
        server.verify();
    }

    // 6 Fetch HTTP 202 pending
    @Test
    void fetchPending() {
        provider();
        server.expect(requestTo(FETCH_URL)).andRespond(withStatus(HttpStatus.ACCEPTED)
                .body("""
                        {
                          "status":"pending",
                          "code":202,
                          "message":"DigiLocker flow not yet successful",
                          "response_id":"provider-response-id",
                          "action":"DigiLocker - Fetch v1"
                        }
                        """).contentType(MediaType.APPLICATION_JSON));
        DigiLockerFetchResponse result = provider.fetch(DigiLockerFetchRequest.fresh(RESULT_ID));
        assertPending(result);
        server.verify();
    }

    // 7 repeated pending responses; no tight loop/internal retry + no accidental verified
    @Test
    void repeatedPendingResponses() {
        provider();
        server.expect(requestTo(FETCH_URL)).andRespond(withStatus(HttpStatus.ACCEPTED)
                .body("{\"status\":\"pending\",\"code\":202}").contentType(MediaType.APPLICATION_JSON));
        server.expect(requestTo(FETCH_URL)).andRespond(withStatus(HttpStatus.ACCEPTED)
                .body("{\"status\":\"pending\",\"code\":202}").contentType(MediaType.APPLICATION_JSON));

        DigiLockerFetchResponse first = provider.fetch(DigiLockerFetchRequest.fresh(RESULT_ID));
        DigiLockerFetchResponse second = provider.fetch(DigiLockerFetchRequest.fresh(RESULT_ID));

        assertPending(first);
        assertPending(second);
        server.verify();
    }

    private static void assertPending(DigiLockerFetchResponse result) {
        assertThat(result).isNotNull();
        assertThat(result.status()).isEqualTo(DigiLockerStatus.PENDING);
        assertThat(result.status()).isNotEqualTo(DigiLockerStatus.PROVIDER_SUCCESS);
        assertThat(result.status()).isNotEqualTo(DigiLockerStatus.FAILED); // pending response is not verification failure
        assertThat(result.resultId()).isEqualTo(RESULT_ID);
        assertThat(result.maskedAdharNumber()).isNull();
    }

    // 8 Fetch HTTP error
    @Test
    void fetchHttpError() {
        provider();
        server.expect(requestTo(FETCH_URL)).andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));
        DigiLockerFetchResponse result = provider.fetch(DigiLockerFetchRequest.fresh(RESULT_ID));
        assertThat(result).isNotNull();
        assertThat(result.status()).isEqualTo(DigiLockerStatus.UNAVAILABLE); // HTTP 500 temporary outage
        server.verify();
    }

    @Test
    void fetchRejectedIsFailed() {
        provider();
        server.expect(requestTo(FETCH_URL)).andRespond(withStatus(HttpStatus.BAD_REQUEST));
        DigiLockerFetchResponse result = provider.fetch(DigiLockerFetchRequest.fresh(RESULT_ID));
        assertThat(result.status()).isEqualTo(DigiLockerStatus.FAILED);
        server.verify();
    }

    // 9 Fetch timeout
    @Test
    void fetchTimeout() {
        provider();
        server.expect(requestTo(FETCH_URL)).andRespond(request -> { throw new SocketTimeoutException("simulated timeout"); });
        DigiLockerFetchResponse result = provider.fetch(DigiLockerFetchRequest.fresh(RESULT_ID));
        assertThat(result).isNotNull();
        assertThat(result.status()).isEqualTo(DigiLockerStatus.UNAVAILABLE);
        server.verify();
    }

    // 10 malformed Fetch
    @Test
    void malformedFetch() {
        provider();
        server.expect(requestTo(FETCH_URL)).andRespond(withSuccess("{not-json", MediaType.APPLICATION_JSON));
        DigiLockerFetchResponse result = provider.fetch(DigiLockerFetchRequest.fresh(RESULT_ID));
        assertThat(result).isNotNull();
        assertThat(result.status()).isEqualTo(DigiLockerStatus.FAILED);
        server.verify();
    }

    // 11 missing result_id
    @Test
    void missingResultId() {
        provider();
        DigiLockerFetchResponse result = provider.fetch(null);
        assertThat(result).isNotNull();
        assertThat(result.status()).isEqualTo(DigiLockerStatus.FAILED);
        assertThat(result.safeMessage()).isEqualTo("DIGILOCKER_RESULT_ID_MISSING");
        server.verify();

        provider();
        server.expect(requestTo(INITIATE_URL)).andRespond(withSuccess("""
                {"status":"success","code":200,"data":{"digilocker_url":"https://digilocker.example/authorize"}}
                """, MediaType.APPLICATION_JSON));
        DigiLockerInitiateResponse initiate = provider.initiate(DigiLockerInitiateRequest.fresh());
        assertThat(initiate.status()).isEqualTo(DigiLockerStatus.FAILED);
        assertThat(initiate.resultId()).isNull();
        server.verify();
    }

    // 12 invalid + mismatched result_id
    @Test
    void invalidResultId() {
        provider();
        server.expect(requestTo(FETCH_URL)).andRespond(withSuccess("""
                {"status":"success","code":200,"data":{"result_id":"","name":"Aditya Vikram Rao"}}
                """, MediaType.APPLICATION_JSON));
        DigiLockerFetchResponse result = provider.fetch(DigiLockerFetchRequest.fresh(RESULT_ID));
        assertThat(result.status()).isEqualTo(DigiLockerStatus.FAILED);
        assertThat(result.safeMessage()).isEqualTo("DIGILOCKER_RESULT_ID_INVALID");
        server.verify();
    }

    @Test
    void mismatchedResultId() {
        provider();
        server.expect(requestTo(FETCH_URL)).andRespond(withSuccess("""
                {"status":"success","code":200,"data":{"result_id":"DIFFERENT_RESULT_ID","name":"Aditya Vikram Rao"}}
                """, MediaType.APPLICATION_JSON));
        DigiLockerFetchResponse result = provider.fetch(DigiLockerFetchRequest.fresh(RESULT_ID));
        assertThat(result.status()).isEqualTo(DigiLockerStatus.FAILED);
        assertThat(result.safeMessage()).isEqualTo("DIGILOCKER_RESULT_ID_MISMATCH");
        server.verify();
    }
}
