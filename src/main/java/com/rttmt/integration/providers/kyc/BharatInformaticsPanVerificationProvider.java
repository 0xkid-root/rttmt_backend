package com.rttmt.integration.providers.kyc;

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

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Bharat Information <b>PAN Details v1</b>, individual authorized signatory only.
 *
 * <p><b>Request:</b> {@code POST {baseUrl}{panDetailsPath}}; default
 * {@code https://api.bharatinformatics.com/prod/pan_details/v1/}. Body is exactly
 * {@code request_id} (fresh UUID per provider call) + {@code pan}; no personal name
 * is sent. Headers: {@code Content-Type: application/json}, {@code customer-id},
 * {@code private-api-key}. Secrets remain server-side. No retry; no company PAN;
 * no CIN/GSTIN; no Aadhaar; no CIN call. No DOB/Aadhaar/address/mobile/email
 * extraction or persistence. Neither raw provider responses nor raw PAN nor API
 * credentials are logged, returned, or persisted; Step 5 separately persists PAN
 * only as encrypted bytes. Provider holder name is exposed separately as
 * {@code panVerifiedName}; matching name does not alter merchant name.
 *
 * <p><b>Provider success</b> requires {@code status=success}, {@code code=200},
 * object {@code data}, non-blank matching {@code data.pan}, non-blank
 * {@code data.fullname}. Other listed fields ({@code pan_type},
 * {@code first_name}, {@code middle_name}, {@code last_name}) are not required;
 * extra fields are ignored. {@code meta.request_id}, {@code meta.response_id},
 * {@code meta.completed_at}, {@code meta}, {@code data.fullname},
 * {@code data.pan_type} are read when present. Holder matching is trim + case
 * folding + whitespace collapse only; no fuzzy matching. Provider success +
 * name mismatch is {@link PanVerificationStatus#NAME_MISMATCH}, not provider FAILED.
 * No separate PAN-active or Aadhaar-active state is inferred.
 */
public class BharatInformaticsPanVerificationProvider implements PanVerificationProvider {
    public static final String PROVIDER_NAME = "BHARAT_INFORMATION";

    private static final Logger log = LoggerFactory.getLogger(BharatInformaticsPanVerificationProvider.class);
    private static final String SAFE_PROVIDER_FAILED = "PAN verification provider did not report success.";

    private final RestClient restClient;
    private final BharatInformaticsProperties properties;
    private final ObjectMapper objectMapper;

    public BharatInformaticsPanVerificationProvider(
            RestClient restClient, BharatInformaticsProperties properties, ObjectMapper objectMapper) {
        this.restClient = restClient;
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    @Override
    public PanVerificationResult verifyPan(String pan, String name) {
        String panNumber = pan == null ? "" : pan.trim().toUpperCase(Locale.ROOT);
        String holderName = name == null ? "" : name.trim();

        if (!isValidPan(panNumber)) return failedSimple("INVALID_PAN", null, null, "PAN format is invalid.");
        if (holderName.isEmpty()) return failedSimple("INVALID_NAME", null, null, "Signatory name is required.");

        if (isBlank(properties.getCustomerId()) || isBlank(properties.getPrivateApiKey())) {
            log.warn("Bharat Information PAN verification not configured; skipping provider call.");
            return new PanVerificationResult(PanVerificationStatus.UNAVAILABLE, null, false,
                    "PAN verification provider is not configured.");
        }

        String requestId = UUID.randomUUID().toString();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("request_id", requestId);
        body.put("pan", panNumber);

        String raw;
        try {
            raw = restClient.post()
                    .uri(resolvePanDetailsPath())
                    .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                    .header(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
                    .header("customer-id", properties.getCustomerId().trim())
                    .header("private-api-key", properties.getPrivateApiKey().trim())
                    .body(body)
                    .retrieve()
                    .body(String.class);
        } catch (RestClientResponseException ex) {
            int http = ex.getStatusCode().value();
            log.warn("Bharat Information PAN verification rejected: HTTP {}", http);
            String code = mapHttpError(http);
            String safeMessage = "PAN verification provider rejected the request.";
            if (isTemporaryProviderOutage(http)) {
                return unavailableSimple(code, requestId, null, safeMessage);
            }
            return failedSimple(code, requestId, null, safeMessage);
        } catch (ResourceAccessException ex) {
            log.warn("Bharat Information PAN verification failed: transport/timeout.");
            return unavailableSimple("PROVIDER_TIMEOUT", requestId, null,
                    "PAN verification provider is unavailable. Please try again later.");
        } catch (RestClientException ex) {
            log.warn("Bharat Information PAN verification failed: provider error.");
            return unavailableSimple("PROVIDER_ERROR", requestId, null,
                    "PAN verification provider is unavailable. Please try again later.");
        } catch (RuntimeException ex) {
            log.warn("Bharat Information PAN verification failed.");
            return failedSimple("PROVIDER_ERROR", requestId, null,
                    "PAN verification provider is unavailable. Please try again later.");
        }

        if (raw == null || raw.isBlank()) {
            return failedSimple("PROVIDER_MALFORMED_RESPONSE", requestId, null,
                    "PAN verification provider returned an empty response.");
        }

        final JsonNode root;
        try {
            root = objectMapper.readTree(raw);
        } catch (RuntimeException ex) {
            log.warn("Bharat Information PAN verification returned malformed JSON.");
            return failedSimple("PROVIDER_MALFORMED_RESPONSE", requestId, null,
                    "PAN verification provider returned malformed data.");
        }

        try {
            return validateAndMap(root, panNumber, holderName, requestId);
        } catch (RuntimeException ex) {
            // Defensive null/shape/type checks + provider validation; never expose raw malformed content.
            log.warn("Bharat Information PAN verification returned malformed data.");
            return failedSimple("PROVIDER_MALFORMED_RESPONSE", requestId, null,
                    "PAN verification provider returned malformed data.");
        }
    }

    private PanVerificationResult validateAndMap(
            JsonNode root, String submittedPan, String submittedName, String requestIdSent) {
        if (root == null || !root.isObject()) {
            return failedSimple("PROVIDER_MALFORMED_RESPONSE", requestIdSent, null,
                    "PAN verification provider returned malformed data.");
        }

        String status = textOrNull(root, "status");
        Integer code = integerOrNull(root, "code");
        JsonNode data = root.get("data");
        JsonNode meta = root.get("meta");

        String providerRequestId = textOrNull(meta, "request_id");
        String providerResponseId = textOrNull(meta, "response_id");
        String effectiveRequestId = providerRequestId != null ? providerRequestId : requestIdSent;

        boolean providerSuccess = status != null && status.equalsIgnoreCase("success") && code != null && code == 200;
        if (!providerSuccess) {
            return failedSimple("PROVIDER_REJECTED", effectiveRequestId, providerResponseId, SAFE_PROVIDER_FAILED);
        }
        if (data == null || data.isNull() || !data.isObject()) {
            return failedSimple("PROVIDER_MISSING_DATA", effectiveRequestId, providerResponseId,
                    "PAN verification provider response is missing data.");
        }

        String returnedPan = textOrNull(data, "pan");
        if (returnedPan == null || returnedPan.isBlank()) {
            return failedSimple("PROVIDER_MISSING_PAN", effectiveRequestId, providerResponseId,
                    "PAN verification provider response is missing PAN.");
        }
        String returnedPanNormalized = returnedPan.trim().toUpperCase(Locale.ROOT);
        if (!submittedPan.equals(returnedPanNormalized)) {
            return failedSimple("PAN_MISMATCH", effectiveRequestId, providerResponseId,
                    "Returned PAN does not match submitted PAN.");
        }

        String providerFullName = textOrNull(data, "fullname");
        if (providerFullName == null || providerFullName.isBlank()) {
            return failedSimple("PROVIDER_MISSING_FULLNAME", effectiveRequestId, providerResponseId,
                    "PAN verification provider response is missing full name.");
        }

        boolean match = nameMatch(submittedName, providerFullName);
        PanVerificationStatus resultStatus = match ? PanVerificationStatus.VERIFIED : PanVerificationStatus.NAME_MISMATCH;
        Instant verifiedAt = parseCompletedAt(textOrNull(meta, "completed_at"));
        if (verifiedAt == null) verifiedAt = Instant.now();   // actual provider check time; not invented PAN-active time

        return new PanVerificationResult(
                resultStatus,
                providerFullName.trim(),
                !match,
                match ? "PAN verified; name match." : "PAN verified; name mismatch.",
                effectiveRequestId,
                providerResponseId,
                verifiedAt,
                textOrNull(data, "pan_type")
        );
    }

    /** Strict case + repeated-whitespace normalization; no punctuation/middle-name/fuzzy relaxing. */
    static boolean nameMatch(String merchantName, String providerName) {
        if (merchantName == null || providerName == null) return false;
        return normalizeName(merchantName).equals(normalizeName(providerName));
    }

    static String normalizeName(String value) {
        return value.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    private static Instant parseCompletedAt(String value) {
        if (value == null || value.isBlank()) return null;
        try {
            return Instant.parse(value.trim());
        } catch (RuntimeException ignored) {
            // `meta.completed_at` shape is provider-dependent; verification itself does not depend on it.
        }
        try {
            return OffsetDateTime.parse(value.trim()).toInstant();
        } catch (RuntimeException ignored) {
            // no invented timezone; local verification timestamp is used by caller when provider timestamp isn't ISO-8601
        }
        try {
            return Instant.ofEpochMilli(Long.parseLong(value.trim()));
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    /** Safe provider failure; no raw provider body or sensitive value. */
    private PanVerificationResult failedSimple(
            String code, String requestId, String responseId, String safeMessage) {
        return providerFailure(PanVerificationStatus.FAILED, code, requestId, responseId, safeMessage);
    }

    /** Safe temporary provider/configuration outage; verification was not established. */
    private PanVerificationResult unavailableSimple(
            String code, String requestId, String responseId, String safeMessage) {
        return providerFailure(PanVerificationStatus.UNAVAILABLE, code, requestId, responseId, safeMessage);
    }

    private static PanVerificationResult providerFailure(
            PanVerificationStatus status,
            String code,
            String requestId,
            String responseId,
            String safeMessage) {
        return new PanVerificationResult(
                status, null, false, code + ": " + safeMessage, requestId, responseId, null, null);
    }

    private static boolean isTemporaryProviderOutage(int httpStatus) {
        return httpStatus == 429
                || httpStatus == 500
                || httpStatus == 502
                || httpStatus == 503
                || httpStatus == 504;
    }

    private static boolean isValidPan(String pan) { return pan != null && pan.matches("^[A-Z]{5}[0-9]{4}[A-Z]$"); }
    private static boolean isBlank(String value) { return value == null || value.isBlank(); }

    private static Integer integerOrNull(JsonNode node, String field) {
        if (node == null || node.isNull() || !node.isObject()) return null;
        JsonNode value = node.get(field);
        if (value == null || value.isNull() || !value.isNumber()) return null;
        if (value.isFloatingPointNumber()) return null;
        return value.asInt(-1);   // provider contract requires numeric integer 200; string/float/malformed rejected
    }

    private static String textOrNull(JsonNode node, String field) {
        if (node == null || node.isNull() || !node.isObject()) return null;
        JsonNode value = node.get(field);
        if (value == null || value.isMissingNode() || value.isNull()) return null;
        String text = value.asString();
        return text == null || text.isBlank() ? null : text;
    }

    private String resolvePanDetailsPath() {
        String path = properties.getPanDetailsPath();
        if (path == null || path.isBlank()) return "/pan_details/v1/";
        path = path.trim();
        return path.startsWith("/") ? path : "/" + path;
    }

    private static String mapHttpError(int httpStatus) {
        return switch (httpStatus) {
            case 400 -> "PROVIDER_BAD_REQUEST";
            case 401 -> "PROVIDER_AUTHENTICATION_FAILED";
            case 403 -> "PROVIDER_ACCESS_DENIED";
            case 404 -> "PROVIDER_NOT_FOUND";
            case 422 -> "PROVIDER_REJECTED";
            case 429 -> "PROVIDER_RATE_LIMITED";
            case 503 -> "PROVIDER_UNAVAILABLE";
            default -> "PROVIDER_ERROR";
        };
    }

}
