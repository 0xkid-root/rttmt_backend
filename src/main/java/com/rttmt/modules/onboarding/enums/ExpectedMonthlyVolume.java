package com.rttmt.modules.onboarding.enums;

import java.util.List;

/**
 * Monthly transaction volume tier codes (exact frontend `MONTHLY_VOLUME_TIERS`
 * `value`s). Labels are UI-only. Stored string-compatible; no schema change.
 */
public enum ExpectedMonthlyVolume {
    TIER_1("Under ₹1 Lakh / month"),
    TIER_2("₹1 Lakh – ₹50 Lakhs / month"),
    TIER_3("₹50 Lakhs – ₹2 Crores / month"),
    TIER_4("₹2 Crores – ₹10 Crores / month"),
    TIER_5("Above ₹10 Crores / month (Enterprise)");

    private final String displayLabel;

    ExpectedMonthlyVolume(String displayLabel) {
        this.displayLabel = displayLabel;
    }

    public String getCode() {
        return name();
    }

    public String getDisplayLabel() {
        return displayLabel;
    }

    public static List<ExpectedMonthlyVolume> all() {
        return List.of(values());
    }
}
