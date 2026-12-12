package com.rttmt.modules.onboarding.auth;

import com.rttmt.modules.onboarding.auth.refresh.entity.OnboardingRefreshSession;
import com.rttmt.modules.onboarding.auth.refresh.repository.OnboardingRefreshSessionRepository;
import com.rttmt.modules.onboarding.auth.refresh.repository.OnboardingRefreshTokenRepository;
import com.rttmt.modules.onboarding.auth.verification.VerificationChannel;
import com.rttmt.modules.onboarding.auth.verification.VerificationGrantService;
import com.rttmt.modules.onboarding.auth.verification.VerificationSessionService;
import com.rttmt.modules.onboarding.auth.verification.repository.VerificationGrantRepository;
import com.rttmt.modules.onboarding.auth.verification.repository.VerificationSessionRepository;
import com.rttmt.modules.onboarding.emailotp.service.EmailOtpService;
import com.rttmt.modules.onboarding.identity.entity.MerchantAccount;
import com.rttmt.modules.onboarding.identity.enums.MerchantAccountStatus;
import com.rttmt.modules.onboarding.identity.repository.MerchantAccountRepository;
import com.rttmt.modules.onboarding.mobileotp.service.MobileOtpService;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class RefreshTokenLifecycleIntegrationTest {
    private static final String EMAIL = "refresh-merchant@example.com";
    private static final String MOBILE = "916299349074";
    private static final String ORIGIN = "http://localhost:3000";
    private static final String COOKIE_NAME = "RTTMT_ONBOARDING_REFRESH";

    @Autowired private MockMvc mvc;
    @Autowired private VerificationSessionService verificationSessionService;
    @Autowired private VerificationGrantService verificationGrantService;
    @Autowired private VerificationGrantRepository grantRepository;
    @Autowired private VerificationSessionRepository verificationSessionRepository;
    @Autowired private OnboardingRefreshTokenRepository refreshTokenRepository;
    @Autowired private OnboardingRefreshSessionRepository refreshSessionRepository;
    @Autowired private MerchantAccountRepository accountRepository;
    @Autowired private MerchantOnboardingRepository onboardingRepository;
    @MockitoBean private EmailOtpService emailOtpService;
    @MockitoBean private MobileOtpService mobileOtpService;

    @BeforeEach
    void clean() {
        cleanRefreshState();
        grantRepository.deleteAll();
        verificationSessionRepository.deleteAll();
        onboardingRepository.deleteAll();
        accountRepository.deleteAll();
        reset(emailOtpService, mobileOtpService);
        Instant verified = Instant.now();
        when(emailOtpService.emailVerifiedAt(EMAIL)).thenReturn(verified);
        when(mobileOtpService.mobileVerifiedAt(MOBILE)).thenReturn(verified);
    }

    @AfterEach
    void cleanRefreshRows() {
        cleanRefreshState();
    }

    private void cleanRefreshState() {
        refreshSessionRepository.findAll().forEach(session -> session.setCurrentTokenId(null));
        refreshSessionRepository.flush();
        refreshTokenRepository.deleteAll();
        refreshSessionRepository.deleteAll();
    }

    @Test
    void initialIssuanceSetsHttpOnlyCookieAndFixedSevenDaySession() throws Exception {
        MvcResult result = issueInitial();
        MockHttpServletResponse response = result.getResponse();
        assertThat(response.getCookie(COOKIE_NAME)).isNotNull();
        assertThat(response.getCookie(COOKIE_NAME).isHttpOnly()).isTrue();
        assertThat(response.getCookie(COOKIE_NAME).getPath()).isEqualTo("/api/v1/auth/onboarding");
        assertThat(response.getContentAsString()).doesNotContain("refreshToken");
        OnboardingRefreshSession session = refreshSessionRepository.findAll().getFirst();
        assertThat(Duration.between(session.getCreatedAt(), session.getExpiresAt()).toSeconds()).isEqualTo(604800);
        assertThat(session.getCurrentTokenId()).isNotNull();
        assertThat(refreshTokenRepository.count()).isEqualTo(1);
    }

    @Test
    void refreshRotatesTokenAndKeepsOriginalSessionExpiry() throws Exception {
        MockHttpServletResponse initial = issueInitial().getResponse();
        var originalCookie = initial.getCookie(COOKIE_NAME);
        Instant originalExpiry = refreshSessionRepository.findAll().getFirst().getExpiresAt();

        MvcResult refreshed = mvc.perform(post("/api/v1/auth/onboarding/refresh")
                        .header(HttpHeaders.ORIGIN, ORIGIN).cookie(originalCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.data.expiresInSeconds").value(900))
                .andReturn();

        var replacementCookie = refreshed.getResponse().getCookie(COOKIE_NAME);
        assertThat(replacementCookie).isNotNull().isNotEqualTo(originalCookie);
        assertThat(refreshSessionRepository.findAll().getFirst().getExpiresAt()).isEqualTo(originalExpiry);
        assertThat(refreshTokenRepository.count()).isEqualTo(2);
        assertThat(refreshTokenRepository.findAll()).allSatisfy(token ->
                assertThat(token.getExpiresAt()).isEqualTo(originalExpiry));
        verify(emailOtpService, times(1)).emailVerifiedAt(EMAIL);
        verify(mobileOtpService, times(1)).mobileVerifiedAt(MOBILE);
    }

    @Test
    void replayReturnsUnauthorizedAndCommitsSessionRevocation() throws Exception {
        var originalCookie = issueInitial().getResponse().getCookie(COOKIE_NAME);
        var replacementCookie = mvc.perform(post("/api/v1/auth/onboarding/refresh")
                        .header(HttpHeaders.ORIGIN, ORIGIN).cookie(originalCookie))
                .andExpect(status().isOk())
                .andReturn().getResponse().getCookie(COOKIE_NAME);

        mvc.perform(post("/api/v1/auth/onboarding/refresh")
                        .header(HttpHeaders.ORIGIN, ORIGIN).cookie(originalCookie))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("REFRESH_AUTHENTICATION_FAILED"));

        OnboardingRefreshSession committed = refreshSessionRepository.findAll().getFirst();
        assertThat(committed.getRevokedAt()).isNotNull();
        assertThat(committed.getRevocationReason()).isEqualTo("REUSE");
        mvc.perform(post("/api/v1/auth/onboarding/refresh")
                        .header(HttpHeaders.ORIGIN, ORIGIN).cookie(replacementCookie))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void logoutRevokesOnlyThePresentedDeviceSession() throws Exception {
        var first = issueInitial().getResponse().getCookie(COOKIE_NAME);
        var second = issueInitial().getResponse().getCookie(COOKIE_NAME);
        assertThat(refreshSessionRepository.count()).isEqualTo(2);

        mvc.perform(post("/api/v1/auth/onboarding/logout")
                        .header(HttpHeaders.ORIGIN, ORIGIN).cookie(first))
                .andExpect(status().isOk());

        assertThat(refreshSessionRepository.findAll().stream().filter(s -> s.getRevokedAt() != null)).hasSize(1);
        mvc.perform(post("/api/v1/auth/onboarding/refresh")
                        .header(HttpHeaders.ORIGIN, ORIGIN).cookie(second))
                .andExpect(status().isOk());
    }

    @Test
    void refreshRequiresTrustedOrigin() throws Exception {
        var cookie = issueInitial().getResponse().getCookie(COOKIE_NAME);
        mvc.perform(post("/api/v1/auth/onboarding/refresh").cookie(cookie))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("UNTRUSTED_ORIGIN"));
        assertThat(refreshSessionRepository.findAll().getFirst().getRevokedAt()).isNull();
    }

    @Test
    void expiredSessionCannotRefresh() throws Exception {
        var cookie = issueInitial().getResponse().getCookie(COOKIE_NAME);
        OnboardingRefreshSession session = refreshSessionRepository.findAll().getFirst();
        session.setExpiresAt(Instant.now().minusSeconds(1));
        refreshSessionRepository.saveAndFlush(session);
        mvc.perform(post("/api/v1/auth/onboarding/refresh").header(HttpHeaders.ORIGIN, ORIGIN).cookie(cookie))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void disabledMerchantCannotRefresh() throws Exception {
        var cookie = issueInitial().getResponse().getCookie(COOKIE_NAME);
        MerchantAccount account = accountRepository.findAll().getFirst();
        account.setStatus(MerchantAccountStatus.DISABLED);
        accountRepository.saveAndFlush(account);
        mvc.perform(post("/api/v1/auth/onboarding/refresh").header(HttpHeaders.ORIGIN, ORIGIN).cookie(cookie))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void tokenVersionMismatchCannotRefresh() throws Exception {
        var cookie = issueInitial().getResponse().getCookie(COOKIE_NAME);
        MerchantAccount account = accountRepository.findAll().getFirst();
        account.setTokenVersion(account.getTokenVersion() + 1);
        accountRepository.saveAndFlush(account);
        mvc.perform(post("/api/v1/auth/onboarding/refresh").header(HttpHeaders.ORIGIN, ORIGIN).cookie(cookie))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void concurrentRefreshRequestsCannotBothRotateSuccessfully() throws Exception {
        var cookie = issueInitial().getResponse().getCookie(COOKIE_NAME);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = CompletableFuture.supplyAsync(() -> performRefresh(cookie), executor);
            var second = CompletableFuture.supplyAsync(() -> performRefresh(cookie), executor);
            int firstStatus = first.get();
            int secondStatus = second.get();
            assertThat((firstStatus == 200 && secondStatus == 401)
                    || (firstStatus == 401 && secondStatus == 200)).isTrue();
            assertThat(refreshSessionRepository.findAll().getFirst().getRevokedAt()).isNotNull();
        }
    }

    private int performRefresh(jakarta.servlet.http.Cookie cookie) {
        try {
            MockHttpServletRequestBuilder request = post("/api/v1/auth/onboarding/refresh")
                    .header(HttpHeaders.ORIGIN, ORIGIN).cookie(cookie);
            return mvc.perform(request).andReturn().getResponse().getStatus();
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }

    private MvcResult issueInitial() throws Exception {
        String session = verificationSessionService.create().token();
        String emailProof = verificationGrantService.issue(VerificationChannel.EMAIL, EMAIL, Instant.now(), session);
        String mobileProof = verificationGrantService.issue(VerificationChannel.MOBILE, MOBILE, Instant.now(), session);
        String body = "{\"email\":\"" + EMAIL + "\",\"mobileNumber\":\"" + MOBILE
                + "\",\"verificationSession\":\"" + session + "\",\"emailVerificationGrant\":\""
                + emailProof + "\",\"mobileVerificationGrant\":\"" + mobileProof + "\"}";
        return mvc.perform(post("/api/v1/auth/onboarding/token")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.merchantId").isNumber())
                .andReturn();
    }
}
