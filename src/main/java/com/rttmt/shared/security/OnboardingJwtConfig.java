package com.rttmt.shared.security;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import com.nimbusds.jose.proc.SecurityContext;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;

/**
 * JWT encoder/decoder for onboarding access tokens.
 *
 * <p>Uses the maintained Spring Security Nimbus JOSE implementation (HS256).
 * The decoder validates signature, issuer, expiry and the presence of
 * {@code iat}/{@code exp}. Token-type and account-state checks are performed by
 * {@link OnboardingJwtAuthenticationFilter}, keeping the decoder reusable for
 * future access types with their own claim checks.
 */
@Configuration
@EnableConfigurationProperties({OnboardingJwtProperties.class, OnboardingIdentityProperties.class,
        OnboardingRefreshCookieProperties.class})
public class OnboardingJwtConfig {

    private static final int MIN_HS256_SECRET_BYTES = 32;

    @Bean
    public JwtEncoder onboardingJwtEncoder(OnboardingJwtProperties properties) {
        SecretKey key = signingKey(properties);
        return new NimbusJwtEncoder(new ImmutableSecret<SecurityContext>(key));
    }

    @Bean
    public JwtDecoder onboardingJwtDecoder(OnboardingJwtProperties properties) {
        SecretKey key = signingKey(properties);
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(key)
                .macAlgorithm(MacAlgorithm.HS256)
                .build();

        OAuth2TokenValidator<Jwt> requiredTimes = jwt -> {
            if (jwt.getIssuedAt() == null) {
                return OAuth2TokenValidatorResult.failure(
                        new OAuth2Error("invalid_token", "JWT is missing the iat claim", null));
            }
            if (jwt.getExpiresAt() == null) {
                return OAuth2TokenValidatorResult.failure(
                        new OAuth2Error("invalid_token", "JWT is missing the exp claim", null));
            }
            return OAuth2TokenValidatorResult.success();
        };
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithIssuer(properties.getIssuer()),
                requiredTimes));
        return decoder;
    }

    private static SecretKey signingKey(OnboardingJwtProperties properties) {
        String secret = properties.getSecret();
        if (secret == null || secret.isBlank()) {
            throw new IllegalStateException(
                    "rttmt.auth.jwt.secret is not configured. Set the RTTMT_JWT_SECRET environment variable.");
        }
        byte[] bytes = secret.getBytes(StandardCharsets.UTF_8);
        if (bytes.length < MIN_HS256_SECRET_BYTES) {
            throw new IllegalStateException(
                    "rttmt.auth.jwt.secret must be at least 32 bytes for HS256.");
        }
        return new SecretKeySpec(bytes, "HmacSHA256");
    }
}
