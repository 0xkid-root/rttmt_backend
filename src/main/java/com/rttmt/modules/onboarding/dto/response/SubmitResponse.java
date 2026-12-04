package com.rttmt.modules.onboarding.dto.response;

import com.rttmt.modules.onboarding.enums.OnboardingStatus;
import com.rttmt.modules.onboarding.enums.OnboardingStepStatus;

import java.time.Instant;

/**
 * Step 9 submission response. No sensitive data. `SUBMITTED` distinct from
 * Step9 progress. `submittedAt` server-generated; not reset on repeat.
 */
public record SubmitResponse(
        String onboardingReference,
        OnboardingStatus lifecycleStatus,
        OnboardingStepStatus step9Status,
        int currentStep,
        int currentStage,
        Instant submittedAt,
        boolean declarationAccepted,
        boolean authorizedSignatoryConfirmation,
        Instant declarationAcceptedAt,
        Instant authorizedSignatoryConfirmedAt,
        String declarationPolicyVersion,
        boolean alreadySubmitted
) {}
