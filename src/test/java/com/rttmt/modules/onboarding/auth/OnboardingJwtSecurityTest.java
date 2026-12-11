package com.rttmt.modules.onboarding.auth;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import com.rttmt.modules.onboarding.identity.entity.MerchantAccount;
import com.rttmt.modules.onboarding.identity.enums.MerchantAccountStatus;
import com.rttmt.modules.onboarding.identity.repository.MerchantAccountRepository;
import com.rttmt.modules.onboarding.identity.service.MerchantIdentityService;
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
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HTTP-level JWT validation and Spring Security integration. Uses the real
 * signing/decoding beans and MySQL-backed merchant identity.
 */
@SpringBootTest
@AutoConfigureMockMvc
class OnboardingJwtSecurityTest {

    private static final String PROTECTED_URL = "/api/v1/onboarding/RTTMT-ONB-MISSING/business-profile";
    private static final String TOKEN_URL = "/api/v1/auth/onboarding/token";

    @Autowired private MockMvc mvc;
    @Autowired private MerchantAccountRepository accountRepository;
    @Autowired private MerchantIdentityService merchantIdentityService;
    @Autowired private JwtEncoder jwtEncoder;
    @Autowired private OnboardingJwtProperties jwtProperties;

    private MerchantAccount account;

    @BeforeEach
    void setUp() {
        accountRepository.deleteAll();
        account = new MerchantAccount();
        account.setEmail("jwt@example.com");
        account.setEmailVerifiedAt(Instant.now());
        account.setMobile("919812345678");
        account.setMobileVerifiedAt(Instant.now());
        account.setStatus(MerchantAccountStatus.ACTIVE);
        account.setTokenVersion(0L);
        account = accountRepository.saveAndFlush(account);
    }

