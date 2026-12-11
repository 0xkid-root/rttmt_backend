package com.rttmt.modules.onboarding.auth;

import com.rttmt.integration.providers.email.EmailDeliveryResult;
import com.rttmt.integration.providers.email.EmailProvider;
import com.rttmt.modules.onboarding.emailotp.entity.EmailOtp;
import com.rttmt.modules.onboarding.emailotp.enums.EmailOtpStatus;
import com.rttmt.modules.onboarding.emailotp.repository.EmailOtpRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HTTP contract for starting an onboarding verification session, and proof that
 * an invalid session is rejected before the OTP challenge is consumed.
 */
@SpringBootTest(properties = {"rttmt.otp.resend-cooldown-seconds=0"})
@AutoConfigureMockMvc
class OnboardingVerificationSessionControllerTest {

    private static final String SESSION_URL = "/api/v1/auth/onboarding/verification-session";
    private static final String EMAIL_SEND_URL = "/api/v1/auth/onboarding/email-otp/send";
    private static final String EMAIL_VERIFY_URL = "/api/v1/auth/onboarding/email-otp/verify";
    private static final String EMAIL = "session-check@example.com";

    @Autowired private MockMvc mvc;
    @Autowired private EmailOtpRepository emailOtpRepository;

    @MockitoBean private EmailProvider emailProvider;

    @BeforeEach
    void setUp() {
        emailOtpRepository.deleteAll();
        lenient().when(emailProvider.send(any()))
                .thenReturn(EmailDeliveryResult.success("test", null, "OK"));
    }

    @Test
    @DisplayName("POST verification-session is public and returns an opaque session with expiry")
    void createsSession() throws Exception {
        mvc.perform(post(SESSION_URL))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.verificationSession").isNotEmpty())
                .andExpect(jsonPath("$.data.expiresAt").isNotEmpty())
                .andExpect(jsonPath("$.data.expiresInSeconds").value(1800));
    }

    @Test
    @DisplayName("Each call creates a distinct session token")
    void sessionsAreUnique() throws Exception {
        String first = sessionToken();
        String second = sessionToken();
        assertThat(first).isNotEqualTo(second);
    }

    @Test
    @DisplayName("An invalid session is rejected before the email OTP challenge is consumed")
    void invalidSessionDoesNotConsumeOtpChallenge() throws Exception {
        mvc.perform(post(EMAIL_SEND_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + EMAIL + "\"}"))
                .andExpect(status().isOk());

        EmailOtp before = emailOtpRepository.findByEmail(EMAIL).orElseThrow();
        assertThat(before.getOtpStatus()).isEqualTo(EmailOtpStatus.PENDING);
        String hashBefore = before.getOtpHash();

        mvc.perform(post(EMAIL_VERIFY_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + EMAIL + "\",\"otp\":\"123456\","
                                + "\"verificationSession\":\"not-a-session\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("VERIFICATION_SESSION_INVALID"));

        EmailOtp after = emailOtpRepository.findByEmail(EMAIL).orElseThrow();
        assertThat(after.getOtpStatus()).isEqualTo(EmailOtpStatus.PENDING);
        assertThat(after.getAttempts()).isZero();
        assertThat(after.getVerifiedAt()).isNull();
        assertThat(after.getOtpHash()).isEqualTo(hashBefore);
    }

    @Test
    @DisplayName("Verify requires a verification session")
    void missingSessionIsRejected() throws Exception {
        mvc.perform(post(EMAIL_VERIFY_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + EMAIL + "\",\"otp\":\"123456\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"));
    }

    private String sessionToken() throws Exception {
        String body = mvc.perform(post(SESSION_URL))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        int idx = body.indexOf("\"verificationSession\":\"");
        String rest = body.substring(idx + "\"verificationSession\":\"".length());
        return rest.substring(0, rest.indexOf('"'));
    }
}
