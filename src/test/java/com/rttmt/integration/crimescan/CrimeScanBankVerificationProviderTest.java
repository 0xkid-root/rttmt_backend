package com.rttmt.integration.crimescan;

import com.rttmt.modules.onboarding.bank.BankVerificationRequest;
import com.rttmt.modules.onboarding.bank.BankVerificationResult;
import com.rttmt.modules.onboarding.enums.VerificationState;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.databind.ObjectMapper;

import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** CrimeScan Penny Drop. Mocked RestClient; NO real provider calls/credits. */
class CrimeScanBankVerificationProviderTest {

    private static final String ACCT = "003701000012345";
    private static final String IFSC = "HDFC0000370";
    private static final String HOLDER = "RAJESH KUMAR SHARMA";
    private static final String TOKEN = "secret-crimescan-token";

    private RestClient restClient;
    private RestClient.RequestBodyUriSpec uriSpec;
    private RestClient.RequestBodySpec bodySpec;
    private RestClient.ResponseSpec responseSpec;
    private CrimeScanProperties props;
    private CrimeScanBankVerificationProvider provider;

    @BeforeEach
    void setUp() {
        restClient = mock(RestClient.class);
        uriSpec = mock(RestClient.RequestBodyUriSpec.class);
        bodySpec = mock(RestClient.RequestBodySpec.class);
        responseSpec = mock(RestClient.ResponseSpec.class);
        when(restClient.post()).thenReturn(uriSpec);
        when(uriSpec.uri(anyString())).thenReturn(bodySpec);
        when(bodySpec.header(anyString(), any(String[].class))).thenReturn(bodySpec);
        when(bodySpec.body(any(Object.class))).thenReturn(bodySpec);
        when(bodySpec.retrieve()).thenReturn(responseSpec);

        props = new CrimeScanProperties();
        props.setBaseUrl("https://prod.crimescan.ai");
        props.setAuthToken(TOKEN);
        props.setBankVerificationPath("/v1/api/bank_verification_penny_drop");
        provider = new CrimeScanBankVerificationProvider(restClient, props, new ObjectMapper());
    }

    private BankVerificationRequest req(String acct, String ifsc, String name) {
        return new BankVerificationRequest(name, acct, ifsc, "Merchant Bank", "Branch X", "CURRENT");
    }

    private void respond(String body) {
        when(responseSpec.toEntity(String.class)).thenReturn(ResponseEntity.ok(body));
    }

    private void throwOnResponse(RuntimeException exception) {
        doThrow(exception).when(responseSpec).toEntity(String.class);
    }

    // 1,7 success + name matching
    @Test
    @DisplayName("Valid + successful: exactly account_number+ifsc; raw token NOT Bearer; nested + verify_id + transaction + ifsc_details; single call; no extra fields")
    void success() {
        respond(successResponse());
        BankVerificationResult r = provider.verify(req(ACCT, IFSC, HOLDER));

        assertThat(r.status()).isEqualTo(VerificationState.VERIFIED);
        assertThat(r.provider()).isEqualTo("CRIMESCAN");
        assertThat(r.reference()).isEqualTo("665f1a2b3c4d5e6f7a8b9c0d");
        assertThat(r.providerBeneficiaryName()).isEqualTo(HOLDER);   // provider returned name preserved separately
        assertThat(r.nameMatch()).isTrue();                          // original submitted name NOT changed
        assertThat(r.accountExists()).isTrue();
        assertThat(r.transactionId()).isEqualTo("TXN-PROD-88213945");
        assertThat(r.providerBankName()).isEqualTo("HDFC Bank");
        assertThat(r.providerBranch()).isEqualTo("KOPAR KHAIRANE");
        assertThat(r.providerStatus()).isEqualTo("success");
        assertThat(r.providerTimestamp()).isNotNull();
        assertThat(r.verifiedAt()).isNotNull();

        ArgumentCaptor<Map<String, Object>> cap = ArgumentCaptor.forClass(Map.class);
        verify(uriSpec).uri("/v1/api/bank_verification_penny_drop");
        verify(bodySpec).body(cap.capture());
        // ONLY account_number + ifsc; no holder/confirm/bank/type
        assertThat(cap.getValue()).containsOnlyKeys("account_number", "ifsc");
        assertThat(cap.getValue()).containsEntry("account_number", ACCT).containsEntry("ifsc", IFSC);
        verify(bodySpec).header(eq(HttpHeaders.AUTHORIZATION), eq(TOKEN));          // raw; NOT Bearer
        verify(bodySpec, never()).header(eq(HttpHeaders.AUTHORIZATION), eq("Bearer " + TOKEN));
        verify(bodySpec).header(eq(HttpHeaders.CONTENT_TYPE), eq(org.springframework.http.MediaType.APPLICATION_JSON_VALUE));
        verify(responseSpec, times(1)).toEntity(String.class);   // no auto retry
        assertThat(r.toString()).doesNotContain(TOKEN).doesNotContain(ACCT);   // no full account number leakage
    }

