package com.rttmt.integration.msg91;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * MSG91 <b>Widget API</b> provider for Mobile OTP. Pure HTTP/parse layer; no
 * onboarding business logic. Reuses existing {@link Msg91Properties}; nothing
 * email-specific; does not alter {@link Msg91EmailProvider}.
 *
 * <p>Base URL: {@code https://api.msg91.com/api/v5/widget}. Timeouts +
 * non-2xx + error-JSON + malformed + timeout + network handled.
 * <b>No retry</b> (avoids duplicate OTP sends / double verification). Sensitive
 * data (Authkey, TokenAuth, OTP, JWT, reqId, recipient, raw body) is never
 * logged or returned.
 *
 * <ul>
 *   <li>{@link #sendOtp(String)} → POST {@code /sendOtp} {widgetId, identifier, tokenAuth}; {@code message}=reqId.</li>
 *   <li>{@link #verifyOtp(String, String)} → POST {@code /verifyOtp} {widgetId, reqId, otp} + {@code authkey}; {@code message}=JWT.</li>
 *   <li>{@link #verifyAccessToken(String)} → POST {@code /verifyAccessToken} {access-token} + {@code authkey}; {@code message}=identifier.</li>
 * </ul>
 * Provider-level rejection (e.g. invalid OTP / CAPTCHA / `type!=success`) → {@link Msg91WidgetResult#failure};
 * transport/non-2xx/malformed → {@link Msg91WidgetException}. 
 */
public class Msg91WidgetProvider {

    public static final String PROVIDER_NAME = "msg91-widget";

    private static final Logger log = LoggerFactory.getLogger(Msg91WidgetProvider.class);

    private final RestClient restClient;
    private final Msg91Properties properties;
    private final ObjectMapper objectMapper;

    public Msg91WidgetProvider(RestClient restClient, Msg91Properties properties, ObjectMapper objectMapper) {
        this.restClient = restClient;
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    /** Convenience factory wiring a timeout-configured {@link RestClient} on the widget base URL. */
    public static Msg91WidgetProvider create(Msg91Properties properties, ObjectMapper objectMapper) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout((int) properties.getConnectTimeout().toMillis());
        requestFactory.setReadTimeout((int) properties.getReadTimeout().toMillis());
        RestClient client = RestClient.builder()
                .baseUrl(properties.getWidgetBaseUrl())
                .requestFactory(requestFactory)
                .build();
        return new Msg91WidgetProvider(client, properties, objectMapper);
    }

    /** API 1 — Send OTP. */
    public Msg91WidgetResult sendOtp(String identifier) {
        requireWidgetConfig();
        if (identifier == null || identifier.isBlank()) {
            throw new Msg91WidgetException("Invalid request.");
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("widgetId", properties.getWidgetId());
        body.put("identifier", identifier);
        body.put("tokenAuth", properties.getTokenAuth());
        return post("/sendOtp", body, false, "sendOtp");
    }

    /** API 2 — Verify OTP. */
    public Msg91WidgetResult verifyOtp(String reqId, String otp) {
        requireWidgetConfig();
        if (reqId == null || reqId.isBlank() || otp == null || otp.isBlank()) {
            throw new Msg91WidgetException("Invalid request.");
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("widgetId", properties.getWidgetId());
        body.put("reqId", reqId);
        body.put("otp", otp);
        return post("/verifyOtp", body, true, "verifyOtp");
    }

    /** API 3 — Verify Access Token. */
    public Msg91WidgetResult verifyAccessToken(String accessToken) {
        requireWidgetConfig();
        if (accessToken == null || accessToken.isBlank()) {
            throw new Msg91WidgetException("Invalid request.");
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("access-token", accessToken);
        return post("/verifyAccessToken", body, true, "verifyAccessToken");
    }

    // -------------------------------------------------------------- internals

    private Msg91WidgetResult post(String path, Map<String, Object> body, boolean authkey, String operation) {
        try {
            RestClient.RequestBodySpec spec = restClient.post()
                    .uri(path)
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json");
            if (authkey) {
                spec.header("authkey", properties.getAuthkey());
            }
            String responseBody = spec.body(body).retrieve().body(String.class);
            return parseResult(responseBody, operation);
        } catch (Msg91WidgetException ex) {
            throw ex;
        } catch (RestClientResponseException ex) {
            log.warn("MSG91 widget {} rejected: HTTP {}", operation, ex.getStatusCode().value());
            throw new Msg91WidgetException(ex);
        } catch (ResourceAccessException ex) {
            log.warn("MSG91 widget {} failed: transport/timeout", operation);
            throw new Msg91WidgetException(ex);
        } catch (RestClientException ex) {
            log.warn("MSG91 widget {} failed", operation);
            throw new Msg91WidgetException(ex);
        } catch (RuntimeException ex) {
            log.warn("MSG91 widget {} failed", operation);
            throw new Msg91WidgetException(ex);
        }
    }

    /** Parse {type,message}; `type=success` => success; never log raw body. */
    Msg91WidgetResult parseResult(String body, String operation) {
        if (body == null || body.isBlank()) {
            log.warn("MSG91 widget {} returned empty body", operation);
            throw new Msg91WidgetException();
        }
        final JsonNode root;
        try {
            root = objectMapper.readTree(body);
        } catch (RuntimeException ex) {
            log.warn("MSG91 widget {} returned malformed body", operation);
            throw new Msg91WidgetException(ex);
        }
        if (root == null || !root.isObject()) {
            throw new Msg91WidgetException();
        }
        String type = textOrNull(root, "type");
        String message = textOrNull(root, "message");
        if ("success".equalsIgnoreCase(type)) {
            if (message == null || message.isBlank()) {
                // success requires a message (reqId / JWT / identifier)
                throw new Msg91WidgetException();
            }
            return Msg91WidgetResult.success(message);
        }
        // provider-level rejection (invalid OTP, CAPTCHA, error, ...) — no sensitive logging
        return Msg91WidgetResult.failure(type != null ? type : "error", null);
    }

    private void requireWidgetConfig() {
        try {
            properties.validateWidgetRequired();
        } catch (RuntimeException ex) {
            // safe message; do not leak config values
            throw new Msg91WidgetException("Mobile verification is not configured.");
        }
    }

    private static String textOrNull(JsonNode node, String field) {
        JsonNode v = node.path(field);
        if (v.isMissingNode() || v.isNull()) {
            return null;
        }
        String s = v.asString();
        return (s == null || s.isBlank()) ? null : s;
    }
}
