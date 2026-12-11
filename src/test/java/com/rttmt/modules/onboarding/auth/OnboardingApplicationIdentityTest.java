package com.rttmt.modules.onboarding.auth;

import com.rttmt.modules.onboarding.emailotp.entity.EmailOtp;
import com.rttmt.modules.onboarding.emailotp.enums.EmailOtpStatus;
import com.rttmt.modules.onboarding.emailotp.repository.EmailOtpRepository;
import com.rttmt.modules.onboarding.identity.entity.MerchantAccount;
import com.rttmt.modules.onboarding.identity.enums.MerchantAccountStatus;
import com.rttmt.modules.onboarding.identity.repository.MerchantAccountRepository;
import com.rttmt.modules.onboarding.mobileotp.entity.MobileOtp;
import com.rttmt.modules.onboarding.mobileotp.enums.MobileOtpStatus;
import com.rttmt.modules.onboarding.mobileotp.repository.MobileOtpRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingRepository;
import com.rttmt.shared.security.OnboardingJwtAuthenticationFilter;
import com.rttmt.shared.security.OnboardingJwtProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end identity consistency for {@code POST /api/v1/onboarding/applications}
 * using real onboarding JWTs. The request body can never override the merchant
 * identity carried by the token.
 */
@SpringBootTest
@AutoConfigureMockMvc
class OnboardingApplicationIdentityTest {

    private static final String APPLICATIONS_URL = "/api/v1/onboarding/applications";
    private static final String EMAIL = "identity@example.com";
    private static final String MOBILE = "916299349073";

    @Autowired private MockMvc mvc;
    @Autowired private MerchantAccountRepository accountRepository;
    @Autowired private MerchantOnboardingRepository onboardingRepository;
    @Autowired private EmailOtpRepository emailOtpRepository;
    @Autowired private MobileOtpRepository mobileOtpRepository;
    @Autowired private JwtEncoder jwtEncoder;
    @Autowired private OnboardingJwtProperties jwtProperties;

    private MerchantAccount account;

    @BeforeEach
    void setUp() {
        onboardingRepository.deleteAll();
        emailOtpRepository.deleteAll();
        mobileOtpRepository.deleteAll();
        accountRepository.deleteAll();

        Instant now = Instant.now();
        EmailOtp email = new EmailOtp();
        email.setEmail(EMAIL);
        email.setOtpHash("x");
        email.setOtpStatus(EmailOtpStatus.VERIFIED);
        email.setAttempts(0);
        email.setExpiresAt(now.plusSeconds(300));
        email.setVerifiedAt(now);
        email.setLastSentAt(now);
        email.setSendCount(1);
        email.setSendWindowStartedAt(now);
        emailOtpRepository.save(email);

        MobileOtp mobile = new MobileOtp();
        mobile.setMobile(MOBILE);
        mobile.setOtpStatus(MobileOtpStatus.VERIFIED);
        mobile.setAttempts(0);
        mobile.setVerifiedAt(now);
        mobile.setLastSentAt(now);
        mobile.setSendCount(1);
        mobile.setSendWindowStartedAt(now);
        mobileOtpRepository.save(mobile);

        MerchantAccount merchant = new MerchantAccount();
        merchant.setEmail(EMAIL);
        merchant.setEmailVerifiedAt(now);
        merchant.setMobile(MOBILE);
        merchant.setMobileVerifiedAt(now);
        merchant.setStatus(MerchantAccountStatus.ACTIVE);
        merchant.setTokenVersion(0L);
        account = accountRepository.saveAndFlush(merchant);
    }

    @Test
    @DisplayName("Authenticated merchant with matching contacts creates the application")
    void matchingContactsAreAccepted() throws Exception {
        mvc.perform(post(APPLICATIONS_URL)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token(account.getId(), 0L))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(EMAIL, MOBILE)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.email").value(EMAIL))
                .andExpect(jsonPath("$.data.mobile").value(MOBILE));

        assertThat(onboardingRepository.count()).isEqualTo(1);
    }

    @Test
    @DisplayName("A different email in the body cannot override the authenticated merchant")
    void mismatchedEmailIsRejected() throws Exception {
        mvc.perform(post(APPLICATIONS_URL)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token(account.getId(), 0L))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("attacker@example.com", MOBILE)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("MERCHANT_CONTACT_MISMATCH"));

        assertThat(onboardingRepository.count()).isZero();
    }

    @Test
    @DisplayName("A different mobile in the body cannot override the authenticated merchant")
    void mismatchedMobileIsRejected() throws Exception {
        mvc.perform(post(APPLICATIONS_URL)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token(account.getId(), 0L))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(EMAIL, "919999999999")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("MERCHANT_CONTACT_MISMATCH"));

        assertThat(onboardingRepository.count()).isZero();
    }

    @Test
    @DisplayName("Missing or invalid JWT is rejected before identity checks")
    void invalidJwtIsRejected() throws Exception {
        mvc.perform(post(APPLICATIONS_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(EMAIL, MOBILE)))
                .andExpect(status().isUnauthorized());

        mvc.perform(post(APPLICATIONS_URL)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer not.a.jwt")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(EMAIL, MOBILE)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("A validly signed token for an unknown merchant is rejected")
    void unknownMerchantSubjectIsRejected() throws Exception {
        mvc.perform(post(APPLICATIONS_URL)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token(999999L, 0L))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(EMAIL, MOBILE)))
                .andExpect(status().isUnauthorized());

        assertThat(onboardingRepository.count()).isZero();
    }

    private String body(String email, String mobile) {
        return "{\"email\":\"" + email + "\",\"mobileNumber\":\"" + mobile + "\"}";
    }

    private String token(Long merchantId, long tokenVersion) {
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(jwtProperties.getIssuer())
                .subject(String.valueOf(merchantId))
                .issuedAt(now)
                .expiresAt(now.plus(Duration.ofMinutes(15)))
                .claim(OnboardingJwtAuthenticationFilter.TOKEN_TYPE_CLAIM,
                        OnboardingJwtAuthenticationFilter.ONBOARDING_ACCESS_TOKEN_TYPE)
                .claim(OnboardingJwtAuthenticationFilter.TOKEN_VERSION_CLAIM, tokenVersion)
                .build();
        return jwtEncoder.encode(JwtEncoderParameters.from(
                JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
    }
}
