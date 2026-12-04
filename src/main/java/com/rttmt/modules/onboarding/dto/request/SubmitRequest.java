package com.rttmt.modules.onboarding.dto.request;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;

/**
 * Step 9 final submission request. Actual frontend `Step9ReviewData`.
 * Both declarations explicitly accepted; NOT preselected; NOT auto-accepted;
 * missing != true. `@Valid`; `@NotNull`+`@AssertTrue`. NO lifecycle status,
 * submission timestamp, legal entity name, declaration version or verification
 * results accepted from client. `onboardingReference` (path) not auth.
 */
public record SubmitRequest(
        @NotNull(message = "Final declaration must be provided")
        @AssertTrue(message = "Final declaration must be explicitly accepted") Boolean declarationAccepted,
        @NotNull(message = "Authorized signatory confirmation must be provided")
        @AssertTrue(message = "Authorized signatory confirmation must be explicitly accepted") Boolean authorizedSignatoryConfirmation
) {}
