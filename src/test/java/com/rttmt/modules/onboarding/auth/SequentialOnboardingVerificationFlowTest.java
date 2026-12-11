package com.rttmt.modules.onboarding.auth;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rttmt.integration.msg91.Msg91WidgetProvider;
import com.rttmt.integration.msg91.Msg91WidgetResult;
import com.rttmt.integration.providers.email.EmailDeliveryRequest;
import com.rttmt.integration.providers.email.EmailDeliveryResult;
import com.rttmt.integration.providers.email.EmailProvider;
import com.rttmt.modules.onboarding.auth.verification.VerificationChannel;
import com.rttmt.modules.onboarding.auth.verification.VerificationGrantService;
import com.rttmt.modules.onboarding.auth.verification.VerificationSessionService;
import com.rttmt.modules.onboarding.auth.verification.repository.VerificationGrantRepository;
import com.rttmt.modules.onboarding.auth.verification.repository.VerificationSessionRepository;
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

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end HTTP contract for the Account Verification screen:
 *
 * <pre>
 * EMAIL SEND -> EMAIL VERIFY -> MOBILE SEND -> MOBILE VERIFY -> TOKEN
 * </pre>
 *
 * <p>The first OTP-send call creates the verification session automatically and
 * returns its opaque token; no separate empty-session request is made. The same
 * session is reused for the second contact and for token issuance. Mobile-first
 * initiation is covered as well.
 *
 * <p>The real MySQL persistence and Flyway schema are used. Only the external
 * delivery/verification providers are mocked.
 */
@SpringBootTest(properties = {"rttmt.otp.resend-cooldown-seconds=0"})
@AutoConfigureMockMvc
class SequentialOnboardingVerificationFlowTest {

    private static final String EMAIL_SEND = "/api/v1/auth/onboarding/email-otp/send";
    private static final String EMAIL_VERIFY = "/api/v1/auth/onboarding/email-otp/verify";
    private static final String MOBILE_SEND = "/api/v1/auth/onboarding/mobile-otp/send";
    private static final String MOBILE_VERIFY = "/api/v1/auth/onboarding/mobile-otp/verify";
    private static final String TOKEN = "/api/v1/auth/onboarding/token";
    private static final Pattern EMAIL_OTP = Pattern.compile("\\b(\\d{6})\\b");

    @Autowired private MockMvc mvc;
    @Autowired private VerificationSessionService sessionService;
    @Autowired private VerificationGrantService grantService;
    @Autowired private VerificationSessionRepository sessionRepository;
    @Autowired private VerificationGrantRepository grantRepository;

    @MockitoBean private EmailProvider emailProvider;
    @MockitoBean private Msg91WidgetProvider widgetProvider;

    private final ObjectMapper objectMapper = new ObjectMapper();

    private String email;
    private String mobile;

    @BeforeEach
    void setUp() {
        String unique = UUID.randomUUID().toString().replace("-", "");
        email = "flow-" + unique + "@example.com";
        mobile = "91" + ThreadLocalRandom.current().nextLong(6_000_000_000L, 10_000_000_000L);

        reset(emailProvider, widgetProvider);
        lenient().when(emailProvider.send(any()))
                .thenReturn(EmailDeliveryResult.success("test", null, "OK"));
        when(widgetProvider.sendOtp(anyString()))
                .thenReturn(Msg91WidgetResult.success("req-" + unique));
        when(widgetProvider.verifyOtp(anyString(), anyString()))
                .thenReturn(Msg91WidgetResult.success("provider-access-token"));
        // MSG91 returns the verified identifier; it must match the normalized mobile.
        when(widgetProvider.verifyAccessToken(anyString()))
                .thenReturn(Msg91WidgetResult.success(mobile));
    }

