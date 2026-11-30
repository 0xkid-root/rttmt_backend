package com.rttmt.integration.providers.email;

/**
 * Meaningful internal result of an email delivery attempt.
 *
 * <p>Never carries raw provider responses, credentials, OTP, or recipient
 * payloads back to API consumers.
 *
 * @param success           whether the provider accepted the message
 * @param provider          provider name (e.g. {@code msg91}, {@code development})
 * @param providerMessageId provider-assigned id if any, else null
 * @param providerStatus    provider status string if any, else null
 * @param providerMessage   safe, human-readable summary, else null
 */
public record EmailDeliveryResult(
        boolean success,
        String provider,
        String providerMessageId,
        String providerStatus,
        String providerMessage
) {

    public static EmailDeliveryResult success(String provider, String providerMessageId, String providerStatus) {
        return new EmailDeliveryResult(true, provider, providerMessageId, providerStatus, null);
    }

    public static EmailDeliveryResult success(String provider, String providerMessageId, String providerStatus, String message) {
        return new EmailDeliveryResult(true, provider, providerMessageId, providerStatus, message);
    }
}
