package com.rttmt.modules.onboarding.auth.dto.request;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Request to issue an onboarding access token for an already-verified
 * email/mobile pair.
 *
 * <p>In addition to the two contacts, the caller must present the single-use
 * verification grant returned by each contact's OTP verify call and the
 * server-issued {@code verificationSession} both verifications were performed in.
 * The grants prove that the same client completed BOTH verifications; the session
 * proves they were completed within the same applicant verification flow. No OTP,
 * OTP hash, provider token or client-side "verified" flag is accepted.
 */
public record OnboardingTokenRequest(
        @NotBlank(message = "Email is required.")
        @Email(message = "A valid email address is required.")
        @Size(max = 254, message = "Email is too long.")
        String email,

        @NotBlank(message = "Mobile number is required.")
        @Size(max = 20, message = "Mobile number is invalid.")
        String mobileNumber,

        @NotBlank(message = "Email verification grant is required.")
        String emailVerificationGrant,

        @NotBlank(message = "Mobile verification grant is required.")
        String mobileVerificationGrant,

        @NotBlank(message = "Verification session is required.")
        String verificationSession
) {
}
