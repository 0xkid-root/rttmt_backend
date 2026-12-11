package com.rttmt.modules.onboarding.mobileotp.dto.request;

import com.rttmt.modules.onboarding.mobileotp.MobileOtpErrorCodes;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Request to verify a mobile OTP. No MSG91 reqId is accepted from the frontend;
 * the backend retrieves the server-side reqId. OTP value never echoed.
 *
 * <p>{@code verificationSession} is the server-issued session token in which this
 * verification is performed; the issued grant is bound to it.
 */
public record VerifyMobileOtpRequest(
        @NotBlank(message = MobileOtpErrorCodes.MSG_MOBILE_REQUIRED)
        @Size(max = 20, message = MobileOtpErrorCodes.MSG_MOBILE_INVALID)
        String mobileNumber,

        @NotBlank(message = MobileOtpErrorCodes.MSG_MOBILE_REQUIRED)
        @Pattern(regexp = "\\d{4,8}", message = MobileOtpErrorCodes.MSG_OTP_INVALID)
        String otp,

        @NotBlank(message = "A verification session is required.")
        String verificationSession
) {
}
