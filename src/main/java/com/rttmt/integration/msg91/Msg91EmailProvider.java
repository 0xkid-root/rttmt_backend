package com.rttmt.integration.msg91;

import com.rttmt.integration.providers.email.EmailDeliveryException;
import com.rttmt.integration.providers.email.EmailDeliveryRequest;
import com.rttmt.integration.providers.email.EmailDeliveryResult;
import com.rttmt.integration.providers.email.EmailProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * {@link EmailProvider} backed by the MSG91 Email Send API.
 *
 * <p><b>Endpoint:</b> {@code POST https://control.msg91.com/api/v5/email/send}
 * <br><b>Headers:</b> {@code Content-Type: application/json}, {@code authkey: <MSG91_AUTHKEY>}
 *
 * <p><b>OTP ownership stays in RTTMT.</b> MSG91 only delivers. The backend
 * generates/hashes/expires/verifies the OTP; here we only pass the already
 * generated OTP as a template variable ({@code rttmt.mail.msg91.template-otp-variable},
 * default {@code OTP}) for the configured {@code template-id}. MSG91 never
 * generates or manages OTP.
 *
 * <p><b>Payload</b> (verified MSG91 format; see MSG91 docs "Send Email" /
 * "Sending Emails Using Handlebars"):
 * <pre>{@code
 * {
 *   "recipients": [ { "to": [ {"name": "...", "email": "..."} ],
 *                     "variables": { "otp": "123456", ... } } ],
 *   "from": { "name": "...", "email": "no-reply@rttmt.in" },
 *   "domain": "rttmt.in",
 *   "template_id": "<ACTUAL_TEMPLATE_ID>"
 * }
 * }</pre>
 *
 * <p><b>Security:</b> authkey is read from configuration, sent only in the
 * {@code authkey} header, and <b>never logged</b>, returned, or exposed.
 * Recipient payloads and OTP are never logged. Raw MSG91 responses are never
 * returned to callers. <b>No retry</b> on email send (avoids duplicate emails);
 * non-2xx, provider-error, timeout and network failures surface as
 * {@link EmailDeliveryException}. Connection/read timeouts are configured.
 */
public class Msg91EmailProvider implements EmailProvider {

    private static final Logger log = LoggerFactory.getLogger(Msg91EmailProvider.class);

    private final RestClient restClient;
    private final Msg91Properties properties;
    private final ObjectMapper objectMapper;
    private final String fromName;

    public Msg91EmailProvider(RestClient restClient,
                              Msg91Properties properties,
                              ObjectMapper objectMapper,
                              String fromName) {
        this.restClient = restClient;
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.fromName = fromName;
    }

    @Override
    public EmailDeliveryResult send(EmailDeliveryRequest request) {
        Map<String, Object> payload = buildPayload(request);

        try {
            String body = restClient.post()
                    .uri(properties.getBaseUrl())
                    .header("Content-Type", "application/json")
                    .header("authkey", properties.getAuthkey())
                    .body(payload)
                    .retrieve()
                    .body(String.class);

            EmailDeliveryResult result = parseResult(body);
            if (!result.success()) {
                // Provider returned 2xx but a provider-level error; treat as failure. Do not leak raw body.
                log.warn("MSG91 email rejected: provider status={}", result.providerStatus());
                throw new EmailDeliveryException();
            }
            return result;
        } catch (RestClientResponseException ex) {
            // non-2xx. Do NOT log response body (may echo sensitive data); do not leak.
            log.warn("MSG91 email rejected: HTTP {}", ex.getStatusCode().value());
            throw new EmailDeliveryException(ex);
        } catch (ResourceAccessException ex) {
            // timeout / network failure
            log.warn("MSG91 email delivery failed: transport/timeout");
            throw new EmailDeliveryException(ex);
        } catch (RestClientException ex) {
            log.warn("MSG91 email delivery failed");
            throw new EmailDeliveryException(ex);
        }
    }

    /** Build verified MSG91 payload; contains sensitive OTP; never logged. */
    Map<String, Object> buildPayload(EmailDeliveryRequest request) {
        Map<String, Object> to = new LinkedHashMap<>();
        if (request.toName() != null && !request.toName().isBlank()) {
            to.put("name", request.toName());
        }
        to.put("email", request.to());

        Map<String, String> variables = new LinkedHashMap<>(request.templateVariables());
        // Map canonical OTP key to the actual template variable name in your MSG91 template.
        String otpVar = properties.getTemplateOtpVariable();
        if (variables.containsKey(EmailDeliveryRequest.TEMPLATE_VAR_OTP)
                && otpVar != null && !otpVar.isBlank()
                && !otpVar.equals(EmailDeliveryRequest.TEMPLATE_VAR_OTP)) {
            variables.put(otpVar, variables.remove(EmailDeliveryRequest.TEMPLATE_VAR_OTP));
        }

        Map<String, Object> recipient = new LinkedHashMap<>();
        recipient.put("to", List.of(to));
        recipient.put("variables", variables);

        Map<String, Object> from = new LinkedHashMap<>();
        from.put("name", fromName);
        from.put("email", properties.getFromEmail());

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("recipients", new ArrayList<>(List.of(recipient)));
        payload.put("from", from);
        payload.put("domain", properties.getDomain());
        payload.put("template_id", properties.getTemplateId());
        return payload;
    }

    /** Parse MSG91 response into a safe internal result; raw response not exposed. */
    EmailDeliveryResult parseResult(String body) {
        String status = null;
        String message = null;
        String uniqueId = null;
        if (body != null && !body.isBlank()) {
            try {
                JsonNode root = objectMapper.readTree(body);
                status = textOrNull(root, "status");
                message = textOrNull(root, "message");
                // MSG91 success sample: {"data":{"data":{"unique_id":"..."},"errors":{}},"status":"success",...}
                JsonNode data = root.path("data");
                uniqueId = firstNonNull(
                        textOrNull(data.path("data"), "unique_id"),
                        textOrNull(data, "unique_id"),
                        textOrNull(root, "unique_id"));
            } catch (RuntimeException ex) {
                // Non-JSON 2xx body; treat as accepted but no id. Do not log raw body.
                log.debug("MSG91 returned a non-JSON success body");
            }
        }
        boolean success = status == null || "success".equalsIgnoreCase(status);
        return new EmailDeliveryResult(success, Msg91Properties.PROVIDER_MSG91, uniqueId, status,
                success ? message : null);
    }

    private static String firstNonNull(String a, String b, String c) {
        if (a != null) {
            return a;
        }
        if (b != null) {
            return b;
        }
        return c;
    }

    private static String textOrNull(JsonNode node, String field) {
        if (node == null || node.isMissingNode()) {
            return null;
        }
        JsonNode v = node.path(field);
        if (v.isMissingNode() || v.isNull()) {
            return null;
        }
        String s = v.asString();
        return (s == null || s.isBlank()) ? null : s;
    }
}

