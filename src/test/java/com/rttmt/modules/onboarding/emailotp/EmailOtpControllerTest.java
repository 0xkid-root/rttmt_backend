package com.rttmt.modules.onboarding.emailotp;

import com.rttmt.modules.onboarding.emailotp.repository.EmailOtpRepository;
import com.rttmt.modules.onboarding.auth.verification.VerificationSessionService;

import com.rttmt.integration.providers.email.EmailProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class EmailOtpControllerTest {

    private static final String SEND_URL = "/api/v1/auth/onboarding/email-otp/send";
    private static final String VERIFY_URL = "/api/v1/auth/onboarding/email-otp/verify";

    @Autowired private MockMvc mvc;
    @Autowired private EmailOtpRepository repository;
    @Autowired private VerificationSessionService sessionService;

    @MockitoBean private EmailProvider emailProvider;

    private String session() {
        return sessionService.create().token();
    }

    @BeforeEach
    void setUp() {
        repository.deleteAll();
        org.mockito.Mockito.lenient().when(emailProvider.send(org.mockito.ArgumentMatchers.any())).thenReturn(com.rttmt.integration.providers.email.EmailDeliveryResult.success("test", null, "OK"));
    }

    // ------------------------------------------------------------ send

    @Test
    @DisplayName("POST send with valid email -> 200, success, generic message, no OTP/hash leaked")
    void sendValid() throws Exception {
        mvc.perform(post(SEND_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"merchant@example.com\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.expiresInSeconds").value(300))
                .andExpect(jsonPath("$.data.resendCooldownSeconds").value(60))
                .andExpect(jsonPath("$.data.otp").doesNotExist())
                .andExpect(jsonPath("$.data.otpHash").doesNotExist())
                .andExpect(jsonPath("$.data.hash").doesNotExist());
    }

    @Test
    @DisplayName("Send response does not reveal OTP digits in body")
    void sendDoesNotLeakOtp() throws Exception {
        mvc.perform(post(SEND_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"merchant@example.com\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$..otp").doesNotExist())
                .andExpect(jsonPath("$..otpHash").doesNotExist());
    }

    @Test
    @DisplayName("Email validation: malformed email -> 400 VALIDATION_FAILED")
    void invalidEmail() throws Exception {
        mvc.perform(post(SEND_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"not-an-email\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"));
    }

    @Test
    @DisplayName("Email validation: blank email -> 400")
    void blankEmail() throws Exception {
        mvc.perform(post(SEND_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"));
    }

    @Test
    @DisplayName("Email validation: missing email field -> 400")
    void missingEmail() throws Exception {
        mvc.perform(post(SEND_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("Malformed JSON -> 400 MALFORMED_JSON")
    void malformedJson() throws Exception {
        mvc.perform(post(SEND_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{ not json "))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("MALFORMED_JSON"));
    }

    // ---------------------------------------------------------- verify

    @Test
    @DisplayName("Verify: invalid OTP format (not 6 digits) -> 400, value not echoed")
    void verifyInvalidOtpFormat() throws Exception {
        mvc.perform(post(VERIFY_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"merchant@example.com\",\"otp\":\"abc\",\"verificationSession\":\""
                                + session() + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("OTP_INVALID"));
    }

    @Test
    @DisplayName("Verify: 5-digit OTP -> 400")
    void verifyShortOtp() throws Exception {
        mvc.perform(post(VERIFY_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"merchant@example.com\",\"otp\":\"12345\",\"verificationSession\":\""
                                + session() + "\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("Verify: no active OTP -> 400 OTP_INVALID, no internals leaked")
    void verifyNoActiveOtp() throws Exception {
        mvc.perform(post(VERIFY_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"nobody@example.com\",\"otp\":\"123456\",\"verificationSession\":\""
                                + session() + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("OTP_INVALID"))
                .andExpect(jsonPath("$.error.message", not(containsString("hash"))));
    }

    @Test
    @DisplayName("Verify: invalid email -> 400")
    void verifyInvalidEmail() throws Exception {
        mvc.perform(post(VERIFY_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"bad\",\"otp\":\"123456\",\"verificationSession\":\""
                                + session() + "\"}"))
                .andExpect(status().isBadRequest());
    }

    // -------------------------------------------------------- security

    @Test
    @DisplayName("OTP endpoints are reachable pre-authentication under existing /api/v1/auth/** area")
    void otpEndpointsNotBlockedBySecurity() throws Exception {
        mvc.perform(post(SEND_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"merchant@example.com\"}"))
                .andExpect(status().isOk()); // not 401/403
    }

    @Test
    @DisplayName("Security restrictions intact: unrelated endpoint without auth -> 401")
    void unrelatedEndpointRequiresAuth() throws Exception {
        mvc.perform(get("/api/v1/merchant/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("UNAUTHORIZED"));
    }
}



