package com.rttmt.shared.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.assertj.core.api.Assertions.assertThat;

class SecurityConfigTest {

    private final SecurityConfig securityConfig = new SecurityConfig(new ObjectMapper());

    @Test
    @DisplayName("PasswordEncoder should correctly hash and verify passwords using BCrypt")
    void passwordEncoderShouldHashAndVerify() {
        PasswordEncoder encoder = securityConfig.passwordEncoder();

        String rawPassword = "StrongPassword@123!";
        String encoded = encoder.encode(rawPassword);

        assertThat(encoded).isNotBlank();
        assertThat(encoded).isNotEqualTo(rawPassword);
        assertThat(encoder.matches(rawPassword, encoded)).isTrue();
        assertThat(encoder.matches("WrongPassword", encoded)).isFalse();
    }
}

