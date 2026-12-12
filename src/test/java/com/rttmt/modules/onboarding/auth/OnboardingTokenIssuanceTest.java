package com.rttmt.modules.onboarding.auth;

import com.rttmt.modules.onboarding.auth.verification.VerificationChannel;
import com.rttmt.modules.onboarding.auth.refresh.repository.OnboardingRefreshSessionRepository;
import com.rttmt.modules.onboarding.auth.refresh.repository.OnboardingRefreshTokenRepository;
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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Real MySQL + Flyway integration for verification-session grouping,
 * verification-grant binding, merchant identity establishment and onboarding
 * token issuance. The existing OTP services are mocked so no OTP
 * delivery/verification internals are reimplemented or called.
 */
@SpringBootTest
@AutoConfigureMockMvc
class OnboardingTokenIssuanceTest {

    private static final String TOKEN_URL = "/api/v1/auth/onboarding/token";
    private static final String EMAIL = "merchant@example.com";
    private static final String MOBILE = "916299349073";

    @Autowired private MockMvc mvc;
    @Autowired private MerchantAccountRepository accountRepository;
    @Autowired private VerificationGrantRepository grantRepository;
    @Autowired private VerificationSessionRepository sessionRepository;
    @Autowired private VerificationGrantService grantService;
    @Autowired private VerificationSessionService sessionService;
    @Autowired private MerchantOnboardingRepository onboardingRepository;
    @Autowired private OnboardingRefreshTokenRepository refreshTokenRepository;
    @Autowired private OnboardingRefreshSessionRepository refreshSessionRepository;

    @MockitoBean private EmailOtpService emailOtpService;
    @MockitoBean private MobileOtpService mobileOtpService;

    private Instant now;

