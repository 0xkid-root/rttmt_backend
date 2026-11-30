package com.rttmt.integration.providers.email;

/**
 * Fallback {@link EmailProvider} used when no real provider is configured.
 *
 * <p>It is intentionally <b>not</b> a no-op: it never silently drops email.
 * Any send attempt fails safely with {@link EmailDeliveryException}. It never
 * emits OTP, message content, or credentials anywhere.
 */
public class UnconfiguredEmailProvider implements EmailProvider {

    public static final String PROVIDER_NAME = "unconfigured";

    @Override
    public EmailDeliveryResult send(EmailDeliveryRequest request) {
        throw new EmailDeliveryException();
    }
}