    @Test
    @DisplayName("Email-first: send creates the session, verify email -> same session mobile -> token")
    void emailFirstFlowCreatesAndReusesOneSession() throws Exception {
        // 1. Email send without mobile and without a session.
        JsonNode emailSend = okJson(EMAIL_SEND, Map.of("email", email));
        String session = emailSend.path("data").path("verificationSession").asText();
        assertThat(session).isNotBlank();
        assertThat(emailSend.path("data").path("sessionExpiresAt").asText()).isNotBlank();
        assertThat(emailSend.path("data").path("sessionExpiresInSeconds").asLong()).isPositive();
        assertThat(sessionService.requireActive(session).getId()).isNotNull();

        // 2. Email verify with the auto-created session.
        String otp = captureEmailOtp();
        JsonNode emailVerify = okJson(EMAIL_VERIFY, Map.of(
                "email", email,
                "otp", otp,
                "verificationSession", session));
        String emailGrant = emailVerify.path("data").path("verificationGrant").asText();
        assertThat(emailGrant).isNotBlank();
        assertThat(grantService.validate(emailGrant, VerificationChannel.EMAIL, email)
                .belongsTo(sessionService.requireActive(session).getId())).isTrue();

        // 3. Mobile send reuses the very same session (no second session created).
        long sessionsBeforeMobile = sessionRepository.count();
        JsonNode mobileSend = okJson(MOBILE_SEND, Map.of(
                "mobileNumber", mobile,
                "verificationSession", session));
        assertThat(mobileSend.path("data").path("verificationSession").asText()).isEqualTo(session);
        assertThat(sessionRepository.count()).isEqualTo(sessionsBeforeMobile);

        // 4. Mobile verify binds the mobile grant to the same session.
        JsonNode mobileVerify = okJson(MOBILE_VERIFY, Map.of(
                "mobileNumber", mobile,
                "otp", "123456",
                "verificationSession", session));
        String mobileGrant = mobileVerify.path("data").path("verificationGrant").asText();
        assertThat(mobileGrant).isNotBlank();

        Long emailSessionId = grantService.validate(emailGrant, VerificationChannel.EMAIL, email)
                .verificationSessionId();
        Long mobileSessionId = grantService.validate(mobileGrant, VerificationChannel.MOBILE, mobile)
                .verificationSessionId();
        assertThat(emailSessionId).isEqualTo(mobileSessionId);

        // 5. Onboarding token is issued only now, consuming both grants.
        JsonNode token = okJson(TOKEN, Map.of(
                "email", email,
                "mobileNumber", mobile,
                "emailVerificationGrant", emailGrant,
                "mobileVerificationGrant", mobileGrant,
                "verificationSession", session));
        assertThat(token.path("data").path("accessToken").asText()).isNotBlank();
        assertThat(token.path("data").path("tokenType").asText()).isEqualTo("Bearer");
        assertThat(token.path("data").path("merchantId").asLong()).isPositive();
        assertThat(token.path("data").path("authority").asText()).isEqualTo("ONBOARDING_ACCESS");

        assertThat(grantRepository.findAll().stream()
                .filter(g -> g.getChannel() == VerificationChannel.EMAIL && g.getContact().equals(email))
                .findFirst().orElseThrow().getConsumedAt()).isNotNull();
        assertThat(grantRepository.findAll().stream()
                .filter(g -> g.getChannel() == VerificationChannel.MOBILE && g.getContact().equals(mobile))
                .findFirst().orElseThrow().getConsumedAt()).isNotNull();
    }

    @Test
    @DisplayName("Mobile-first: mobile send creates the session, then email send reuses it -> token")
    void mobileFirstFlowCreatesAndReusesOneSession() throws Exception {
        // 1. Mobile send without email and without a session.
        JsonNode mobileSend = okJson(MOBILE_SEND, Map.of("mobileNumber", mobile));
        String session = mobileSend.path("data").path("verificationSession").asText();
        assertThat(session).isNotBlank();

        // 2. Mobile verify with the auto-created session.
        JsonNode mobileVerify = okJson(MOBILE_VERIFY, Map.of(
                "mobileNumber", mobile,
                "otp", "123456",
                "verificationSession", session));
        String mobileGrant = mobileVerify.path("data").path("verificationGrant").asText();
        assertThat(mobileGrant).isNotBlank();

        // 3. Email send reuses the existing session.
        long sessionsBeforeEmail = sessionRepository.count();
        JsonNode emailSend = okJson(EMAIL_SEND, Map.of(
                "email", email,
                "verificationSession", session));
        assertThat(emailSend.path("data").path("verificationSession").asText()).isEqualTo(session);
        assertThat(sessionRepository.count()).isEqualTo(sessionsBeforeEmail);

        // 4. Email verify with the same session.
        String otp = captureEmailOtp();
        JsonNode emailVerify = okJson(EMAIL_VERIFY, Map.of(
                "email", email,
                "otp", otp,
                "verificationSession", session));
        String emailGrant = emailVerify.path("data").path("verificationGrant").asText();
        assertThat(emailGrant).isNotBlank();

        // 5. Token.
        JsonNode token = okJson(TOKEN, Map.of(
                "email", email,
                "mobileNumber", mobile,
                "emailVerificationGrant", emailGrant,
                "mobileVerificationGrant", mobileGrant,
                "verificationSession", session));
        assertThat(token.path("data").path("accessToken").asText()).isNotBlank();
    }

