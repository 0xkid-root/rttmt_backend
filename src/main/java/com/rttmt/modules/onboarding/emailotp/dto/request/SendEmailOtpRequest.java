package com.rttmt.modules.onboarding.emailotp.dto.request;

import com.rttmt.modules.onboarding.emailotp.EmailOtpErrorCodes;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;

/**
 * Request to send an email OTP. Separate from persistence entities.
 *
 * <p>{@code verificationSession} is <b>optional</b>. It is omitted on the very
 * first OTP send of a registration flow; the backend then creates a verification
 * session automatically and returns it in the send response. The client supplies
 * the same value on subsequent sends/resends so the existing session is reused
 * instead of creating a new one.
 */
public record SendEmailOtpRequest(
        @NotBlank(message = EmailOtpErrorCodes.MSG_EMAIL_OTP_REQUIRED)
        @Email(message = EmailOtpErrorCodes.MSG_VALID_EMAIL)
        String email,

        String verificationSession
) {
    public SendEmailOtpRequest(String email) {
        this(email, null);
    }
}
