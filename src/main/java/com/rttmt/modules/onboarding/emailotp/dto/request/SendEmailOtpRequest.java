package com.rttmt.modules.onboarding.emailotp.dto.request;

import com.rttmt.modules.onboarding.emailotp.EmailOtpErrorCodes;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;

/**
 * Request to send an email OTP. Separate from persistence entities.
 */
public record SendEmailOtpRequest(
        @NotBlank(message = EmailOtpErrorCodes.MSG_EMAIL_OTP_REQUIRED)
        @Email(message = EmailOtpErrorCodes.MSG_VALID_EMAIL)
        String email
) {
}