    @Test
    @DisplayName("Missing JWT on a protected onboarding endpoint returns 401")
    void missingJwtReturns401() throws Exception {
        mvc.perform(get(PROTECTED_URL))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("UNAUTHORIZED"));
    }

    @Test
    @DisplayName("Valid onboarding JWT authenticates and reaches the endpoint (404 for missing onboarding)")
    void validJwtAuthenticates() throws Exception {
        mvc.perform(get(PROTECTED_URL)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + validToken()))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("Expired JWT returns 401")
    void expiredJwtReturns401() throws Exception {
        Instant now = Instant.now();
        String token = token(jwtEncoder, jwtProperties.getIssuer(), now.minus(Duration.ofMinutes(16)),
                now.minus(Duration.ofMinutes(1)), OnboardingJwtAuthenticationFilter.ONBOARDING_ACCESS_TOKEN_TYPE,
                account.getTokenVersion());

        mvc.perform(get(PROTECTED_URL).header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("JWT signed with a different secret returns 401")
    void invalidSignatureReturns401() throws Exception {
        JwtEncoder attacker = encoder("attacker-secret-at-least-32-bytes-long!!");
        String token = validToken(attacker);

        mvc.perform(get(PROTECTED_URL).header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("JWT with the wrong token type returns 401")
    void wrongTokenTypeReturns401() throws Exception {
        Instant now = Instant.now();
        String token = token(jwtEncoder, jwtProperties.getIssuer(), now, now.plus(Duration.ofMinutes(15)),
                "MERCHANT_PORTAL_ACCESS", account.getTokenVersion());

        mvc.perform(get(PROTECTED_URL).header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("JWT with a different issuer returns 401")
    void wrongIssuerReturns401() throws Exception {
        Instant now = Instant.now();
        String token = token(jwtEncoder, "some-other-issuer", now, now.plus(Duration.ofMinutes(15)),
                OnboardingJwtAuthenticationFilter.ONBOARDING_ACCESS_TOKEN_TYPE, account.getTokenVersion());

        mvc.perform(get(PROTECTED_URL).header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("Disabled merchant identity cannot authenticate")
    void disabledMerchantReturns401() throws Exception {
        account.setStatus(MerchantAccountStatus.DISABLED);
        accountRepository.saveAndFlush(account);

        mvc.perform(get(PROTECTED_URL).header(HttpHeaders.AUTHORIZATION, "Bearer " + validToken()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("Token version mismatch (revocation) returns 401")
    void revokedTokenReturns401() throws Exception {
        String token = validToken();
        account.setTokenVersion(account.getTokenVersion() + 1);
        accountRepository.saveAndFlush(account);

        mvc.perform(get(PROTECTED_URL).header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("Authenticated principal without ONBOARDING_ACCESS gets 403")
    @WithMockUser(authorities = "ROLE_USER")
    void authenticatedWithoutAuthorityGets403() throws Exception {
        mvc.perform(get(PROTECTED_URL))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("ACCESS_DENIED"));
    }

    @Test
    @DisplayName("Token endpoint remains public: no JWT required, invalid body is 400 not 401")
    void tokenEndpointIsPublic() throws Exception {
        mvc.perform(post(TOKEN_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("Existing OTP endpoints remain public without a JWT")
    void otpEndpointsRemainPublic() throws Exception {
        mvc.perform(post("/api/v1/auth/onboarding/email-otp/send")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());

        mvc.perform(post("/api/v1/auth/onboarding/mobile-otp/send")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("Onboarding application creation is not public")
    void applicationCreationRequiresJwt() throws Exception {
        mvc.perform(post("/api/v1/onboarding/applications")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"a@example.com\",\"mobileNumber\":\"916299349073\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("UNAUTHORIZED"));
    }

    @Test
    @DisplayName("Sensitive onboarding business/document endpoints are not public")
    void sensitiveEndpointsRequireJwt() throws Exception {
        mvc.perform(get(PROTECTED_URL))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/onboarding/RTTMT-ONB-MISSING/documents"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/onboarding/RTTMT-ONB-MISSING/compliance"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("CORS preflight OPTIONS remains public")
    void optionsIsPublic() throws Exception {
        mvc.perform(options(PROTECTED_URL)
                        .header("Origin", "http://localhost:3000")
                        .header("Access-Control-Request-Method", "GET"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("Re-enabling a disabled account does not restore previously revoked tokens")
    void reEnabledAccountDoesNotRestoreRevokedTokens() throws Exception {
        String token = validToken();
        merchantIdentityService.setStatus(account.getId(), MerchantAccountStatus.DISABLED);
        merchantIdentityService.setStatus(account.getId(), MerchantAccountStatus.ACTIVE);

        mvc.perform(get(PROTECTED_URL).header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isUnauthorized());
    }

    private String validToken() {
        return validToken(jwtEncoder);
    }

    private String validToken(JwtEncoder encoder) {
        Instant now = Instant.now();
        return token(encoder, jwtProperties.getIssuer(), now, now.plus(Duration.ofMinutes(15)),
                OnboardingJwtAuthenticationFilter.ONBOARDING_ACCESS_TOKEN_TYPE, account.getTokenVersion());
    }

    private String token(JwtEncoder encoder,
                         String issuer,
                         Instant issuedAt,
                         Instant expiresAt,
                         String tokenType,
                         long tokenVersion) {
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(issuer)
                .subject(String.valueOf(account.getId()))
                .issuedAt(issuedAt)
                .expiresAt(expiresAt)
                .claim(OnboardingJwtAuthenticationFilter.TOKEN_TYPE_CLAIM, tokenType)
                .claim(OnboardingJwtAuthenticationFilter.TOKEN_VERSION_CLAIM, tokenVersion)
                .build();
        return encoder.encode(JwtEncoderParameters.from(
                JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
    }

    private static JwtEncoder encoder(String secret) {
        SecretKey key = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
        return new NimbusJwtEncoder(new ImmutableSecret<>(key));
    }
}
