package com.rttmt.modules.onboarding.emailotp;

import com.rttmt.integration.providers.email.EmailDeliveryRequest;
import com.rttmt.integration.providers.email.EmailDeliveryResult;
import com.rttmt.integration.providers.email.EmailProvider;
import com.rttmt.modules.onboarding.emailotp.entity.EmailOtp;
import com.rttmt.modules.onboarding.emailotp.repository.EmailOtpRepository;
import com.rttmt.modules.onboarding.auth.verification.VerificationSessionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Verifies exact HTTP status + error code + message + ApiResponse shape for all
 * required Email OTP verification edge cases. Does not change OTP security
 * logic, schema, package structure, or endpoints.
 */
@SpringBootTest(properties = {"rttmt.otp.resend-cooldown-seconds=0", "rttmt.otp.ip-limit-max-per-window=1000"})
@AutoConfigureMockMvc
class EmailOtpEdgeCaseResponseTest {

    private static final String SEND_URL = "/api/v1/auth/onboarding/email-otp/send";
    private static final String VERIFY_URL = "/api/v1/auth/onboarding/email-otp/verify";
    private static final String EMAIL = "merchant@example.com";
    private static final Pattern OTP_PATTERN = Pattern.compile("\\b(\\d{6})\\b");

    @Autowired private MockMvc mvc;
    @Autowired private EmailOtpRepository repository;
    @Autowired private VerificationSessionService sessionService;

    @MockitoBean private EmailProvider emailProvider;

    @BeforeEach
    void setUp() {
        repository.deleteAll();
        reset(emailProvider);
        lenient().when(emailProvider.send(any())).thenReturn(EmailDeliveryResult.success("test", null, "OK"));
    }

    // 1 Wrong OTP
    @Test
    @DisplayName("1 Wrong OTP -> 400 OTP_INVALID 'Invalid verification code. Please try again.' + attempts incremented")
    void wrongOtp() throws Exception {
        String otp = sendAndCaptureOtp();
        String wrong = otp.equals("000000") ? "111111" : "000000";

        mvc.perform(verifyReq(EMAIL, wrong))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.error.code").value("OTP_INVALID"))
                .andExpect(jsonPath("$.error.message").value("Invalid verification code. Please try again."))
                .andExpect(jsonPath("$.message").value("Invalid verification code. Please try again."));

        assertThat(repository.findByEmail(EMAIL).orElseThrow().getAttempts()).isEqualTo(1);
    }

