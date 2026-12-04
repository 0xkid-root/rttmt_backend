package com.rttmt.modules.onboarding.enums;

import java.util.List;

/**
 * Stable business-category codes. The backend stores/sends the {@code name()}
 * code; {@link #displayLabel} is the human-readable UI label (frontend shows it,
 * submits the code). Source of truth mapping from frontend `BUSINESS_CATEGORIES`.
 */
public enum BusinessCategory {

    SOFTWARE_TECHNOLOGY_SAAS("Software & Technology (SaaS)"),
    ECOMMERCE_DIGITAL_RETAIL("E-Commerce & Digital Retail"),
    FINANCIAL_SERVICES_FINTECH("Financial Services & FinTech"),
    EDUCATION_EDTECH("Education & EdTech"),
    HEALTHCARE_PHARMACEUTICALS("Healthcare & Pharmaceuticals"),
    LOGISTICS_SUPPLY_CHAIN_TRANSPORT("Logistics, Supply Chain & Transport"),
    HOSPITALITY_TRAVEL_EVENTS("Hospitality, Travel & Events");

    private final String displayLabel;

    BusinessCategory(String displayLabel) {
        this.displayLabel = displayLabel;
    }

    /** Stable code sent by the frontend. */
    public String getCode() {
        return name();
    }

    /** Human-readable UI label (not stored). */
    public String getDisplayLabel() {
        return displayLabel;
    }

    /** Resolve a display label (legacy) or code to the enum; null if unknown. */
    public static BusinessCategory fromLabelOrCode(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String v = value.trim();
        for (BusinessCategory c : values()) {
            if (c.name().equalsIgnoreCase(v) || c.displayLabel.equalsIgnoreCase(v)) {
                return c;
            }
        }
        return null;
    }

    public static List<BusinessCategory> all() {
        return List.of(values());
    }
}
