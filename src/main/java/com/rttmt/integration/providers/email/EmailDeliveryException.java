package com.rttmt.integration.providers.email;

import com.rttmt.shared.exception.BaseException;
import org.springframework.http.HttpStatus;

/**
 * Raised when an {@link EmailProvider} cannot deliver a message.
 *
 * <p>The message is intentionally generic so provider internals, credentials,
 * or message content are never exposed to API consumers or written to logs.
 * The original cause is retained for server-side diagnostics only.
 */
public class EmailDeliveryException extends BaseException {

    public static final String ERROR_CODE = "EMAIL_DELIVERY_FAILED";

    public EmailDeliveryException() {
        super("Email delivery failed. Please try again later.", ERROR_CODE, HttpStatus.SERVICE_UNAVAILABLE);
    }

    public EmailDeliveryException(Throwable cause) {
        super("Email delivery failed. Please try again later.", ERROR_CODE, HttpStatus.SERVICE_UNAVAILABLE, cause);
    }
}