    @BeforeEach
    void setUp() {
        cleanRefreshState();
        grantRepository.deleteAll();
        sessionRepository.deleteAll();
        // Onboarding rows hold an FK to merchant_account; remove them first so a
        // shared test database left over from another run cannot block cleanup.
        onboardingRepository.deleteAll();
        accountRepository.deleteAll();
        reset(emailOtpService, mobileOtpService);
        now = Instant.now();
        when(emailOtpService.emailVerifiedAt(EMAIL)).thenReturn(now);
        when(mobileOtpService.mobileVerifiedAt(MOBILE)).thenReturn(now);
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
    @DisplayName("Both contacts verified in one session + single-use grants issue a Bearer token and one stable identity")
    void issuesTokenAfterBothContactsVerified() throws Exception {
        mvc.perform(post(TOKEN_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(EMAIL, MOBILE)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.merchantId").isNumber())
                .andExpect(jsonPath("$.data.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.data.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.data.expiresAt").isNotEmpty())
                .andExpect(jsonPath("$.data.expiresInSeconds").value(900))
                .andExpect(jsonPath("$.data.authority").value("ONBOARDING_ACCESS"))
                .andExpect(jsonPath("$.data.otp").doesNotExist())
                .andExpect(jsonPath("$.data.otpHash").doesNotExist())
                .andExpect(jsonPath("$.data.secret").doesNotExist());

        assertThat(accountRepository.count()).isEqualTo(1);
        MerchantAccount stored = accountRepository.findAll().get(0);
        assertThat(stored.getEmail()).isEqualTo(EMAIL);
        assertThat(stored.getMobile()).isEqualTo(MOBILE);
        assertThat(stored.getStatus()).isEqualTo(MerchantAccountStatus.ACTIVE);
        assertThat(stored.getTokenVersion()).isZero();
        // The grants were consumed.
        assertThat(grantRepository.findAll())
                .allSatisfy(g -> assertThat(g.getConsumedAt()).isNotNull());
        assertThat(refreshSessionRepository.count()).isEqualTo(1);
        assertThat(refreshTokenRepository.count()).isEqualTo(1);
    }

    @Test
    @DisplayName("Duplicate token issuance never creates a duplicate identity")
    void repeatedRequestsDoNotCreateDuplicateIdentity() throws Exception {
        mvc.perform(post(TOKEN_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(EMAIL, MOBILE)))
                .andExpect(status().isOk());

        // Fresh session + fresh grants are required for a second issuance; the
        // merchant identity itself must remain stable.
        mvc.perform(post(TOKEN_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(EMAIL, MOBILE)))
                .andExpect(status().isOk());

        assertThat(accountRepository.count()).isEqualTo(1);
    }

    @Test
    @DisplayName("A reused single-use grant cannot issue a second token")
    void reusedGrantIsRejected() throws Exception {
        String request = body(EMAIL, MOBILE);
        mvc.perform(post(TOKEN_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(request))
                .andExpect(status().isOk());

        mvc.perform(post(TOKEN_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(request))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("VERIFICATION_GRANT_ALREADY_USED"));

        assertThat(accountRepository.count()).isEqualTo(1);
    }

    @Test
    @DisplayName("Grants issued in different verification sessions cannot be combined into one token")
    void crossSessionGrantsAreRejected() throws Exception {
        String sessionA = sessionService.create().token();
        String sessionB = sessionService.create().token();
        String emailGrant = grantService.issue(
                VerificationChannel.EMAIL, EMAIL, Instant.now(), sessionA);
        String mobileGrant = grantService.issue(
                VerificationChannel.MOBILE, MOBILE, Instant.now(), sessionB);

        mvc.perform(post(TOKEN_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(EMAIL, MOBILE, sessionA, emailGrant, mobileGrant)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("VERIFICATION_SESSION_MISMATCH"));

        // No identity was established and no proof was consumed by the rejected request.
        assertThat(accountRepository.count()).isZero();
        assertThat(grantRepository.findAll())
                .allSatisfy(g -> assertThat(g.getConsumedAt()).isNull());
    }

    @Test
    @DisplayName("The presented session must match the session both grants were issued in")
    void presentedSessionMustMatchGrantSession() throws Exception {
        String grantSession = sessionService.create().token();
        String otherSession = sessionService.create().token();
        String emailGrant = grantService.issue(
                VerificationChannel.EMAIL, EMAIL, Instant.now(), grantSession);
        String mobileGrant = grantService.issue(
                VerificationChannel.MOBILE, MOBILE, Instant.now(), grantSession);

        mvc.perform(post(TOKEN_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(EMAIL, MOBILE, otherSession, emailGrant, mobileGrant)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("VERIFICATION_SESSION_MISMATCH"));

        assertThat(accountRepository.count()).isZero();
        assertThat(grantRepository.findAll())
                .allSatisfy(g -> assertThat(g.getConsumedAt()).isNull());
    }

    @Test
    @DisplayName("Missing verification session is rejected")
    void missingSessionIsRejected() throws Exception {
        String session = sessionService.create().token();
        String emailGrant = grantService.issue(
                VerificationChannel.EMAIL, EMAIL, Instant.now(), session);
        String mobileGrant = grantService.issue(
                VerificationChannel.MOBILE, MOBILE, Instant.now(), session);

        mvc.perform(post(TOKEN_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + EMAIL + "\",\"mobileNumber\":\"" + MOBILE + "\","
                                + "\"emailVerificationGrant\":\"" + emailGrant + "\","
                                + "\"mobileVerificationGrant\":\"" + mobileGrant + "\"}"))
                .andExpect(status().isBadRequest());

        assertThat(accountRepository.count()).isZero();
    }

    @Test
    @DisplayName("Unknown verification session is rejected")
    void invalidSessionIsRejected() throws Exception {
        mvc.perform(post(TOKEN_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(EMAIL, MOBILE, "not-a-session",
                                grantService.issue(VerificationChannel.EMAIL, EMAIL, Instant.now(),
                                        sessionService.create().token()),
                                grantService.issue(VerificationChannel.MOBILE, MOBILE, Instant.now(),
                                        sessionService.create().token()))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("VERIFICATION_SESSION_INVALID"));

        assertThat(accountRepository.count()).isZero();
    }

    @Test
    @DisplayName("Missing verification grants are rejected")
    void missingGrantsAreRejected() throws Exception {
        mvc.perform(post(TOKEN_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"merchant@example.com\",\"mobileNumber\":\"916299349073\"}"))
                .andExpect(status().isBadRequest());

        assertThat(accountRepository.count()).isZero();
    }

    @Test
    @DisplayName("Invalid verification grants are rejected")
    void invalidGrantsAreRejected() throws Exception {
        String session = sessionService.create().token();
        mvc.perform(post(TOKEN_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(EMAIL, MOBILE, session, "not-a-grant", "not-a-grant")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("VERIFICATION_GRANT_INVALID"));

        assertThat(accountRepository.count()).isZero();
    }

    @Test
    @DisplayName("A grant bound to another contact cannot be substituted")
    void grantForDifferentContactIsRejected() throws Exception {
        String session = sessionService.create().token();
        String otherEmail = "other@example.com";
        when(emailOtpService.emailVerifiedAt(otherEmail)).thenReturn(now);
        String otherEmailGrant = grantService.issue(
                VerificationChannel.EMAIL, otherEmail, Instant.now(), session);
        String mobileGrant = grantService.issue(
                VerificationChannel.MOBILE, MOBILE, Instant.now(), session);

        mvc.perform(post(TOKEN_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(EMAIL, MOBILE, session, otherEmailGrant, mobileGrant)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("VERIFICATION_GRANT_CONTACT_MISMATCH"));

        assertThat(accountRepository.count()).isZero();
    }

    @Test
    @DisplayName("Token issuance fails when email is not verified")
    void failsWhenEmailNotVerified() throws Exception {
        when(emailOtpService.emailVerifiedAt(EMAIL)).thenReturn(null);

        mvc.perform(post(TOKEN_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(EMAIL, MOBILE)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.error.code").value("EMAIL_NOT_VERIFIED"));

        assertThat(accountRepository.count()).isZero();
    }

    @Test
    @DisplayName("Token issuance fails when mobile is not verified")
    void failsWhenMobileNotVerified() throws Exception {
        when(mobileOtpService.mobileVerifiedAt(MOBILE)).thenReturn(null);

        mvc.perform(post(TOKEN_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(EMAIL, MOBILE)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("MOBILE_NOT_VERIFIED"));

        assertThat(accountRepository.count()).isZero();
    }

    @Test
    @DisplayName("Token issuance fails when email verification is older than the freshness window")
    void failsWhenEmailVerificationExpired() throws Exception {
        when(emailOtpService.emailVerifiedAt(EMAIL))
                .thenReturn(Instant.now().minus(Duration.ofHours(25)));

        mvc.perform(post(TOKEN_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(EMAIL, MOBILE)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("EMAIL_VERIFICATION_EXPIRED"));

        assertThat(accountRepository.count()).isZero();
    }

    @Test
    @DisplayName("Token issuance fails when mobile verification is older than the freshness window")
    void failsWhenMobileVerificationExpired() throws Exception {
        when(mobileOtpService.mobileVerifiedAt(MOBILE))
                .thenReturn(Instant.now().minus(Duration.ofHours(25)));

        mvc.perform(post(TOKEN_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(EMAIL, MOBILE)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("MOBILE_VERIFICATION_EXPIRED"));

        assertThat(accountRepository.count()).isZero();
    }

    @Test
    @DisplayName("Verified contacts already linked to different identities are rejected, not merged")
    void rejectsConflictingIdentity() throws Exception {
        MerchantAccount emailOwner = account("owner-a@example.com", "916299349073");
        MerchantAccount mobileOwner = account("owner-b@example.com", "919812345678");

        when(emailOtpService.emailVerifiedAt(emailOwner.getEmail())).thenReturn(Instant.now());
        when(mobileOtpService.mobileVerifiedAt(mobileOwner.getMobile())).thenReturn(Instant.now());

        mvc.perform(post(TOKEN_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(emailOwner.getEmail(), mobileOwner.getMobile())))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("MERCHANT_IDENTITY_CONFLICT"));

        assertThat(accountRepository.count()).isEqualTo(2);
    }

    @Test
    @DisplayName("Disabled merchant identity cannot be issued a token")
    void disabledMerchantIsRejected() throws Exception {
        MerchantAccount disabled = account(EMAIL, MOBILE);
        disabled.setStatus(MerchantAccountStatus.DISABLED);
        accountRepository.saveAndFlush(disabled);

        mvc.perform(post(TOKEN_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(EMAIL, MOBILE)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("MERCHANT_ACCOUNT_DISABLED"));

        assertThat(grantRepository.findAll()).allSatisfy(g -> assertThat(g.getConsumedAt()).isNull());
        assertThat(refreshSessionRepository.count()).isZero();
    }

    @Test
    @DisplayName("Token request validation rejects malformed/missing contacts without creating identity")
    void validatesContacts() throws Exception {
        mvc.perform(post(TOKEN_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"not-an-email\",\"mobileNumber\":\"916299349073\"}"))
                .andExpect(status().isBadRequest());

        mvc.perform(post(TOKEN_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());

        assertThat(accountRepository.count()).isZero();
    }

    @Test
    @DisplayName("Token issuance is rejected for an expired verification session")
    void expiredSessionIsRejected() throws Exception {
        String session = sessionService.create().token();
        String emailGrant = grantService.issue(
                VerificationChannel.EMAIL, EMAIL, Instant.now(), session);
        String mobileGrant = grantService.issue(
                VerificationChannel.MOBILE, MOBILE, Instant.now(), session);

        var stored = sessionService.requireActive(session);
        stored.setExpiresAt(Instant.now().minusSeconds(1));
        sessionRepository.saveAndFlush(stored);

        mvc.perform(post(TOKEN_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(EMAIL, MOBILE, session, emailGrant, mobileGrant)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("VERIFICATION_SESSION_EXPIRED"));

        assertThat(accountRepository.count()).isZero();
        assertThat(grantRepository.findAll())
                .allSatisfy(g -> assertThat(g.getConsumedAt()).isNull());
    }

    @Test
    @DisplayName("Token issuance is rejected for an expired verification grant")
    void expiredGrantIsRejected() throws Exception {
        String session = sessionService.create().token();
        String emailGrant = grantService.issue(
                VerificationChannel.EMAIL, EMAIL, Instant.now(), session);
        String mobileGrant = grantService.issue(
                VerificationChannel.MOBILE, MOBILE, Instant.now(), session);

        var storedEmailGrant = grantRepository.findAll().stream()
                .filter(g -> g.getChannel() == VerificationChannel.EMAIL
                        && g.getContact().equals(EMAIL))
                .findFirst()
                .orElseThrow();
        storedEmailGrant.setExpiresAt(Instant.now().minusSeconds(1));
        grantRepository.saveAndFlush(storedEmailGrant);

        mvc.perform(post(TOKEN_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(EMAIL, MOBILE, session, emailGrant, mobileGrant)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("VERIFICATION_GRANT_EXPIRED"));

        assertThat(accountRepository.count()).isZero();
    }

    /** Issuer valid session + grants for the given contacts. */
    private String body(String email, String mobile) {
        String session = sessionService.create().token();
        String emailGrant = grantService.issue(
                VerificationChannel.EMAIL, email, Instant.now(), session);
        String mobileGrant = grantService.issue(
                VerificationChannel.MOBILE, mobile, Instant.now(), session);
        return json(email, mobile, session, emailGrant, mobileGrant);
    }

    private String json(String email, String mobile, String session,
                        String emailGrant, String mobileGrant) {
        return "{\"email\":\"" + email + "\",\"mobileNumber\":\"" + mobile + "\","
                + "\"emailVerificationGrant\":\"" + emailGrant + "\","
                + "\"mobileVerificationGrant\":\"" + mobileGrant + "\","
                + "\"verificationSession\":\"" + session + "\"}";
    }

    private MerchantAccount account(String email, String mobile) {
        MerchantAccount account = new MerchantAccount();
        account.setEmail(email);
        account.setEmailVerifiedAt(Instant.now());
        account.setMobile(mobile);
        account.setMobileVerifiedAt(Instant.now());
        account.setStatus(MerchantAccountStatus.ACTIVE);
        account.setTokenVersion(0L);
        return accountRepository.saveAndFlush(account);
    }
}
