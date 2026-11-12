package com.rttmt.shared.response;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ApiResponseTest {

    @Test
    @DisplayName("Should create successful ApiResponse with data")
    void shouldCreateSuccessResponse() {
        MDC.put("traceId", "test-trace-123");
        try {
            ApiResponse<String> response = ApiResponse.success("Hello RTTMT");

            assertThat(response.isSuccess()).isTrue();
            assertThat(response.getMessage()).isEqualTo("Operation completed successfully");
            assertThat(response.getData()).isEqualTo("Hello RTTMT");
            assertThat(response.getError()).isNull();
            assertThat(response.getTimestamp()).isNotNull();
            assertThat(response.getTraceId()).isEqualTo("test-trace-123");
        } finally {
            MDC.clear();
        }
    }

    @Test
    @DisplayName("Should create failure ApiResponse with error details")
    void shouldCreateFailureResponseWithDetails() {
        FieldErrorDetail detail = FieldErrorDetail.builder()
                .field("merchantName")
                .rejectedValue("")
                .message("must not be blank")
                .build();

        ApiResponse<Void> response = ApiResponse.failure("VALIDATION_FAILED", "Invalid payload", List.of(detail));

        assertThat(response.isSuccess()).isFalse();
        assertThat(response.getMessage()).isEqualTo("Invalid payload");
        assertThat(response.getData()).isNull();
        assertThat(response.getError()).isNotNull();
        assertThat(response.getError().getCode()).isEqualTo("VALIDATION_FAILED");
        assertThat(response.getError().getDetails()).hasSize(1);
        assertThat(response.getError().getDetails().get(0).getField()).isEqualTo("merchantName");
    }
}

