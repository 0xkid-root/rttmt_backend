package com.rttmt.modules.onboarding.enums;

/**
 * Business constitution / entity type. Exact codes from frontend
 * `ENTITY_TYPE_OPTIONS` (`BusinessEntityType`). Not renamed/invented.
 */
public enum BusinessEntityType {
    PRIVATE_LIMITED,
    PUBLIC_LIMITED,
    LLP,
    SOLE_PROPRIETORSHIP,
    PARTNERSHIP,
    TRUST_NGO;

    /** CIN-required types (frontend `isRequiredRegistration` + `isRegistryEligible`). */
    public boolean isCinRequired() {
        return this == PRIVATE_LIMITED || this == PUBLIC_LIMITED || this == LLP;
    }

    /** Corporate (PAN format etc.) */
    public boolean isCorporate() {
        return this == PRIVATE_LIMITED || this == PUBLIC_LIMITED;
    }
}
