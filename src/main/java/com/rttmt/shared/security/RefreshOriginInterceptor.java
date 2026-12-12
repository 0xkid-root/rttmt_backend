package com.rttmt.shared.security;

import com.rttmt.shared.exception.BusinessException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

@Component
public class RefreshOriginInterceptor implements HandlerInterceptor {
    private final OnboardingRefreshCookieProperties properties;

    public RefreshOriginInterceptor(OnboardingRefreshCookieProperties properties) {
        this.properties = properties;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        String origin = request.getHeader("Origin");
        if (origin == null || !properties.getTrustedOrigins().contains(origin)) {
            throw new BusinessException("UNTRUSTED_ORIGIN",
                    "A trusted Origin header is required for refresh and logout.", HttpStatus.FORBIDDEN);
        }
        return true;
    }
}
