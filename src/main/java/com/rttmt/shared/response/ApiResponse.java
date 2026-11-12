package com.rttmt.shared.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.slf4j.MDC;

import java.time.Instant;
import java.util.Collections;
import java.util.List;

@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@JsonInclude(JsonInclude.Include.NON_NULL)
public class ApiResponse<T> {

    private boolean success;
    private String message;
    private T data;
    private ApiError error;
    private Instant timestamp;
    private String traceId;

    public static <T> ApiResponse<T> success(T data) {
        return success("Operation completed successfully", data);
    }

    public static <T> ApiResponse<T> success(String message, T data) {
        return ApiResponse.<T>builder()
                .success(true)
                .message(message)
                .data(data)
                .timestamp(Instant.now())
                .traceId(resolveTraceId())
                .build();
    }

    public static <T> ApiResponse<T> failure(String errorCode, String message) {
        return failure(errorCode, message, Collections.emptyList());
    }

    public static <T> ApiResponse<T> failure(String errorCode, String message, List<FieldErrorDetail> details) {
        return ApiResponse.<T>builder()
                .success(false)
                .message(message)
                .error(ApiError.builder()
                        .code(errorCode)
                        .message(message)
                        .details(details != null ? details : Collections.emptyList())
                        .build())
                .timestamp(Instant.now())
                .traceId(resolveTraceId())
                .build();
    }

    private static String resolveTraceId() {
        String traceId = MDC.get("traceId");
        if (traceId == null || traceId.isBlank()) {
            traceId = MDC.get("correlationId");
        }
        return traceId;
    }
}