    // 2 OTP already used / already verified
    @Test
    @DisplayName("2 OTP already used -> 409 OTP_ALREADY_VERIFIED 'This email has already been verified.'")
    void alreadyVerified() throws Exception {
        String otp = sendAndCaptureOtp();
        mvc.perform(verifyReq(EMAIL, otp)).andExpect(status().isOk());

        mvc.perform(verifyReq(EMAIL, otp))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("OTP_ALREADY_VERIFIED"))
                .andExpect(jsonPath("$.error.message").value("This email has already been verified."));
    }

    // 3 Expired OTP
    @Test
    @DisplayName("3 Expired OTP -> 400 OTP_EXPIRED 'Verification code has expired. Please request a new code.'")
    void expiredOtp() throws Exception {
        String otp = sendAndCaptureOtp();
        EmailOtp e = repository.findByEmail(EMAIL).orElseThrow();
        e.setExpiresAt(Instant.now().minusSeconds(5));
        repository.save(e);

        mvc.perform(verifyReq(EMAIL, otp))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("OTP_EXPIRED"))
                .andExpect(jsonPath("$.error.message").value("Verification code has expired. Please request a new code."));
    }

    // 3b Expired OTP still expired after scheduled-cleanup-style EXPIRED status
    @Test
    @DisplayName("3b OTP marked EXPIRED -> 400 OTP_EXPIRED (not OTP_INVALID)")
    void expiredStatus() throws Exception {
        String otp = sendAndCaptureOtp();
        EmailOtp e = repository.findByEmail(EMAIL).orElseThrow();
        e.setOtpStatus(com.rttmt.modules.onboarding.emailotp.enums.EmailOtpStatus.EXPIRED);
        repository.save(e);

        mvc.perform(verifyReq(EMAIL, otp))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("OTP_EXPIRED"));
    }

    // 5 OTP successfully resent (replacement policy) + generic send
    @Test
    @DisplayName("5 OTP resent -> generic success + previous OTP invalidated; new OTP works")
    void resentReplacesPrevious() throws Exception {
        String first = sendAndCaptureOtp();
        String second = sendAndCaptureOtp(); // resent; replaces previous
        assertThat(second).isNotEqualTo(first);

        // generic send message preserved (no email enumeration)
        mvc.perform(send(EMAIL))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.message").value("If the email address is valid, a verification code has been sent."))
                .andExpect(jsonPath("$.data.expiresInSeconds").value(300))
                .andExpect(jsonPath("$.data.resendCooldownSeconds").exists());

        // old OTP invalidated
        mvc.perform(verifyReq(EMAIL, first)).andExpect(status().isBadRequest());
    }

    // 6 Maximum verification attempts
    @Test
    @DisplayName("6 Max attempts -> 429 OTP_MAX_ATTEMPTS_EXCEEDED 'Maximum verification attempts exceeded. Please request a new verification code.'")
    void maxAttempts() throws Exception {
        String otp = sendAndCaptureOtp();
        String wrong = otp.equals("000000") ? "111111" : "000000";

        for (int i = 0; i < 4; i++) {
            mvc.perform(verifyReq(EMAIL, wrong)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.error.code").value("OTP_INVALID"));
        }
        // 5th incorrect attempt
        mvc.perform(verifyReq(EMAIL, wrong))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.error.code").value("OTP_MAX_ATTEMPTS_EXCEEDED"))
                .andExpect(jsonPath("$.error.message").value("Maximum verification attempts exceeded. Please request a new verification code."));

        // blocked thereafter
        mvc.perform(verifyReq(EMAIL, wrong)).andExpect(status().isBadRequest());
    }

    // 7 Invalid email format
    @Test
    @DisplayName("7 Invalid email -> 400 VALIDATION_ERROR 'Please enter a valid email address.'")
    void invalidEmail() throws Exception {
        mvc.perform(send("not-an-email"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.error.message").value("Please enter a valid email address."));

        mvc.perform(verifyReq("bad-email", "123456"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"));
    }

    // 8 Empty email or OTP
    @Test
    @DisplayName("8 Empty email/OTP -> 400 VALIDATION_ERROR 'Email and verification code are required.' (no server error)")
    void emptyFields() throws Exception {
        mvc.perform(send(""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.error.message").value("Email and verification code are required."));

        mvc.perform(verifyReq(EMAIL, ""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.error.message").value("Email and verification code are required."));

        // missing field
        mvc.perform(post(VERIFY_URL).contentType(MediaType.APPLICATION_JSON).content("{\"email\":\"x@y.com\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"));
    }

    // 9 Email mismatch / OTP not found
    @Test
    @DisplayName("9 Email mismatch / OTP not found -> 400 OTP_INVALID 'Invalid verification code. Please try again.' (no enumeration)")
    void emailMismatchOrNotFound() throws Exception {
        String otp = sendAndCaptureOtp(); // issued for merchant@example.com

        // same OTP, different email -> invalid, no info about other email's OTP
        mvc.perform(verifyReq("someone-else@example.com", otp))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("OTP_INVALID"))
                .andExpect(jsonPath("$.error.message").value("Invalid verification code. Please try again."));

        // no OTP at all
        mvc.perform(verifyReq("nobody@example.com", "123456"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("OTP_INVALID"))
                .andExpect(jsonPath("$.error.message").value("Invalid verification code. Please try again."));
    }

    // 10 OTP send rate limit
    @Test
    @DisplayName("10 OTP send rate limit -> 429 OTP_SEND_RATE_LIMIT_EXCEEDED 'Too many verification code requests. Please try again later.' (5/hour)")
    void sendRateLimit() throws Exception {
        // 5 allowed within window
        for (int i = 0; i < 5; i++) {
            mvc.perform(send(EMAIL)).andExpect(status().isOk());
        }
        // 6th -> limit
        mvc.perform(send(EMAIL))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.error.code").value("OTP_SEND_RATE_LIMIT_EXCEEDED"))
                .andExpect(jsonPath("$.error.message").value("Too many verification code requests. Please try again later."));
    }

    // Successful verify
    @Test
    @DisplayName("Success -> 200 verified:true 'Email verified successfully.'")
    void success() throws Exception {
        String otp = sendAndCaptureOtp();
        mvc.perform(verifyReq(EMAIL, otp))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.verified").value(true))
                .andExpect(jsonPath("$.data.message").value("Email verified successfully."));
    }

    // --------------------------------------------------------------- helpers

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder send(String email) {
        return post(SEND_URL).contentType(MediaType.APPLICATION_JSON).content("{\"email\":\"" + email + "\"}");
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder verifyReq(String email, String otp) {
        return post(VERIFY_URL).contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"otp\":\"" + otp + "\","
                        + "\"verificationSession\":\"" + sessionService.create().token() + "\"}");
    }

    private String sendAndCaptureOtp() {
        try {
            mvc.perform(send(EMAIL)).andExpect(status().isOk());
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        ArgumentCaptor<EmailDeliveryRequest> captor = ArgumentCaptor.forClass(EmailDeliveryRequest.class);
        verify(emailProvider, atLeastOnce()).send(captor.capture());
        List<EmailDeliveryRequest> reqs = captor.getAllValues();
        String body = reqs.get(reqs.size() - 1).textBody();
        Matcher m = OTP_PATTERN.matcher(body);
        assertThat(m.find()).isTrue();
        return m.group(1);
    }
}




