package com.rttmt.modules.onboarding.dto.request;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Create onboarding application. Verification is NOT trusted from frontend;
 * backend checks existing OTP state. No verified flags accepted.
 */
public record CreateOnboardingRequest(
        @NotBlank(message = "Email is required")
        @Email(message = "Please enter a valid email address.")
        @Size(max = 254)
        String email,

        @NotBlank(message = "Mobile number is required")
        @Size(max = 20)
        String mobileNumber
) {
}
