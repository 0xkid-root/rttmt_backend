package com.rttmt.shared.security;

import java.security.Principal;

/**
 * Authenticated merchant principal. {@link #getName()} returns the stable
 * internal merchant ID so existing ownership helpers that use
 * {@code Authentication.getName()} receive the merchant ID rather than contact
 * details.
 *
 * <p>The verified email/mobile are included only so legacy Step 3/signatory
 * ownership checks can be bridged during Phase 1. They are server-side values,
 * never request-supplied.
 *
 * @param merchantId stable {@code merchant_account.id}
 * @param email verified normalized email
 * @param mobile verified normalized mobile
 */
public record OnboardingPrincipal(String merchantId, String email, String mobile) implements Principal {

    @Override
    public String getName() {
        return merchantId;
    }
}
