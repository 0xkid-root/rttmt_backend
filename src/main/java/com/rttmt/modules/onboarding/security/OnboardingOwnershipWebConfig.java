package com.rttmt.modules.onboarding.security;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Registers the merchant-ownership interceptor. Application creation is not
 * scoped by an existing reference and is deliberately excluded; it assigns the
 * owner from the authenticated principal itself.
 */
@Configuration
public class OnboardingOwnershipWebConfig implements WebMvcConfigurer {

    private final OnboardingOwnershipInterceptor ownershipInterceptor;

    public OnboardingOwnershipWebConfig(OnboardingOwnershipInterceptor ownershipInterceptor) {
        this.ownershipInterceptor = ownershipInterceptor;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(ownershipInterceptor)
                .addPathPatterns("/api/v1/onboarding/**")
                .excludePathPatterns(
                        "/api/v1/onboarding/applications",
                        "/api/v1/onboarding/applications/**");
    }
}
