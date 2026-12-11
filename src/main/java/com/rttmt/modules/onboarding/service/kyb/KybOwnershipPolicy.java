package com.rttmt.modules.onboarding.service.kyb;

import com.rttmt.modules.onboarding.enums.BusinessEntityType;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;

/**
 * Authoritative backend ownership thresholds, per business entity type.
 *
 * <p>These values are application/compliance policy, not a claim of one
 * universal legal rule. They are configured in {@code application.properties}
 * and are never accepted from the frontend. Exact-threshold semantics: an
 * individual holding <b>at or above</b> the threshold is treated as a
 * beneficial owner for conflict/declaration checks.
 *
 * <p>Sole proprietorship has no separate UBO threshold; the verified signatory
 * in Step 5 represents the sole beneficial owner, so UBO declaration is N/A.
 */
@Component
public class KybOwnershipPolicy {

    private static final BigDecimal DEFAULT_PRIVATE_PUBLIC = new BigDecimal("10.0");
    private static final BigDecimal DEFAULT_LLP_PARTNERSHIP = new BigDecimal("15.0");
    private static final BigDecimal DEFAULT_TRUST = new BigDecimal("10.0");

    private final Map<BusinessEntityType, BigDecimal> thresholds = new EnumMap<>(BusinessEntityType.class);

    public KybOwnershipPolicy(
            @Value("${rttmt.kyb.ownership-threshold.private-limited:${rttmt.kyb.ownership-threshold-percent:10.0}}")
            BigDecimal privateLimited,
            @Value("${rttmt.kyb.ownership-threshold.public-limited:${rttmt.kyb.ownership-threshold-percent:10.0}}")
            BigDecimal publicLimited,
            @Value("${rttmt.kyb.ownership-threshold.llp:15.0}") BigDecimal llp,
            @Value("${rttmt.kyb.ownership-threshold.partnership:15.0}") BigDecimal partnership,
            @Value("${rttmt.kyb.ownership-threshold.trust-ngo:10.0}") BigDecimal trustNgo) {
        thresholds.put(BusinessEntityType.PRIVATE_LIMITED, privateLimited);
        thresholds.put(BusinessEntityType.PUBLIC_LIMITED, publicLimited);
        thresholds.put(BusinessEntityType.LLP, llp);
        thresholds.put(BusinessEntityType.PARTNERSHIP, partnership);
        thresholds.put(BusinessEntityType.TRUST_NGO, trustNgo);
    }

    /** Deterministic policy for unit tests and non-Spring callers. */
    public static KybOwnershipPolicy defaults() {
        return new KybOwnershipPolicy(DEFAULT_PRIVATE_PUBLIC, DEFAULT_PRIVATE_PUBLIC,
                DEFAULT_LLP_PARTNERSHIP, DEFAULT_LLP_PARTNERSHIP, DEFAULT_TRUST);
    }

    /** Sole proprietorship is the only entity type where a separate UBO is N/A. */
    public boolean isUboApplicable(BusinessEntityType entityType) {
        return entityType != null && entityType != BusinessEntityType.SOLE_PROPRIETORSHIP;
    }

    /**
     * Threshold for an entity type, or {@code null} when UBO is not applicable.
     * Unknown/missing entity types fall back to the conservative private-company
     * threshold so a malformed state cannot silently disable the check.
     */
    public BigDecimal thresholdFor(BusinessEntityType entityType) {
        if (entityType == BusinessEntityType.SOLE_PROPRIETORSHIP) return null;
        if (entityType == null) return DEFAULT_PRIVATE_PUBLIC;
        return thresholds.getOrDefault(entityType, DEFAULT_PRIVATE_PUBLIC);
    }

    public Map<BusinessEntityType, BigDecimal> thresholds() {
        return Collections.unmodifiableMap(thresholds);
    }
}
