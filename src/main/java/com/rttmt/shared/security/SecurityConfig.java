package com.rttmt.shared.security;

import com.rttmt.shared.exception.ErrorCode;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.io.PrintWriter;
import java.time.Instant;
import java.util.List;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(12);
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http,
                                                   OnboardingJwtAuthenticationFilter onboardingJwtAuthenticationFilter,
                                                   CorsConfigurationSource corsConfigurationSource)
            throws Exception {
        http
                .cors(cors -> cors.configurationSource(corsConfigurationSource))
                .csrf(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                        .requestMatchers("/actuator/health", "/actuator/health/**", "/actuator/info").permitAll()
                        // Only the pre-authentication onboarding OTP/token flow is public.
                        .requestMatchers("/api/v1/auth/onboarding/**").permitAll()
                        .requestMatchers("/api/v1/public/**").permitAll()
                        .requestMatchers("/error").permitAll()
                        .requestMatchers("/api/v1/master-data/**")
                                .hasAuthority(OnboardingAuthorities.ONBOARDING_ACCESS)
                        .requestMatchers("/api/v1/onboarding/**")
                                .hasAuthority(OnboardingAuthorities.ONBOARDING_ACCESS)
                        .anyRequest().authenticated()
                )
                .addFilterBefore(onboardingJwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class)
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint(restAuthenticationEntryPoint())
                        .accessDeniedHandler(restAccessDeniedHandler())
                );

        return http.build();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource(OnboardingRefreshCookieProperties refreshProperties) {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOrigins(List.of("http://localhost:3000"));
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        config.setAllowedHeaders(List.of("Authorization", "Content-Type", "X-Correlation-ID", "Accept", "Idempotency-Key"));
        config.setExposedHeaders(List.of("X-Correlation-ID"));
        // Stateless Bearer API: no cookies or browser credentials are used.
        config.setAllowCredentials(false);
        config.setMaxAge(3600L);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        CorsConfiguration refreshCookieConfig = new CorsConfiguration();
        refreshCookieConfig.setAllowedOrigins(refreshProperties.getTrustedOrigins());
        refreshCookieConfig.setAllowedMethods(List.of("POST", "OPTIONS"));
        refreshCookieConfig.setAllowedHeaders(List.of("Content-Type", "X-Correlation-ID", "Accept"));
        refreshCookieConfig.setExposedHeaders(List.of("X-Correlation-ID"));
        refreshCookieConfig.setAllowCredentials(true);
        refreshCookieConfig.setMaxAge(3600L);
        source.registerCorsConfiguration("/api/v1/auth/onboarding/token", refreshCookieConfig);
        source.registerCorsConfiguration("/api/v1/auth/onboarding/refresh", refreshCookieConfig);
        source.registerCorsConfiguration("/api/v1/auth/onboarding/logout", refreshCookieConfig);
        source.registerCorsConfiguration("/**", config);
        return source;
    }

    @Bean
    public AuthenticationEntryPoint restAuthenticationEntryPoint() {
        return (request, response, authException) -> {
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.setCharacterEncoding("UTF-8");
            String traceId = resolveTraceId();
            String json = String.format(
                    "{\"success\":false,\"message\":\"Authentication is required to access this resource\",\"error\":{\"code\":\"%s\",\"message\":\"Authentication required\"},\"timestamp\":\"%s\",\"traceId\":\"%s\"}",
                    ErrorCode.UNAUTHORIZED.getCode(),
                    Instant.now(),
                    traceId != null ? traceId : ""
            );
            PrintWriter writer = response.getWriter();
            writer.write(json);
            writer.flush();
        };
    }

    @Bean
    public AccessDeniedHandler restAccessDeniedHandler() {
        return (request, response, accessDeniedException) -> {
            response.setStatus(HttpServletResponse.SC_FORBIDDEN);
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.setCharacterEncoding("UTF-8");
            String traceId = resolveTraceId();
            String json = String.format(
                    "{\"success\":false,\"message\":\"You do not have permission to access this resource\",\"error\":{\"code\":\"%s\",\"message\":\"Access denied\"},\"timestamp\":\"%s\",\"traceId\":\"%s\"}",
                    ErrorCode.ACCESS_DENIED.getCode(),
                    Instant.now(),
                    traceId != null ? traceId : ""
            );
            PrintWriter writer = response.getWriter();
            writer.write(json);
            writer.flush();
        };
    }

    private static String resolveTraceId() {
        String traceId = MDC.get("traceId");
        if (traceId == null || traceId.isBlank()) {
            traceId = MDC.get("correlationId");
        }
        return traceId;
    }
}
