package com.rttmt.integration.msg91;

import com.rttmt.shared.exception.BaseException;
import org.springframework.http.HttpStatus;

/**
 * Raised when the MSG91 Widget API cannot complete a request: non-2xx,
 * provider error JSON, malformed/unexpected response, timeout, network
 * failure, CAPTCHA rejection, or missing required provider configuration.
 *
 * <p><b>Not email-specific.</b> Message is intentionally generic; provider
 * internals, credentials, OTP, reqId, JWT and raw bodies are never exposed.
 * Original cause retained for server-side diagnostics only. Verification is
 * never marked successful when this is thrown.
 */
public class Msg91WidgetException extends BaseException {

    public static final String ERROR_CODE = "MSG91_PROVIDER_ERROR";

    public Msg91WidgetException() {
        super("Mobile verification service is unavailable. Please try again later.",
                ERROR_CODE, HttpStatus.SERVICE_UNAVAILABLE);
    }

    public Msg91WidgetException(Throwable cause) {
        super("Mobile verification service is unavailable. Please try again later.",
                ERROR_CODE, HttpStatus.SERVICE_UNAVAILABLE, cause);
    }

    public Msg91WidgetException(String safeMessage) {
        super(safeMessage, ERROR_CODE, HttpStatus.SERVICE_UNAVAILABLE);
    }
}
