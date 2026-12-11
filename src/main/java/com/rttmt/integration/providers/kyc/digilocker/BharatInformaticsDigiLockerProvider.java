package com.rttmt.integration.providers.kyc.digilocker;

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
import java.util.Map;

/** Bharat Information DigiLocker v1 HTTP + JSON provider. No retries; no live calls in tests; no sensitive logging. */
public class BharatInformaticsDigiLockerProvider implements DigiLockerVerificationProvider {

    private static final Logger log = LoggerFactory.getLogger(BharatInformaticsDigiLockerProvider.class);

    private final RestClient restClient;
    private final DigiLockerProperties properties;
    private final ObjectMapper objectMapper;

    public BharatInformaticsDigiLockerProvider(
            RestClient restClient, DigiLockerProperties properties, ObjectMapper objectMapper) {
        this.restClient = restClient;
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    @Override
    public DigiLockerInitiateResponse initiate(DigiLockerInitiateRequest request) {
        DigiLockerInitiateRequest safeRequest = request == null ? DigiLockerInitiateRequest.fresh() : request;
        String requestId = safeRequest.requestId();

        if (!hasCredentials()) {
            log.warn("Bharat Information DigiLocker Initiate not configured; skipping provider call.");
            return initiateFailure(DigiLockerStatus.UNAVAILABLE, requestId, null, "DIGILOCKER_NOT_CONFIGURED");
        }

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("request_id", requestId);       // fresh UUID created by `DigiLockerInitiateRequest.fresh()`

        String raw;
        try {
            raw = restClient.post()
                    .uri(resolvePath(properties.getInitiatePath(), "/prod/digilocker_initiate/v1/"))
                    .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                    .header(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
                    .header("customer-id", properties.getCustomerId().trim())
                    .header("private-api-key", properties.getPrivateApiKey().trim())
                    .body(body)
                    .retrieve()
                    .body(String.class);
        } catch (RestClientResponseException ex) {
            int http = ex.getStatusCode().value();
            log.warn("Bharat Information DigiLocker Initiate rejected: HTTP {}", http);
            return initiateFailure(statusForHttp(http), requestId, null, safeCodeForHttp(http));
        } catch (ResourceAccessException ex) {
            log.warn("Bharat Information DigiLocker Initiate failed: transport/timeout.");
            return initiateFailure(DigiLockerStatus.UNAVAILABLE, requestId, null, "PROVIDER_TIMEOUT");
        } catch (RestClientException ex) {
            log.warn("Bharat Information DigiLocker Initiate failed: provider error.");
            return initiateFailure(DigiLockerStatus.UNAVAILABLE, requestId, null, "PROVIDER_ERROR");
        } catch (RuntimeException ex) {
            log.warn("Bharat Information DigiLocker Initiate failed.");
            return initiateFailure(DigiLockerStatus.FAILED, requestId, null, "PROVIDER_ERROR");
        }

        if (raw == null || raw.isBlank()) return initiateFailure(DigiLockerStatus.FAILED, requestId, null, "PROVIDER_MALFORMED_RESPONSE");
        final JsonNode root;
        try { root = objectMapper.readTree(raw); }
        catch (RuntimeException ex) {
            log.warn("Bharat Information DigiLocker Initiate returned malformed JSON.");
            return initiateFailure(DigiLockerStatus.FAILED, requestId, null, "PROVIDER_MALFORMED_RESPONSE");
        }
        try { return parseInitiate(root, requestId); }
        catch (RuntimeException ex) {
            log.warn("Bharat Information DigiLocker Initiate returned malformed data.");
            return initiateFailure(DigiLockerStatus.FAILED, requestId, null, "PROVIDER_MALFORMED_RESPONSE");
        }
    }

    @Override
    public DigiLockerFetchResponse fetch(DigiLockerFetchRequest request) {
        if (request == null || request.resultId() == null || request.resultId().isBlank()) {
            return fetchFailure(DigiLockerStatus.FAILED,
                    request == null ? null : request.requestId(), null, null, null, "DIGILOCKER_RESULT_ID_MISSING");
        }

        String requestId = request.requestId() == null || request.requestId().isBlank()
                ? java.util.UUID.randomUUID().toString() : request.requestId().trim();
        String resultId = request.resultId().trim();

        if (!hasCredentials()) {
            log.warn("Bharat Information DigiLocker Fetch not configured; skipping provider call.");
            return fetchFailure(DigiLockerStatus.UNAVAILABLE, requestId, resultId, null, null, "DIGILOCKER_NOT_CONFIGURED");
        }

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("request_id", requestId);       // fresh per call; `DigiLockerFetchRequest.fresh(resultId)`
        body.put("result_id", resultId);         // actual provider Initiate result id; never frontend-supplied to KYC

        String raw;
        try {
            raw = restClient.post()
                    .uri(resolvePath(properties.getFetchPath(), "/prod/digilocker_fetch/v1/"))
                    .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                    .header(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
                    .header("customer-id", properties.getCustomerId().trim())
                    .header("private-api-key", properties.getPrivateApiKey().trim())
                    .body(body)
                    .retrieve()
                    .body(String.class);
        } catch (RestClientResponseException ex) {
            int http = ex.getStatusCode().value();
            log.warn("Bharat Information DigiLocker Fetch rejected: HTTP {}", http);
            return fetchFailure(statusForHttp(http), requestId, resultId, null, null, safeCodeForHttp(http));
        } catch (ResourceAccessException ex) {
            log.warn("Bharat Information DigiLocker Fetch failed: transport/timeout.");
            return fetchFailure(DigiLockerStatus.UNAVAILABLE, requestId, resultId, null, null, "PROVIDER_TIMEOUT");
        } catch (RestClientException ex) {
            log.warn("Bharat Information DigiLocker Fetch failed: provider error.");
            return fetchFailure(DigiLockerStatus.UNAVAILABLE, requestId, resultId, null, null, "PROVIDER_ERROR");
        } catch (RuntimeException ex) {
            log.warn("Bharat Information DigiLocker Fetch failed.");
            return fetchFailure(DigiLockerStatus.FAILED, requestId, resultId, null, null, "PROVIDER_ERROR");
        }

        if (raw == null || raw.isBlank()) return fetchFailure(DigiLockerStatus.FAILED, requestId, resultId, null, null, "PROVIDER_MALFORMED_RESPONSE");
        final JsonNode root;
        try { root = objectMapper.readTree(raw); }
        catch (RuntimeException ex) {
            log.warn("Bharat Information DigiLocker Fetch returned malformed JSON.");
            return fetchFailure(DigiLockerStatus.FAILED, requestId, resultId, null, null, "PROVIDER_MALFORMED_RESPONSE");
        }
        try { return parseFetch(root, resultId, requestId); }
        catch (RuntimeException ex) {
            log.warn("Bharat Information DigiLocker Fetch returned malformed data.");
            return fetchFailure(DigiLockerStatus.FAILED, requestId, resultId, null, null, "PROVIDER_MALFORMED_RESPONSE");
        }
    }

    private DigiLockerInitiateResponse parseInitiate(JsonNode root, String requestId) {
        if (root == null || !root.isObject()) return initiateFailure(DigiLockerStatus.FAILED, requestId, null, "PROVIDER_MALFORMED_RESPONSE");
        JsonNode data = root.get("data");
        JsonNode meta = root.get("meta");
        String providerRequestId = firstNonBlank(textOrNull(meta, "request_id"), requestId);
        String providerResponseId = firstNonBlank(textOrNull(meta, "response_id"), textOrNull(root, "response_id"));
        Instant completedAt = parseCompletedAt(textOrNull(meta, "completed_at"));
        String status = textOrNull(root, "status");
        Integer code = integerOrNull(root, "code");

        if (status != null && status.equalsIgnoreCase("pending") && code != null && code == 202) {
            return new DigiLockerInitiateResponse(DigiLockerStatus.PENDING, null, null,
                    providerRequestId, providerResponseId, completedAt, "DIGILOCKER_PENDING");
        }
        if (status == null || !status.equalsIgnoreCase("success") || code == null || code != 200) {
            return initiateFailure(DigiLockerStatus.FAILED, providerRequestId, providerResponseId, "PROVIDER_REJECTED");
        }
        if (data == null || data.isNull() || !data.isObject()) {
            return initiateFailure(DigiLockerStatus.FAILED, providerRequestId, providerResponseId, "PROVIDER_MISSING_DATA");
        }

        String resultId = trimmedOrNull(textOrNull(data, "result_id"));
        String digilockerUrl = trimmedOrNull(textOrNull(data, "digilocker_url"));
        if (resultId == null) return initiateFailure(DigiLockerStatus.FAILED, providerRequestId, providerResponseId, "DIGILOCKER_RESULT_ID_MISSING");
        if (digilockerUrl == null) return initiateFailure(DigiLockerStatus.FAILED, providerRequestId, providerResponseId, "DIGILOCKER_URL_MISSING");
        if (!isSafeAuthorizationUrl(digilockerUrl)) return initiateFailure(DigiLockerStatus.FAILED, providerRequestId, providerResponseId, "DIGILOCKER_URL_INVALID");

        return new DigiLockerInitiateResponse(DigiLockerStatus.PROVIDER_SUCCESS, resultId, digilockerUrl,
                providerRequestId, providerResponseId, completedAt, "DIGILOCKER_AUTHORIZATION_REQUIRED");
    }

    private DigiLockerFetchResponse parseFetch(JsonNode root, String resultId, String requestId) {
        if (root == null || !root.isObject()) return fetchFailure(DigiLockerStatus.FAILED, requestId, resultId, null, null, "PROVIDER_MALFORMED_RESPONSE");
        JsonNode data = root.get("data");
        JsonNode meta = root.get("meta");
        String providerRequestId = firstNonBlank(textOrNull(meta, "request_id"), requestId);
        String providerResponseId = firstNonBlank(textOrNull(meta, "response_id"), textOrNull(root, "response_id"));
        Instant completedAt = parseCompletedAt(textOrNull(meta, "completed_at"));
        String status = textOrNull(root, "status");
        Integer code = integerOrNull(root, "code");

        // HTTP 202 + pending is NOT verification failure + NOT verification. Keep result_id + allow merchant retry.
        if (status != null && status.equalsIgnoreCase("pending") && code != null && code == 202) {
            return new DigiLockerFetchResponse(DigiLockerStatus.PENDING, resultId, null, null, null,
                    providerRequestId, providerResponseId, completedAt, "DIGILOCKER_PENDING");
        }
        if (status == null || !status.equalsIgnoreCase("success") || code == null || code != 200) {
            return fetchFailure(DigiLockerStatus.FAILED, providerRequestId, resultId, null, null, "PROVIDER_REJECTED");
        }
        if (data == null || data.isNull() || !data.isObject()) return fetchFailure(DigiLockerStatus.FAILED, providerRequestId, resultId, null, null, "PROVIDER_MISSING_DATA");

        JsonNode returnedResultIdNode = data.get("result_id");
        boolean resultIdWasReturned = returnedResultIdNode != null && !returnedResultIdNode.isNull();
        String returnedResultId = trimmedOrNull(textOrNull(data, "result_id"));
        if (resultIdWasReturned && returnedResultId == null) {
            return fetchFailure(DigiLockerStatus.FAILED, providerRequestId, resultId, null, null, "DIGILOCKER_RESULT_ID_INVALID");
        }
        if (returnedResultId != null && !resultId.equals(returnedResultId)) {
            return fetchFailure(DigiLockerStatus.FAILED, providerRequestId, resultId, null, null, "DIGILOCKER_RESULT_ID_MISMATCH");
        }

        String name = trimmedOrNull(textOrNull(data, "name"));
        if (name == null) return fetchFailure(DigiLockerStatus.FAILED, providerRequestId, resultId, null, null, "PROVIDER_MISSING_NAME");

        String maskedAdharNumber = trimmedOrNull(textOrNull(data, "maskedAdharNumber"));   // original provider spelling
        // PROVIDER_SUCCESS + name; KYC applies holder name match. No verified inference here.
        return new DigiLockerFetchResponse(DigiLockerStatus.PROVIDER_SUCCESS,
                returnedResultId != null ? returnedResultId : resultId,
                trimmedOrNull(textOrNull(data, "uniqueId")),   // result_id / uniqueId / meta.response_id stay distinct
                maskedAdharNumber, name, providerRequestId, providerResponseId, completedAt, "DIGILOCKER_PROVIDER_SUCCESS");
    }

    private static DigiLockerInitiateResponse initiateFailure(
            DigiLockerStatus status, String requestId, String responseId, String safeCode) {
        return new DigiLockerInitiateResponse(status, null, null, requestId, responseId, null, safeCode);
    }

    private static DigiLockerFetchResponse fetchFailure(
            DigiLockerStatus status, String requestId, String resultId, String responseId, Instant completedAt, String safeCode) {
        return new DigiLockerFetchResponse(status, resultId, null, null, null, requestId, responseId, completedAt, safeCode);
    }

    private boolean hasCredentials() {
        return properties.getCustomerId() != null && !properties.getCustomerId().isBlank()
                && properties.getPrivateApiKey() != null && !properties.getPrivateApiKey().isBlank();
    }

    private String resolvePath(String configured, String fallback) {
        String path = configured == null || configured.isBlank() ? fallback : configured.trim();
        return path.startsWith("/") ? path : "/" + path;
    }

    private static String trimmedOrNull(String value) { return value == null || value.isBlank() ? null : value.trim(); }
    private static String firstNonBlank(String a, String b) { return a != null && !a.isBlank() ? a : b; }

    private static boolean isSafeAuthorizationUrl(String value) {
        try {
            java.net.URI uri = java.net.URI.create(value.trim());
            String scheme = uri.getScheme();
            return scheme != null && (scheme.equalsIgnoreCase("https") || scheme.equalsIgnoreCase("http"))
                    && uri.getHost() != null && !uri.getHost().isBlank();
        } catch (RuntimeException ex) { return false; }
    }

    private static Integer integerOrNull(JsonNode node, String field) {
        if (node == null || node.isNull() || !node.isObject()) return null;
        JsonNode value = node.get(field);
        if (value == null || value.isNull() || !value.isNumber() || value.isFloatingPointNumber()) return null;
        return value.asInt(-1);
    }

    private static String textOrNull(JsonNode node, String field) {
        if (node == null || node.isNull() || !node.isObject()) return null;
        JsonNode value = node.get(field);
        if (value == null || value.isMissingNode() || value.isNull()) return null;
        String text = value.asString();
        return text == null || text.isBlank() ? null : text;
    }

    private static Instant parseCompletedAt(String value) {
        if (value == null || value.isBlank()) return null;
        try { return Instant.parse(value.trim()); } catch (RuntimeException ignored) { }
        try { return OffsetDateTime.parse(value.trim()).toInstant(); } catch (RuntimeException ignored) { return null; }
    }

    private static DigiLockerStatus statusForHttp(int httpStatus) {
        if (httpStatus == 429 || httpStatus == 500 || httpStatus == 502 || httpStatus == 503 || httpStatus == 504) {
            return DigiLockerStatus.UNAVAILABLE;
        }
        return DigiLockerStatus.FAILED;
    }

    private static String safeCodeForHttp(int httpStatus) {
        return switch (httpStatus) {
            case 400 -> "PROVIDER_BAD_REQUEST";
            case 401 -> "PROVIDER_AUTHENTICATION_FAILED";
            case 403 -> "PROVIDER_ACCESS_DENIED";
            case 404 -> "PROVIDER_NOT_FOUND";
            case 422 -> "PROVIDER_REJECTED";
            case 429 -> "PROVIDER_RATE_LIMITED";
            case 503 -> "PROVIDER_UNAVAILABLE";
            default -> httpStatus >= 500 ? "PROVIDER_UNAVAILABLE" : "PROVIDER_ERROR";
        };
    }
}
