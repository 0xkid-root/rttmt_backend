package com.rttmt.shared.security;

import com.rttmt.modules.onboarding.identity.entity.MerchantAccount;
import com.rttmt.modules.onboarding.identity.enums.MerchantAccountStatus;
import com.rttmt.modules.onboarding.identity.repository.MerchantAccountRepository;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;
import java.util.Optional;

/**
 * Stateless onboarding JWT authentication filter.
 *
 * <p>Only a Bearer token of type {@code ONBOARDING_ACCESS} with a matching
 * account token version and {@code ACTIVE} merchant identity is accepted.
 * Missing, malformed, expired, wrongly signed, wrong-type, revoked or disabled
 * identities remain unauthenticated; protected endpoints then return 401 from
 * the configured authentication entry point. The raw token is never logged.
 */
@Component
public class OnboardingJwtAuthenticationFilter extends OncePerRequestFilter {

    public static final String TOKEN_TYPE_CLAIM = "token_type";
    public static final String TOKEN_VERSION_CLAIM = "ver";
    public static final String ONBOARDING_ACCESS_TOKEN_TYPE = "ONBOARDING_ACCESS";

    private static final Logger log = LoggerFactory.getLogger(OnboardingJwtAuthenticationFilter.class);
    private static final String BEARER_PREFIX = "Bearer ";

    private final JwtDecoder jwtDecoder;
    private final MerchantAccountRepository merchantAccountRepository;

    public OnboardingJwtAuthenticationFilter(JwtDecoder jwtDecoder,
                                             MerchantAccountRepository merchantAccountRepository) {
        this.jwtDecoder = jwtDecoder;
        this.merchantAccountRepository = merchantAccountRepository;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (header == null || !header.startsWith(BEARER_PREFIX)) {
            filterChain.doFilter(request, response);
            return;
        }

        String token = header.substring(BEARER_PREFIX.length()).trim();
        if (token.isEmpty()) {
            filterChain.doFilter(request, response);
            return;
        }

        try {
            Jwt jwt = jwtDecoder.decode(token);
            authenticate(request, jwt);
        } catch (JwtException | IllegalArgumentException ex) {
            SecurityContextHolder.clearContext();
            log.debug("Rejected onboarding bearer token");
        }

        filterChain.doFilter(request, response);
    }

    private void authenticate(HttpServletRequest request, Jwt jwt) {
        if (!ONBOARDING_ACCESS_TOKEN_TYPE.equals(jwt.getClaimAsString(TOKEN_TYPE_CLAIM))) {
            SecurityContextHolder.clearContext();
            return;
        }

        Long merchantId;
        try {
            merchantId = Long.valueOf(jwt.getSubject());
        } catch (NumberFormatException | NullPointerException ex) {
            SecurityContextHolder.clearContext();
            return;
        }

        Optional<MerchantAccount> account = merchantAccountRepository.findById(merchantId);
        if (account.isEmpty() || account.get().getStatus() != MerchantAccountStatus.ACTIVE) {
            SecurityContextHolder.clearContext();
            return;
        }

        Object versionClaim = jwt.getClaim(TOKEN_VERSION_CLAIM);
        if (!(versionClaim instanceof Number number)
                || number.longValue() != account.get().getTokenVersion()) {
            SecurityContextHolder.clearContext();
            return;
        }

        MerchantAccount merchant = account.get();
        OnboardingPrincipal principal = new OnboardingPrincipal(
                String.valueOf(merchant.getId()), merchant.getEmail(), merchant.getMobile());

        UsernamePasswordAuthenticationToken authentication = UsernamePasswordAuthenticationToken.authenticated(
                principal, null, List.of(new SimpleGrantedAuthority(OnboardingAuthorities.ONBOARDING_ACCESS)));
        authentication.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
        SecurityContextHolder.getContext().setAuthentication(authentication);
    }
}
