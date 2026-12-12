package com.rttmt.shared.security;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class RefreshOriginWebConfig implements WebMvcConfigurer {
    private final RefreshOriginInterceptor interceptor;

    public RefreshOriginWebConfig(RefreshOriginInterceptor interceptor) {
        this.interceptor = interceptor;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(interceptor)
                .addPathPatterns("/api/v1/auth/onboarding/refresh", "/api/v1/auth/onboarding/logout");
    }
}
