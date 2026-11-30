package com.rttmt.integration.providers.email;

/**
 * Abstraction for email delivery, kept independent of any concrete vendor.
 *
 * <p>OTP business logic depends only on this interface. Implementations
 * (development, MSG91, ...) render/send according to their capabilities;
 * OTP generation, hashing, expiry, verification and rate limiting are never
 * delegated to the provider.
 *
 * @see EmailDeliveryRequest
 * @see EmailDeliveryResult
 */
public interface EmailProvider {

    /**
     * Deliver a single email.
     *
     * @param request fully built request; contains sensitive data (e.g. OTP),
     *                must never be logged in production
     * @return meaningful internal delivery result; raw provider response is never exposed
     * @throws EmailDeliveryException on provider rejection, non-2xx, timeout, or network failure
     */
    EmailDeliveryResult send(EmailDeliveryRequest request);
}
