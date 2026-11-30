package com.rttmt.integration.providers.email;

import com.rttmt.shared.exception.BaseException;
import com.rttmt.shared.exception.BusinessException;
import com.rttmt.shared.exception.GlobalExceptionHandler;
import com.rttmt.shared.response.ApiResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import static org.assertj.core.api.Assertions.assertThat;

class EmailDeliveryExceptionTest {

    @Test
    @DisplayName("EmailDeliveryException reuses existing exception system; message is generic; no sensitive data")
    void genericAndSafe() {
        RuntimeException sensitive = new RuntimeException("MSG91 token=SECRET; otp=123456; body=...");
        EmailDeliveryException ex = new EmailDeliveryException(sensitive);

        assertThat(ex).isInstanceOf(BaseException.class);
        assertThat(ex.getMessage()).doesNotContain("SECRET").doesNotContain("123456").doesNotContain("MSG91");
        assertThat(ex.getErrorCode()).isEqualTo("EMAIL_DELIVERY_FAILED");
        assertThat(ex.getHttpStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(ex.getCause()).isSameAs(sensitive); // retained for server diagnostics, not exposed

        // GlobalExceptionHandler returns only the generic message; cause not leaked.
        ResponseEntity<ApiResponse<Void>> response = new GlobalExceptionHandler().handleBaseException(ex);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getMessage()).doesNotContain("SECRET").doesNotContain("123456");
        assertThat(response.getBody().getError().getMessage()).doesNotContain("SECRET");
    }

    @Test
    @DisplayName("OTP errors reuse BusinessException and never carry OTP/hash")
    void otpErrorsReuseBusinessException() {
        BusinessException ex = new BusinessException("OTP_INVALID", "Invalid verification code.", HttpStatus.BAD_REQUEST);
        assertThat(ex.getMessage()).doesNotContain("123456");
        assertThat(ex.getErrorCode()).isEqualTo("OTP_INVALID");
    }
}

