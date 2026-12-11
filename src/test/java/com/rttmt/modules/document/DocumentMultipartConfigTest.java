package com.rttmt.modules.document;

import jakarta.servlet.MultipartConfigElement;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Proves the application's effective multipart limits: 5 MB per file and a 10 MB
 * request allowance. This complements DocumentValidatorTest, which proves the
 * same 5 MB ceiling in the backend validator.
 */
@SpringBootTest
@ActiveProfiles("test")
class DocumentMultipartConfigTest {

    @Autowired
    private MultipartConfigElement multipartConfig;

    @Test
    @DisplayName("Multipart limit is 5 MB per file and 10 MB per request")
    void multipartLimitsAreConfigured() {
        assertThat(multipartConfig.getMaxFileSize()).isEqualTo(5L * 1024 * 1024);
        assertThat(multipartConfig.getMaxRequestSize()).isEqualTo(10L * 1024 * 1024);
    }
}
