package com.rttmt.integration.crimescan;

import com.rttmt.integration.providers.company.CompanyVerificationProvider;
import com.rttmt.integration.providers.company.CompanyVerificationResult;

import com.rttmt.modules.onboarding.service.validation.CinValidator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Real {@link CompanyVerificationProvider} backed by the <b>CrimeScan CIN
 * Verification API</b>. No duplicate company module; no package restructuring.
 *
 * <p><b>Endpoint:</b> {@code POST {baseUrl}{cinPath}} (default
 * {@code https://prod.crimescan.ai/v1/api/cin-verification}).
 * <br><b>Request body:</b> {@code {"cin_number": "<merchant submitted CIN>"}}.
 * <br><b>Auth (confirmed against CrimeScan account documentation):</b>
 * {@code Authorization: <token>} RAW token, <b>NOT</b> {@code Bearer};
 * {@code Content-Type: application/json}; {@code Accept: application/json}.
 * Token read from secure backend configuration ({@code CRIMESCAN_AUTH_TOKEN} /
 * {@code rttmt.crimescan.auth-token}); <b>never hardcoded, never logged,
 * never returned, never exposed to frontend</b>; server-side only.
 *
 * <p><b>Input safety:</b> CIN validated BEFORE any external call
 * ({@link CinValidator#isValidCinFormat}, 21-char corporate CIN, trim +
 * uppercase); empty/malformed CIN -> NOT verified, NO external call. If no
 * token is configured -> NOT verified ({@code UNAVAILABLE}), NO external call.
 *
 * <p><b>HTTP 200 alone is NOT success.</b> Response envelope validated:
 * JSON object; {@code _http_status_code == 200}; {@code _response_data}
 * object; {@code _response_data.details} object; non-blank {@code verify_id};
 * non-blank returned {@code cin} that <b>matches submitted CIN</b> (trim +
 * case-insensitive); required company data present. Anything missing/malformed
 * -> NOT verified ({@code FAILED}); no invented records.
 *
 * <p><b>Operational status != verification outcome.</b> Provider
 * {@code company_status} (e.g. "Active") is surfaced separately; it never
 * implies verified. No DIN verification is performed or inferred.
 *
 * <p><b>Errors (NOT verified; no token leakage; no raw body echoed; no stack
 * traces):</b> invalid CIN; CIN not found (404); provider auth failure
 * (401); forbidden (403); bad request (400); insufficient provider credits
 * (429 + provider-reported); provider HTTP errors (4xx/5xx incl. 429/503);
 * rate limit (429); connect timeout; read timeout; network failure;
 * malformed JSON; missing {@code _response_data}; missing {@code details};
 * CIN mismatch; malformed company data. Distinct safe error codes in
 * {@code message}; verified never set on failure/uncertainty.
 *
 * <p><b>No automatic retries</b> (CrimeScan may charge per call). Retry is
 * explicit: caller re-invokes; failed attempt is not marked verified; no
 * partial persistence. Only this single provider call is made per request.
 *
 * <p><b>Date parsing:</b> provider dates {@code dd-MM-yyyy}
 * (e.g. {@code 27-04-2018}); explicit {@link DateTimeFormatter} +
 * {@link Locale#ROOT} + {@link ResolverStyle#STRICT}; <b>no system-locale /
 * default parsing</b>; missing/blank/invalid/null -> {@code null} (never
 * fabricated, never throws).
 *
 * <p><b>Security:</b> no sensitive logging (no token, no Authorization
 * header, no raw provider body, no sensitive CINs in logs); only generic
 * safe messages returned. Structured provider data mapped null-safe;
 * missing values NOT converted to false/"No"/0.
 */
public class CrimeScanCompanyVerificationProvider implements CompanyVerificationProvider {

    public static final String PROVIDER_NAME = "CRIMESCAN";

    // safe, stable error codes (no provider internals, no secrets)
    public static final String ERR_INVALID_CIN = "INVALID_CIN";
    public static final String ERR_NOT_CONFIGURED = "PROVIDER_NOT_CONFIGURED";
    public static final String ERR_PROVIDER_AUTHENTICATION_FAILED = "PROVIDER_AUTHENTICATION_FAILED";
    public static final String ERR_PROVIDER_ACCESS_DENIED = "PROVIDER_ACCESS_DENIED";
    public static final String ERR_CIN_NOT_FOUND = "CIN_NOT_FOUND";
    public static final String ERR_PROVIDER_BAD_REQUEST = "PROVIDER_BAD_REQUEST";
    public static final String ERR_PROVIDER_INSUFFICIENT_CREDITS = "PROVIDER_INSUFFICIENT_CREDITS";
    public static final String ERR_PROVIDER_RATE_LIMITED = "PROVIDER_RATE_LIMITED";
    public static final String ERR_PROVIDER_ERROR = "PROVIDER_ERROR";
    public static final String ERR_PROVIDER_UNAVAILABLE = "PROVIDER_UNAVAILABLE";
    public static final String ERR_PROVIDER_TIMEOUT = "PROVIDER_TIMEOUT";
    public static final String ERR_CONNECT_TIMEOUT = "PROVIDER_CONNECT_TIMEOUT";
    public static final String ERR_READ_TIMEOUT = "PROVIDER_READ_TIMEOUT";
    public static final String ERR_NETWORK_FAILURE = "PROVIDER_NETWORK_FAILURE";
    public static final String ERR_MALFORMED_RESPONSE = "PROVIDER_MALFORMED_RESPONSE";
    public static final String ERR_MISSING_RESPONSE_DATA = "PROVIDER_MISSING_RESPONSE_DATA";
    public static final String ERR_MISSING_DETAILS = "PROVIDER_MISSING_DETAILS";
    public static final String ERR_CIN_MISMATCH = "CIN_MISMATCH";
    public static final String ERR_MISSING_VERIFY_ID = "PROVIDER_MISSING_VERIFY_ID";
    public static final String ERR_MALFORMED_COMPANY_DATA = "PROVIDER_MALFORMED_COMPANY_DATA";

    /** CrimeScan provider dates: dd-MM-yyyy; strict; locale-independent. */
    static final DateTimeFormatter PROVIDER_DATE_FORMAT =
            DateTimeFormatter.ofPattern("dd-MM-uuuu").withLocale(Locale.ROOT).withResolverStyle(ResolverStyle.STRICT);

    private static final Logger log = LoggerFactory.getLogger(CrimeScanCompanyVerificationProvider.class);

    private final RestClient restClient;
    private final CrimeScanProperties properties;
    private final ObjectMapper objectMapper;

    public CrimeScanCompanyVerificationProvider(RestClient restClient,
                                                CrimeScanProperties properties,
                                                ObjectMapper objectMapper) {
        this.restClient = restClient;
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    @Override
    public String providerName() {
        return PROVIDER_NAME;
    }

    /**
     * Verify CIN via CrimeScan. {@code entityType} accepted for contract
     * compatibility; CrimeScan CIN verification requires a real 21-char CIN;
     * non-CIN identifiers are NOT sent externally and NOT verified.
     */
    @Override
    public CompanyVerificationResult verifyCin(String cinNumber, String entityType) {
        // ---- input validation BEFORE any external call ----
        String cin = normalizeCin(cinNumber);
        if (cin == null || cin.isEmpty()) {
            return failed(ERR_INVALID_CIN, "CIN is required and must not be empty.", null);
        }
        if (!CinValidator.isValidCinFormat(cin)) {
            // do NOT call provider with malformed CIN (e.g. LLPIN, partial, garbage)
            return failed(ERR_INVALID_CIN, "CIN must be a valid 21-character Corporate Identity Number.", null);
        }

        // ---- secure server-side token; never logged/returned ----
        String token = properties.getAuthToken();
        if (token == null || token.isBlank()) {
            log.warn("CrimeScan CIN verification not configured; skipping provider call.");
            return new CompanyVerificationResult(false, false, PROVIDER_NAME, null, null, null, null, null, null,
                    List.of(), "UNAVAILABLE", "CIN verification provider is not configured.", null, null);
        }

        // ---- request body EXACTLY per CrimeScan contract ----
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("cin_number", cin);

        String raw;
        try {
            raw = restClient.post()
                    .uri(resolveCinPath())
                    .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                    .header(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
                    .header(HttpHeaders.AUTHORIZATION, token.trim())   // RAW token; NOT Bearer; never logged
                    .body(body)
                    .retrieve()
                    .body(String.class);
        } catch (RestClientResponseException ex) {
            // non-2xx. Do NOT log/echo response body (may contain sensitive data); no token.
            int http = ex.getStatusCode().value();
            log.warn("CrimeScan CIN verification rejected: HTTP {}", http);
            return failed(mapHttpError(http, ex.getResponseBodyAsString()),
                    "CIN verification provider rejected the request.", null);
        } catch (ResourceAccessException ex) {
            // transport: connect timeout / read timeout / network failure
            log.warn("CrimeScan CIN verification failed: transport/timeout ({})", transportKind(ex));
            return failed(transportCode(ex), "CIN verification provider is unavailable. Please try again later.", null);
        } catch (RestClientException ex) {
            log.warn("CrimeScan CIN verification failed: provider error.");
            return failed(ERR_PROVIDER_ERROR, "CIN verification provider is unavailable. Please try again later.", null);
        } catch (RuntimeException ex) {
            log.warn("CrimeScan CIN verification failed.");
            return failed(ERR_PROVIDER_ERROR, "CIN verification provider is unavailable. Please try again later.", null);
        }

        // ---- malformed JSON ----
        if (raw == null || raw.isBlank()) {
            return failed(ERR_MALFORMED_RESPONSE, "CIN verification provider returned an empty response.", null);
        }
        final JsonNode root;
        try {
            root = objectMapper.readTree(raw);
        } catch (RuntimeException ex) {
            log.warn("CrimeScan CIN verification returned malformed JSON.");
            return failed(ERR_MALFORMED_RESPONSE, "CIN verification provider returned malformed data.", null);
        }

        return validateAndMap(root, cin);
    }

    // --------------------------------------------------------------- internals

    private CompanyVerificationResult validateAndMap(JsonNode root, String submittedCin) {
        if (root == null || !root.isObject()) {
            return failed(ERR_MALFORMED_RESPONSE, "CIN verification provider returned malformed data.", null);
        }
        // validate _http_status_code == 200 (HTTP 200 alone insufficient)
        JsonNode httpStatus = root.get("_http_status_code");
        if (httpStatus == null || httpStatus.isNull() || !httpStatus.isNumber() || httpStatus.asInt(-1) != 200) {
            return failed(ERR_MALFORMED_RESPONSE, "CIN verification provider returned an unsuccessful status.", null);
        }
        // validate _response_data
        JsonNode responseData = root.get("_response_data");
        if (responseData == null || responseData.isNull() || !responseData.isObject()) {
            return failed(ERR_MISSING_RESPONSE_DATA, "CIN verification provider response is missing _response_data.", null);
        }
        // validate _response_data.details
        JsonNode details = responseData.get("details");
        if (details == null || details.isNull() || !details.isObject()) {
            return failed(ERR_MISSING_DETAILS, "CIN verification provider response is missing details.", null);
        }
        // validate verify_id
        String verifyId = textOrNull(details, "verify_id"); // verify_id may live on details...
        if (verifyId == null) {
            verifyId = textOrNull(root, "verify_id");        // ...or top-level (per contract: top-level)
        }
        if (verifyId == null || verifyId.isBlank()) {
            return failed(ERR_MISSING_VERIFY_ID, "CIN verification provider response is missing verify_id.", null);
        }
        // validate returned CIN matches submitted CIN
        String returnedCin = textOrNull(details, "cin");
        if (returnedCin == null || returnedCin.isBlank()) {
            return failed(ERR_MALFORMED_COMPANY_DATA, "CIN verification provider response is missing company CIN.", verifyId);
        }
        if (!submittedCin.equalsIgnoreCase(returnedCin.trim())) {
            log.warn("CrimeScan CIN verification CIN mismatch; not verified.");
            return failed(ERR_CIN_MISMATCH, "Returned CIN does not match submitted CIN.", verifyId);
        }
        // required company data
        String companyName = textOrNull(details, "company_name");
        if (companyName == null || companyName.isBlank()) {
            return failed(ERR_MALFORMED_COMPANY_DATA, "CIN verification provider response is missing company name.", verifyId);
        }

        String companyStatus = textOrNull(details, "company_status");
        String providerEntityType = textOrNull(details, "entity_type");

        LocalDate incorporation = parseProviderDate(textOrNull(details, "date_of_incorporation"));
        LocalDate lastBs = parseProviderDate(textOrNull(details, "last_bs_date"));
        LocalDate lastAgm = parseProviderDate(textOrNull(details, "last_agm_date"));

        CompanyVerificationResult.ProviderCompanyData data = new CompanyVerificationResult.ProviderCompanyData(
                returnedCin.trim(),
                companyName.trim(),
                textOrNull(details, "registration_number"),
                textOrNull(details, "company_category"),
                textOrNull(details, "class_of_company"),
                textOrNull(details, "company_sub_category"),
                textOrNull(details, "email_id"),
                textOrNull(details, "registered_address"),
                companyStatus,
                incorporation,
                lastBs,
                lastAgm,
                textOrNull(details, "authorised_capital"),
                textOrNull(details, "paid_up_capital"),
                textOrNull(details, "industry"),
                providerEntityType
        );

        List<CompanyVerificationResult.DirectorInfo> directors = mapDirectors(details.get("directors"));

        // NOTE: HTTP 200 + envelope + CIN match + verify_id + required data => verified.
        // company_status (Active/etc.) is SEPARATE; never the verification signal.
        return new CompanyVerificationResult(
                true,                 // verified
                false,                // NOT simulated
                PROVIDER_NAME,
                returnedCin.trim(),
                providerEntityType,   // provider entity_type (NOT merchant entity_type)
                companyName.trim(),
                incorporation,
                null,                 // panNumber: CrimeScan CIN API does not return PAN; not invented
                companyStatus,
                directors,
                "VERIFIED",
                null,
                verifyId,
                data
        );
    }

    /** Directors: null-safe; DIN matching identifier when available; missing->null; NEVER invented; NOT defaulted. */
    private List<CompanyVerificationResult.DirectorInfo> mapDirectors(JsonNode directorsNode) {
        List<CompanyVerificationResult.DirectorInfo> out = new ArrayList<>();
        if (directorsNode == null || directorsNode.isNull() || !directorsNode.isArray()) {
            return out; // missing/not-array -> no directors; NOT a verification failure; NOT converted to false/"No"
        }
        for (JsonNode d : directorsNode) {
            if (d == null || d.isNull() || !d.isObject()) {
                continue; // skip malformed entries; don't fabricate
            }
            String name = textOrNull(d, "director_name");
            String din = textOrNull(d, "director_din");
            // blank name can't be stored (full_name NOT NULL); skip entry; don't fabricate a name; nulls otherwise preserved
            if (name == null || name.isBlank()) continue;
            name = name.trim();
            if (din != null) {
                din = din.trim();
                if (din.isEmpty()) din = null;   // missing/blank DIN -> null; NOT false/"No"
                // DIN column is VARCHAR(8); an over-long/invalid provider DIN is not a valid DIN -> null (never invented; never rolls back)
                if (din != null && din.length() > 8) din = null;
            }
            out.add(new CompanyVerificationResult.DirectorInfo(
                    din,
                    name,
                    textOrNull(d, "designation"),
                    parseProviderDate(textOrNull(d, "appointment_date")), // dd-MM-yyyy; missing/invalid->null
                    null,                                                  // provider has no director_status; NOT invented
                    PROVIDER_NAME,
                    textOrNull(d, "disqualified_164_2"),   // raw; null if missing; NOT converted to false/"No"
                    textOrNull(d, "din_deactivated")       // raw; null if missing; NOT converted to false/"No"
            ));
        }
        return out;
    }

    /** Explicit dd-MM-yyyy; Locale.ROOT; STRICT; missing/blank/invalid/null -> null; never throws; no system locale. */
    static LocalDate parseProviderDate(String value) {
        if (value == null) return null;
        String v = value.trim();
        if (v.isEmpty()) return null;
        try {
            return LocalDate.parse(v, PROVIDER_DATE_FORMAT);
        } catch (DateTimeParseException | IllegalArgumentException ex) {
            return null; // invalid date string -> null; not fabricated; not a hard failure
        }
    }

    private static String normalizeCin(String cinNumber) {
        if (cinNumber == null) return null;
        return cinNumber.trim().toUpperCase(Locale.ROOT);
    }

    private String resolveCinPath() {
        String path = properties.getCinPath();
        if (path == null || path.isBlank()) return "/v1/api/cin-verification";
        path = path.trim();
        return path.startsWith("/") ? path : "/" + path;
    }

    /** Safe HTTP-status -> stable error code. Insufficient-credits detection from provider body (not logged). */
    private static String mapHttpError(int httpStatus, String responseBody) {
        if (reportsInsufficientCredits(responseBody)) {
            return ERR_PROVIDER_INSUFFICIENT_CREDITS;
        }
        return switch (httpStatus) {
            case 400 -> ERR_PROVIDER_BAD_REQUEST;
            case 401 -> ERR_PROVIDER_AUTHENTICATION_FAILED;   // invalid/expired token; never leak token
            case 403 -> ERR_PROVIDER_ACCESS_DENIED;
            case 404 -> ERR_CIN_NOT_FOUND;
            case 429 -> ERR_PROVIDER_RATE_LIMITED;            // rate limit / insufficient credits if reported
            case 503 -> ERR_PROVIDER_UNAVAILABLE;
            default -> ERR_PROVIDER_ERROR;
        };
    }

    private static boolean reportsInsufficientCredits(String body) {
        if (body == null || body.isBlank()) return false;
        String b = body.toLowerCase(Locale.ROOT);
        return b.contains("insufficient") && (b.contains("credit") || b.contains("balance"))
                || b.contains("no credit") || b.contains("out of credit") || b.contains("insufficient credits");
    }

    private static String transportKind(ResourceAccessException ex) {
        Throwable c = ex.getCause();
        if (c instanceof SocketTimeoutException) return "timeout";
        if (c instanceof ConnectException) return "connect";
        return "network";
    }

    private static String transportCode(ResourceAccessException ex) {
        Throwable c = ex.getCause();
        // SocketTimeoutException covers connect + read timeouts; classify read vs connect where possible
        if (c instanceof SocketTimeoutException ste) {
            String m = ste.getMessage();
            if (m != null && m.toLowerCase(Locale.ROOT).contains("connect")) return ERR_CONNECT_TIMEOUT;
            return ERR_READ_TIMEOUT;
        }
        if (c instanceof ConnectException) return ERR_CONNECT_TIMEOUT;
        return ERR_NETWORK_FAILURE; // network failure; not verified
    }

    /** NOT verified; safe message; no secrets; no raw provider body; status FAILED. */
    private CompanyVerificationResult failed(String code, String safeMessage, String verifyId) {
        return new CompanyVerificationResult(false, false, PROVIDER_NAME, null, null, null, null, null, null,
                List.of(), "FAILED", code + ": " + safeMessage, verifyId, null);
    }

    private static String textOrNull(JsonNode node, String field) {
        JsonNode v = node.get(field);
        if (v == null || v.isMissingNode() || v.isNull()) return null;
        String s = v.asString();
        return (s == null || s.isBlank()) ? null : s;
    }
}
