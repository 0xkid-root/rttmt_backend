package com.rttmt.modules.onboarding.mobileotp;

import com.rttmt.integration.msg91.Msg91WidgetProvider;
import com.rttmt.integration.msg91.Msg91WidgetResult;
import com.rttmt.modules.onboarding.mobileotp.repository.MobileOtpRepository;
import com.rttmt.modules.onboarding.auth.verification.VerificationSessionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {"rttmt.otp.resend-cooldown-seconds=0"})
@AutoConfigureMockMvc
class MobileOtpControllerTest {

    private static final String SEND_URL = "/api/v1/auth/onboarding/mobile-otp/send";
    private static final String VERIFY_URL = "/api/v1/auth/onboarding/mobile-otp/verify";
    private static final String MOBILE = "916299349073";

    @Autowired private MockMvc mvc;
    @Autowired private MobileOtpRepository repository;
    @Autowired private VerificationSessionService sessionService;

    @MockitoBean private Msg91WidgetProvider widgetProvider;

    private String session() {
        return sessionService.create().token();
    }

    @BeforeEach
    void setUp() {
        repository.deleteAll();
        when(widgetProvider.sendOtp(anyString())).thenReturn(Msg91WidgetResult.success("req-1"));
        when(widgetProvider.verifyOtp(anyString(), anyString())).thenReturn(Msg91WidgetResult.success("jwt"));
        when(widgetProvider.verifyAccessToken(anyString())).thenReturn(Msg91WidgetResult.success(MOBILE));
    }

    @Test
    @DisplayName("Send: valid 10-digit/+91 mobile -> 200 ApiResponse; no reqId/OTP/credentials")
    void sendValid() throws Exception {
        mvc.perform(post(SEND_URL).contentType(MediaType.APPLICATION_JSON).content("{\"mobileNumber\":\"+916299349073\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.expiresInSeconds").value(300))
                .andExpect(jsonPath("$.data.resendCooldownSeconds").exists())
                .andExpect(jsonPath("$.data.reqId").doesNotExist())
                .andExpect(jsonPath("$.data.otp").doesNotExist());
    }

    @Test
    @DisplayName("Send: invalid mobile -> 400; missing -> 400; no server error")
    void sendInvalid() throws Exception {
        mvc.perform(post(SEND_URL).contentType(MediaType.APPLICATION_JSON).content("{\"mobileNumber\":\"12345\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post(SEND_URL).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post(SEND_URL).contentType(MediaType.APPLICATION_JSON).content("{\"mobileNumber\":\"\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("Verify: correct OTP -> 200 verified:true + grant; no reqId submission; no JWT exposure")
    void verifySuccess() throws Exception {
        mvc.perform(post(SEND_URL).contentType(MediaType.APPLICATION_JSON).content("{\"mobileNumber\":\"916299349073\"}"))
                .andExpect(status().isOk());
        mvc.perform(post(VERIFY_URL).contentType(MediaType.APPLICATION_JSON).content("{\"mobileNumber\":\"916299349073\",\"otp\":\"123456\",\"verificationSession\":\"" + session() + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.verified").value(true))
                .andExpect(jsonPath("$.data.message").value("Mobile verified successfully."))
                .andExpect(jsonPath("$.data.verificationGrant").isNotEmpty())
                .andExpect(jsonPath("$.data.accessToken").doesNotExist())
                .andExpect(jsonPath("$.data.access-token").doesNotExist())
                .andExpect(jsonPath("$.data.reqId").doesNotExist());
    }

    @Test
    @DisplayName("Verify: client-supplied reqId ignored; invalid OTP format -> 400; no state -> 400")
    void verifyInvalid() throws Exception {
        String session = session();
        // no active state
        mvc.perform(post(VERIFY_URL).contentType(MediaType.APPLICATION_JSON).content("{\"mobileNumber\":\"916299349073\",\"otp\":\"123456\",\"verificationSession\":\"" + session + "\"}"))
                .andExpect(status().isBadRequest());
        // invalid format
        mvc.perform(post(VERIFY_URL).contentType(MediaType.APPLICATION_JSON).content("{\"mobileNumber\":\"916299349073\",\"otp\":\"abc\",\"verificationSession\":\"" + session + "\"}"))
                .andExpect(status().isBadRequest());
        // extra reqId in body ignored (not trusted); still no active state -> 400
        mvc.perform(post(VERIFY_URL).contentType(MediaType.APPLICATION_JSON).content("{\"mobileNumber\":\"916299349073\",\"otp\":\"123456\",\"reqId\":\"attacker\",\"verificationSession\":\"" + session + "\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("Security restrictions intact: protected endpoint no auth -> 401; mobile endpoints in existing auth area")
    void security() throws Exception {
        mvc.perform(get("/api/v1/merchant/me")).andExpect(status().isUnauthorized());
        mvc.perform(post(SEND_URL).contentType(MediaType.APPLICATION_JSON).content("{\"mobileNumber\":\"916299349073\"}"))
                .andExpect(status().isOk());
    }
}

