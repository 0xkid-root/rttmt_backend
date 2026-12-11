package com.rttmt.modules.onboarding.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;

import java.util.Map;

/**
 * Enforces merchant ownership for every application-specific onboarding route
 * ({@code /api/v1/onboarding/{onboardingReference}/...}) before the controller,
 * service, document storage or external provider is invoked.
 *
 * <p>The path variable is only the lookup key. Identity comes from the validated
 * JWT principal via {@link OnboardingOwnershipGuard}. Unknown, legacy unowned
 * and cross-merchant references all fail with 404.
 */
@Component
public class OnboardingOwnershipInterceptor implements HandlerInterceptor {

    private static final String REFERENCE_VARIABLE = "onboardingReference";

    private final OnboardingOwnershipGuard ownershipGuard;

    public OnboardingOwnershipInterceptor(OnboardingOwnershipGuard ownershipGuard) {
        this.ownershipGuard = ownershipGuard;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        Object attribute = request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE);
        if (attribute instanceof Map<?, ?> variables) {
            Object reference = variables.get(REFERENCE_VARIABLE);
            if (reference != null && !reference.toString().isBlank()) {
                ownershipGuard.requireOwnedApplication(reference.toString());
            }
        }
        return true;
    }
}
