package com.rttmt.integration.providers.email;

import java.util.Map;

/**
 * Vendor-neutral email delivery request.
 *
 * @param to                recipient email (already normalized)
 * @param toName            recipient display name, may be null
 * @param subject           subject for providers that use it (not needed for template providers)
 * @param textBody          rendered plain-text body for non-template providers; never logged in production
 * @param templateVariables variables for template providers (e.g. MSG91); contains sensitive data such
 *                          as the OTP under a canonical key; must never be logged in production
 */
public record EmailDeliveryRequest(
        String to,
        String toName,
        String subject,
        String textBody,
        Map<String, String> templateVariables
) {

    /** Canonical template variable key used for the OTP value. */
    public static final String TEMPLATE_VAR_OTP = "otp";

    public EmailDeliveryRequest {
        templateVariables = templateVariables == null ? Map.of() : Map.copyOf(templateVariables);
    }
}
