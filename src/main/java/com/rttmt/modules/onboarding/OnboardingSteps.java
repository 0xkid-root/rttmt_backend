package com.rttmt.modules.onboarding;

/**
 * Single shared definition of onboarding step numbers + stage mapping.
 * Replaces cross-service constant dependencies. `current_stage` (UI stage 1-6)
 * is independent from `current_step` (1-9); mapping per
 * `onbordingFlowDatabaseDesign.md` + frontend `WORKFLOW_STAGES`.
 */
public final class OnboardingSteps {

    public static final int TOTAL_STEPS = 9;

    public static final int ACCOUNT_VERIFICATION_STEP = 1;   // stage 1
    public static final int BUSINESS_PROFILE_STEP = 2;       // stage 2
    public static final int COMPANY_DETAILS_STEP = 3;        // stage 3
    public static final int BUSINESS_ADDRESS_STEP = 4;       // stage 3
    public static final int KYC_STEP = 5;                    // stage 4 (authorized signatory KYC)
    public static final int KYB_STEP = 6;                    // stage 4
    public static final int SETTLEMENT_BANK_STEP = 7;        // stage 5
    public static final int COMPLIANCE_STEP = 8;             // stage 6 (Step 8 Compliance & Policies)
    public static final int REVIEW_STEP = 9;                 // stage 6 (Step 9 Review & Submit); submission separate from progress
    // 5 KYC, 6 KYB -> stage 4; 7 -> stage 5; 8,9 -> stage 6; Step 9 NOT implemented

    /** Not-editable error code (shared; not a service constant). */
    public static final String ONBOARDING_NOT_EDITABLE = "ONBOARDING_NOT_EDITABLE";

    /** UI stage (1-6) for a given step (1-9). */
    public static int stageForStep(int step) {
        return switch (step) {
            case 1 -> 1;
            case 2 -> 2;
            case 3, 4 -> 3;
            case 5, 6 -> 4;
            case 7 -> 5;
            case 8, 9 -> 6;
            default -> 1;
        };
    }

    private OnboardingSteps() {
    }
}
