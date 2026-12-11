package com.rttmt.modules.onboarding.security;

import com.rttmt.modules.onboarding.entity.MerchantOnboarding;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingRepository;
import com.rttmt.shared.exception.BusinessException;
import com.rttmt.shared.exception.ErrorCode;
import com.rttmt.shared.exception.ResourceNotFoundException;
import com.rttmt.shared.security.OnboardingPrincipal;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Central merchant-ownership guard for onboarding applications.
 *
 * <p>The owner is always the stable merchant ID carried by the validated
 * onboarding JWT principal. Identifiers supplied by a request body, query
 * string, URL, header or frontend state are never used to establish ownership.
 *
 * <p>Unknown references, legacy unowned references and references owned by a
 * different merchant all resolve to {@code 404 Not Found} so cross-merchant
 * probing cannot distinguish "does not exist" from "exists but is not yours".
 */
@Service
public class OnboardingOwnershipGuard {

    private final MerchantOnboardingRepository onboardingRepository;

    public OnboardingOwnershipGuard(MerchantOnboardingRepository onboardingRepository) {
        this.onboardingRepository = onboardingRepository;
    }

    /** Read-only owner-scoped lookup; throws 404 when missing or not owned. */
    @Transactional(readOnly = true)
    public MerchantOnboarding requireOwnedApplication(String onboardingReference) {
        return onboardingRepository
                .findByOnboardingReferenceAndMerchantId(onboardingReference, currentMerchantId())
                .orElseThrow(() -> new ResourceNotFoundException("Onboarding application", onboardingReference));
    }

    /** Locking owner-scoped lookup for mutating flows; throws 404 when missing or not owned. */
    @Transactional
    public MerchantOnboarding requireOwnedApplicationForUpdate(String onboardingReference) {
        return onboardingRepository
                .findByOnboardingReferenceAndMerchantIdForUpdate(onboardingReference, currentMerchantId())
                .orElseThrow(() -> new ResourceNotFoundException("Onboarding application", onboardingReference));
    }

    /**
     * Resolves the authenticated merchant ID from the security context only.
     * The production path is the validated {@link OnboardingPrincipal}; other
     * authenticated principals are accepted only when their name is a stable
     * numeric merchant ID. Anonymous or non-numeric identities are rejected.
     */
    public Long currentMerchantId() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()) {
            throw unauthorized();
        }
        String merchantId = authentication.getPrincipal() instanceof OnboardingPrincipal principal
                ? principal.merchantId()
                : authentication.getName();
        if (merchantId == null || merchantId.isBlank() || "anonymousUser".equals(merchantId.trim())) {
            throw unauthorized();
        }
        try {
            return Long.valueOf(merchantId.trim());
        } catch (NumberFormatException ex) {
            throw unauthorized();
        }
    }

    private static BusinessException unauthorized() {
        return new BusinessException(
                ErrorCode.UNAUTHORIZED.getCode(),
                "Authentication is required to access this onboarding application.",
                HttpStatus.UNAUTHORIZED);
    }
}
