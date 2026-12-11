package com.rttmt.modules.onboarding.identity.enums;

/**
 * Authentication status of a merchant identity.
 *
 * <p>Deliberately independent of onboarding/approval status. An
 * {@code ACTIVE} account is allowed to authenticate for onboarding; it does
 * <b>not</b> mean the merchant, company or KYB is approved.
 */
public enum MerchantAccountStatus {
    ACTIVE,
    DISABLED
}
