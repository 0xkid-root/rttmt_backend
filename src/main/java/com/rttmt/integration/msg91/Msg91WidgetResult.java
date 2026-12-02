package com.rttmt.integration.msg91;

/**
 * Structured result of an MSG91 Widget call. NOT the raw provider response;
 * never exposes credentials. The {@code message} content (reqId / JWT /
 * verified identifier) is used internally by the service and never returned
 * to clients nor logged.
 *
 * @param success {@code type == "success"}
 * @param message provider {@code message} field (reqId / JWT / identifier); internal only
 * @param type    provider {@code type} field; internal only
 */
public record Msg91WidgetResult(boolean success, String message, String type) {

    /** Never expose provider payload (reqId / JWT / identifier) or credentials. */
    @Override
    public String toString() {
        return "Msg91WidgetResult[success=" + success + ", type=" + type + ", message=***]";
    }

    public static Msg91WidgetResult success(String message) {
        return new Msg91WidgetResult(true, message, "success");
    }

    public static Msg91WidgetResult failure(String type, String message) {
        return new Msg91WidgetResult(false, message, type);
    }
}