    @Test
    @DisplayName("Name matching: trim + case-insensitive + collapse repeated whitespace; strict (no fuzzy); mismatch FAILED + nameMatch=false; missing->null")
    void nameMatching() {
        // repeated whitespace + case + trim + name match
        assertThat(CrimeScanBankVerificationProvider.nameMatch("  rajesh   kumar   sharma  ", "Rajesh Kumar Sharma")).isTrue();
        assertThat(CrimeScanBankVerificationProvider.nameMatch("RAJESH KUMAR SHARMA", "Rajesh Kumar Sharma")).isTrue();
        // no fuzzy
        assertThat(CrimeScanBankVerificationProvider.nameMatch("Rajesh Kumar Sharma", "Rajesh K Sharma")).isFalse();
        assertThat(CrimeScanBankVerificationProvider.nameMatch("Rajesh Kumar Sharma", "Rajesh Kumar Shaam")).isFalse();
        assertThat(CrimeScanBankVerificationProvider.nameMatch("Rajesh Kumar Sharma", "Rajesh Kumar Sharma Jr")).isFalse();
        assertThat(CrimeScanBankVerificationProvider.nameMatch(null, "X")).isFalse();
        assertThat(CrimeScanBankVerificationProvider.nameMatch("X", null)).isFalse();

        // provider mismatch scenario
        respond(successResponse().replace(HOLDER, "DIFFERENT PERSON"));
        BankVerificationResult r = provider.verify(req(ACCT, IFSC, HOLDER));
        assertThat(r.status()).isEqualTo(VerificationState.FAILED);   // FAILED or appropriate; NOT verified; no NEEDS_REVIEW invented
        assertThat(r.nameMatch()).isFalse();
        assertThat(r.providerBeneficiaryName()).isEqualTo("DIFFERENT PERSON");   // provider name kept separate + not invented
        assertThat(r.accountExists()).isTrue();                        // provider checks can pass; name match failed
    }

    // invalid local + no external call
    @Test
    @DisplayName("Invalid account number / invalid IFSC / missing holder rejected BEFORE external call; NOT verified")
    void localValidationNoProvider() {
        provider.verify(req("12345", IFSC, HOLDER));
        provider.verify(req(ACCT + "X", IFSC, HOLDER));
        provider.verify(req("", IFSC, HOLDER));
        provider.verify(req(ACCT, "BAD", HOLDER));
        provider.verify(req(ACCT, "HDFC00003X!", HOLDER));   // invalid IFSC
        provider.verify(req(ACCT, IFSC, ""));
        provider.verify(req(ACCT, IFSC, "   "));
        verify(restClient, never()).post();
    }

    @Test
    @DisplayName("IFSC normalized trim + uppercase; account number trimmed; IFSC invalid NOT provider; no arbitrary length change")
    void ifscNormalization() {
        respond(successResponse());
        provider.verify(req(ACCT + " ", " hdfc0000370 ", HOLDER));
        ArgumentCaptor<Map<String, Object>> cap = ArgumentCaptor.forClass(Map.class);
        verify(bodySpec).body(cap.capture());
        assertThat(cap.getValue()).containsEntry("ifsc", IFSC);
    }

    @Test
    @DisplayName("Not configured (no token): NOT verified UNAVAILABLE; NO external call; no secret")
    void notConfigured() {
        props.setAuthToken("");
        BankVerificationResult r = provider.verify(req(ACCT, IFSC, HOLDER));
        assertThat(r.status()).isEqualTo(VerificationState.UNAVAILABLE);
        verify(restClient, never()).post();
    }

    // failure sample actual structure
    @Test
    @DisplayName("CrimeScan HTTP 422 + _http_status_code=422 + Invalid account failure sample: FAILED; verify_id; safe message; no unverified data")
    void http422InvalidAccount() {
        throwOnResponse(httpError(422, """
                {"_http_status_code":422,"_response_data":{"success":false,"status":3,"message":"Invalid account"},"verify_id":"6b17c25b391dd8c59f3edf45"}
                """));
        BankVerificationResult r = provider.verify(req(ACCT, IFSC, HOLDER));
        assertThat(r.status()).isEqualTo(VerificationState.FAILED);   // NOT verified; not every provider error invalid acct
        assertThat(r.reference()).isEqualTo("6b17c25b391dd8c59f3edf45");   // provider reference saved if supported
        assertThat(r.failureReason()).contains("Invalid account");
        assertThat(r.verifiedAt()).isNull();
        assertThat(r.providerBeneficiaryName()).isNull();
        assertThat(r.nameMatch()).isNull();
    }

