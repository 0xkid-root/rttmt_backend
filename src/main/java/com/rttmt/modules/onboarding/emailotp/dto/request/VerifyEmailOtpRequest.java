package com.rttmt.modules.onboarding.emailotp.dto.request;

import com.rttmt.modules.onboarding.emailotp.EmailOtpErrorCodes;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;

/**
 * Request to verify an email OTP. Separate from persistence entities.
 *
 * <p>The OTP itself is intentionally only {@code @NotBlank} at the web layer;
 * its 6-digit format is validated in the service so a rejected OTP value is
 * never echoed back in validation error details.
 *
 * <p>{@code verificationSession} is the server-issued session token in which this
 * verification is performed; the issued grant is bound to it.
 */
public record VerifyEmailOtpRequest(
        @NotBlank(message = EmailOtpErrorCodes.MSG_EMAIL_OTP_REQUIRED)
        @Email(message = EmailOtpErrorCodes.MSG_VALID_EMAIL)
        String email,

        @NotBlank(message = EmailOtpErrorCodes.MSG_EMAIL_OTP_REQUIRED)
        String otp,

        @NotBlank(message = "A verification session is required.")
        String verificationSession
) {
}
