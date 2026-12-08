package com.rttmt.integration.crimescan;

import com.rttmt.integration.providers.kyc.GstinVerificationResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpHeaders;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.databind.ObjectMapper;

import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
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

/** CrimeScan GSTIN provider. Mocked RestClient; NO real CrimeScan credits. Actual nested response contract. */
class CrimeScanGstinVerificationProviderTest {

    private static final String VALID_GSTIN = "09AAVCA3496N1ZM";
    private static final String TOKEN = "secret-crimescan-token-xyz";

    private RestClient restClient;
    private RestClient.RequestBodyUriSpec uriSpec;
    private RestClient.RequestBodySpec bodySpec;
    private RestClient.ResponseSpec responseSpec;
    private CrimeScanProperties props;
    private CrimeScanGstinVerificationProvider provider;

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
        props.setGstinPath("/v1/api/gstin-verification");
        provider = new CrimeScanGstinVerificationProvider(restClient, props, new ObjectMapper());
    }

    // 1. successful GSTIN verification
    @Test
    @DisplayName("1. Successful verification: nested details.details + hsn_details + verify_id parsed; NOT gst-status-based; raw token NOT Bearer; gstin_number exact; no retry")
    void successful() {
        when(responseSpec.body(String.class)).thenReturn(successfulResponse("Active"));

        GstinVerificationResult r = provider.verifyGstin(VALID_GSTIN);

        assertThat(r.verified()).isTrue();
        assertThat(r.isSimulated()).isFalse();
        assertThat(r.status()).isEqualTo("VERIFIED");
        assertThat(r.provider()).isEqualTo("CRIMESCAN");
        assertThat(r.gstin()).isEqualTo(VALID_GSTIN);
        assertThat(r.verificationReference()).isEqualTo("6b13eaa5bed7acd2659bece8");

        GstinVerificationResult.GstinData d = r.gstinData();
        assertThat(d).isNotNull();
        assertThat(d.gstin()).isEqualTo(VALID_GSTIN);
        assertThat(d.legalName()).isEqualTo("AT MOON VENTURES PRIVATE LIMITED");
        assertThat(d.tradeName()).isEqualTo("AT MOON VENTURES PRIVATE LIMITED");
        assertThat(d.gstStatus()).isEqualTo("Active");
        assertThat(d.registrationDate()).isEqualTo(LocalDate.of(2024, 3, 11));   // dd/MM/yyyy
        assertThat(d.cancellationDate()).isNull();                               // "" -> null
        assertThat(d.constitutionOfBusiness()).isEqualTo("Private Limited Company");
        assertThat(d.natureOfBusinessConstitution()).isEqualTo("SPO");
        assertThat(d.taxpayerType()).isEqualTo("Regular");
        assertThat(d.natureOfBusinessActivities()).containsExactly("Supplier of Services");
        assertThat(d.stateJurisdiction()).isEqualTo("State - Uttar Pradesh, Zone - Lucknow II");
        assertThat(d.centralJurisdiction()).isEqualTo("State - CBIC, Zone - LUCKNOW");
        assertThat(d.aadhaarVerificationFlag()).isEqualTo("Yes");
        assertThat(d.aadhaarVerificationDate()).isEqualTo(LocalDate.of(2026, 9, 15)); // 15/09/2026 dd/MM/yyyy
        assertThat(d.ekycVerificationFlag()).isEqualTo("Not Applicable");
        assertThat(d.fieldVisitConducted()).isEqualTo("No");
        assertThat(d.eInvoiceStatus()).isEqualTo("No");
        assertThat(d.compositionRegistration()).isEqualTo("NA");
        assertThat(d.goodsDetails()).isEmpty();
        assertThat(d.serviceDetails()).hasSize(3);
        assertThat(d.serviceDetails().get(0).serviceCode()).isEqualTo("998314");
        assertThat(d.serviceDetails().get(0).description()).isEqualTo("Information technology design and development services");

        // request exact contract + RAW Authorization token (NOT Bearer); Content-Type; single call; no retry
        ArgumentCaptor<Map<String, Object>> cap = ArgumentCaptor.forClass(Map.class);
        verify(uriSpec).uri("/v1/api/gstin-verification");
        verify(bodySpec).body(cap.capture());
        assertThat(cap.getValue()).containsOnlyKeys("gstin_number").containsEntry("gstin_number", VALID_GSTIN);
        verify(bodySpec).header(eq(HttpHeaders.AUTHORIZATION), eq(TOKEN));
        verify(bodySpec, never()).header(eq(HttpHeaders.AUTHORIZATION), eq("Bearer " + TOKEN));
        verify(bodySpec).header(eq(HttpHeaders.CONTENT_TYPE), eq(org.springframework.http.MediaType.APPLICATION_JSON_VALUE));
        verify(responseSpec, times(1)).body(String.class);
        assertThat(r.toString()).doesNotContain(TOKEN);
    }

    // 6 / 7. GST status Active vs Cancelled; verification separate; not converted
    @Test
    @DisplayName("6. GST status Active stored raw; verified independent of gst_status")
    void gstStatusActive() {
        when(responseSpec.body(String.class)).thenReturn(successfulResponse("Active"));
        GstinVerificationResult r = provider.verifyGstin(VALID_GSTIN);
        assertThat(r.verified()).isTrue();
        assertThat(r.gstinData().gstStatus()).isEqualTo("Active");
    }

    @Test
    @DisplayName("7. GST status Cancelled/non-Active still verified if provider valid; raw preserved; NOT converted; NOT requiring Active")
    void gstStatusCancelled() {
        when(responseSpec.body(String.class)).thenReturn(successfulResponse("Cancelled").replace("\"cancellation_date\": \"\"", "\"cancellation_date\": \"11/03/2024\""));
        GstinVerificationResult r = provider.verifyGstin(VALID_GSTIN);
        assertThat(r.verified()).isTrue();                              // verification != gst_status
        assertThat(r.gstinData().gstStatus()).isEqualTo("Cancelled");   // raw; not converted
        assertThat(r.gstinData().cancellationDate()).isEqualTo(LocalDate.of(2024, 3, 11));
    }

    // 2. GSTIN mismatch
    @Test
    @DisplayName("2. GSTIN mismatch: NOT verified")
    void gstinMismatch() {
        when(responseSpec.body(String.class)).thenReturn(successfulResponse("Active").replace(VALID_GSTIN, "27AAVCA3496N1ZO"));
        GstinVerificationResult r = provider.verifyGstin(VALID_GSTIN);
        assertThat(r.verified()).isFalse();
        assertThat(code(r)).isEqualTo(CrimeScanGstinVerificationProvider.ERR_GSTIN_MISMATCH);
    }

    // 3. invalid GSTIN format (no external call)
    @Test
    @DisplayName("3. Invalid GSTIN format rejected BEFORE external call; NOT verified")
    void invalidGstinNoExternalCall() {
        for (String bad : new String[]{null, "", "   ", "BAD", "09AAVCA3496N1Z", "09AAVCA3496N1ZMM", "AAVCA3496N1ZM1", "09AAVCA3496N0ZM"}) {
            GstinVerificationResult r = provider.verifyGstin(bad);
            assertThat(r.verified()).as("gstin=%s", bad).isFalse();
            assertThat(r.status()).isEqualTo("FAILED");
            assertThat(r.message()).startsWith(CrimeScanGstinVerificationProvider.ERR_INVALID_GSTIN);
        }
        verify(restClient, never()).post();
    }

    @Test
    @DisplayName("GSTIN normalized trim + uppercase before validation + request")
    void gstinNormalized() {
        when(responseSpec.body(String.class)).thenReturn(successfulResponse("Active"));
        provider.verifyGstin("  09aavca3496n1zm  ");
        ArgumentCaptor<Map<String, Object>> cap = ArgumentCaptor.forClass(Map.class);
        verify(bodySpec).body(cap.capture());
        assertThat(cap.getValue()).containsEntry("gstin_number", VALID_GSTIN);
    }

    // 4. missing verify_id
    @Test
    @DisplayName("4. Missing verify_id: NOT verified")
    void missingVerifyId() {
        when(responseSpec.body(String.class)).thenReturn(successfulResponse("Active").replace("\"verify_id\": \"6b13eaa5bed7acd2659bece8\"", "\"verify_id\": \"\""));
        assertThat(provider.verifyGstin(VALID_GSTIN).verified()).isFalse();
        when(responseSpec.body(String.class)).thenReturn(successfulResponse("Active").replace("\"6b13eaa5bed7acd2659bece8\"", "null"));
        assertThat(provider.verifyGstin(VALID_GSTIN).verified()).isFalse();
    }

    // 5. missing nested details
    @Test
    @DisplayName("5. Missing details / missing nested details.details: NOT verified")
    void missingNestedDetails() {
        // missing top-level details
        when(responseSpec.body(String.class)).thenReturn("{\"verify_id\":\"v\"}");
        assertThat(provider.verifyGstin(VALID_GSTIN).verified()).isFalse();
        // missing nested details.details
        when(responseSpec.body(String.class)).thenReturn("{\"details\":{\"hsn_details\":{}},\"verify_id\":\"v\"}");
        GstinVerificationResult r = provider.verifyGstin(VALID_GSTIN);
        assertThat(r.verified()).isFalse();
        assertThat(code(r)).isEqualTo(CrimeScanGstinVerificationProvider.ERR_MISSING_NESTED_DETAILS);
    }

    // 8. provider authentication failure
    @Test
    @DisplayName("8. Provider authentication failure (401 invalid/expired token): NOT verified; token not leaked")
    void providerAuthFailure() {
        doThrow(httpError(401, "Unauthorized", "{\"error\":\"invalid auth token\"}")).when(responseSpec).body(String.class);
        GstinVerificationResult r = provider.verifyGstin(VALID_GSTIN);
        assertThat(r.verified()).isFalse();
        assertThat(code(r)).isEqualTo(CrimeScanGstinVerificationProvider.ERR_PROVIDER_AUTHENTICATION_FAILED);
        assertThat(r.toString()).doesNotContain(TOKEN);
        assertThat(r.message()).doesNotContain(TOKEN);
    }

    // 9. insufficient provider credits
    @Test
    @DisplayName("9. Insufficient provider credits (429 + reported): NOT verified; safe code")
    void insufficientCredits() {
        doThrow(httpError(429, "Too Many Requests", "{\"error\":\"Insufficient credits\"}")).when(responseSpec).body(String.class);
        GstinVerificationResult r = provider.verifyGstin(VALID_GSTIN);
        assertThat(r.verified()).isFalse();
        assertThat(code(r)).isEqualTo(CrimeScanGstinVerificationProvider.ERR_PROVIDER_INSUFFICIENT_CREDITS);
        assertThat(r.message()).doesNotContain("Insufficient credits").doesNotContain(TOKEN);
    }

    // 10. provider timeout
    @Test
    @DisplayName("10. Provider timeout (connect + read): NOT verified; no retry")
    void providerTimeout() {
        doThrow(new ResourceAccessException("read", new SocketTimeoutException("Read timed out"))).when(responseSpec).body(String.class);
        assertThat(code(provider.verifyGstin(VALID_GSTIN))).isEqualTo(CrimeScanGstinVerificationProvider.ERR_READ_TIMEOUT);
        doThrow(new ResourceAccessException("connect", new SocketTimeoutException("connect timed out"))).when(responseSpec).body(String.class);
        assertThat(code(provider.verifyGstin(VALID_GSTIN))).isEqualTo(CrimeScanGstinVerificationProvider.ERR_CONNECT_TIMEOUT);
        doThrow(new ResourceAccessException("x", new ConnectException("refused"))).when(responseSpec).body(String.class);
        assertThat(code(provider.verifyGstin(VALID_GSTIN))).isEqualTo(CrimeScanGstinVerificationProvider.ERR_CONNECT_TIMEOUT);
    }

    // 11. provider server error
    @Test
    @DisplayName("11. Provider 4xx/5xx + 503 + 404 + 400: NOT verified; safe codes; no retry")
    void providerServerError() {
        doThrow(httpError(500, "Internal Server Error", null)).when(responseSpec).body(String.class);
        assertThat(code(provider.verifyGstin(VALID_GSTIN))).isEqualTo(CrimeScanGstinVerificationProvider.ERR_PROVIDER_ERROR);
        doThrow(httpError(503, "Service Unavailable", null)).when(responseSpec).body(String.class);
        assertThat(code(provider.verifyGstin(VALID_GSTIN))).isEqualTo(CrimeScanGstinVerificationProvider.ERR_PROVIDER_UNAVAILABLE);
        doThrow(httpError(404, "Not Found", null)).when(responseSpec).body(String.class);
        assertThat(code(provider.verifyGstin(VALID_GSTIN))).isEqualTo(CrimeScanGstinVerificationProvider.ERR_PROVIDER_NOT_FOUND);
        doThrow(httpError(400, "Bad Request", null)).when(responseSpec).body(String.class);
        assertThat(code(provider.verifyGstin(VALID_GSTIN))).isEqualTo(CrimeScanGstinVerificationProvider.ERR_PROVIDER_BAD_REQUEST);
    }

    // 12. malformed JSON + 13. empty response
    @Test
    @DisplayName("12/13. Malformed JSON + empty response + non-object: NOT verified; no exception leak")
    void malformedJsonAndEmpty() {
        when(responseSpec.body(String.class)).thenReturn("{not json");
        assertThat(provider.verifyGstin(VALID_GSTIN).verified()).isFalse();
        when(responseSpec.body(String.class)).thenReturn("");
        assertThat(provider.verifyGstin(VALID_GSTIN).verified()).isFalse();
        when(responseSpec.body(String.class)).thenReturn(null);
        assertThat(provider.verifyGstin(VALID_GSTIN).verified()).isFalse();
        when(responseSpec.body(String.class)).thenReturn("[]");
        assertThat(provider.verifyGstin(VALID_GSTIN).verified()).isFalse();
    }

    @Test
    @DisplayName("Not configured (no token): NOT verified UNAVAILABLE; NO external call; no secret")
    void notConfigured() {
        props.setAuthToken("");
        GstinVerificationResult r = provider.verifyGstin(VALID_GSTIN);
        assertThat(r.verified()).isFalse();
        assertThat(r.status()).isEqualTo("UNAVAILABLE");
        verify(restClient, never()).post();
    }

    // empty arrays + nullable fields
    @Test
    @DisplayName("Empty arrays + null fields safe; cancellation_date empty->null; missing->null; NOT false/\"No\"/0; no invented")
    void emptyArraysAndNulls() {
        String json = """
                {
                  "details": {
                    "details": {
                      "gstin": "09AAVCA3496N1ZM",
                      "legal_name": null,
                      "trade_name": "",
                      "gst_status": "Active",
                      "registration_date": "not-a-date",
                      "cancellation_date": "",
                      "nature_of_business_activities": [],
                      "aadhaar_verification_flag": null,
                      "ekyc_verification_flag": null,
                      "field_visit_conducted": null,
                      "e_invoice_status": null,
                      "composition_registration": null
                    },
                    "hsn_details": { "goods_details": [], "service_details": [] }
                  },
                  "verify_id": "v"
                }
                """;
        when(responseSpec.body(String.class)).thenReturn(json);
        GstinVerificationResult r = provider.verifyGstin(VALID_GSTIN);
        assertThat(r.verified()).isTrue();
        GstinVerificationResult.GstinData d = r.gstinData();
        assertThat(d.legalName()).isNull();                 // not invented
        assertThat(d.tradeName()).isNull();                 // "" -> null
        assertThat(d.registrationDate()).isNull();          // invalid -> null
        assertThat(d.cancellationDate()).isNull();          // "" -> null
        assertThat(d.natureOfBusinessActivities()).isEmpty();
        assertThat(d.goodsDetails()).isEmpty();
        assertThat(d.serviceDetails()).isEmpty();
        assertThat(d.aadhaarVerificationFlag()).isNull();   // not false/"No"
        assertThat(d.ekycVerificationFlag()).isNull();
        assertThat(d.fieldVisitConducted()).isNull();
        assertThat(d.eInvoiceStatus()).isNull();
        assertThat(d.compositionRegistration()).isNull();
        assertThat(d.aadhaarVerificationDate()).isNull();
    }

    // 14. date parsing dd/MM/yyyy
    @Test
    @DisplayName("14. Date parsing dd/MM/yyyy strict Locale.ROOT; missing/invalid/blank/null -> null; not system locale")
    void dateParsing() {
        assertThat(CrimeScanGstinVerificationProvider.parseProviderDate("11/03/2024")).isEqualTo(LocalDate.of(2024, 3, 11));
        assertThat(CrimeScanGstinVerificationProvider.parseProviderDate("15/09/2026")).isEqualTo(LocalDate.of(2026, 9, 15));
        assertThat(CrimeScanGstinVerificationProvider.parseProviderDate("29/02/2024")).isEqualTo(LocalDate.of(2024, 2, 29));
        assertThat(CrimeScanGstinVerificationProvider.parseProviderDate("29/02/2023")).isNull();
        assertThat(CrimeScanGstinVerificationProvider.parseProviderDate("32/01/2020")).isNull();
        assertThat(CrimeScanGstinVerificationProvider.parseProviderDate("01/13/2020")).isNull();
        assertThat(CrimeScanGstinVerificationProvider.parseProviderDate("2024-03-11")).isNull();   // NOT ISO; contract dd/MM/yyyy
        assertThat(CrimeScanGstinVerificationProvider.parseProviderDate("1/3/2024")).isNull();     // padded required
        assertThat(CrimeScanGstinVerificationProvider.parseProviderDate("")).isNull();
        assertThat(CrimeScanGstinVerificationProvider.parseProviderDate("   ")).isNull();
        assertThat(CrimeScanGstinVerificationProvider.parseProviderDate("not-a-date")).isNull();
        assertThat(CrimeScanGstinVerificationProvider.parseProviderDate(null)).isNull();
    }

    // helpers
    private static String code(GstinVerificationResult r) {
        return r.message() == null ? null : r.message().split(":", 2)[0];
    }

    private static RestClientResponseException httpError(int status, String text, String body) {
        return new RestClientResponseException(text, status, text, new HttpHeaders(),
                body == null ? null : body.getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8);
    }

    static String successfulResponse(String gstStatus) {
        return """
                {
                  "details": {
                    "details": {
                      "nature_of_business_constitution": "SPO",
                      "aadhaar_verification_flag": "Yes",
                      "legal_name": "AT MOON VENTURES PRIVATE LIMITED",
                      "state_jurisdiction": "State - Uttar Pradesh, Zone - Lucknow II",
                      "taxpayer_type": "Regular",
                      "cancellation_date": "",
                      "gstin": "09AAVCA3496N1ZM",
                      "nature_of_business_activities": [ "Supplier of Services" ],
                      "ekyc_verification_flag": "Not Applicable",
                      "composition_registration": "NA",
                      "registration_date": "11/03/2024",
                      "constitution_of_business": "Private Limited Company",
                      "gst_status": "%s",
                      "trade_name": "AT MOON VENTURES PRIVATE LIMITED",
                      "field_visit_conducted": "No",
                      "aadhaar_verification_date": "15/09/2026",
                      "central_jurisdiction": "State - CBIC, Zone - LUCKNOW",
                      "e_invoice_status": "No"
                    },
                    "hsn_details": {
                      "goods_details": [],
                      "service_details": [
                        { "service_code": "998314", "description": "Information technology design and development services" },
                        { "service_code": "998313", "description": "Information technology consulting and support services" },
                        { "service_code": "998319", "description": "Other information technology services nowhere else classified" }
                      ]
                    }
                  },
                  "verify_id": "6b13eaa5bed7acd2659bece8"
                }
                """.formatted(gstStatus);
    }
}
