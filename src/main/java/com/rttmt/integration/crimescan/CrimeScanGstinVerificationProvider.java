package com.rttmt.integration.crimescan;

import com.rttmt.integration.providers.kyc.GstinVerificationProvider;
import com.rttmt.integration.providers.kyc.GstinVerificationResult;
import com.rttmt.modules.onboarding.service.validation.PanGstinValidator;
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
 * CrimeScan <b>GSTIN Verification</b> provider. <b>Separate from CIN
 * verification</b> ({@code CrimeScanCompanyVerificationProvider}); no GSTIN
 * logic mixed into CIN; no DIN/PAN/TAN; no GST-advance address; no CIN
 * mutation; no Step-4 address change.
 *
 * <p><b>Endpoint:</b> {@code POST {baseUrl}{gstinPath}} (default
 * {@code https://prod.crimescan.ai/v1/api/gstin-verification}).
 * <br><b>Request body:</b> {@code {"gstin_number": "<merchant submitted GSTIN>"}}.
 * <br><b>Auth:</b> {@code Authorization: <token>} RAW token, NOT {@code Bearer};
 * {@code Content-Type: application/json}; token server-side only
 * ({@code CRIMESCAN_AUTH_TOKEN}); never logged/returned; shared
 * {@link CrimeScanProperties} + shared timeout-configured {@link RestClient};
 * no duplicate config. No automatic retry (provider may charge).
 *
 * <p><b>Input safety:</b> GSTIN validated BEFORE any external call
 * ({@link PanGstinValidator} format + non-blank; trim + uppercase); empty/
 * malformed GSTIN -> NOT verified, NO external call. If no token configured
 * -> NOT verified ({@code UNAVAILABLE}), NO external call.
 *
 * <p><b>Response structure (actual contract; no invented fields):</b>
 * top-level object; non-blank {@code verify_id}; {@code details} object;
 * {@code details.details} object (GST fields); {@code details.hsn_details}
 * object ({@code goods_details}[], {@code service_details}[]). NOT
 * {@code _http_status_code}/{@code _response_data} (CIN-specific). 
 * <b>HTTP 200 alone != success.</b> Validate JSON object + {@code details.details}
 * + {@code verify_id}; returned {@code gstin} non-blank AND <b>matches
 * submitted GSTIN</b> (trim + case-insensitive); required data; else NOT
 * verified; no invented data.
 *
 * <p><b>Verification outcome SEPARATE from GST registration status.</b>
 * {@code gst_status} (Active/Cancelled/...) stored raw; NOT converted; does
 * NOT imply verified. Missing -> null. Empty arrays -> empty. Null fields ->
 * null; NOT converted to false/"No"/0.
 *
 * <p><b>Dates:</b> provider {@code dd/MM/yyyy} (e.g. {@code 11/03/2024});
 * explicit {@link DateTimeFormatter} + {@link Locale#ROOT} +
 * {@link ResolverStyle#STRICT}; no system locale; missing/blank/invalid/null
 * (incl. empty-string {@code cancellation_date}) -> null.
 *
 * <p><b>Errors (NOT verified; safe; no raw body; no token; no stack):</b>
 * invalid GSTIN; GSTIN mismatch; provider auth failure (401); forbidden
 * (403); insufficient provider credits (429 + provider-reported); rate limit;
 * provider 4xx/5xx; 400/404; 503; timeout (connect + read); network failure;
 * empty response; malformed JSON; missing {@code verify_id}; missing nested
 * {@code details}; unexpected provider response.
 */
public class CrimeScanGstinVerificationProvider implements GstinVerificationProvider {

    public static final String PROVIDER_NAME = "CRIMESCAN";

    public static final String ERR_INVALID_GSTIN = "INVALID_GSTIN";
    public static final String ERR_NOT_CONFIGURED = "PROVIDER_NOT_CONFIGURED";
    public static final String ERR_PROVIDER_AUTHENTICATION_FAILED = "PROVIDER_AUTHENTICATION_FAILED";
    public static final String ERR_PROVIDER_ACCESS_DENIED = "PROVIDER_ACCESS_DENIED";
    public static final String ERR_PROVIDER_BAD_REQUEST = "PROVIDER_BAD_REQUEST";
    public static final String ERR_PROVIDER_NOT_FOUND = "PROVIDER_NOT_FOUND";
    public static final String ERR_PROVIDER_INSUFFICIENT_CREDITS = "PROVIDER_INSUFFICIENT_CREDITS";
    public static final String ERR_PROVIDER_RATE_LIMITED = "PROVIDER_RATE_LIMITED";
    public static final String ERR_PROVIDER_ERROR = "PROVIDER_ERROR";
    public static final String ERR_PROVIDER_UNAVAILABLE = "PROVIDER_UNAVAILABLE";
    public static final String ERR_PROVIDER_TIMEOUT = "PROVIDER_TIMEOUT";
    public static final String ERR_CONNECT_TIMEOUT = "PROVIDER_CONNECT_TIMEOUT";
    public static final String ERR_READ_TIMEOUT = "PROVIDER_READ_TIMEOUT";
    public static final String ERR_NETWORK_FAILURE = "PROVIDER_NETWORK_FAILURE";
    public static final String ERR_MALFORMED_RESPONSE = "PROVIDER_MALFORMED_RESPONSE";
    public static final String ERR_MISSING_DETAILS = "PROVIDER_MISSING_DETAILS";
    public static final String ERR_MISSING_NESTED_DETAILS = "PROVIDER_MISSING_NESTED_DETAILS";
    public static final String ERR_GSTIN_MISMATCH = "GSTIN_MISMATCH";
    public static final String ERR_MISSING_VERIFY_ID = "PROVIDER_MISSING_VERIFY_ID";
    public static final String ERR_MALFORMED_DATA = "PROVIDER_MALFORMED_DATA";

    /** CrimeScan GSTIN provider dates: dd/MM/yyyy; strict; locale-independent. */
    static final DateTimeFormatter PROVIDER_DATE_FORMAT =
            DateTimeFormatter.ofPattern("dd/MM/uuuu").withLocale(Locale.ROOT).withResolverStyle(ResolverStyle.STRICT);

    private static final Logger log = LoggerFactory.getLogger(CrimeScanGstinVerificationProvider.class);

    private final RestClient restClient;
    private final CrimeScanProperties properties;
    private final ObjectMapper objectMapper;

    public CrimeScanGstinVerificationProvider(RestClient restClient,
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

    @Override
    public GstinVerificationResult verifyGstin(String gstinNumber) {
        // ---- input validation BEFORE any external call ----
        String gstin = normalizeGstin(gstinNumber);
        if (gstin == null || gstin.isEmpty()) {
            return failed(ERR_INVALID_GSTIN, "GSTIN is required and must not be empty.", null);
        }
        if (!isValidGstinFormat(gstin)) {
            return failed(ERR_INVALID_GSTIN, "GSTIN format is invalid.", null); // no external call
        }

        // ---- secure server-side token; never logged/returned ----
        String token = properties.getAuthToken();
        if (token == null || token.isBlank()) {
            log.warn("CrimeScan GSTIN verification not configured; skipping provider call.");
            return new GstinVerificationResult(false, false, PROVIDER_NAME, null, null, "UNAVAILABLE",
                    "GSTIN verification provider is not configured.", null);
        }

        // ---- request body EXACTLY per CrimeScan GSTIN contract ----
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("gstin_number", gstin);

        String raw;
        try {
            raw = restClient.post()
                    .uri(resolveGstinPath())
                    .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                    .header(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
                    .header(HttpHeaders.AUTHORIZATION, token.trim())   // RAW token; NOT Bearer; never logged
                    .body(body)
                    .retrieve()
                    .body(String.class);
        } catch (RestClientResponseException ex) {
            int http = ex.getStatusCode().value();
            log.warn("CrimeScan GSTIN verification rejected: HTTP {}", http);
            return failed(mapHttpError(http, ex.getResponseBodyAsString()), "GSTIN verification provider rejected the request.", null);
        } catch (ResourceAccessException ex) {
            log.warn("CrimeScan GSTIN verification failed: transport/timeout.");
            return failed(transportCode(ex), "GSTIN verification provider is unavailable. Please try again later.", null);
        } catch (RestClientException ex) {
            log.warn("CrimeScan GSTIN verification failed: provider error.");
            return failed(ERR_PROVIDER_ERROR, "GSTIN verification provider is unavailable. Please try again later.", null);
        } catch (RuntimeException ex) {
            log.warn("CrimeScan GSTIN verification failed.");
            return failed(ERR_PROVIDER_ERROR, "GSTIN verification provider is unavailable. Please try again later.", null);
        }

        // ---- empty response ----
        if (raw == null || raw.isBlank()) {
            return failed(ERR_MALFORMED_RESPONSE, "GSTIN verification provider returned an empty response.", null);
        }
        final JsonNode root;
        try {
            root = objectMapper.readTree(raw);
        } catch (RuntimeException ex) {
            log.warn("CrimeScan GSTIN verification returned malformed JSON.");
            return failed(ERR_MALFORMED_RESPONSE, "GSTIN verification provider returned malformed data.", null);
        }

        return validateAndMap(root, gstin);
    }

    // --------------------------------------------------------------- internals

    private GstinVerificationResult validateAndMap(JsonNode root, String submittedGstin) {
        if (root == null || !root.isObject()) {
            return failed(ERR_MALFORMED_RESPONSE, "GSTIN verification provider returned malformed data.", null);
        }
        // verify_id (top-level) required
        String verifyId = textOrNull(root, "verify_id");
        if (verifyId == null || verifyId.isBlank()) {
            return failed(ERR_MISSING_VERIFY_ID, "GSTIN verification provider response is missing verify_id.", null);
        }
        // details object required
        JsonNode details = root.get("details");
        if (details == null || details.isNull() || !details.isObject()) {
            return failed(ERR_MISSING_DETAILS, "GSTIN verification provider response is missing details.", verifyId);
        }
        // nested details.details object required
        JsonNode d = details.get("details");
        if (d == null || d.isNull() || !d.isObject()) {
            return failed(ERR_MISSING_NESTED_DETAILS, "GSTIN verification provider response is missing details.details.", verifyId);
        }
        // returned GSTIN non-blank AND match submitted
        String returnedGstin = textOrNull(d, "gstin");
        if (returnedGstin == null || returnedGstin.isBlank()) {
            return failed(ERR_MALFORMED_DATA, "GSTIN verification provider response is missing GSTIN.", verifyId);
        }
        if (!submittedGstin.equalsIgnoreCase(returnedGstin.trim())) {
            log.warn("CrimeScan GSTIN verification GSTIN mismatch; not verified.");
            return failed(ERR_GSTIN_MISMATCH, "Returned GSTIN does not match submitted GSTIN.", verifyId);
        }

        // hsn_details (object; nested arrays handled safely; empty if none; no invented fields)
        JsonNode hsn = details.get("hsn_details");
        List<GstinVerificationResult.HsnSacDetail> goods = mapHsn(hsn == null ? null : hsn.get("goods_details"));
        List<GstinVerificationResult.HsnSacDetail> services = mapHsn(hsn == null ? null : hsn.get("service_details"));

        GstinVerificationResult.GstinData data = new GstinVerificationResult.GstinData(
                returnedGstin.trim(),
                textOrNull(d, "legal_name"),
                textOrNull(d, "trade_name"),
                textOrNull(d, "gst_status"),                    // raw; NOT converted; Active vs Cancelled kept
                parseProviderDate(textOrNull(d, "registration_date")),
                parseProviderDate(textOrNull(d, "cancellation_date")),  // blank "" -> null
                textOrNull(d, "constitution_of_business"),
                textOrNull(d, "nature_of_business_constitution"),
                textOrNull(d, "taxpayer_type"),
                mapStringArray(d.get("nature_of_business_activities")),
                textOrNull(d, "state_jurisdiction"),
                textOrNull(d, "central_jurisdiction"),
                textOrNull(d, "aadhaar_verification_flag"),     // raw; null if missing
                parseProviderDate(textOrNull(d, "aadhaar_verification_date")),
                textOrNull(d, "ekyc_verification_flag"),        // raw; null if missing
                textOrNull(d, "field_visit_conducted"),         // raw; null if missing
                textOrNull(d, "e_invoice_status"),              // raw; null if missing
                textOrNull(d, "composition_registration"),      // raw; null if missing
                goods,
                services
        );

        // verified ONLY here: object + nested details + verify_id + GSTIN match + valid submitted.
        // GST registration status (gst_status) SEPARATE; does NOT imply verified; NOT requiring Active.
        return new GstinVerificationResult(true, false, PROVIDER_NAME, returnedGstin.trim(), verifyId,
                "VERIFIED", null, data);
    }

    /** GSTIN trim + uppercase. */
    private static String normalizeGstin(String gstinNumber) {
        if (gstinNumber == null) return null;
        return gstinNumber.trim().toUpperCase(Locale.ROOT);
    }

    /** Reuse existing GSTIN format validation (PAN part NOT touched; PAN never read/overwritten). */
    private static boolean isValidGstinFormat(String gstin) {
        try {
            PanGstinValidator.validateGstin(gstin);
            // validateGstin allows blank; we require non-blank + format
            return gstin != null && !gstin.isBlank();
        } catch (RuntimeException ex) {
            return false;
        }
    }

    /** nature_of_business_activities / arrays: null/missing/not-array -> empty; entries null-safe; NOT invented. */
    private static List<String> mapStringArray(JsonNode node) {
        List<String> out = new ArrayList<>();
        if (node == null || node.isNull() || !node.isArray()) return out;
        for (JsonNode e : node) {
            if (e == null || e.isNull()) continue;
            String s = e.asString();
            if (s != null && !s.isBlank()) out.add(s.trim());
        }
        return out;
    }

    /** hsn_details.goods_details / service_details: safe; empty; only service_code + description; NOT invented. */
    private static List<GstinVerificationResult.HsnSacDetail> mapHsn(JsonNode node) {
        List<GstinVerificationResult.HsnSacDetail> out = new ArrayList<>();
        if (node == null || node.isNull() || !node.isArray()) return out;
        for (JsonNode e : node) {
            if (e == null || e.isNull() || !e.isObject()) continue;
            out.add(new GstinVerificationResult.HsnSacDetail(textOrNull(e, "service_code"), textOrNull(e, "description")));
        }
        return out;
    }

    /** Explicit dd/MM/yyyy; Locale.ROOT; STRICT; missing/blank/invalid/null -> null; never throws; no system locale. */
    static LocalDate parseProviderDate(String value) {
        if (value == null) return null;
        String v = value.trim();
        if (v.isEmpty()) return null;
        try {
            return LocalDate.parse(v, PROVIDER_DATE_FORMAT);
        } catch (DateTimeParseException | IllegalArgumentException ex) {
            return null;
        }
    }

    private String resolveGstinPath() {
        String path = properties.getGstinPath();
        if (path == null || path.isBlank()) return "/v1/api/gstin-verification";
        path = path.trim();
        return path.startsWith("/") ? path : "/" + path;
    }

    /** Safe HTTP-status -> stable error code. Insufficient-credits detection from provider body (not logged). */
    private static String mapHttpError(int httpStatus, String responseBody) {
        if (reportsInsufficientCredits(responseBody)) return ERR_PROVIDER_INSUFFICIENT_CREDITS;
        return switch (httpStatus) {
            case 400 -> ERR_PROVIDER_BAD_REQUEST;
            case 401 -> ERR_PROVIDER_AUTHENTICATION_FAILED;
            case 403 -> ERR_PROVIDER_ACCESS_DENIED;
            case 404 -> ERR_PROVIDER_NOT_FOUND;
            case 429 -> ERR_PROVIDER_RATE_LIMITED;
            case 503 -> ERR_PROVIDER_UNAVAILABLE;
            default -> ERR_PROVIDER_ERROR;
        };
    }

    private static boolean reportsInsufficientCredits(String body) {
        if (body == null || body.isBlank()) return false;
        String b = body.toLowerCase(Locale.ROOT);
        return (b.contains("insufficient") && (b.contains("credit") || b.contains("balance")))
                || b.contains("no credit") || b.contains("out of credit") || b.contains("insufficient credits");
    }

    private static String transportCode(ResourceAccessException ex) {
        Throwable c = ex.getCause();
        if (c instanceof java.net.SocketTimeoutException ste) {
            String m = ste.getMessage();
            if (m != null && m.toLowerCase(Locale.ROOT).contains("connect")) return ERR_CONNECT_TIMEOUT;
            return ERR_READ_TIMEOUT;
        }
        if (c instanceof java.net.ConnectException) return ERR_CONNECT_TIMEOUT;
        return ERR_NETWORK_FAILURE;
    }

    /** NOT verified; safe message; no secrets; no raw provider body; status FAILED. */
    private GstinVerificationResult failed(String code, String safeMessage, String verifyId) {
        return new GstinVerificationResult(false, false, PROVIDER_NAME, null, verifyId, "FAILED",
                code + ": " + safeMessage, null);
    }

    private static String textOrNull(JsonNode node, String field) {
        JsonNode v = node.get(field);
        if (v == null || v.isMissingNode() || v.isNull()) return null;
        String s = v.asString();
        return (s == null || s.isBlank()) ? null : s;
    }
}