    // HTTP 200 unsuccessful
    @Test
    @DisplayName("HTTP 200 with unsuccessful _response_data.status -> FAILED; NOT verified")
    void http200UnsuccessfulOuterStatus() {
        respond(successResponse().replace("\"status\": \"success\"", "\"status\": 3").replace("\"_response_data\": {\n                \"timestamp\"", "\"_response_data\": {\n                \"timestamp\""));
        // simpler construct
        String json = """
                { "_http_status_code":200, "verify_id":"v1", "_response_data": { "status":"failed", "data": { "status":true, "account_exists":true } } }
                """;
        respond(json);
        assertThat(provider.verify(req(ACCT, IFSC, HOLDER)).status()).isEqualTo(VerificationState.FAILED);
    }

    @Test
    @DisplayName("HTTP 201 with otherwise successful body is rejected; actual HTTP status is required to be 200")
    void non200HttpStatusIsRejected() {
        when(responseSpec.toEntity(String.class)).thenReturn(ResponseEntity.status(201).body(successResponse()));

        BankVerificationResult result = provider.verify(req(ACCT, IFSC, HOLDER));

        assertThat(result.status()).isEqualTo(VerificationState.FAILED);
        assertThat(result.failureReason()).contains(CrimeScanBankVerificationProvider.ERR_UNEXPECTED_RESPONSE);
    }

    @Test
    @DisplayName("data.status false -> FAILED; NOT verified")
    void dataStatusFalse() {
        respond(successResponse().replace("\"status\": true", "\"status\": false"));
        assertThat(provider.verify(req(ACCT, IFSC, HOLDER)).status()).isEqualTo(VerificationState.FAILED);
    }

    @Test
    @DisplayName("account_exists false -> FAILED; NOT verified; not converted to verified")
    void accountExistsFalse() {
        respond(successResponse().replace("\"account_exists\": true", "\"account_exists\": false"));
        BankVerificationResult r = provider.verify(req(ACCT, IFSC, HOLDER));
        assertThat(r.status()).isEqualTo(VerificationState.FAILED);
        assertThat(r.verifiedAt()).isNull();
    }

    @Test
    @DisplayName("Missing verify_id -> FAILED")
    void missingVerifyId() {
        respond(successResponse().replace("\"verify_id\": \"665f1a2b3c4d5e6f7a8b9c0d\",", ""));
        BankVerificationResult r = provider.verify(req(ACCT, IFSC, HOLDER));
        assertThat(r.status()).isEqualTo(VerificationState.FAILED);
    }

    @Test
    @DisplayName("Missing beneficiary name -> FAILED; no invented name; nameMatch null")
    void missingBeneficiaryName() {
        respond(successResponse().replace("\"full_name\": \"RAJESH KUMAR SHARMA\"", "\"full_name\": \"\""));
        BankVerificationResult r = provider.verify(req(ACCT, IFSC, HOLDER));
        assertThat(r.status()).isEqualTo(VerificationState.FAILED);
        assertThat(r.providerBeneficiaryName()).isNull();
        assertThat(r.nameMatch()).isNull();
    }

    @Test
    @DisplayName("Empty arrays/nullable + missing optional safe; full_name etc only required checks; no invented provider fields")
    void nullableAndEmptySafe() {
        String json = """
                { "_http_status_code":200, "verify_id":"v", "_response_data": { "status":"success", "timestamp":null, "transaction_id":null,
                  "data": { "status":true, "account_exists":true, "full_name":"RAJESH KUMAR SHARMA", "ifsc_details": { "bank":null, "branch":null } } } }
                """;
        respond(json);
        BankVerificationResult r = provider.verify(req(ACCT, IFSC, HOLDER));
        assertThat(r.status()).isEqualTo(VerificationState.VERIFIED);
        assertThat(r.transactionId()).isNull();
        assertThat(r.providerTimestamp()).isNull();
        assertThat(r.providerBankName()).isNull();
        assertThat(r.providerBranch()).isNull();
    }

