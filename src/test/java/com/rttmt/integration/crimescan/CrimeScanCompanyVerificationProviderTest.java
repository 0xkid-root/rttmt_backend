package com.rttmt.integration.crimescan;

import com.rttmt.integration.providers.company.CompanyVerificationResult;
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
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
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

/**
 * CrimeScan CIN provider. Mocked RestClient; NO real CrimeScan credits.
 * Conventions mirror Msg91WidgetProviderTest.
 */
class CrimeScanCompanyVerificationProviderTest {

    private static final String VALID_CIN = "U74995RJ2018PTC061055";
    private static final String TOKEN = "secret-crimescan-token-123";

    private RestClient restClient;
    private RestClient.RequestBodyUriSpec uriSpec;
    private RestClient.RequestBodySpec bodySpec;
    private RestClient.ResponseSpec responseSpec;
    private CrimeScanProperties props;
    private CrimeScanCompanyVerificationProvider provider;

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
        props.setCinPath("/v1/api/cin-verification");
        provider = new CrimeScanCompanyVerificationProvider(restClient, props, new ObjectMapper());
    }

    // ------------------------------------------------------- successful response

    @Test
    @DisplayName("1. Successful provider response: full envelope validated; all fields mapped; verify_id captured; NOT simulated")
    void successfulResponse() {
        when(responseSpec.body(String.class)).thenReturn(successfulCrimeScanResponse());

        CompanyVerificationResult r = provider.verifyCin(VALID_CIN, "PRIVATE_LIMITED");

        assertThat(r.verified()).isTrue();
        assertThat(r.isSimulated()).isFalse();
        assertThat(r.status()).isEqualTo("VERIFIED");
        assertThat(r.provider()).isEqualTo("CRIMESCAN");
        assertThat(r.identifier()).isEqualTo(VALID_CIN);
        assertThat(r.verificationReference()).isEqualTo("6b128f10bed7acd26591bb7d");
        assertThat(r.legalEntityName()).isEqualTo("ZUCOL SERVICES PRIVATE LIMITED");
        assertThat(r.incorporationDate()).isEqualTo(LocalDate.of(2018, 4, 27));
        assertThat(r.companyStatus()).isEqualTo("Active");      // operational; separate from verification
        assertThat(r.entityType()).isEqualTo("COMPANY");        // provider entity_type
        assertThat(r.panNumber()).isNull();                     // not invented
        assertThat(r.message()).isNull();

        CompanyVerificationResult.ProviderCompanyData p = r.providerCompanyData();
        assertThat(p).isNotNull();
        assertThat(p.cin()).isEqualTo(VALID_CIN);
        assertThat(p.companyName()).isEqualTo("ZUCOL SERVICES PRIVATE LIMITED");
        assertThat(p.registrationNumber()).isEqualTo("61055");
        assertThat(p.companyCategory()).isEqualTo("Company limited by shares");
        assertThat(p.classOfCompany()).isEqualTo("Private Company");
        assertThat(p.companySubCategory()).isEqualTo("Indian Non-Government Company");
        assertThat(p.companyEmail()).isEqualTo("SONU.RAIKWAR@ZUCOL.IN");
        assertThat(p.registeredAddress()).contains("SIGNATURE TOWER");
        assertThat(p.companyStatus()).isEqualTo("Active");
        assertThat(p.incorporationDate()).isEqualTo(LocalDate.of(2018, 4, 27));
        assertThat(p.lastBalanceSheetDate()).isEqualTo(LocalDate.of(2025, 3, 31));
        assertThat(p.lastAgmDate()).isEqualTo(LocalDate.of(2025, 9, 30));
        assertThat(p.authorisedCapital()).isEqualTo("₹100,000");
        assertThat(p.paidUpCapital()).isEqualTo("₹100,000");
        assertThat(p.industry()).isEqualTo("Other Business Activities");
        assertThat(p.entityType()).isEqualTo("COMPANY");

        // directors
        assertThat(r.directors()).hasSize(5);
        CompanyVerificationResult.DirectorInfo d0 = r.directors().get(0);
        assertThat(d0.fullName()).isEqualTo("ANKUSH TAMBI");
        assertThat(d0.dinNumber()).isEqualTo("05308201");
        assertThat(d0.designation()).isEqualTo("Director");
        assertThat(d0.appointmentDate()).isEqualTo(LocalDate.of(2018, 4, 27));
        assertThat(d0.disqualified1642()).isEqualTo("No");
        assertThat(d0.dinDeactivated()).isEqualTo("No");
        assertThat(d0.directorStatus()).isNull();      // CrimeScan sends no director_status; not invented
        assertThat(d0.source()).isEqualTo("CRIMESCAN");

        // request: exact contract + RAW Authorization token (NOT Bearer); Content-Type; single call; no retry
        ArgumentCaptor<Map<String, Object>> bodyCaptor = ArgumentCaptor.forClass(Map.class);
        verify(uriSpec).uri("/v1/api/cin-verification");
        verify(bodySpec).body(bodyCaptor.capture());
        assertThat(bodyCaptor.getValue()).containsOnlyKeys("cin_number").containsEntry("cin_number", VALID_CIN);
        verify(bodySpec).header(eq(HttpHeaders.AUTHORIZATION), eq(TOKEN));
        verify(bodySpec, never()).header(eq(HttpHeaders.AUTHORIZATION), eq("Bearer " + TOKEN));
        verify(bodySpec).header(eq(HttpHeaders.CONTENT_TYPE), eq(org.springframework.http.MediaType.APPLICATION_JSON_VALUE));
        verify(responseSpec, times(1)).body(String.class);   // no automatic retry
        // token never surfaced in result
        assertThat(r.toString()).doesNotContain(TOKEN);
    }

    // ------------------------------------------------------- invalid CIN (no external call)

    @Test
    @DisplayName("2. Invalid CIN rejected BEFORE external call; NOT verified")
    void invalidCinNoExternalCall() {
        for (String bad : new String[]{null, "", "   ", "BADCIN", "U74995RJ2018PTC06105", "U74995RJ2018PTC0610555",
                "U74995RJ2018PTC06105X", "AAJ-8491", "123456789012345678901"}) {
            CompanyVerificationResult r = provider.verifyCin(bad, "PRIVATE_LIMITED");
            assertThat(r.verified()).as("CIN=%s", bad).isFalse();
            assertThat(r.status()).isEqualTo("FAILED");
            assertThat(r.message()).startsWith(CrimeScanCompanyVerificationProvider.ERR_INVALID_CIN);
        }
        verify(restClient, never()).post();   // no provider call with empty/malformed CIN
    }

    @Test
    @DisplayName("CIN normalized (trim + uppercase) before validation + request")
    void cinNormalized() {
        when(responseSpec.body(String.class)).thenReturn(successfulCrimeScanResponse());
        CompanyVerificationResult r = provider.verifyCin("  u74995rj2018ptc061055  ", "PRIVATE_LIMITED");
        assertThat(r.verified()).isTrue();
        ArgumentCaptor<Map<String, Object>> cap = ArgumentCaptor.forClass(Map.class);
        verify(bodySpec).body(cap.capture());
        assertThat(cap.getValue()).containsEntry("cin_number", VALID_CIN);
    }

    @Test
    @DisplayName("Not configured (no token): NOT verified UNAVAILABLE; NO external call; no secret")
    void notConfigured() {
        props.setAuthToken("");
        CompanyVerificationResult r = provider.verifyCin(VALID_CIN, "PRIVATE_LIMITED");
        assertThat(r.verified()).isFalse();
        assertThat(r.status()).isEqualTo("UNAVAILABLE");
        verify(restClient, never()).post();
    }

    // ------------------------------------------------------- provider authentication failure

    @Test
    @DisplayName("3. Provider authentication failure (401 invalid/expired token): NOT verified; token not leaked")
    void providerAuthFailure() {
        doThrow(httpError(401, "Unauthorized", "{\"error\":\"invalid auth token\"}")).when(responseSpec).body(String.class);
        CompanyVerificationResult r = provider.verifyCin(VALID_CIN, "PRIVATE_LIMITED");
        assertThat(r.verified()).isFalse();
        assertThat(r.status()).isEqualTo("FAILED");
        assertThat(r.message()).startsWith(CrimeScanCompanyVerificationProvider.ERR_PROVIDER_AUTHENTICATION_FAILED);
        assertThat(r.toString()).doesNotContain(TOKEN);
        assertThat(r.message()).doesNotContain(TOKEN);
    }

    @Test
    @DisplayName("Provider access denied (403): NOT verified")
    void providerAccessDenied() {
        doThrow(httpError(403, "Forbidden", null)).when(responseSpec).body(String.class);
        assertThat(provider.verifyCin(VALID_CIN, "PRIVATE_LIMITED").verified()).isFalse();
    }

    // ------------------------------------------------------- provider error response

    @Test
    @DisplayName("4. Provider error response (400/404/429/500/503 + insufficient credits): NOT verified; safe codes")
    void providerErrorResponses() {
        doThrow(httpError(400, "Bad Request", null)).when(responseSpec).body(String.class);
        assertThat(code(provider.verifyCin(VALID_CIN, "X"))).isEqualTo(CrimeScanCompanyVerificationProvider.ERR_PROVIDER_BAD_REQUEST);

        doThrow(httpError(404, "Not Found", null)).when(responseSpec).body(String.class);
        assertThat(code(provider.verifyCin(VALID_CIN, "X"))).isEqualTo(CrimeScanCompanyVerificationProvider.ERR_CIN_NOT_FOUND);

        doThrow(httpError(429, "Too Many Requests", null)).when(responseSpec).body(String.class);
        assertThat(code(provider.verifyCin(VALID_CIN, "X"))).isEqualTo(CrimeScanCompanyVerificationProvider.ERR_PROVIDER_RATE_LIMITED);

        doThrow(httpError(500, "Internal Server Error", null)).when(responseSpec).body(String.class);
        assertThat(code(provider.verifyCin(VALID_CIN, "X"))).isEqualTo(CrimeScanCompanyVerificationProvider.ERR_PROVIDER_ERROR);

        doThrow(httpError(503, "Service Unavailable", null)).when(responseSpec).body(String.class);
        assertThat(code(provider.verifyCin(VALID_CIN, "X"))).isEqualTo(CrimeScanCompanyVerificationProvider.ERR_PROVIDER_UNAVAILABLE);

        // insufficient provider credits if reported
        doThrow(httpError(429, "Too Many Requests", "{\"error\":\"Insufficient credits\"}")).when(responseSpec).body(String.class);
        CompanyVerificationResult r = provider.verifyCin(VALID_CIN, "X");
        assertThat(r.verified()).isFalse();
        assertThat(code(r)).isEqualTo(CrimeScanCompanyVerificationProvider.ERR_PROVIDER_INSUFFICIENT_CREDITS);
        assertThat(r.message()).doesNotContain("Insufficient credits").doesNotContain(TOKEN); // raw provider body not echoed
    }

    @Test
    @DisplayName("Envelope _http_status_code != 200 -> NOT verified even on HTTP 200")
    void envelopeHttpStatusNot200() {
        when(responseSpec.body(String.class)).thenReturn(
                "{\"_http_status_code\":401,\"_response_data\":{\"details\":{}},\"verify_id\":\"x\"}");
        assertThat(provider.verifyCin(VALID_CIN, "X").verified()).isFalse();
    }

    // ------------------------------------------------------- timeout / network failure

    @Test
    @DisplayName("5. Timeout / network failure: NOT verified; safe message; no retry")
    void timeoutAndNetwork() {
        // read timeout
        doThrow(new ResourceAccessException("read", new SocketTimeoutException("Read timed out"))).when(responseSpec).body(String.class);
        CompanyVerificationResult read = provider.verifyCin(VALID_CIN, "X");
        assertThat(read.verified()).isFalse();
        assertThat(code(read)).isEqualTo(CrimeScanCompanyVerificationProvider.ERR_READ_TIMEOUT);

        // connect timeout
        doThrow(new ResourceAccessException("connect", new SocketTimeoutException("connect timed out"))).when(responseSpec).body(String.class);
        assertThat(code(provider.verifyCin(VALID_CIN, "X"))).isEqualTo(CrimeScanCompanyVerificationProvider.ERR_CONNECT_TIMEOUT);

        // connect refused
        doThrow(new ResourceAccessException("x", new ConnectException("Connection refused"))).when(responseSpec).body(String.class);
        assertThat(code(provider.verifyCin(VALID_CIN, "X"))).isEqualTo(CrimeScanCompanyVerificationProvider.ERR_CONNECT_TIMEOUT);

        // network failure
        doThrow(new ResourceAccessException("x", new UnknownHostException("prod.crimescan.ai"))).when(responseSpec).body(String.class);
        CompanyVerificationResult net = provider.verifyCin(VALID_CIN, "X");
        assertThat(net.verified()).isFalse();
        assertThat(code(net)).isEqualTo(CrimeScanCompanyVerificationProvider.ERR_NETWORK_FAILURE);

        // no automatic retry on failed request; explicit retry possible afterwards (caller re-invokes)
        verify(responseSpec, times(4)).body(String.class);
    }

    @Test
    @DisplayName("Retry after a failed request: previous failure doesn't poison; subsequent success verified")
    void retryAfterFailedRequest() {
        when(responseSpec.body(String.class))
                .thenThrow(httpError(503, "Service Unavailable", null))
                .thenReturn(successfulCrimeScanResponse());
        assertThat(provider.verifyCin(VALID_CIN, "X").verified()).isFalse();   // attempt 1 fails
        assertThat(provider.verifyCin(VALID_CIN, "X").verified()).isTrue();    // explicit retry succeeds
    }

    // ------------------------------------------------------- malformed JSON / envelope

    @Test
    @DisplayName("6. Malformed provider JSON: NOT verified; no exception leak")
    void malformedJson() {
        when(responseSpec.body(String.class)).thenReturn("{not json");
        CompanyVerificationResult r = provider.verifyCin(VALID_CIN, "X");
        assertThat(r.verified()).isFalse();
        assertThat(code(r)).isEqualTo(CrimeScanCompanyVerificationProvider.ERR_MALFORMED_RESPONSE);

        when(responseSpec.body(String.class)).thenReturn("");
        assertThat(provider.verifyCin(VALID_CIN, "X").verified()).isFalse();

        when(responseSpec.body(String.class)).thenReturn("[]");   // not object
        assertThat(provider.verifyCin(VALID_CIN, "X").verified()).isFalse();

        when(responseSpec.body(String.class)).thenReturn(null);
        assertThat(provider.verifyCin(VALID_CIN, "X").verified()).isFalse();
    }

    @Test
    @DisplayName("7. Missing _response_data: NOT verified")
    void missingResponseData() {
        when(responseSpec.body(String.class)).thenReturn("{\"_http_status_code\":200,\"verify_id\":\"x\"}");
        CompanyVerificationResult r = provider.verifyCin(VALID_CIN, "X");
        assertThat(r.verified()).isFalse();
        assertThat(code(r)).isEqualTo(CrimeScanCompanyVerificationProvider.ERR_MISSING_RESPONSE_DATA);
    }

    @Test
    @DisplayName("8. Missing details: NOT verified")
    void missingDetails() {
        when(responseSpec.body(String.class)).thenReturn("{\"_http_status_code\":200,\"_response_data\":{},\"verify_id\":\"x\"}");
        CompanyVerificationResult r = provider.verifyCin(VALID_CIN, "X");
        assertThat(r.verified()).isFalse();
        assertThat(code(r)).isEqualTo(CrimeScanCompanyVerificationProvider.ERR_MISSING_DETAILS);
    }

    @Test
    @DisplayName("Missing verify_id: NOT verified")
    void missingVerifyId() {
        when(responseSpec.body(String.class)).thenReturn(
                successfulCrimeScanResponse().replace("\"verify_id\": \"6b128f10bed7acd26591bb7d\"", "\"verify_id\": \"\""));
        assertThat(provider.verifyCin(VALID_CIN, "X").verified()).isFalse();
    }

    @Test
    @DisplayName("9. CIN mismatch: NOT verified")
    void cinMismatch() {
        when(responseSpec.body(String.class)).thenReturn(successfulCrimeScanResponse().replace(VALID_CIN, "U72900MH2021PTC358912"));
        CompanyVerificationResult r = provider.verifyCin(VALID_CIN, "X");
        assertThat(r.verified()).isFalse();
        assertThat(code(r)).isEqualTo(CrimeScanCompanyVerificationProvider.ERR_CIN_MISMATCH);
    }

    @Test
    @DisplayName("Missing company name / CIN in details: NOT verified (malformed company data)")
    void malformedCompanyData() {
        when(responseSpec.body(String.class)).thenReturn(
                successfulCrimeScanResponse().replace("\"company_name\": \"ZUCOL SERVICES PRIVATE LIMITED\"", "\"company_name\": \"\""));
        assertThat(provider.verifyCin(VALID_CIN, "X").verified()).isFalse();
    }

    // ------------------------------------------------------- empty directors + null director fields

    @Test
    @DisplayName("10. Empty directors array: still verified; no director invented")
    void emptyDirectors() {
        when(responseSpec.body(String.class)).thenReturn(
                successfulCrimeScanResponse().replaceAll("(?s)\"directors\": \\[.*?\\]", "\"directors\": []"));
        CompanyVerificationResult r = provider.verifyCin(VALID_CIN, "X");
        assertThat(r.verified()).isTrue();
        assertThat(r.directors()).isEmpty();
    }

    @Test
    @DisplayName("Missing directors field: verified; no directors; not converted to false/\"No\"")
    void missingDirectors() {
        when(responseSpec.body(String.class)).thenReturn(
                successfulCrimeScanResponse().replaceAll("(?s),\\s*\"directors\": \\[.*?\\]", ""));
        CompanyVerificationResult r = provider.verifyCin(VALID_CIN, "X");
        assertThat(r.verified()).isTrue();
        assertThat(r.directors()).isEmpty();
    }

    @Test
    @DisplayName("13. Null director fields: null-safe; NOT converted to false/\"No\"; blank DIN -> null")
    void nullDirectorFields() {
        String json = """
                {
                  "_http_status_code": 200,
                  "_response_data": { "details": {
                    "company_name": "X PRIVATE LIMITED",
                    "cin": "%s",
                    "directors": [
                      { "director_name": "ONLY NAME" },
                      { "director_name": null, "director_din": null, "designation": null, "appointment_date": null,
                        "disqualified_164_2": null, "din_deactivated": null },
                      { "director_name": "BAD DATE", "appointment_date": "not-a-date", "director_din": "  " },
                      { "director_name": "MISSING FIELDS", "director_din": "12345678", "disqualified_164_2": "Yes", "din_deactivated": "No" }
                    ]
                  } },
                  "verify_id": "v1"
                }
                """.formatted(VALID_CIN);
        when(responseSpec.body(String.class)).thenReturn(json);

        CompanyVerificationResult r = provider.verifyCin(VALID_CIN, "X");

        assertThat(r.verified()).isTrue();
        assertThat(r.directors()).hasSize(3); // null-name entry skipped; never fabricated
        CompanyVerificationResult.DirectorInfo onlyName = r.directors().get(0);
        assertThat(onlyName.fullName()).isEqualTo("ONLY NAME");
        assertThat(onlyName.dinNumber()).isNull();
        assertThat(onlyName.designation()).isNull();
        assertThat(onlyName.appointmentDate()).isNull();
        assertThat(onlyName.disqualified1642()).isNull();   // NOT false/"No"
        assertThat(onlyName.dinDeactivated()).isNull();     // NOT false/"No"

        CompanyVerificationResult.DirectorInfo badDate = r.directors().get(1);
        assertThat(badDate.appointmentDate()).isNull();     // invalid date -> null
        assertThat(badDate.dinNumber()).isNull();           // blank -> null

        CompanyVerificationResult.DirectorInfo missingFields = r.directors().get(2);
        assertThat(missingFields.dinNumber()).isEqualTo("12345678");
        assertThat(missingFields.disqualified1642()).isEqualTo("Yes"); // raw preserved
        assertThat(missingFields.dinDeactivated()).isEqualTo("No");    // raw preserved; missing would be null
    }

    // ------------------------------------------------------- date parsing

    @Test
    @DisplayName("14. Date parsing: explicit dd-MM-yyyy; Locale.ROOT; strict; missing/invalid/null -> null; no system locale")
    void dateParsing() {
        assertThat(CrimeScanCompanyVerificationProvider.parseProviderDate("27-04-2018")).isEqualTo(LocalDate.of(2018, 4, 27));
        assertThat(CrimeScanCompanyVerificationProvider.parseProviderDate("31-03-2025")).isEqualTo(LocalDate.of(2025, 3, 31));
        assertThat(CrimeScanCompanyVerificationProvider.parseProviderDate("30-09-2026")).isEqualTo(LocalDate.of(2026, 9, 30));
        // leap year
        assertThat(CrimeScanCompanyVerificationProvider.parseProviderDate("29-02-2024")).isEqualTo(LocalDate.of(2024, 2, 29));
        assertThat(CrimeScanCompanyVerificationProvider.parseProviderDate("29-02-2023")).isNull();   // invalid (not leap)
        // strict: no lenient day/month
        assertThat(CrimeScanCompanyVerificationProvider.parseProviderDate("32-01-2020")).isNull();
        assertThat(CrimeScanCompanyVerificationProvider.parseProviderDate("01-13-2020")).isNull();
        assertThat(CrimeScanCompanyVerificationProvider.parseProviderDate("1-4-2018")).isNull();     // must be dd-MM-yyyy padded
        // NOT ISO yyyy-MM-dd (provider contract is dd-MM-yyyy)
        assertThat(CrimeScanCompanyVerificationProvider.parseProviderDate("2018-04-27")).isNull();
        // missing / null / blank / invalid
        assertThat(CrimeScanCompanyVerificationProvider.parseProviderDate(null)).isNull();
        assertThat(CrimeScanCompanyVerificationProvider.parseProviderDate("")).isNull();
        assertThat(CrimeScanCompanyVerificationProvider.parseProviderDate("   ")).isNull();
        assertThat(CrimeScanCompanyVerificationProvider.parseProviderDate("not-a-date")).isNull();
        assertThat(CrimeScanCompanyVerificationProvider.parseProviderDate("27/04/2018")).isNull();
    }

    // ------------------------------------------------------- helpers

    private static String code(CompanyVerificationResult r) {
        return r.message() == null ? null : r.message().split(":", 2)[0];
    }

    private static RestClientResponseException httpError(int status, String text, String body) {
        return new RestClientResponseException(text, status, text, new HttpHeaders(),
                body == null ? null : body.getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8);
    }

    static String successfulCrimeScanResponse() {
        return """
                {
                  "_http_status_code": 200,
                  "_response_data": {
                    "details": {
                      "company_name": "ZUCOL SERVICES PRIVATE LIMITED",
                      "cin": "U74995RJ2018PTC061055",
                      "registration_number": "61055",
                      "company_category": "Company limited by shares",
                      "class_of_company": "Private Company",
                      "company_sub_category": "Indian Non-Government Company",
                      "email_id": "SONU.RAIKWAR@ZUCOL.IN",
                      "registered_address": "UNIT NO.106, 1ST F, SIGNATURE TOWER, DC-2,, Gandhi Nagar (Jaipur), Jaipur, Rajasthan 302015, India",
                      "company_status": "Active",
                      "date_of_incorporation": "27-04-2018",
                      "last_bs_date": "31-03-2025",
                      "last_agm_date": "30-09-2025",
                      "authorised_capital": "₹100,000",
                      "paid_up_capital": "₹100,000",
                      "industry": "Other Business Activities",
                      "directors": [
                        { "director_name": "ANKUSH TAMBI", "director_din": "05308201", "designation": "Director",
                          "appointment_date": "27-04-2018", "disqualified_164_2": "No", "din_deactivated": "No" },
                        { "director_name": "SIDDHARTH JHANWAR", "director_din": "08121204", "designation": "Director",
                          "appointment_date": "30-11-2021", "disqualified_164_2": "No", "din_deactivated": "No" },
                        { "director_name": "ARPIT AERON", "director_din": "08285551", "designation": "Director",
                          "appointment_date": "30-09-2019", "disqualified_164_2": "No", "din_deactivated": "No" },
                        { "director_name": "ANKUR MAHESHWARI", "director_din": "10457742", "designation": "Director",
                          "appointment_date": "14-01-2024", "disqualified_164_2": "No", "din_deactivated": "No" },
                        { "director_name": "BHAUMIK JAIN", "director_din": "11592857", "designation": "Additional Director",
                          "appointment_date": "12-03-2026", "disqualified_164_2": "No", "din_deactivated": "No" }
                      ],
                      "entity_type": "COMPANY"
                    }
                  },
                  "verify_id": "6b128f10bed7acd26591bb7d"
                }
                """;
    }
}
