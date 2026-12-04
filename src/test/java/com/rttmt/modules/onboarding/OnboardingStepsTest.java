package com.rttmt.modules.onboarding;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class OnboardingStepsTest {

    @Test
    @DisplayName("Stage/step mapping per onbordingFlowDatabaseDesign.md (stage1-6 independent of step1-9)")
    void stageMapping() {
        assertThat(OnboardingSteps.stageForStep(1)).isEqualTo(1);
        assertThat(OnboardingSteps.stageForStep(2)).isEqualTo(2);
        assertThat(OnboardingSteps.stageForStep(3)).isEqualTo(3);
        assertThat(OnboardingSteps.stageForStep(4)).isEqualTo(3); // Step3+4 stage3
        assertThat(OnboardingSteps.stageForStep(5)).isEqualTo(4);
        assertThat(OnboardingSteps.stageForStep(6)).isEqualTo(4);
        assertThat(OnboardingSteps.stageForStep(7)).isEqualTo(5);
        assertThat(OnboardingSteps.stageForStep(8)).isEqualTo(6);
        assertThat(OnboardingSteps.stageForStep(9)).isEqualTo(6);
    }

    @Test
    @DisplayName("Shared step constants; no cross-service deps")
    void constants() {
        assertThat(OnboardingSteps.TOTAL_STEPS).isEqualTo(9);
        assertThat(OnboardingSteps.ACCOUNT_VERIFICATION_STEP).isEqualTo(1);
        assertThat(OnboardingSteps.BUSINESS_PROFILE_STEP).isEqualTo(2);
        assertThat(OnboardingSteps.COMPANY_DETAILS_STEP).isEqualTo(3);
        assertThat(OnboardingSteps.BUSINESS_ADDRESS_STEP).isEqualTo(4);
        assertThat(OnboardingSteps.ONBOARDING_NOT_EDITABLE).isEqualTo("ONBOARDING_NOT_EDITABLE");
    }
}
