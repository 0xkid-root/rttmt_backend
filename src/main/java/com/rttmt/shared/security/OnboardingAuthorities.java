package com.rttmt.shared.security;

/**
 * Explicit Spring Security authorities for the platform's separated access types.
 *
 * <p>Phase 1 issues only {@link #ONBOARDING_ACCESS}. The other constants document
 * the reserved access boundaries; they are not issued by the onboarding token
 * endpoint and must never be derived from an onboarding token.
 */
public final class OnboardingAuthorities {

    /** Authority granted by an onboarding access token. */
    public static final String ONBOARDING_ACCESS = "ONBOARDING_ACCESS";

    /** Reserved for a future approved-merchant portal token. Not issued in Phase 1. */
    public static final String MERCHANT_PORTAL_ACCESS = "MERCHANT_PORTAL_ACCESS";

    /** Reserved for a future administrative token. Not issued in Phase 1. */
    public static final String ADMIN_ACCESS = "ADMIN_ACCESS";

    private OnboardingAuthorities() {
    }
}
