package com.rttmt.modules.onboarding;

import com.rttmt.modules.onboarding.enums.BusinessEntityType;
import com.rttmt.modules.onboarding.service.kyb.KybOwnershipPolicy;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Authoritative per-entity ownership thresholds (pure unit). */
class KybOwnershipPolicyTest {

    private final KybOwnershipPolicy policy = KybOwnershipPolicy.defaults();

    @Test
    void thresholdsMatchTheApprovedEntityPolicy() {
        assertEquals(new BigDecimal("10.0"), policy.thresholdFor(BusinessEntityType.PRIVATE_LIMITED));
        assertEquals(new BigDecimal("10.0"), policy.thresholdFor(BusinessEntityType.PUBLIC_LIMITED));
        assertEquals(new BigDecimal("15.0"), policy.thresholdFor(BusinessEntityType.LLP));
        assertEquals(new BigDecimal("15.0"), policy.thresholdFor(BusinessEntityType.PARTNERSHIP));
        assertEquals(new BigDecimal("10.0"), policy.thresholdFor(BusinessEntityType.TRUST_NGO));
        assertNull(policy.thresholdFor(BusinessEntityType.SOLE_PROPRIETORSHIP));
    }

    @Test
    void soleProprietorshipIsTheOnlyUboNotApplicableType() {
        assertFalse(policy.isUboApplicable(BusinessEntityType.SOLE_PROPRIETORSHIP));
        for (BusinessEntityType type : new BusinessEntityType[]{
                BusinessEntityType.PRIVATE_LIMITED, BusinessEntityType.PUBLIC_LIMITED,
                BusinessEntityType.LLP, BusinessEntityType.PARTNERSHIP, BusinessEntityType.TRUST_NGO}) {
            assertTrue(policy.isUboApplicable(type), type.name());
        }
        assertFalse(policy.isUboApplicable(null));
    }
}