    @Test
    @DisplayName("A resend with the returned session reuses it instead of creating a new one")
    void resendReusesReturnedSession() throws Exception {
        JsonNode first = okJson(EMAIL_SEND, Map.of("email", email));
        String session = first.path("data").path("verificationSession").asText();
        long sessionsAfterFirstSend = sessionRepository.count();

        JsonNode resend = okJson(EMAIL_SEND, Map.of(
                "email", email,
                "verificationSession", session));

        assertThat(resend.path("data").path("verificationSession").asText()).isEqualTo(session);
        assertThat(sessionRepository.count()).isEqualTo(sessionsAfterFirstSend);
    }

    @Test
    @DisplayName("An invalid session supplied to a send is rejected before any OTP is delivered")
    void invalidSuppliedSessionIsRejectedBeforeSend() throws Exception {
        mvc.perform(post(EMAIL_SEND)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", email, "verificationSession", "not-a-session"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("VERIFICATION_SESSION_INVALID"));

        // No OTP was sent, so no active email challenge exists.
        verify(emailProvider, org.mockito.Mockito.never()).send(any());
    }

    @Test
    @DisplayName("An invalid session supplied to a mobile send is rejected before any OTP is delivered")
    void invalidSuppliedSessionIsRejectedBeforeMobileSend() throws Exception {
        mvc.perform(post(MOBILE_SEND)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("mobileNumber", mobile, "verificationSession", "not-a-session"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("VERIFICATION_SESSION_INVALID"));

        verify(widgetProvider, never()).sendOtp(anyString());
    }

    @Test
    @DisplayName("An invalid session on mobile verify is rejected before the OTP challenge is consumed")
    void invalidSessionOnMobileVerifyDoesNotConsumeChallenge() throws Exception {
        String session = okJson(MOBILE_SEND, Map.of("mobileNumber", mobile))
                .path("data").path("verificationSession").asText();

        // Wrong session: rejected before the OTP/provider challenge is touched.
        mvc.perform(post(MOBILE_VERIFY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("mobileNumber", mobile, "otp", "123456",
                                "verificationSession", "not-a-session"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("VERIFICATION_SESSION_INVALID"));

        // The same real challenge still verifies under the correct session.
        JsonNode verify = okJson(MOBILE_VERIFY, Map.of(
                "mobileNumber", mobile, "otp", "123456", "verificationSession", session));
        assertThat(verify.path("data").path("verificationGrant").asText()).isNotBlank();
    }

    private JsonNode okJson(String url, Map<String, ?> body) throws Exception {
        String content = mvc.perform(post(url)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(body)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(content);
    }

    private String json(Map<String, ?> body) throws Exception {
        Map<String, Object> copy = new HashMap<>(body);
        return objectMapper.writeValueAsString(copy);
    }

    private String captureEmailOtp() {
        ArgumentCaptor<EmailDeliveryRequest> captor = ArgumentCaptor.forClass(EmailDeliveryRequest.class);
        verify(emailProvider, atLeastOnce()).send(captor.capture());
        String text = captor.getAllValues().get(captor.getAllValues().size() - 1).textBody();
        Matcher matcher = EMAIL_OTP.matcher(text);
        assertThat(matcher.find()).as("OTP present in delivered email body").isTrue();
        return matcher.group(1);
    }
}