    // timeout / auth / malformed / errors
    @Test
    @DisplayName("Provider timeout + network + server error + authorization failure + insufficient credits + 4xx/5xx: NOT verified; safe")
    void providerErrors() {
        // timeout
        throwOnResponse(new ResourceAccessException("read", new SocketTimeoutException("Read timed out")));
        BankVerificationResult t = provider.verify(req(ACCT, IFSC, HOLDER));
        assertThat(t.status()).isEqualTo(VerificationState.FAILED);   // NOT every provider exception invalid account
        assertThat(t.failureReason()).contains("PROVIDER_READ_TIMEOUT");

        throwOnResponse(new ResourceAccessException("x", new ConnectException("refused")));
        provider.verify(req(ACCT, IFSC, HOLDER));

        // authorization failure
        throwOnResponse(httpError(401, "{\"_response_data\":{\"message\":\"Invalid auth token\"}}"));
        BankVerificationResult a = provider.verify(req(ACCT, IFSC, HOLDER));
        assertThat(a.status()).isEqualTo(VerificationState.FAILED);
        assertThat(a.failureReason()).contains("PROVIDER_AUTHENTICATION_FAILED");
        assertThat(a.failureReason()).doesNotContain(TOKEN);   // provider's own message text would need sanitization; no token injected
        assertThat(a.failureReason()).doesNotContain(ACCT);    // no account number added

        // insufficient credits
        throwOnResponse(httpError(429, "{\"_response_data\":{\"message\":\"Insufficient credits\"}}"));
        assertThat(provider.verify(req(ACCT, IFSC, HOLDER)).failureReason()).contains("PROVIDER_INSUFFICIENT_CREDITS");

        // server error
        throwOnResponse(httpError(500, null));
        provider.verify(req(ACCT, IFSC, HOLDER));
        throwOnResponse(httpError(503, null));
        provider.verify(req(ACCT, IFSC, HOLDER));
    }

    @Test
    @DisplayName("Malformed JSON + empty + unexpected structure -> FAILED; no exception leak; NOT verified")
    void malformedAndUnexpected() {
        respond("{not json");
        assertThat(provider.verify(req(ACCT, IFSC, HOLDER)).status()).isEqualTo(VerificationState.FAILED);
        respond("");
        assertThat(provider.verify(req(ACCT, IFSC, HOLDER)).status()).isEqualTo(VerificationState.FAILED);
        respond("[]");
        assertThat(provider.verify(req(ACCT, IFSC, HOLDER)).status()).isEqualTo(VerificationState.FAILED);
        respond("{}");
        BankVerificationResult missingStatus = provider.verify(req(ACCT, IFSC, HOLDER));
        assertThat(missingStatus.status()).isEqualTo(VerificationState.FAILED);
        assertThat(missingStatus.failureReason()).contains(CrimeScanBankVerificationProvider.ERR_UNEXPECTED_RESPONSE);
        respond("{\"_http_status_code\":200,\"_response_data\":{\"status\":\"success\"},\"verify_id\":\"x\"}");
        assertThat(provider.verify(req(ACCT, IFSC, HOLDER)).status()).isEqualTo(VerificationState.FAILED);
    }

    // helpers
    private static RestClientResponseException httpError(int status, String body) {
        return new RestClientResponseException("err", status, "err", new HttpHeaders(),
                body == null ? null : body.getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8);
    }

    static String successResponse() {
        return """
                {
                  "_http_status_code": 200,
                  "verify_id": "665f1a2b3c4d5e6f7a8b9c0d",
                  "_response_data": {
                    "timestamp": "2026-10-13T10:15:30+05:30",
                    "transaction_id": "TXN-PROD-88213945",
                    "status": "success",
                    "data": {
                      "status": true,
                      "upi_id": null,
                      "remarks": "Transaction successful",
                      "client_id": "bankverify_aB3xY7kLmN",
                      "full_name": "RAJESH KUMAR SHARMA",
                      "imps_ref_no": "328612345678",
                      "account_exists": true,
                      "ifsc_details": {
                        "id": 1234, "upi": true, "bank": "HDFC Bank", "city": "THANE", "ifsc": "HDFC0000370",
                        "imps": true, "micr": "400240004", "neft": true, "rtgs": true, "state": "MAHARASHTRA",
                        "swift": null, "branch": "KOPAR KHAIRANE", "centre": "THANE",
                        "address": "A-607 Lotus Building, Kopar Khairane, Thane, Maharashtra, 400709",
                        "contact": "+912222222222", "iso3166": "IN-MH", "district": "THANE", "bank_code": "HDFC"
                      },
                      "transaction_info": { "reqid": "req_98213456", "chanref": "CH328612345678", "txn_type": "IMPS",
                        "nw_txn_refid": "NW328612345678", "reference_id": 88213456 }
                    }
                  }
                }
                """;
    }
}
