package com.rttmt.shared.security;

import com.rttmt.modules.onboarding.identity.entity.MerchantAccount;
import com.rttmt.modules.onboarding.identity.enums.MerchantAccountStatus;
import com.rttmt.modules.onboarding.identity.repository.MerchantAccountRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;

import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class OnboardingJwtAuthenticationFilterTest {

    private static final String TOKEN = "header.payload.signature";

    private final JwtDecoder jwtDecoder = mock(JwtDecoder.class);
    private final MerchantAccountRepository repository = mock(MerchantAccountRepository.class);
    private final OnboardingJwtAuthenticationFilter filter =
            new OnboardingJwtAuthenticationFilter(jwtDecoder, repository);

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("Valid onboarding token sets the merchant ID principal and only ONBOARDING_ACCESS authority")
    void validTokenSetsOnlyOnboardingAuthority() throws Exception {
        MerchantAccount account = activeAccount();
        when(repository.findById(7L)).thenReturn(Optional.of(account));
        when(jwtDecoder.decode(TOKEN)).thenReturn(jwt("ONBOARDING_ACCESS", 0L));

        filter.doFilter(requestWithBearer(), new MockHttpServletResponse(), new MockFilterChain());

        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        assertThat(authentication).isNotNull();
        assertThat(authentication.isAuthenticated()).isTrue();
        assertThat(authentication.getName()).isEqualTo("7");
        assertThat(authentication.getPrincipal()).isInstanceOf(OnboardingPrincipal.class);
        assertThat(authentication.getAuthorities())
                .extracting(GrantedAuthority::getAuthority)
                .containsExactly("ONBOARDING_ACCESS");
        assertThat(authentication.getAuthorities())
                .extracting(GrantedAuthority::getAuthority)
                .doesNotContain("MERCHANT_PORTAL_ACCESS", "ADMIN_ACCESS");
    }

    @Test
    @DisplayName("Wrong token type does not authenticate")
    void wrongTokenTypeDoesNotAuthenticate() throws Exception {
        when(repository.findById(7L)).thenReturn(Optional.of(activeAccount()));
        when(jwtDecoder.decode(TOKEN)).thenReturn(jwt("ADMIN_ACCESS", 0L));

        filter.doFilter(requestWithBearer(), new MockHttpServletResponse(), new MockFilterChain());

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }

    @Test
    @DisplayName("Revoked token version does not authenticate")
    void versionMismatchDoesNotAuthenticate() throws Exception {
        when(repository.findById(7L)).thenReturn(Optional.of(activeAccount()));
        when(jwtDecoder.decode(TOKEN)).thenReturn(jwt("ONBOARDING_ACCESS", 1L));

        filter.doFilter(requestWithBearer(), new MockHttpServletResponse(), new MockFilterChain());

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }

    @Test
    @DisplayName("Disabled merchant does not authenticate")
    void disabledMerchantDoesNotAuthenticate() throws Exception {
        MerchantAccount account = activeAccount();
        account.setStatus(MerchantAccountStatus.DISABLED);
        when(repository.findById(7L)).thenReturn(Optional.of(account));
        when(jwtDecoder.decode(TOKEN)).thenReturn(jwt("ONBOARDING_ACCESS", 0L));

        filter.doFilter(requestWithBearer(), new MockHttpServletResponse(), new MockFilterChain());

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }

    @Test
    @DisplayName("Malformed/invalid token does not authenticate")
    void invalidTokenDoesNotAuthenticate() throws Exception {
        when(jwtDecoder.decode(TOKEN)).thenThrow(new JwtException("invalid"));

        filter.doFilter(requestWithBearer(), new MockHttpServletResponse(), new MockFilterChain());

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }

    @Test
    @DisplayName("No bearer header does not authenticate")
    void missingHeaderDoesNotAuthenticate() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/onboarding/x");

        filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }

    private static MockHttpServletRequest requestWithBearer() {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/onboarding/x");
        request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN);
        return request;
    }

    private static MerchantAccount activeAccount() {
        MerchantAccount account = new MerchantAccount();
        account.setId(7L);
        account.setEmail("merchant@example.com");
        account.setMobile("916299349073");
        account.setStatus(MerchantAccountStatus.ACTIVE);
        account.setTokenVersion(0L);
        return account;
    }

    private static Jwt jwt(String tokenType, long version) {
        Instant now = Instant.now();
        return Jwt.withTokenValue(TOKEN)
                .header("alg", "HS256")
                .subject("7")
                .issuedAt(now)
                .expiresAt(now.plusSeconds(900))
                .claim("token_type", tokenType)
                .claim("ver", version)
                .build();
    }
}
